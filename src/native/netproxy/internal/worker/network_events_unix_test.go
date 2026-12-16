//go:build linux || android

package worker

import (
	"net"
	"testing"

	"github.com/sagernet/netlink"
)

func TestNetlinkEventFiltersSkipIdleNoise(t *testing.T) {
	_, defaultV4, _ := net.ParseCIDR("0.0.0.0/0")
	_, defaultV6, _ := net.ParseCIDR("::/0")
	_, subnetV6, _ := net.ParseCIDR("240e:1234::/64")

	if !shouldNotifyRouteUpdate(netlink.RouteUpdate{}) {
		t.Fatal("Dst 为 nil 的默认路由事件不应被过滤")
	}
	if !shouldNotifyRouteUpdate(netlink.RouteUpdate{Route: netlink.Route{Dst: defaultV4}}) {
		t.Fatal("IPv4 默认路由事件不应被过滤")
	}
	if !shouldNotifyRouteUpdate(netlink.RouteUpdate{Route: netlink.Route{Dst: defaultV6}}) {
		t.Fatal("IPv6 默认路由事件不应被过滤")
	}
	if shouldNotifyRouteUpdate(netlink.RouteUpdate{Route: netlink.Route{Dst: subnetV6}}) {
		t.Fatal("非默认子网路由刷新应被过滤")
	}

	tunLink := &netlink.Tuntap{LinkAttrs: netlink.LinkAttrs{Name: "tun0"}}
	if shouldNotifyLinkUpdate(netlink.LinkUpdate{Link: tunLink}) {
		t.Fatal("TUN 虚拟网卡事件应被过滤")
	}
	loLink := &netlink.Device{LinkAttrs: netlink.LinkAttrs{Name: "lo", Flags: net.FlagLoopback}}
	if shouldNotifyLinkUpdate(netlink.LinkUpdate{Link: loLink}) {
		t.Fatal("环回接口事件应被过滤")
	}
	wlanLink := &netlink.Device{LinkAttrs: netlink.LinkAttrs{Name: "wlan0", Flags: net.FlagUp}}
	if !shouldNotifyLinkUpdate(netlink.LinkUpdate{Link: wlanLink}) {
		t.Fatal("物理无线网卡事件不应被过滤")
	}

	if shouldNotifyAddrUpdate(netlink.AddrUpdate{LinkAddress: net.IPNet{IP: net.ParseIP("fe80::1"), Mask: net.CIDRMask(64, 128)}}) {
		t.Fatal("IPv6 链路本地地址刷新应被过滤")
	}
	if shouldNotifyAddrUpdate(netlink.AddrUpdate{LinkAddress: net.IPNet{IP: net.ParseIP("127.0.0.1"), Mask: net.CIDRMask(8, 32)}}) {
		t.Fatal("环回地址事件应被过滤")
	}
	if !shouldNotifyAddrUpdate(netlink.AddrUpdate{LinkAddress: net.IPNet{IP: net.ParseIP("192.168.1.20"), Mask: net.CIDRMask(24, 32)}}) {
		t.Fatal("全局单播地址变化不应被过滤")
	}
}
