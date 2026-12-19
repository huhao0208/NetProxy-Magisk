package service

import (
	"context"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	json "encoding/json/v2"
)

type ruleSetTestFixture struct {
	server  *httptest.Server
	options Options
	mu      sync.Mutex
	updates []string
	active  atomic.Int32
	max     atomic.Int32
}

func newRuleSetTestFixture(t *testing.T, providers map[string]ruleSetProvider, failedUpdates map[string]int) *ruleSetTestFixture {
	t.Helper()
	fixture := &ruleSetTestFixture{}
	fixture.server = httptest.NewServer(http.HandlerFunc(func(writer http.ResponseWriter, request *http.Request) {
		if request.Header.Get("Authorization") != "Bearer test-rule-secret" {
			writer.Header().Set("Content-Type", "application/json")
			writer.WriteHeader(http.StatusUnauthorized)
			_, _ = io.WriteString(writer, `{"message":"test-rule-secret"}`)
			return
		}
		if request.URL.RawQuery != "" {
			t.Errorf("规则集请求不应带查询参数: %s", request.URL.RawQuery)
		}
		rawPath := request.URL.EscapedPath()
		if request.Method == http.MethodGet && rawPath == "/providers/rules" {
			content, err := json.Marshal(ruleSetProviders{Providers: providers})
			if err != nil {
				t.Error(err)
				return
			}
			writer.Header().Set("Content-Type", "application/json")
			_, _ = writer.Write(content)
			return
		}
		if request.Method == http.MethodPut && strings.HasPrefix(rawPath, "/providers/rules/") {
			segment := strings.TrimPrefix(rawPath, "/providers/rules/")
			if strings.Contains(segment, "/") {
				t.Errorf("规则集名称路径未编码为单个段: %s", rawPath)
			}
			name, err := url.PathUnescape(segment)
			if err != nil {
				t.Error(err)
				return
			}
			fixture.mu.Lock()
			fixture.updates = append(fixture.updates, name)
			fixture.mu.Unlock()
			active := fixture.active.Add(1)
			for {
				previous := fixture.max.Load()
				if active <= previous || fixture.max.CompareAndSwap(previous, active) {
					break
				}
			}
			time.Sleep(15 * time.Millisecond)
			fixture.active.Add(-1)
			provider, exists := providers[name]
			if !exists || !strings.EqualFold(provider.VehicleType, "REMOTE") {
				writer.WriteHeader(http.StatusNotFound)
				return
			}
			if status := failedUpdates[name]; status != 0 {
				writer.WriteHeader(status)
				_, _ = io.WriteString(writer, `{"message":"upstream rejected test-rule-secret"}`)
				return
			}
			writer.WriteHeader(http.StatusNoContent)
			return
		}
		writer.WriteHeader(http.StatusNotFound)
	}))
	t.Cleanup(fixture.server.Close)
	fixture.options = Options{SingBoxConfig: writeRuleSetConfig(t, fixture.server.Listener.Addr().String(), "test-rule-secret")}
	return fixture
}

func writeRuleSetConfig(t *testing.T, controller, secret string) string {
	t.Helper()
	path := filepath.Join(t.TempDir(), "config.json")
	content, err := json.Marshal(map[string]any{
		"experimental": map[string]any{
			"clash_api": map[string]any{
				"external_controller": controller,
				"secret":              secret,
			},
		},
	})
	if err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(path, content, 0o600); err != nil {
		t.Fatal(err)
	}
	return path
}

func ruleSetProvidersFixture() map[string]ruleSetProvider {
	return map[string]ruleSetProvider{
		"geosite/google": {
			Name: "geosite/google", Type: "Rule", VehicleType: "REMOTE", Behavior: "BINARY", RuleCount: 1090,
			UpdatedAt: "2026-12-17T10:38:00+08:00",
		},
		"geosite/category-ai-!cn": {
			Name: "geosite/category-ai-!cn", Type: "Rule", VehicleType: "REMOTE", Behavior: "BINARY", RuleCount: 241,
			UpdatedAt: "2026-12-17T10:38:00+08:00",
		},
		"inline": {
			Name: "inline", Type: "Rule", VehicleType: "INLINE", Behavior: "DOMAIN", RuleCount: 2,
		},
	}
}

func TestListRuleSetsFiltersRemoteAndSorts(t *testing.T) {
	fixture := newRuleSetTestFixture(t, ruleSetProvidersFixture(), nil)
	ruleSets, err := ListRuleSets(t.Context(), fixture.options)
	if err != nil {
		t.Fatal(err)
	}
	if len(ruleSets) != 2 || ruleSets[0].Name != "geosite/category-ai-!cn" || ruleSets[1].Name != "geosite/google" {
		t.Fatalf("远程规则集过滤或排序错误: %+v", ruleSets)
	}
	if ruleSets[1].RuleCount != 1090 || ruleSets[1].Behavior != "BINARY" ||
		ruleSets[1].UpdatedAt != "2026-12-17T10:38:00+08:00" {
		t.Fatalf("规则集字段映射错误: %+v", ruleSets[1])
	}
}

func TestUpdateRuleSetEscapesProviderNameAndRejectsNonRemote(t *testing.T) {
	fixture := newRuleSetTestFixture(t, ruleSetProvidersFixture(), nil)
	updated, err := UpdateRuleSet(t.Context(), fixture.options, "geosite/category-ai-!cn")
	if err != nil || updated.Name != "geosite/category-ai-!cn" {
		t.Fatalf("单条规则集更新失败: %+v %v", updated, err)
	}
	fixture.mu.Lock()
	updates := slices.Clone(fixture.updates)
	fixture.mu.Unlock()
	if !slices.Equal(updates, []string{"geosite/category-ai-!cn"}) {
		t.Fatalf("更新目标错误: %v", updates)
	}
	for _, name := range []string{"inline", "missing"} {
		_, err := UpdateRuleSet(t.Context(), fixture.options, name)
		typed, ok := errors.AsType[*Error](err)
		if !ok || typed.Code != "ruleset.not_found" {
			t.Fatalf("非远程规则 %q 未返回 not_found: %v", name, err)
		}
	}
	if _, err := UpdateRuleSet(t.Context(), fixture.options, " "); err == nil {
		t.Fatal("空名称未被拒绝")
	}
}

func TestUpdateAllRuleSetsIsSerialAndPreservesPartialResult(t *testing.T) {
	providers := ruleSetProvidersFixture()
	providers["alpha"] = ruleSetProvider{Name: "alpha", Type: "Rule", VehicleType: "REMOTE", Behavior: "DOMAIN", RuleCount: 3}
	providers["zeta"] = ruleSetProvider{Name: "zeta", Type: "Rule", VehicleType: "REMOTE", Behavior: "DOMAIN", RuleCount: 4}
	fixture := newRuleSetTestFixture(t, providers, map[string]int{"geosite/google": http.StatusInternalServerError})
	batch, err := UpdateAllRuleSets(t.Context(), fixture.options)
	if batch.Updated == nil || batch.Failed == nil {
		t.Fatalf("批量结果必须使用空数组而不是 null: %+v", batch)
	}
	if !slices.Equal(batch.Updated, []string{"alpha", "geosite/category-ai-!cn", "zeta"}) ||
		!slices.Equal(batch.Failed, []string{"geosite/google"}) {
		t.Fatalf("批量更新结果错误: %+v", batch)
	}
	typed, ok := errors.AsType[*Error](err)
	if !ok || typed.Code != "ruleset.update_failed" {
		t.Fatalf("批量失败未保留结构化错误: %v", err)
	}
	if summary, ok := typed.Data.(RuleSetBatch); !ok || len(summary.Failed) != 1 {
		t.Fatalf("批量失败未携带已更新摘要: %#v", typed.Data)
	}
	if fixture.max.Load() != 1 {
		t.Fatalf("批量更新并发执行: max=%d", fixture.max.Load())
	}
	if strings.Contains(err.Error(), "test-rule-secret") {
		t.Fatal("错误信息泄露 Clash API 密钥")
	}
}

func TestRuleSetRequestsDoNotLeakSecretOrFollowRedirects(t *testing.T) {
	var redirected atomic.Int32
	target := httptest.NewServer(http.HandlerFunc(func(http.ResponseWriter, *http.Request) {
		redirected.Add(1)
	}))
	defer target.Close()
	redirector := httptest.NewServer(http.HandlerFunc(func(writer http.ResponseWriter, request *http.Request) {
		http.Redirect(writer, request, target.URL, http.StatusFound)
	}))
	defer redirector.Close()
	options := Options{SingBoxConfig: writeRuleSetConfig(t, redirector.Listener.Addr().String(), "redirect-secret")}
	_, err := ListRuleSets(t.Context(), options)
	if err == nil {
		t.Fatal("重定向响应未被拒绝")
	}
	if redirected.Load() != 0 {
		t.Fatal("Clash API 请求跟随了重定向")
	}
	if strings.Contains(err.Error(), "redirect-secret") {
		t.Fatalf("错误信息泄露密钥: %v", err)
	}
}

func TestRuleSetUnavailableWithoutClashConfig(t *testing.T) {
	options := Options{SingBoxConfig: modeConfigFixture(t, t.TempDir(), "Rule")}
	_, err := ListRuleSets(t.Context(), options)
	typed, ok := errors.AsType[*Error](err)
	if !ok || typed.Code != "ruleset.unavailable" {
		t.Fatalf("未配置 Clash API 时错误映射错误: %v", err)
	}
	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Millisecond)
	defer cancel()
	fixture := newRuleSetTestFixture(t, ruleSetProvidersFixture(), nil)
	fixture.options.SingBoxConfig = writeRuleSetConfig(t, "127.0.0.1:1", "test-rule-secret")
	if _, err := ListRuleSets(ctx, fixture.options); err == nil || strings.Contains(err.Error(), "test-rule-secret") {
		t.Fatalf("不可达 Clash API 错误不合法: %v", err)
	}
}

func TestRuleSetClashBaseURLOnlyAllowsLoopback(t *testing.T) {
	for input, expected := range map[string]string{
		"127.0.0.1:9999":          "http://127.0.0.1:9999",
		"localhost:9999":          "http://127.0.0.1:9999",
		"0.0.0.0:9999":            "http://127.0.0.1:9999",
		"[::]:9999":               "http://[::1]:9999",
		"[::1]:9999":              "http://[::1]:9999",
		"[::ffff:127.0.0.1]:9999": "http://127.0.0.1:9999",
		":9999":                   "http://127.0.0.1:9999",
		"http://localhost:9999":   "http://127.0.0.1:9999",
		"http://127.0.0.1:9999/":  "http://127.0.0.1:9999",
	} {
		actual, err := ruleSetClashBaseURL(input)
		if err != nil || actual != expected {
			t.Fatalf("本机控制地址 %q 规范化错误: %q %v", input, actual, err)
		}
	}
	for _, input := range []string{
		"192.0.2.1:9999",
		"example.test:9999",
		"https://127.0.0.1:9999",
		"http://user@127.0.0.1:9999",
		"127.0.0.1:9999/path",
	} {
		_, err := ruleSetClashBaseURL(input)
		typed, ok := errors.AsType[*Error](err)
		if !ok || typed.Code != "ruleset.unavailable" {
			t.Fatalf("非本机控制地址 %q 未被拒绝: %v", input, err)
		}
	}
}

func TestListRuleSetsNormalizesZeroUpdatedAt(t *testing.T) {
	providers := ruleSetProvidersFixture()
	providers["geosite/never-fetched"] = ruleSetProvider{
		Name: "geosite/never-fetched", Type: "Rule", VehicleType: "REMOTE", Behavior: "BINARY", RuleCount: 10,
		UpdatedAt: "0001-01-01T00:00:00Z",
	}
	fixture := newRuleSetTestFixture(t, providers, nil)
	ruleSets, err := ListRuleSets(t.Context(), fixture.options)
	if err != nil {
		t.Fatal(err)
	}
	index := slices.IndexFunc(ruleSets, func(item RuleSet) bool { return item.Name == "geosite/never-fetched" })
	if index < 0 {
		t.Fatalf("缺少测试规则集: %+v", ruleSets)
	}
	if ruleSets[index].UpdatedAt != "" {
		t.Fatalf("零值更新时间未归一化为空串: %q", ruleSets[index].UpdatedAt)
	}
}

func TestUpdateAllRuleSetsContinuesAfterSingleResponseTimeout(t *testing.T) {
	previous := ruleSetResponseHeaderTimeout
	ruleSetResponseHeaderTimeout = 40 * time.Millisecond
	t.Cleanup(func() { ruleSetResponseHeaderTimeout = previous })

	providers := map[string]ruleSetProvider{
		"alpha": {Name: "alpha", Type: "Rule", VehicleType: "REMOTE", Behavior: "BINARY", RuleCount: 1},
		"beta":  {Name: "beta", Type: "Rule", VehicleType: "REMOTE", Behavior: "BINARY", RuleCount: 2},
	}
	unblock := make(chan struct{})
	server := httptest.NewServer(http.HandlerFunc(func(writer http.ResponseWriter, request *http.Request) {
		if request.Method == http.MethodGet && request.URL.EscapedPath() == "/providers/rules" {
			content, err := json.Marshal(ruleSetProviders{Providers: providers})
			if err != nil {
				t.Error(err)
				return
			}
			writer.Header().Set("Content-Type", "application/json")
			_, _ = writer.Write(content)
			return
		}
		if request.Method == http.MethodPut && request.URL.EscapedPath() == "/providers/rules/alpha" {
			select {
			case <-unblock:
			case <-request.Context().Done():
			}
			return
		}
		if request.Method == http.MethodPut && request.URL.EscapedPath() == "/providers/rules/beta" {
			writer.WriteHeader(http.StatusNoContent)
			return
		}
		writer.WriteHeader(http.StatusNotFound)
	}))
	t.Cleanup(func() {
		close(unblock)
		server.Close()
	})
	options := Options{SingBoxConfig: writeRuleSetConfig(t, server.Listener.Addr().String(), "")}
	batch, err := UpdateAllRuleSets(t.Context(), options)
	typed, ok := errors.AsType[*Error](err)
	if !ok || typed.Code != "ruleset.update_failed" {
		t.Fatalf("单条下载超时应返回 ruleset.update_failed: %v", err)
	}
	if !slices.Equal(batch.Failed, []string{"alpha"}) || !slices.Equal(batch.Updated, []string{"beta"}) {
		t.Fatalf("单条下载超时不应中断后续更新: %+v", batch)
	}
}
