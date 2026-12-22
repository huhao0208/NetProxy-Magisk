package module

import (
	"bytes"
	"context"
	"crypto/rand"
	"encoding/hex"
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"errors"
	"fmt"
	"io"
	"maps"
	"net"
	"net/http"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"slices"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/catalog"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/logfile"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/paths"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/service"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/serviceapi"
	"github.com/sagernet/sing-box/option"
)

const (
	defaultSpeedTestURL          = "https://speed.cloudflare.com/__down?bytes=8388608"
	speedTestMaxBytes            = 8 << 20
	speedTestConnectTimeout      = 5 * time.Second
	speedTestTransferWindow      = 3 * time.Second
	speedTestSidecarReadyTimeout = 8 * time.Second
	speedTestInboundTag          = "__netproxy_speedtest_in__"
	speedTestSelectorTag         = "__netproxy_speedtest_out__"

	defaultTUNOutputMarkLinux   uint32 = 0x2024
	defaultTUNOutputMarkAndroid uint32 = 0x200000
	androidReservedFwMarkMask   uint32 = 0xE31FFFFF
)

// SpeedTestRequest 描述一次策略组或单节点带宽测速请求。
type SpeedTestRequest struct {
	CoreStartedAtMillis int64  `json:"core_started_at_millis"`
	GroupTag            string `json:"group_tag"`
	MemberTag           string `json:"member_tag,omitzero"`
	URL                 string `json:"url,omitzero"`
}

// SpeedTestNodeResult 描述单个节点的实时带宽测速状态与结果。
type SpeedTestNodeResult struct {
	Tag            string `json:"tag"`
	Status         string `json:"status"`
	BytesPerSecond int64  `json:"bytes_per_second,omitzero"`
	TTFBMs         int64  `json:"ttfb_ms,omitzero"`
	Error          string `json:"error,omitzero"`
}

// SpeedTestStatus 描述当前或最近一轮节点带宽测速快照。
type SpeedTestStatus struct {
	Running             bool                  `json:"running"`
	State               string                `json:"state"`
	CoreStartedAtMillis int64                 `json:"core_started_at_millis,omitzero"`
	GroupTag            string                `json:"group_tag,omitzero"`
	CurrentMember       string                `json:"current_member,omitzero"`
	Total               int                   `json:"total"`
	Completed           int                   `json:"completed"`
	StartedAtMillis     int64                 `json:"started_at_millis,omitzero"`
	FinishedAtMillis    int64                 `json:"finished_at_millis,omitzero"`
	Error               string                `json:"error,omitzero"`
	Results             []SpeedTestNodeResult `json:"results,omitzero"`
}

// SpeedTestNodeProbe 执行单节点测速回调，供单测在无本地端口监听权限的沙箱中注入确定性探针。
type SpeedTestNodeProbe func(ctx context.Context, tag, targetURL string) (bytesPerSecond, ttfbMs int64, err error)

// SpeedTestBatchRunner 为整批节点准备测速环境并返回单节点探针与清理函数。
type SpeedTestBatchRunner func(ctx context.Context, options Options) (SpeedTestNodeProbe, func(), error)

type speedTestCoordinator struct {
	mu           sync.Mutex
	status       SpeedTestStatus
	cancel       context.CancelFunc
	runner       SpeedTestBatchRunner
	policyReader func(context.Context, Options) (service.PolicySnapshot, error)
	session      uint64
}

var globalSpeedTest = &speedTestCoordinator{
	status: SpeedTestStatus{State: "idle"},
}

// SetSpeedTestHooksForTest 仅用于单元测试替换在线策略组读取器与旁路核心执行器。
func SetSpeedTestHooksForTest(
	policyReader func(context.Context, Options) (service.PolicySnapshot, error),
	runner SpeedTestBatchRunner,
) func() {
	globalSpeedTest.mu.Lock()
	if globalSpeedTest.cancel != nil {
		globalSpeedTest.cancel()
		globalSpeedTest.cancel = nil
	}
	previousReader := globalSpeedTest.policyReader
	previousRunner := globalSpeedTest.runner
	globalSpeedTest.policyReader = policyReader
	globalSpeedTest.runner = runner
	globalSpeedTest.status = SpeedTestStatus{State: "idle"}
	globalSpeedTest.session++
	globalSpeedTest.mu.Unlock()
	return func() {
		globalSpeedTest.mu.Lock()
		if globalSpeedTest.cancel != nil {
			globalSpeedTest.cancel()
			globalSpeedTest.cancel = nil
		}
		globalSpeedTest.policyReader = previousReader
		globalSpeedTest.runner = previousRunner
		globalSpeedTest.status = SpeedTestStatus{State: "idle"}
		globalSpeedTest.session++
		globalSpeedTest.mu.Unlock()
	}
}

// ReadPolicySpeedTest 返回当前带宽测速快照副本。
func ReadPolicySpeedTest() SpeedTestStatus {
	globalSpeedTest.mu.Lock()
	defer globalSpeedTest.mu.Unlock()
	return cloneSpeedTestStatus(globalSpeedTest.status)
}

// CancelPolicySpeedTest 取消正在进行的带宽测速并返回最新状态。
func CancelPolicySpeedTest() SpeedTestStatus {
	globalSpeedTest.mu.Lock()
	cancel := globalSpeedTest.cancel
	if globalSpeedTest.status.Running {
		globalSpeedTest.status.Running = false
		globalSpeedTest.status.State = "canceled"
		globalSpeedTest.status.CurrentMember = ""
		globalSpeedTest.status.FinishedAtMillis = time.Now().UnixMilli()
		for index := range globalSpeedTest.status.Results {
			switch globalSpeedTest.status.Results[index].Status {
			case "pending", "testing":
				globalSpeedTest.status.Results[index].Status = "canceled"
			}
		}
	}
	snapshot := cloneSpeedTestStatus(globalSpeedTest.status)
	globalSpeedTest.mu.Unlock()
	if cancel != nil {
		cancel()
	}
	return snapshot
}

// StartPolicySpeedTest 校验在线策略组成员并在后台启动串行旁路带宽测速。
func StartPolicySpeedTest(ctx context.Context, options Options, request SpeedTestRequest) (SpeedTestStatus, error) {
	request.GroupTag = strings.TrimSpace(request.GroupTag)
	request.MemberTag = strings.TrimSpace(request.MemberTag)
	request.URL = strings.TrimSpace(request.URL)
	if request.GroupTag == "" || request.CoreStartedAtMillis <= 0 {
		return SpeedTestStatus{}, &service.Error{Code: "policy.invalid", Message: "必须提供策略组标签及核心实例标识"}
	}
	targetURL := defaultSpeedTestURL
	if request.URL != "" {
		parsed, err := url.Parse(request.URL)
		if err != nil || (parsed.Scheme != "http" && parsed.Scheme != "https") || parsed.Host == "" {
			return SpeedTestStatus{}, &service.Error{Code: "policy.invalid", Message: "测速地址必须为有效的 HTTP/HTTPS URL"}
		}
		targetURL = request.URL
	}

	globalSpeedTest.mu.Lock()
	if globalSpeedTest.status.Running {
		globalSpeedTest.mu.Unlock()
		return SpeedTestStatus{}, &service.Error{Code: "api.busy", Message: "节点带宽测速正在进行，请先停止或等待完成"}
	}
	globalSpeedTest.mu.Unlock()

	state, err := ReadServiceState(options.StateFile)
	if err != nil {
		return SpeedTestStatus{}, err
	}
	if state.State != "ready" || state.CoreStartedAtMillis != request.CoreStartedAtMillis {
		return SpeedTestStatus{}, &service.Error{Code: "policy.core_changed", Message: "核心尚未就绪或已变化，请刷新后再试"}
	}

	globalSpeedTest.mu.Lock()
	reader := globalSpeedTest.policyReader
	globalSpeedTest.mu.Unlock()
	if reader == nil {
		reader = ReadPolicyGroups
	}
	live, err := reader(ctx, options)
	if err != nil {
		return SpeedTestStatus{}, err
	}
	if !live.Live || live.CoreStartedAtMillis != request.CoreStartedAtMillis {
		return SpeedTestStatus{}, &service.Error{Code: "policy.core_changed", Message: "核心尚未就绪或已变化，请刷新后再试"}
	}
	groupIndex := slices.IndexFunc(live.Groups, func(group serviceapi.Group) bool { return group.Tag == request.GroupTag })
	if groupIndex < 0 {
		return SpeedTestStatus{}, &service.Error{Code: "policy.group_not_found", Message: "核心中没有这个策略组"}
	}
	group := live.Groups[groupIndex]
	groupTags := make(map[string]bool, len(live.Groups))
	for _, item := range live.Groups {
		groupTags[item.Tag] = true
	}

	isTestableLeaf := func(tag, outboundType string) bool {
		if tag == "" || tag == "direct" || tag == "block" || groupTags[tag] {
			return false
		}
		lower := strings.ToLower(outboundType)
		return lower != "direct" && lower != "block" && lower != "selector" && lower != "urltest"
	}

	var targets []string
	if request.MemberTag != "" {
		memberIndex := slices.IndexFunc(group.Items, func(item serviceapi.GroupItem) bool { return item.Tag == request.MemberTag })
		if memberIndex < 0 {
			return SpeedTestStatus{}, &service.Error{Code: "policy.member_not_found", Message: "策略组中没有这个成员"}
		}
		item := group.Items[memberIndex]
		if !isTestableLeaf(item.Tag, item.Type) {
			return SpeedTestStatus{}, &service.Error{Code: "policy.invalid", Message: "该成员不支持代理带宽测速"}
		}
		targets = []string{item.Tag}
	} else {
		seen := make(map[string]bool, len(group.Items))
		for _, item := range group.Items {
			if !seen[item.Tag] && isTestableLeaf(item.Tag, item.Type) {
				seen[item.Tag] = true
				targets = append(targets, item.Tag)
			}
		}
		if len(targets) == 0 {
			return SpeedTestStatus{}, &service.Error{Code: "policy.invalid", Message: "当前策略组没有可测速的代理节点"}
		}
	}

	parent := options.TransferContext
	if parent == nil {
		parent = context.Background()
	}
	runCtx, cancel := context.WithCancel(parent)
	results := make([]SpeedTestNodeResult, len(targets))
	for index, tag := range targets {
		results[index] = SpeedTestNodeResult{Tag: tag, Status: "pending"}
	}

	globalSpeedTest.mu.Lock()
	if globalSpeedTest.status.Running {
		globalSpeedTest.mu.Unlock()
		cancel()
		return SpeedTestStatus{}, &service.Error{Code: "api.busy", Message: "节点带宽测速正在进行，请先停止或等待完成"}
	}
	globalSpeedTest.session++
	session := globalSpeedTest.session
	runner := globalSpeedTest.runner
	if runner == nil {
		runner = defaultSidecarSpeedTestRunner
	}
	globalSpeedTest.cancel = cancel
	globalSpeedTest.status = SpeedTestStatus{
		Running:             true,
		State:               "running",
		CoreStartedAtMillis: request.CoreStartedAtMillis,
		GroupTag:            request.GroupTag,
		CurrentMember:       targets[0],
		Total:               len(targets),
		Completed:           0,
		StartedAtMillis:     time.Now().UnixMilli(),
		Results:             results,
	}
	initial := cloneSpeedTestStatus(globalSpeedTest.status)
	globalSpeedTest.mu.Unlock()

	go runSpeedTestSession(runCtx, cancel, session, options, targets, targetURL, runner)
	return initial, nil
}

func runSpeedTestSession(
	ctx context.Context,
	cancel context.CancelFunc,
	session uint64,
	options Options,
	targets []string,
	targetURL string,
	runner SpeedTestBatchRunner,
) {
	defer cancel()
	probe, cleanup, err := runner(ctx, options)
	if cleanup != nil {
		defer cleanup()
	}
	if err != nil {
		finishSpeedTestWithError(session, ctx.Err() != nil, logfile.RedactMessage(err.Error()))
		return
	}

	for index, tag := range targets {
		if ctx.Err() != nil {
			finishSpeedTestWithError(session, true, "")
			return
		}
		if !markSpeedTestNodeTesting(session, index, tag) {
			return
		}
		bps, ttfb, probeErr := probe(ctx, tag, targetURL)
		if ctx.Err() != nil {
			finishSpeedTestWithError(session, true, "")
			return
		}
		if !recordSpeedTestNodeResult(session, index, bps, ttfb, probeErr) {
			return
		}
	}
	completeSpeedTestSession(session)
}

func markSpeedTestNodeTesting(session uint64, index int, tag string) bool {
	globalSpeedTest.mu.Lock()
	defer globalSpeedTest.mu.Unlock()
	if globalSpeedTest.session != session || !globalSpeedTest.status.Running {
		return false
	}
	globalSpeedTest.status.CurrentMember = tag
	if index >= 0 && index < len(globalSpeedTest.status.Results) {
		globalSpeedTest.status.Results[index].Status = "testing"
	}
	return true
}

func recordSpeedTestNodeResult(session uint64, index int, bps, ttfb int64, err error) bool {
	globalSpeedTest.mu.Lock()
	defer globalSpeedTest.mu.Unlock()
	if globalSpeedTest.session != session || !globalSpeedTest.status.Running {
		return false
	}
	if index >= 0 && index < len(globalSpeedTest.status.Results) {
		entry := &globalSpeedTest.status.Results[index]
		if err != nil || bps <= 0 {
			entry.Status = "failed"
			entry.BytesPerSecond = 0
			entry.TTFBMs = max(ttfb, 0)
			if err != nil {
				entry.Error = logfile.RedactMessage(err.Error())
			} else {
				entry.Error = "未测得有效下行速率"
			}
		} else {
			entry.Status = "ok"
			entry.BytesPerSecond = bps
			entry.TTFBMs = max(ttfb, 0)
			entry.Error = ""
		}
	}
	globalSpeedTest.status.Completed = index + 1
	return true
}

func completeSpeedTestSession(session uint64) {
	globalSpeedTest.mu.Lock()
	defer globalSpeedTest.mu.Unlock()
	if globalSpeedTest.session != session || !globalSpeedTest.status.Running {
		return
	}
	globalSpeedTest.status.Running = false
	globalSpeedTest.status.State = "completed"
	globalSpeedTest.status.CurrentMember = ""
	globalSpeedTest.status.FinishedAtMillis = time.Now().UnixMilli()
	globalSpeedTest.cancel = nil
}

func finishSpeedTestWithError(session uint64, canceled bool, message string) {
	globalSpeedTest.mu.Lock()
	defer globalSpeedTest.mu.Unlock()
	if globalSpeedTest.session != session {
		return
	}
	if !globalSpeedTest.status.Running && globalSpeedTest.status.State == "canceled" {
		globalSpeedTest.cancel = nil
		return
	}
	globalSpeedTest.status.Running = false
	globalSpeedTest.status.CurrentMember = ""
	globalSpeedTest.status.FinishedAtMillis = time.Now().UnixMilli()
	globalSpeedTest.cancel = nil
	targetStatus := "failed"
	if canceled {
		globalSpeedTest.status.State = "canceled"
		targetStatus = "canceled"
	} else {
		globalSpeedTest.status.State = "failed"
		globalSpeedTest.status.Error = message
	}
	for index := range globalSpeedTest.status.Results {
		switch globalSpeedTest.status.Results[index].Status {
		case "pending", "testing":
			globalSpeedTest.status.Results[index].Status = targetStatus
			if !canceled && message != "" {
				globalSpeedTest.status.Results[index].Error = message
			}
		}
	}
}

func cloneSpeedTestStatus(source SpeedTestStatus) SpeedTestStatus {
	cloned := source
	if len(source.Results) > 0 {
		cloned.Results = slices.Clone(source.Results)
	}
	return cloned
}

func defaultSidecarSpeedTestRunner(ctx context.Context, options Options) (SpeedTestNodeProbe, func(), error) {
	if strings.TrimSpace(options.SingBoxPath) == "" {
		return nil, nil, errors.New("sing-box 二进制路径为空")
	}
	baseDir := filepath.Dir(options.StateFile)
	if strings.TrimSpace(baseDir) == "" {
		baseDir = os.TempDir()
	}
	if err := os.MkdirAll(baseDir, 0o700); err != nil {
		return nil, nil, fmt.Errorf("准备测速临时目录失败: %w", err)
	}
	tempDir, err := os.MkdirTemp(baseDir, "speedtest-")
	if err != nil {
		return nil, nil, fmt.Errorf("创建测速会话目录失败: %w", err)
	}

	mixedPort, clashPort, err := allocateLoopbackPortPair()
	if err != nil {
		_ = os.RemoveAll(tempDir)
		return nil, nil, fmt.Errorf("分配本地测速端口失败: %w", err)
	}
	var secretBytes [16]byte
	if _, err := rand.Read(secretBytes[:]); err != nil {
		_ = os.RemoveAll(tempDir)
		return nil, nil, err
	}
	secret := hex.EncodeToString(secretBytes[:])
	clashAddr := fmt.Sprintf("127.0.0.1:%d", clashPort)
	mixedAddr := fmt.Sprintf("127.0.0.1:%d", mixedPort)

	configBytes, err := buildSidecarSpeedTestConfig(ctx, options, mixedPort, clashAddr, secret)
	if err != nil {
		_ = os.RemoveAll(tempDir)
		return nil, nil, err
	}
	configPath := filepath.Join(tempDir, "config.json")
	if err := os.WriteFile(configPath, configBytes, 0o600); err != nil {
		_ = os.RemoveAll(tempDir)
		return nil, nil, err
	}

	var stderr configCheckOutput
	command := exec.Command(options.SingBoxPath, "run", "--disable-color", "-c", configPath)
	command.Dir = options.SingBoxDir
	command.Stdout = &stderr
	command.Stderr = &stderr
	if err := command.Start(); err != nil {
		_ = os.RemoveAll(tempDir)
		return nil, nil, fmt.Errorf("启动旁路测速核心失败: %w", err)
	}

	var exited atomic.Bool
	waitDone := make(chan struct{})
	go func() {
		_ = command.Wait()
		exited.Store(true)
		close(waitDone)
	}()

	cleanup := func() {
		if !exited.Load() && command.Process != nil {
			_ = command.Process.Kill()
		}
		<-waitDone
		_ = os.RemoveAll(tempDir)
	}

	controlClient := &http.Client{Timeout: 3 * time.Second}
	if err := waitForSidecarClashAPI(ctx, controlClient, clashAddr, secret, &exited, &stderr); err != nil {
		cleanup()
		return nil, nil, err
	}

	proxyURL, err := url.Parse("http://" + mixedAddr)
	if err != nil {
		cleanup()
		return nil, nil, err
	}

	probe := func(probeCtx context.Context, tag, targetURL string) (int64, int64, error) {
		if exited.Load() {
			return 0, 0, errors.New("旁路测速核心已退出")
		}
		if err := selectSidecarOutbound(probeCtx, controlClient, clashAddr, secret, tag); err != nil {
			return 0, 0, err
		}
		return downloadThroughSidecarProxy(probeCtx, proxyURL, targetURL)
	}
	return probe, cleanup, nil
}

func allocateLoopbackPortPair() (int, int, error) {
	first, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return 0, 0, err
	}
	defer first.Close()
	second, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return 0, 0, err
	}
	defer second.Close()
	return first.Addr().(*net.TCPAddr).Port, second.Addr().(*net.TCPAddr).Port, nil
}

func buildSidecarSpeedTestConfig(ctx context.Context, options Options, mixedPort int, clashAddr, secret string) ([]byte, error) {
	raw, err := os.ReadFile(paths.RuntimeConfig(options.RuntimeDir))
	var document map[string]jsontext.Value
	if err == nil {
		document, err = configObject(raw)
		if err != nil {
			return nil, fmt.Errorf("解析运行时配置失败: %w", err)
		}
	} else {
		base, readErr := os.ReadFile(paths.SingBoxConfig(options.SingBoxDir))
		if readErr != nil {
			return nil, readErr
		}
		document, err = configObject(base)
		if err != nil {
			return nil, err
		}
		runtimeProviders, buildErr := catalog.BuildRuntimeChecked(ctx, options.CatalogRoot, nil)
		if buildErr != nil {
			return nil, buildErr
		}
		if err := appendConfigEntries(document, "providers", runtimeProviders.Providers); err != nil {
			return nil, err
		}
	}

	bypassMark := detectLiveTUNBypassMark(document["inbounds"])

	delete(document, "services")
	delete(document, "http_clients")
	logJSON, _ := json.Marshal(map[string]any{"disabled": false, "level": "error", "output": "stderr"})
	document["log"] = logJSON
	expJSON, _ := json.Marshal(map[string]any{
		"clash_api": map[string]any{
			"external_controller": clashAddr,
			"secret":              secret,
		},
	})
	document["experimental"] = expJSON
	inboundsJSON, _ := json.Marshal([]map[string]any{{
		"type":        "mixed",
		"tag":         speedTestInboundTag,
		"listen":      "127.0.0.1",
		"listen_port": mixedPort,
	}})
	document["inbounds"] = inboundsJSON

	var outbounds []jsontext.Value
	if rawOutbounds := document["outbounds"]; len(rawOutbounds) > 0 {
		if err := json.Unmarshal(rawOutbounds, &outbounds); err != nil {
			return nil, fmt.Errorf("解析出站配置失败: %w", err)
		}
	}

	hasDirect := false
	staticMembers := []string{"direct"}
	resolverTags := make(map[string]bool)
	collectResolver := func(rawItem jsontext.Value) {
		var holder struct {
			DomainResolver any `json:"domain_resolver"`
		}
		if json.Unmarshal(rawItem, &holder) != nil || holder.DomainResolver == nil {
			return
		}
		switch value := holder.DomainResolver.(type) {
		case string:
			if strings.TrimSpace(value) != "" {
				resolverTags[value] = true
			}
		case map[string]any:
			if server, ok := value["server"].(string); ok && strings.TrimSpace(server) != "" {
				resolverTags[server] = true
			}
		}
	}

	filteredOutbounds := make([]jsontext.Value, 0, len(outbounds)+2)
	for _, item := range outbounds {
		var meta struct {
			Tag  string `json:"tag"`
			Type string `json:"type"`
		}
		if err := json.Unmarshal(item, &meta); err != nil {
			return nil, err
		}
		if meta.Tag == speedTestSelectorTag {
			continue
		}
		lower := strings.ToLower(meta.Type)
		if lower == "urltest" {
			// 将 urltest 降级为静态 selector 占位，既保留链式 detour 引用，又避免旁路核心启动时并发测延迟抢占带宽。
			placeholder, marshalErr := json.Marshal(map[string]any{
				"type":      "selector",
				"tag":       meta.Tag,
				"outbounds": []string{"direct"},
				"default":   "direct",
			})
			if marshalErr != nil {
				return nil, marshalErr
			}
			filteredOutbounds = append(filteredOutbounds, placeholder)
			continue
		}
		collectResolver(item)
		filteredOutbounds = append(filteredOutbounds, item)
		if meta.Tag == "direct" {
			hasDirect = true
			continue
		}
		if meta.Tag != "" && meta.Tag != "block" && lower != "direct" && lower != "block" && lower != "selector" {
			if !slices.Contains(staticMembers, meta.Tag) {
				staticMembers = append(staticMembers, meta.Tag)
			}
		}
	}
	if rawEndpoints := document["endpoints"]; len(rawEndpoints) > 0 {
		var endpoints []jsontext.Value
		if json.Unmarshal(rawEndpoints, &endpoints) == nil {
			for _, item := range endpoints {
				collectResolver(item)
				var meta struct {
					Tag string `json:"tag"`
				}
				if json.Unmarshal(item, &meta) == nil && meta.Tag != "" && !slices.Contains(staticMembers, meta.Tag) {
					staticMembers = append(staticMembers, meta.Tag)
				}
			}
		}
	}
	if !hasDirect {
		directJSON, _ := json.Marshal(map[string]any{"type": "direct", "tag": "direct"})
		filteredOutbounds = append(filteredOutbounds, directJSON)
	}

	hasProviders := false
	if rawProviders := document["providers"]; len(rawProviders) > 0 {
		var providers []jsontext.Value
		if json.Unmarshal(rawProviders, &providers) == nil && len(providers) > 0 {
			hasProviders = true
		}
	}
	selectorObj := map[string]any{
		"type":                        "selector",
		"tag":                         speedTestSelectorTag,
		"outbounds":                   staticMembers,
		"default":                     "direct",
		"interrupt_exist_connections": true,
	}
	if hasProviders {
		selectorObj["use_all_providers"] = true
	}
	selectorJSON, err := json.Marshal(selectorObj)
	if err != nil {
		return nil, err
	}
	filteredOutbounds = append(filteredOutbounds, selectorJSON)
	encodedOutbounds, err := json.Marshal(filteredOutbounds)
	if err != nil {
		return nil, err
	}
	document["outbounds"] = encodedOutbounds

	directUpstreamGroup := []string{"ali-doh", "dnspod-doh", "ali-udp"}
	dnsServers := []map[string]any{
		{"tag": "dns-direct", "type": "group", "servers": directUpstreamGroup},
		{"tag": "ali-doh", "type": "https", "server": "223.5.5.5"},
		{"tag": "dnspod-doh", "type": "https", "server": "1.12.12.12"},
		{"tag": "ali-udp", "type": "udp", "server": "223.5.5.5"},
	}
	builtinDNS := map[string]bool{"dns-direct": true, "ali-doh": true, "dnspod-doh": true, "ali-udp": true}
	for _, tag := range slices.Sorted(maps.Keys(resolverTags)) {
		if !builtinDNS[tag] {
			dnsServers = append(dnsServers, map[string]any{
				"tag":     tag,
				"type":    "group",
				"servers": directUpstreamGroup,
			})
		}
	}
	dnsJSON, _ := json.Marshal(map[string]any{
		"servers":  dnsServers,
		"final":    "dns-direct",
		"strategy": "prefer_ipv4",
	})
	document["dns"] = dnsJSON

	routeObj := map[string]any{
		"auto_detect_interface":   true,
		"default_domain_resolver": "dns-direct",
		"final":                   speedTestSelectorTag,
	}
	if bypassMark != 0 {
		routeObj["default_mark"] = option.FwMark(bypassMark)
	}
	routeJSON, _ := json.Marshal(routeObj)
	document["route"] = routeJSON

	return json.Marshal(document, json.Deterministic(true))
}

// detectLiveTUNBypassMark 提取主核心在线 TUN 入站的输出绕过 fwmark，确保旁路核心直连物理网卡，避免被主核心 auto_redirect/auto_route 二次接管。
func detectLiveTUNBypassMark(rawInbounds jsontext.Value) uint32 {
	if runtime.GOOS != "android" && runtime.GOOS != "linux" {
		return 0
	}
	if len(rawInbounds) == 0 {
		return 0
	}
	var inbounds []struct {
		Type                   string        `json:"type"`
		AutoRoute              bool          `json:"auto_route"`
		AutoRedirect           bool          `json:"auto_redirect"`
		AutoRedirectOutputMark option.FwMark `json:"auto_redirect_output_mark"`
	}
	if json.Unmarshal(rawInbounds, &inbounds) != nil {
		return 0
	}
	for _, item := range inbounds {
		if strings.ToLower(item.Type) != "tun" || (!item.AutoRoute && !item.AutoRedirect) {
			continue
		}
		mark := uint32(item.AutoRedirectOutputMark)
		if runtime.GOOS == "android" {
			if mark == 0 || mark&androidReservedFwMarkMask != 0 {
				return defaultTUNOutputMarkAndroid
			}
			return mark
		}
		if mark == 0 {
			return defaultTUNOutputMarkLinux
		}
		return mark
	}
	return 0
}

func waitForSidecarClashAPI(
	ctx context.Context,
	client *http.Client,
	clashAddr, secret string,
	exited *atomic.Bool,
	stderr *configCheckOutput,
) error {
	probeCtx, cancel := context.WithTimeout(ctx, speedTestSidecarReadyTimeout)
	defer cancel()
	endpoint := "http://" + clashAddr + "/proxies/" + url.PathEscape(speedTestSelectorTag)
	ticker := time.NewTicker(40 * time.Millisecond)
	defer ticker.Stop()
	for {
		if exited.Load() {
			reason := coreFailureLine(stderr.buffer.Bytes())
			if reason == "" {
				reason = "旁路测速核心提前退出"
			}
			return errors.New(reason)
		}
		req, err := http.NewRequestWithContext(probeCtx, http.MethodGet, endpoint, nil)
		if err == nil {
			req.Header.Set("Authorization", "Bearer "+secret)
			resp, reqErr := client.Do(req)
			if reqErr == nil {
				_, _ = io.Copy(io.Discard, resp.Body)
				_ = resp.Body.Close()
				if resp.StatusCode == http.StatusOK {
					return nil
				}
			}
		}
		select {
		case <-probeCtx.Done():
			if ctx.Err() != nil {
				return ctx.Err()
			}
			reason := coreFailureLine(stderr.buffer.Bytes())
			if reason != "" {
				return errors.New("旁路测速核心启动失败: " + reason)
			}
			return errors.New("等待旁路测速核心就绪超时")
		case <-ticker.C:
		}
	}
}

func selectSidecarOutbound(ctx context.Context, client *http.Client, clashAddr, secret, memberTag string) error {
	payload, err := json.Marshal(map[string]string{"name": memberTag})
	if err != nil {
		return err
	}
	reqCtx, cancel := context.WithTimeout(ctx, 3*time.Second)
	defer cancel()
	endpoint := "http://" + clashAddr + "/proxies/" + url.PathEscape(speedTestSelectorTag)
	req, err := http.NewRequestWithContext(reqCtx, http.MethodPut, endpoint, bytes.NewReader(payload))
	if err != nil {
		return err
	}
	req.Header.Set("Authorization", "Bearer "+secret)
	req.Header.Set("Content-Type", "application/json")
	resp, err := client.Do(req)
	if err != nil {
		return fmt.Errorf("切换测速节点失败: %w", err)
	}
	defer resp.Body.Close()
	_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 4096))
	if resp.StatusCode != http.StatusNoContent && resp.StatusCode != http.StatusOK {
		return fmt.Errorf("旁路核心未找到测速节点 %s (HTTP %d)", memberTag, resp.StatusCode)
	}
	return nil
}

func downloadThroughSidecarProxy(ctx context.Context, proxyURL *url.URL, targetURL string) (int64, int64, error) {
	transport := &http.Transport{
		Proxy:                 http.ProxyURL(proxyURL),
		DisableKeepAlives:     true,
		DisableCompression:    true,
		ForceAttemptHTTP2:     false,
		DialContext:           (&net.Dialer{Timeout: speedTestConnectTimeout}).DialContext,
		TLSHandshakeTimeout:   speedTestConnectTimeout,
		ResponseHeaderTimeout: speedTestConnectTimeout,
	}
	defer transport.CloseIdleConnections()
	client := &http.Client{Transport: transport}

	transferCtx, cancelTransfer := context.WithCancel(ctx)
	defer cancelTransfer()

	req, err := http.NewRequestWithContext(transferCtx, http.MethodGet, targetURL, nil)
	if err != nil {
		return 0, 0, err
	}
	req.Header.Set("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
	req.Header.Set("Cache-Control", "no-cache")

	connectStart := time.Now()
	connectTimer := time.AfterFunc(speedTestConnectTimeout+time.Second, cancelTransfer)
	resp, err := client.Do(req)
	connectTimer.Stop()
	if err != nil {
		if ctx.Err() != nil {
			return 0, 0, ctx.Err()
		}
		return 0, 0, errors.New("节点连接超时或不可达")
	}
	defer resp.Body.Close()
	ttfbMs := max(time.Since(connectStart).Milliseconds(), 1)
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return 0, ttfbMs, fmt.Errorf("测速源返回 HTTP %d", resp.StatusCode)
	}

	var windowReached atomic.Bool
	windowTimer := time.AfterFunc(speedTestTransferWindow, func() {
		windowReached.Store(true)
		cancelTransfer()
	})
	defer windowTimer.Stop()

	transferStart := time.Now()
	buffer := make([]byte, 32*1024)
	var totalBytes int64
	for totalBytes < speedTestMaxBytes {
		remaining := speedTestMaxBytes - totalBytes
		chunk := buffer
		if int64(len(chunk)) > remaining {
			chunk = buffer[:remaining]
		}
		n, readErr := resp.Body.Read(chunk)
		if n > 0 {
			totalBytes += int64(n)
		}
		if readErr != nil {
			if ctx.Err() != nil {
				return 0, ttfbMs, ctx.Err()
			}
			if errors.Is(readErr, io.EOF) || windowReached.Load() {
				break
			}
			if totalBytes > 0 {
				break
			}
			return 0, ttfbMs, errors.New("测速传输中断")
		}
	}

	if totalBytes <= 0 {
		return 0, ttfbMs, errors.New("未收到测速数据")
	}
	elapsed := max(time.Since(transferStart), time.Millisecond)
	bps := int64(float64(totalBytes) / elapsed.Seconds())
	return max(bps, 1), ttfbMs, nil
}
