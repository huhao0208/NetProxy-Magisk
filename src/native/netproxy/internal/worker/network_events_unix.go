//go:build linux || android

package worker

import (
	"context"
	"errors"
	"fmt"
	"net"
	"time"

	"github.com/mdlayher/genetlink"
	"github.com/sagernet/netlink"
)

// defaultNetworkEventSource 使用与 sing-tun 相同的 netlink 订阅监听网络变化。
func defaultNetworkEventSource(ctx context.Context, notify func()) error {
	conn, err := genetlink.Dial(nil)
	if err != nil {
		return fmt.Errorf("打开 Wi-Fi 事件接口: %w", err)
	}
	defer conn.Close()
	stop := context.AfterFunc(ctx, func() { _ = conn.Close() })
	defer stop()
	if err := conn.SetDeadline(time.Now().Add(networkCommandTimeout)); err != nil {
		return err
	}
	family, err := conn.GetFamily("nl80211")
	if err != nil {
		return fmt.Errorf("读取 Wi-Fi 事件族: %w", err)
	}
	groups := 0
	for _, group := range family.Groups {
		if group.Name == "mlme" || group.Name == "config" {
			if err := conn.JoinGroup(group.ID); err != nil {
				return err
			}
			groups++
		}
	}
	if groups == 0 {
		return errors.New("内核未提供 Wi-Fi 连接事件")
	}
	if err := conn.SetDeadline(time.Time{}); err != nil {
		return err
	}
	wifiEvents := make(chan error, 1)
	done := make(chan struct{})
	go func() {
		defer close(done)
		for {
			if _, _, err := conn.Receive(); err != nil {
				select {
				case wifiEvents <- err:
				default:
				}
				return
			}
			notify()
		}
	}()
	defer func() { _ = conn.Close(); <-done }()
	routeUpdates := make(chan netlink.RouteUpdate, 2)
	linkUpdates := make(chan netlink.LinkUpdate, 2)
	addressUpdates := make(chan netlink.AddrUpdate, 2)
	closed := make(chan struct{})
	subscribedRoute, subscribedLink, subscribedAddress := false, false, false
	// 上游订阅向 channel 阻塞发送；关闭 socket 后仍需排空队列才能释放 goroutine。
	defer func() {
		close(closed)
		if subscribedRoute {
			for range routeUpdates {
			}
		}
		if subscribedLink {
			for range linkUpdates {
			}
		}
		if subscribedAddress {
			for range addressUpdates {
			}
		}
	}()
	receiveError := func(err error) {
		select {
		case wifiEvents <- err:
		default:
		}
	}
	if err := netlink.RouteSubscribeWithOptions(routeUpdates, closed, netlink.RouteSubscribeOptions{ErrorCallback: receiveError}); err != nil {
		return fmt.Errorf("订阅路由变化: %w", err)
	}
	subscribedRoute = true
	if err := netlink.LinkSubscribeWithOptions(linkUpdates, closed, netlink.LinkSubscribeOptions{ErrorCallback: receiveError}); err != nil {
		return fmt.Errorf("订阅链路变化: %w", err)
	}
	subscribedLink = true
	if err := netlink.AddrSubscribeWithOptions(addressUpdates, closed, netlink.AddrSubscribeOptions{ErrorCallback: receiveError}); err != nil {
		return fmt.Errorf("订阅地址变化: %w", err)
	}
	subscribedAddress = true
	notify()
	for {
		select {
		case <-ctx.Done():
			return nil
		case err := <-wifiEvents:
			return fmt.Errorf("网络事件监听失败: %w", err)
		case update, open := <-routeUpdates:
			if !open {
				return errors.New("路由事件监听已关闭")
			}
			if shouldNotifyRouteUpdate(update) {
				notify()
			}
		case update, open := <-linkUpdates:
			if !open {
				return errors.New("链路事件监听已关闭")
			}
			if shouldNotifyLinkUpdate(update) {
				notify()
			}
		case update, open := <-addressUpdates:
			if !open {
				return errors.New("地址事件监听已关闭")
			}
			if shouldNotifyAddrUpdate(update) {
				notify()
			}
		}
	}
}

// shouldNotifyRouteUpdate 忽略非默认路由（如 TUN 分流子网或 IPv6 RA 前缀刷新）引起的后台空转唤醒。
func shouldNotifyRouteUpdate(update netlink.RouteUpdate) bool {
	return update.Dst == nil || isDefaultRoute(update.Dst)
}

// shouldNotifyLinkUpdate 忽略环回与 TUN 虚拟网卡自身的链路事件，避免核心重载形成自激唤醒。
func shouldNotifyLinkUpdate(update netlink.LinkUpdate) bool {
	if update.Link == nil {
		return true
	}
	linkType := update.Link.Type()
	if linkType == "tun" || linkType == "tuntap" {
		return false
	}
	attributes := update.Link.Attrs()
	if attributes != nil && (attributes.Name == "lo" || attributes.Flags&net.FlagLoopback != 0) {
		return false
	}
	return true
}

// shouldNotifyAddrUpdate 忽略环回与链路本地地址的周期性刷新，减少待机耗电。
func shouldNotifyAddrUpdate(update netlink.AddrUpdate) bool {
	ip := update.LinkAddress.IP
	if ip != nil && (ip.IsLoopback() || ip.IsLinkLocalUnicast() || ip.IsLinkLocalMulticast()) {
		return false
	}
	return true
}
