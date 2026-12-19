package httpapi

import (
	"net/http"
	"net/http/httptest"
	"net/url"
	"slices"
	"strings"
	"sync"
	"testing"

	json "encoding/json/v2"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/paths"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/service"
)

const ruleSetHTTPSecret = "api-rule-secret"

func ruleSetHTTPServer(t *testing.T) (*httptest.Server, *[]string, *sync.Mutex) {
	t.Helper()
	var mutex sync.Mutex
	var updates []string
	server := httptest.NewServer(http.HandlerFunc(func(writer http.ResponseWriter, request *http.Request) {
		if request.Header.Get("Authorization") != "Bearer "+ruleSetHTTPSecret {
			writer.WriteHeader(http.StatusUnauthorized)
			return
		}
		rawPath := request.URL.EscapedPath()
		if request.Method == http.MethodGet && rawPath == "/providers/rules" {
			content, err := json.Marshal(map[string]any{"providers": map[string]any{
				"geosite/google": map[string]any{
					"name": "geosite/google", "type": "Rule", "vehicleType": "REMOTE",
					"behavior": "BINARY", "ruleCount": 1090, "updatedAt": "2026-12-17T10:38:00+08:00",
				},
				"local": map[string]any{
					"name": "local", "type": "Rule", "vehicleType": "LOCAL",
					"behavior": "DOMAIN", "ruleCount": 1, "updatedAt": "2026-12-17T10:38:00+08:00",
				},
			}})
			if err != nil {
				t.Error(err)
				return
			}
			writer.Header().Set("Content-Type", "application/json")
			_, _ = writer.Write(content)
			return
		}
		if request.Method == http.MethodPut && strings.HasPrefix(rawPath, "/providers/rules/") {
			name, err := url.PathUnescape(strings.TrimPrefix(rawPath, "/providers/rules/"))
			if err != nil || strings.Contains(strings.TrimPrefix(rawPath, "/providers/rules/"), "/") {
				t.Errorf("规则集名称未编码: %s %v", rawPath, err)
				writer.WriteHeader(http.StatusBadRequest)
				return
			}
			mutex.Lock()
			updates = append(updates, name)
			mutex.Unlock()
			if name == "geosite/google" {
				writer.WriteHeader(http.StatusNoContent)
			} else {
				writer.WriteHeader(http.StatusNotFound)
			}
			return
		}
		writer.WriteHeader(http.StatusNotFound)
	}))
	t.Cleanup(server.Close)
	return server, &updates, &mutex
}

func configureRuleSetHTTP(t *testing.T, server *Server, clash *httptest.Server) {
	t.Helper()
	content, err := json.Marshal(map[string]any{
		"experimental": map[string]any{
			"clash_api": map[string]any{
				"default_mode":        "Rule",
				"external_controller": clash.Listener.Addr().String(),
				"secret":              ruleSetHTTPSecret,
			},
		},
	})
	if err != nil {
		t.Fatal(err)
	}
	resourceWriteFile(t, paths.SingBoxConfig(server.options.SingBoxDir), string(content))
}

func TestResourcesRuleSetsListAndManualUpdate(t *testing.T) {
	server := resourceFixture(t)
	clash, updates, mutex := ruleSetHTTPServer(t)
	configureRuleSetHTTP(t, server, clash)

	var ruleSets []service.RuleSet
	resourceAssertSuccess(t, server, http.MethodGet, "/api/v1/rule-sets", "", "ruleset.list", &ruleSets)
	if len(ruleSets) != 1 || ruleSets[0].Name != "geosite/google" || ruleSets[0].RuleCount != 1090 {
		t.Fatalf("规则集列表错误: %+v", ruleSets)
	}
	resourceAssertSuccess(t, server, http.MethodPost, "/api/v1/rule-sets/update",
		resourceJSON(t, map[string]string{"name": "geosite/google"}), "ruleset.updated", nil)
	resourceAssertSuccess(t, server, http.MethodPost, "/api/v1/rule-sets/update-all", "{}", "ruleset.updated_all", nil)
	mutex.Lock()
	got := slices.Clone(*updates)
	mutex.Unlock()
	if !slices.Equal(got, []string{"geosite/google", "geosite/google"}) {
		t.Fatalf("手动更新目标错误: %v", got)
	}

	for _, test := range []struct {
		path, body, code string
		status           int
	}{
		{"/api/v1/rule-sets/update", "{}", "usage.invalid", http.StatusBadRequest},
		{"/api/v1/rule-sets/update", resourceJSON(t, map[string]string{"name": "missing"}), "ruleset.not_found", http.StatusNotFound},
		{"/api/v1/rule-sets/update-all", `{"extra":true}`, "usage.invalid", http.StatusBadRequest},
	} {
		response, result := resourceRequest(t, server, http.MethodPost, test.path, test.body)
		if response.Code != test.status || result.Code != test.code {
			t.Fatalf("错误契约不一致 %s: %d %s", test.path, response.Code, response.Body.String())
		}
	}
}

func TestResourcesRuleSetsUnavailableWithoutClashConfig(t *testing.T) {
	server := resourceFixture(t)
	response, result := resourceRequest(t, server, http.MethodGet, "/api/v1/rule-sets", "")
	if response.Code != http.StatusServiceUnavailable || result.Code != "ruleset.unavailable" {
		t.Fatalf("服务停止或未配置控制地址时状态错误: %d %s", response.Code, response.Body.String())
	}
	if strings.Contains(response.Body.String(), "singbox") {
		t.Fatalf("错误响应泄露了内部密钥: %s", response.Body.String())
	}
	info, infoResult := resourceRequest(t, server, http.MethodGet, "/api/v1/info", "")
	if info.Code != http.StatusOK || !strings.Contains(string(infoResult.Data), `"rule_sets"`) {
		t.Fatalf("能力列表未声明 rule_sets: %s", info.Body.String())
	}
}

func TestResourcesRuleSetUpdateRejectsNonJSONBody(t *testing.T) {
	server := resourceFixture(t)
	request := httptest.NewRequest(http.MethodPost, "/api/v1/rule-sets/update", strings.NewReader(`{"name":"geosite/google"}`))
	request.Host = server.config.Listen
	request.Header.Set("Authorization", "Bearer "+server.config.Secret)
	request.Header.Set("Content-Type", "text/plain")
	writer := httptest.NewRecorder()
	server.ServeHTTP(writer, request)
	if writer.Code != http.StatusBadRequest {
		t.Fatalf("非 JSON 正文未被拒绝: %d %s", writer.Code, writer.Body.String())
	}
	request = httptest.NewRequest(http.MethodGet, "/api/v1/rule-sets?token=secret", nil)
	request.Host = server.config.Listen
	request.Header.Set("Authorization", "Bearer "+server.config.Secret)
	writer = httptest.NewRecorder()
	server.ServeHTTP(writer, request)
	if writer.Code != http.StatusBadRequest {
		t.Fatalf("规则集查询携带敏感参数未被拒绝: %d %s", writer.Code, writer.Body.String())
	}
}
