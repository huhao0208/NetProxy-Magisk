package service

import (
	"context"
	json "encoding/json/v2"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/netip"
	"net/url"
	"os"
	"slices"
	"strings"
	"time"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/paths"
)

const ruleSetResponseLimit = 4 << 20

// ruleSetResponseHeaderTimeout 限制单条远程规则同步下载的响应头等待时长；测试可覆盖。
var ruleSetResponseHeaderTimeout = 2 * time.Minute

// RuleSet 是远程规则集在 sing-box Clash API 中的公开状态。
type RuleSet struct {
	Name        string `json:"name"`
	Type        string `json:"type"`
	VehicleType string `json:"vehicle_type"`
	Behavior    string `json:"behavior"`
	RuleCount   int    `json:"rule_count"`
	UpdatedAt   string `json:"updated_at"`
}

// RuleSetUpdate 标识一次成功的单条规则集更新。
type RuleSetUpdate struct {
	Name string `json:"name"`
}

// RuleSetBatch 汇总串行更新全部远程规则集的结果。
type RuleSetBatch struct {
	Updated []string `json:"updated"`
	Failed  []string `json:"failed"`
}

type ruleSetClashClient struct {
	baseURL string
	secret  string
	client  *http.Client
}

type ruleSetProvider struct {
	Name        string `json:"name"`
	Type        string `json:"type"`
	VehicleType string `json:"vehicleType"`
	Behavior    string `json:"behavior"`
	RuleCount   int    `json:"ruleCount"`
	UpdatedAt   string `json:"updatedAt"`
}

type ruleSetProviders struct {
	Providers map[string]ruleSetProvider `json:"providers"`
}

// ListRuleSets 读取当前核心中的远程规则集，按名称排序，不依赖后台轮询。
func ListRuleSets(ctx context.Context, options Options) ([]RuleSet, error) {
	client, err := newRuleSetClashClient(options)
	if err != nil {
		return nil, err
	}
	defer client.close()
	return client.list(ctx)
}

// UpdateRuleSet 手动刷新单条远程规则集，规则写入核心缓存而不改静态配置。
func UpdateRuleSet(ctx context.Context, options Options, name string) (RuleSetUpdate, error) {
	name = strings.TrimSpace(name)
	if name == "" {
		return RuleSetUpdate{}, &Error{Code: "usage.invalid", Message: "规则集名称不能为空"}
	}
	client, err := newRuleSetClashClient(options)
	if err != nil {
		return RuleSetUpdate{}, err
	}
	defer client.close()
	ruleSets, err := client.list(ctx)
	if err != nil {
		return RuleSetUpdate{}, err
	}
	if !slices.ContainsFunc(ruleSets, func(item RuleSet) bool { return item.Name == name }) {
		return RuleSetUpdate{}, ruleSetNotFound()
	}
	if err := client.update(ctx, name); err != nil {
		return RuleSetUpdate{}, err
	}
	return RuleSetUpdate{Name: name}, nil
}

// UpdateAllRuleSets 串行更新全部远程规则集，降低移动网络并发与核心内存压力。
func UpdateAllRuleSets(ctx context.Context, options Options) (RuleSetBatch, error) {
	client, err := newRuleSetClashClient(options)
	if err != nil {
		return RuleSetBatch{}, err
	}
	defer client.close()
	ruleSets, err := client.list(ctx)
	if err != nil {
		return RuleSetBatch{}, err
	}
	batch := RuleSetBatch{Updated: []string{}, Failed: []string{}}
	var firstErr error
	for index, item := range ruleSets {
		if ctx.Err() != nil {
			if firstErr == nil {
				firstErr = ctx.Err()
			}
			break
		}
		if err := client.update(ctx, item.Name); err != nil {
			batch.Failed = append(batch.Failed, item.Name)
			if firstErr == nil {
				firstErr = err
			}
			if isRuleSetUnavailable(err) {
				for _, remaining := range ruleSets[index+1:] {
					batch.Failed = append(batch.Failed, remaining.Name)
				}
				break
			}
			if ctx.Err() != nil {
				break
			}
			continue
		}
		batch.Updated = append(batch.Updated, item.Name)
	}
	if firstErr == nil {
		return batch, nil
	}
	if errors.Is(firstErr, context.Canceled) || errors.Is(firstErr, context.DeadlineExceeded) || ctx.Err() != nil {
		if err := ctx.Err(); err != nil {
			return batch, err
		}
		return batch, firstErr
	}
	if value, ok := errors.AsType[*Error](firstErr); ok {
		withSummary := *value
		withSummary.Data = batch
		return batch, &withSummary
	}
	return batch, firstErr
}

func newRuleSetClashClient(options Options) (*ruleSetClashClient, error) {
	options = normalizeOptions(options)
	if strings.TrimSpace(options.SingBoxConfig) == "" {
		options.SingBoxConfig = paths.SingBoxConfig(paths.Default().SingBoxDir())
	}
	content, err := os.ReadFile(options.SingBoxConfig)
	if err != nil {
		return nil, ruleSetUnavailable("无法读取 sing-box 配置")
	}
	var document struct {
		Experimental *struct {
			ClashAPI *struct {
				ExternalController string `json:"external_controller"`
				Secret             string `json:"secret"`
			} `json:"clash_api"`
		} `json:"experimental"`
	}
	if err := json.Unmarshal(content, &document); err != nil {
		return nil, ruleSetUnavailable("sing-box 配置无法解析")
	}
	if document.Experimental == nil || document.Experimental.ClashAPI == nil ||
		strings.TrimSpace(document.Experimental.ClashAPI.ExternalController) == "" {
		return nil, ruleSetUnavailable("sing-box 未配置 Clash API 控制地址")
	}
	baseURL, err := ruleSetClashBaseURL(document.Experimental.ClashAPI.ExternalController)
	if err != nil {
		return nil, err
	}
	transport := &http.Transport{
		Proxy:                 nil,
		DialContext:           (&net.Dialer{Timeout: 5 * time.Second, KeepAlive: 30 * time.Second}).DialContext,
		MaxIdleConns:          2,
		MaxIdleConnsPerHost:   2,
		IdleConnTimeout:       30 * time.Second,
		ResponseHeaderTimeout: ruleSetResponseHeaderTimeout,
	}
	client := &http.Client{
		Transport: transport,
		CheckRedirect: func(*http.Request, []*http.Request) error {
			return http.ErrUseLastResponse
		},
	}
	return &ruleSetClashClient{
		baseURL: baseURL,
		secret:  document.Experimental.ClashAPI.Secret,
		client:  client,
	}, nil
}

func ruleSetClashBaseURL(controller string) (string, error) {
	raw := strings.TrimSpace(controller)
	if !strings.Contains(raw, "://") {
		raw = "http://" + raw
	}
	parsed, err := url.Parse(raw)
	if err != nil || parsed.Scheme != "http" || parsed.Host == "" || parsed.User != nil ||
		parsed.Opaque != "" || (parsed.Path != "" && parsed.Path != "/") || parsed.RawQuery != "" || parsed.Fragment != "" {
		return "", ruleSetUnavailable("Clash API 控制地址无效")
	}
	host := parsed.Hostname()
	if host == "" || strings.EqualFold(host, "localhost") {
		host = "127.0.0.1"
	}
	if parsedIP, parseErr := netip.ParseAddr(host); parseErr == nil {
		parsedIP = parsedIP.Unmap()
		if parsedIP.IsUnspecified() {
			if parsedIP.Is4() {
				host = "127.0.0.1"
			} else {
				host = "::1"
			}
		} else if !parsedIP.IsLoopback() {
			return "", ruleSetUnavailable("Clash API 控制地址必须使用本机回环地址")
		} else {
			host = parsedIP.String()
		}
	} else {
		return "", ruleSetUnavailable("Clash API 控制地址必须使用本机回环地址")
	}
	if port := parsed.Port(); port != "" {
		parsed.Host = net.JoinHostPort(host, port)
	} else if strings.Contains(host, ":") {
		parsed.Host = "[" + host + "]"
	} else {
		parsed.Host = host
	}
	return strings.TrimRight(parsed.String(), "/"), nil
}

func (client *ruleSetClashClient) close() {
	client.client.CloseIdleConnections()
}

func (client *ruleSetClashClient) list(ctx context.Context) ([]RuleSet, error) {
	response, err := client.do(ctx, http.MethodGet, "/providers/rules")
	if err != nil {
		return nil, err
	}
	defer response.Body.Close()
	if response.StatusCode == http.StatusUnauthorized || response.StatusCode == http.StatusForbidden {
		return nil, ruleSetUnavailable("Clash API 鉴权失败，请检查配置")
	}
	if response.StatusCode != http.StatusOK {
		return nil, ruleSetUnavailable(fmt.Sprintf("Clash API 返回 HTTP %d", response.StatusCode))
	}
	content, err := readRuleSetBody(response.Body)
	if err != nil {
		return nil, ruleSetUnavailable("Clash API 响应过大或读取失败")
	}
	var payload ruleSetProviders
	if err := json.Unmarshal(content, &payload); err != nil || payload.Providers == nil {
		return nil, ruleSetUnavailable("Clash API 返回的数据格式无效")
	}
	result := make([]RuleSet, 0, len(payload.Providers))
	for key, provider := range payload.Providers {
		if !strings.EqualFold(provider.VehicleType, "REMOTE") {
			continue
		}
		name := provider.Name
		if name == "" {
			name = key
		}
		result = append(result, RuleSet{
			Name:        name,
			Type:        provider.Type,
			VehicleType: provider.VehicleType,
			Behavior:    provider.Behavior,
			RuleCount:   provider.RuleCount,
			UpdatedAt:   normalizeRuleSetUpdatedAt(provider.UpdatedAt),
		})
	}
	slices.SortFunc(result, func(left, right RuleSet) int {
		return strings.Compare(left.Name, right.Name)
	})
	return result, nil
}

func (client *ruleSetClashClient) update(ctx context.Context, name string) error {
	response, err := client.do(ctx, http.MethodPut, "/providers/rules/"+url.PathEscape(name))
	if err != nil {
		return err
	}
	defer response.Body.Close()
	switch response.StatusCode {
	case http.StatusOK, http.StatusNoContent:
		return nil
	case http.StatusNotFound:
		return ruleSetNotFound()
	case http.StatusUnauthorized, http.StatusForbidden:
		return ruleSetUnavailable("Clash API 鉴权失败，请检查配置")
	default:
		_, _ = io.Copy(io.Discard, io.LimitReader(response.Body, 4096))
		return &Error{
			Code: "ruleset.update_failed", Message: fmt.Sprintf("规则集更新失败（HTTP %d）", response.StatusCode),
		}
	}
}

func (client *ruleSetClashClient) do(ctx context.Context, method, path string) (*http.Response, error) {
	request, err := http.NewRequestWithContext(ctx, method, client.baseURL+path, nil)
	if err != nil {
		return nil, ruleSetUnavailable("Clash API 请求无效")
	}
	if client.secret != "" {
		request.Header.Set("Authorization", "Bearer "+client.secret)
	}
	response, err := client.client.Do(request)
	if err != nil {
		if ctx.Err() != nil {
			return nil, ctx.Err()
		}
		// PUT 刷新是同步下载上游规则，连接已建立后的响应超时属于单条更新失败，不应误判为服务不可用。
		if method == http.MethodPut && isRuleSetResponseTimeout(err) {
			return nil, &Error{Code: "ruleset.update_failed", Message: "规则集下载超时"}
		}
		return nil, ruleSetUnavailable("无法连接 sing-box 的 Clash API，请确认服务已启动")
	}
	return response, nil
}

func normalizeRuleSetUpdatedAt(raw string) string {
	trimmed := strings.TrimSpace(raw)
	if trimmed == "" {
		return ""
	}
	if parsed, err := time.Parse(time.RFC3339Nano, trimmed); err == nil && (parsed.IsZero() || parsed.Year() <= 1) {
		return ""
	}
	return trimmed
}

func isRuleSetResponseTimeout(err error) bool {
	if opErr, ok := errors.AsType[*net.OpError](err); ok && opErr.Op == "dial" {
		return false
	}
	netErr, ok := errors.AsType[net.Error](err)
	return ok && netErr.Timeout()
}

func readRuleSetBody(reader io.Reader) ([]byte, error) {
	content, err := io.ReadAll(io.LimitReader(reader, ruleSetResponseLimit+1))
	if err != nil {
		return nil, err
	}
	if len(content) > ruleSetResponseLimit {
		return nil, errors.New("规则集响应超过大小限制")
	}
	return content, nil
}

func ruleSetUnavailable(message string) error {
	return &Error{Code: "ruleset.unavailable", Message: message}
}

func ruleSetNotFound() error {
	return &Error{Code: "ruleset.not_found", Message: "远程规则集不存在"}
}

func isRuleSetUnavailable(err error) bool {
	if value, ok := errors.AsType[*Error](err); ok {
		return value.Code == "ruleset.unavailable"
	}
	return false
}
