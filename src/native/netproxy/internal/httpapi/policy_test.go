package httpapi

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"slices"
	"testing"
	"time"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/catalog"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/module"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/paths"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/service"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/serviceapi"
)

func TestPolicyRoutesWhileCoreStopped(t *testing.T) {
	server := resourceFixture(t)
	resourceWriteFile(t, paths.SingBoxConfig(server.options.SingBoxDir), `{
		"outbounds": [
			{"type":"selector","tag":"Work","outbounds":["direct","block"],"providers":["external"],"default":"direct"},
			{"type":"direct","tag":"direct"},
			{"type":"block","tag":"block"}
		]
	}`)
	var snapshot service.PolicySnapshot
	const route = "/api/v1/policy-groups"
	resourceAssertSuccess(t, server, http.MethodGet, route, "", "policy.groups", &snapshot)
	if snapshot.Live || snapshot.CoreStartedAtMillis != 0 || len(snapshot.Groups) != 1 {
		t.Fatalf("unexpected configured snapshot: %+v", snapshot)
	}
	group := snapshot.Groups[0]
	if group.Tag != "Work" || group.Type != "selector" || group.Selectable || group.Selected != "" || group.ConfiguredDefault != "direct" ||
		len(group.Items) != 2 || group.Items[0].Tag != "direct" || group.Items[0].Type != "direct" ||
		len(group.UnavailableProviders) != 1 || group.UnavailableProviders[0] != "external" {
		t.Fatalf("unexpected configured group: %+v", group)
	}
	resourceAssertSuccess(t, server, http.MethodPost, route+"/select", `{"group_tag":"Work","member_tag":"block","core_started_at_millis":0}`, "policy.selected", &snapshot)
	resourceAssertSuccess(t, server, http.MethodGet, route, "", "policy.groups", &snapshot)
	if snapshot.Live || snapshot.Groups[0].ConfiguredDefault != "block" || snapshot.Groups[0].Selected != "" {
		t.Fatalf("offline selection did not remain a saved default: %+v", snapshot)
	}

	for _, test := range []struct {
		method, suffix, body string
		status               int
		code                 string
	}{
		{http.MethodGet, "?private=true", "", http.StatusBadRequest, "usage.invalid"},
		{http.MethodGet, "?source=live", "", http.StatusBadRequest, "usage.invalid"},
		{http.MethodGet, "?source=config&source=config", "", http.StatusBadRequest, "api.query_invalid"},
		{http.MethodPost, "/select", `{"group_tag":"Work","member_tag":"direct"}`, http.StatusBadRequest, "policy.invalid"},
		{http.MethodPost, "/select", `{"group_tag":"Work","member_tag":"missing","core_started_at_millis":0}`, http.StatusNotFound, "policy.member_not_found"},
		{http.MethodPost, "/select", `{"group_tag":"Work","member_tag":"direct","core_started_at_millis":1}`, http.StatusConflict, "policy.core_changed"},
		{http.MethodPost, "/delay", `{"group_tag":"Work","core_started_at_millis":1}`, http.StatusConflict, "policy.core_changed"},
		{http.MethodPost, "/delay", `{"group_tag":"Work","core_started_at_millis":1,"member_tag":"direct"}`, http.StatusConflict, "policy.core_changed"},
		{http.MethodPost, "/speed", `{"group_tag":"","core_started_at_millis":1}`, http.StatusBadRequest, "policy.invalid"},
		{http.MethodPost, "/speed", `{"group_tag":"Work","core_started_at_millis":1}`, http.StatusConflict, "policy.core_changed"},
	} {
		recorder, result := resourceRequest(t, server, test.method, route+test.suffix, test.body)
		if recorder.Code != test.status || result.Code != test.code {
			t.Errorf("%s %s: got %d %s, want %d %s", test.method, test.suffix, recorder.Code, result.Code, test.status, test.code)
		}
	}
	request := httptest.NewRequest(http.MethodGet, route, nil)
	request.Host = server.config.Listen
	recorder := httptest.NewRecorder()
	server.ServeHTTP(recorder, request)
	if recorder.Code != http.StatusUnauthorized {
		t.Fatalf("unauthenticated policy read returned %d", recorder.Code)
	}
}

func TestPolicySpeedRoutesSerialProgressAndCancellation(t *testing.T) {
	server := resourceFixture(t)
	resourceWriteFile(t, server.options.StateFile, `{"schema":1,"state":"ready","pid":99,"active_backend":"tun","core_started_at_millis":1234}`)

	releaseSecond := make(chan struct{})
	secondEntered := make(chan struct{})
	restore := module.SetSpeedTestHooksForTest(
		func(_ context.Context, _ module.Options) (service.PolicySnapshot, error) {
			return service.PolicySnapshot{
				Live:                true,
				CoreStartedAtMillis: 1234,
				Groups: []serviceapi.Group{
					{
						Tag:        "Proxy",
						Type:       "selector",
						Selectable: true,
						Selected:   "Auto",
						Items: []serviceapi.GroupItem{
							{Tag: "Auto", Type: "urltest"},
							{Tag: "block", Type: "block"},
							{Tag: "direct", Type: "direct"},
							{Tag: "Sub/HK-01", Type: "vless"},
							{Tag: "Sub/JP-02", Type: "hysteria2"},
							{Tag: "Sub/SG-03", Type: "trojan"},
						},
					},
					{
						Tag:  "Auto",
						Type: "urltest",
						Items: []serviceapi.GroupItem{
							{Tag: "Sub/HK-01", Type: "vless"},
						},
					},
				},
			}, nil
		},
		func(_ context.Context, _ module.Options) (module.SpeedTestNodeProbe, func(), error) {
			probe := func(ctx context.Context, tag, _ string) (int64, int64, error) {
				switch tag {
				case "Sub/HK-01":
					return 18_500_000, 42, nil
				case "Sub/JP-02":
					close(secondEntered)
					select {
					case <-releaseSecond:
						return 0, 0, errors.New("节点连接超时")
					case <-ctx.Done():
						return 0, 0, ctx.Err()
					}
				default:
					return 6_200_000, 88, nil
				}
			}
			return probe, func() {}, nil
		},
	)
	defer restore()

	var initial module.SpeedTestStatus
	resourceAssertSuccess(t, server, http.MethodGet, "/api/v1/policy-groups/speed", "", "policy.speed_status", &initial)
	if initial.Running || initial.State != "idle" {
		t.Fatalf("expected idle initial speed status, got %+v", initial)
	}

	var started module.SpeedTestStatus
	resourceAssertSuccess(t, server, http.MethodPost, "/api/v1/policy-groups/speed",
		`{"group_tag":"Proxy","core_started_at_millis":1234}`, "policy.speed_started", &started)
	if !started.Running || started.Total != 3 || len(started.Results) != 3 ||
		started.Results[0].Tag != "Sub/HK-01" || started.Results[1].Tag != "Sub/JP-02" || started.Results[2].Tag != "Sub/SG-03" {
		t.Fatalf("virtual members were not filtered from speed test targets: %+v", started)
	}

	select {
	case <-secondEntered:
	case <-time.After(3 * time.Second):
		t.Fatal("timed out waiting for serial speedtest to reach second node")
	}

	// 运行期间重复启动应返回 409 api.busy
	recorder, conflict := resourceRequest(t, server, http.MethodPost, "/api/v1/policy-groups/speed",
		`{"group_tag":"Proxy","core_started_at_millis":1234}`)
	if recorder.Code != http.StatusConflict || conflict.Code != "api.busy" {
		t.Fatalf("expected 409 api.busy while running, got %d %s", recorder.Code, conflict.Code)
	}

	var mid module.SpeedTestStatus
	resourceAssertSuccess(t, server, http.MethodGet, "/api/v1/policy-groups/speed", "", "policy.speed_status", &mid)
	if !mid.Running || mid.Completed != 1 || mid.CurrentMember != "Sub/JP-02" ||
		mid.Results[0].Status != "ok" || mid.Results[0].BytesPerSecond != 18_500_000 ||
		mid.Results[1].Status != "testing" || mid.Results[2].Status != "pending" {
		t.Fatalf("unexpected mid-run speed status: %+v", mid)
	}

	var canceled module.SpeedTestStatus
	resourceAssertSuccess(t, server, http.MethodDelete, "/api/v1/policy-groups/speed", "", "policy.speed_canceled", &canceled)
	if canceled.Running || canceled.State != "canceled" ||
		canceled.Results[0].Status != "ok" || canceled.Results[1].Status != "canceled" || canceled.Results[2].Status != "canceled" {
		t.Fatalf("cancel did not preserve finished node and mark remaining canceled: %+v", canceled)
	}
	close(releaseSecond)
}

func TestConfiguredPolicyRouteIgnoresUnavailableReadyCore(t *testing.T) {
	server := resourceFixture(t)
	resourceWriteFile(t, paths.SingBoxConfig(server.options.SingBoxDir), `{
		"outbounds": [
			{"type":"selector","tag":"Disk","outbounds":["direct"],"providers":["本地配置"]},
			{"type":"direct","tag":"direct"}
		]
	}`)
	resourceWriteFile(t, server.options.StateFile, `{"state":"ready","pid":1,"core_started_at_millis":1234}`)
	const route = "/api/v1/policy-groups"
	recorder, _ := resourceRequest(t, server, http.MethodGet, route, "")
	if recorder.Code == http.StatusOK {
		t.Fatal("live route unexpectedly found a usable core")
	}
	var snapshot service.PolicySnapshot
	resourceAssertSuccess(t, server, http.MethodGet, route+"?source=config", "", "policy.groups", &snapshot)
	if snapshot.Live || snapshot.CoreStartedAtMillis != 0 || len(snapshot.Groups) != 1 ||
		snapshot.Groups[0].Tag != "Disk" || len(snapshot.Groups[0].Items) != 2 {
		t.Fatalf("configured view did not read the local config and Catalog: %+v", snapshot)
	}
}

func TestConfiguredPolicyExpandsOnlyReferencedCatalogProviders(t *testing.T) {
	server := resourceFixture(t)
	root := server.options.CatalogRoot
	if err := catalog.EnsureGroup(t.Context(), catalog.GroupOptions{
		Root: root, GroupID: "other", Name: "Other", Type: "local",
	}); err != nil {
		t.Fatal(err)
	}
	if _, err := catalog.AppendNode(t.Context(), catalog.MutationOptions{
		GroupDir: filepath.Join(root, "other"), GroupID: "other", Type: "local",
		Input: "socks://127.0.0.1:1081#Same",
	}); err != nil {
		t.Fatal(err)
	}
	defaultTag, err := catalog.RuntimeTag(t.Context(), root, "default")
	if err != nil {
		t.Fatal(err)
	}
	config := resourceJSON(t, map[string]any{
		"providers": []map[string]any{{"type": "remote", "tag": "remote", "url": "https://invalid.invalid/never"}},
		"outbounds": []map[string]any{
			{"type": "direct", "tag": "direct"},
			{"type": "selector", "tag": "Work", "outbounds": []string{"direct", "Auto"}, "providers": []string{defaultTag}, "default": "direct"},
			{"type": "urltest", "tag": "Auto", "use_all_providers": true, "providers": []string{"ignored"}, "include": "/Same$"},
		},
	})
	path := paths.SingBoxConfig(server.options.SingBoxDir)
	resourceWriteFile(t, path, config)
	var snapshot service.PolicySnapshot
	resourceAssertSuccess(t, server, http.MethodGet, "/api/v1/policy-groups", "", "policy.groups", &snapshot)
	if snapshot.Live || snapshot.CoreStartedAtMillis != 0 || len(snapshot.Groups) != 2 {
		t.Fatalf("unexpected offline snapshot: %+v", snapshot)
	}
	work, auto := snapshot.Groups[0], snapshot.Groups[1]
	otherTag, err := catalog.RuntimeTag(t.Context(), root, "other")
	if err != nil {
		t.Fatal(err)
	}
	if work.Selectable || work.Selected != "" || work.ConfiguredDefault != "direct" ||
		len(work.Items) != 3 || work.Items[1].Tag != "Auto" || work.Items[2].Tag != defaultTag+"/节点 / 02" ||
		work.Items[2].DisplayName != "节点 / 02" {
		t.Fatalf("wrong configured selector: %+v", work)
	}
	if auto.Selected != "" || len(auto.Items) != 1 || auto.Items[0].Tag != otherTag+"/Same" ||
		!slices.Equal(auto.UnavailableProviders, []string{"remote"}) {
		t.Fatalf("wrong filtered URLTest: %+v", auto)
	}
	after, err := os.ReadFile(path)
	if err != nil || string(after) != config {
		t.Fatalf("offline read changed native config: %v", err)
	}
}
