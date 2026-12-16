package provider

import (
	"bytes"
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"os"
	"path/filepath"
	"regexp"
	"runtime"
	"slices"
	"strings"
	"sync"

	"encoding/json/jsontext"
	json "encoding/json/v2"

	"github.com/sagernet/sing-box/option"
	providerparser "github.com/sagernet/sing-box/provider/parser"
	SJSON "github.com/sagernet/sing/common/json"
)

type Document struct {
	Outbounds []option.Outbound `json:"outbounds"`
	Endpoints []option.Endpoint `json:"endpoints,omitempty"`
}

type Diagnostic struct {
	Index   int    `json:"index,omitzero"`
	Source  string `json:"source,omitempty"`
	Code    string `json:"code"`
	Message string `json:"message"`
}

type ParseResult struct {
	Document    Document     `json:"-"`
	Diagnostics []Diagnostic `json:"diagnostics,omitempty"`
}

type NodeSummary struct {
	Tag      string `json:"tag"`
	Protocol string `json:"protocol"`
	Server   string `json:"server,omitempty"`
	Port     uint16 `json:"port,omitzero"`
}

func ParseDocument(ctx context.Context, content []byte) (Document, error) {
	ctx = Context(ctx)
	outbounds, endpoints, err := providerparser.ParseBoxSubscription(ctx, string(content))
	if err != nil {
		return Document{}, err
	}
	document := Document{Outbounds: outbounds, Endpoints: endpoints}
	if err := Validate(document); err != nil {
		return Document{}, err
	}
	return document, nil
}

func Load(ctx context.Context, path string) (Document, error) {
	content, err := os.ReadFile(path)
	if err != nil {
		return Document{}, err
	}
	return ParseDocument(ctx, content)
}

func LoadAllowEmpty(ctx context.Context, path string) (Document, error) {
	content, err := os.ReadFile(path)
	if err != nil {
		return Document{}, err
	}
	return ParseAllowEmpty(ctx, content)
}

func ParseAllowEmpty(ctx context.Context, content []byte) (Document, error) {
	var shape map[string]jsontext.Value
	if err := json.Unmarshal(content, &shape); err != nil {
		return Document{}, err
	}
	if len(shape) == 0 || len(shape) > 2 {
		return ParseDocument(ctx, content)
	}
	for key := range shape {
		if key != "outbounds" && key != "endpoints" {
			return ParseDocument(ctx, content)
		}
	}
	var outbounds, endpoints []jsontext.Value
	if raw := shape["outbounds"]; len(raw) > 0 {
		if err := json.Unmarshal(raw, &outbounds); err != nil {
			return Document{}, err
		}
	}
	if raw := shape["endpoints"]; len(raw) > 0 {
		if err := json.Unmarshal(raw, &endpoints); err != nil {
			return Document{}, err
		}
	}
	if len(outbounds) == 0 && len(endpoints) == 0 {
		return Document{}, nil
	}
	return ParseDocument(ctx, content)
}

func Marshal(ctx context.Context, document Document) ([]byte, error) {
	if err := Validate(document); err != nil {
		return nil, err
	}
	return marshalDocument(ctx, document)
}

func MarshalAllowEmpty(ctx context.Context, document Document) ([]byte, error) {
	if len(document.Outbounds)+len(document.Endpoints) > 0 {
		if err := Validate(document); err != nil {
			return nil, err
		}
	}
	return marshalDocument(ctx, document)
}

func marshalDocument(ctx context.Context, document Document) ([]byte, error) {
	if document.Outbounds == nil {
		document.Outbounds = []option.Outbound{}
	}
	content, err := SJSON.MarshalContext(Context(ctx), document)
	if err != nil {
		return nil, err
	}
	formatted := jsontext.Value(append([]byte(nil), content...))
	if err := formatted.Indent(jsontext.WithIndent("  ")); err != nil {
		return nil, err
	}
	return append(formatted, '\n'), nil
}

func SaveAtomic(ctx context.Context, path string, document Document) error {
	content, err := Marshal(ctx, document)
	if err != nil {
		return err
	}
	return WriteAtomic(path, content, 0o600)
}

func SaveAtomicAllowEmpty(ctx context.Context, path string, document Document) error {
	content, err := MarshalAllowEmpty(ctx, document)
	if err != nil {
		return err
	}
	return WriteAtomic(path, content, 0o600)
}

func WriteAtomic(path string, content []byte, mode os.FileMode) error {
	directory := filepath.Dir(path)
	if err := os.MkdirAll(directory, 0o700); err != nil {
		return err
	}
	temporary, err := os.CreateTemp(directory, ".netproxy-*.tmp")
	if err != nil {
		return err
	}
	temporaryPath := temporary.Name()
	committed := false
	defer func() {
		_ = temporary.Close()
		if !committed {
			_ = os.Remove(temporaryPath)
		}
	}()
	if err := temporary.Chmod(mode); err != nil {
		return err
	}
	if _, err := temporary.Write(content); err != nil {
		return err
	}
	if err := temporary.Sync(); err != nil {
		return err
	}
	if err := temporary.Close(); err != nil {
		return err
	}
	if err := os.Rename(temporaryPath, path); err != nil {
		if runtime.GOOS != "windows" || !errors.Is(err, os.ErrExist) {
			return err
		}
		if err := os.Remove(path); err != nil && !errors.Is(err, os.ErrNotExist) {
			return err
		}
		if err := os.Rename(temporaryPath, path); err != nil {
			return err
		}
	}
	committed = true
	return nil
}

func Validate(document Document) error {
	if len(document.Outbounds) == 0 && len(document.Endpoints) == 0 {
		return errors.New("provider does not contain any nodes")
	}
	seen := make(map[string]struct{}, len(document.Outbounds)+len(document.Endpoints))
	for index, outbound := range document.Outbounds {
		if err := validateTag(outbound.Tag, seen); err != nil {
			return fmt.Errorf("outbound[%d]: %w", index, err)
		}
		if outbound.Type == "" || outbound.Options == nil {
			return fmt.Errorf("outbound[%d]: missing protocol options", index)
		}
		if serverOptions, ok := outbound.Options.(option.ServerOptionsWrapper); ok {
			server := serverOptions.TakeServerOptions()
			if strings.TrimSpace(server.Server) == "" {
				return fmt.Errorf("outbound[%d] %q: missing server", index, outbound.Tag)
			}
			if server.ServerPort == 0 {
				return fmt.Errorf("outbound[%d] %q: invalid server port", index, outbound.Tag)
			}
		}
	}
	for index, endpoint := range document.Endpoints {
		if err := validateTag(endpoint.Tag, seen); err != nil {
			return fmt.Errorf("endpoint[%d]: %w", index, err)
		}
		if endpoint.Type == "" || endpoint.Options == nil {
			return fmt.Errorf("endpoint[%d]: missing protocol options", index)
		}
	}
	return nil
}

func validateTag(tag string, seen map[string]struct{}) error {
	tag = strings.TrimSpace(tag)
	if tag == "" {
		return errors.New("missing tag")
	}
	if strings.ContainsAny(tag, "\r\n\t") {
		return errors.New("tag contains control characters")
	}
	if _, exists := seen[tag]; exists {
		return fmt.Errorf("duplicate tag %q", tag)
	}
	seen[tag] = struct{}{}
	return nil
}

func NormalizeTags(document *Document) {
	used := make(map[string]int, len(document.Outbounds)+len(document.Endpoints))
	unique := func(tag, fallback string) string {
		tag = strings.TrimSpace(tag)
		if tag == "" {
			tag = fallback
		}
		used[tag]++
		if used[tag] == 1 {
			return tag
		}
		base := tag
		for suffix := used[tag]; ; suffix++ {
			candidate := fmt.Sprintf("%s_%d", base, suffix)
			if used[candidate] == 0 {
				used[candidate] = 1
				return candidate
			}
		}
	}
	for index := range document.Outbounds {
		document.Outbounds[index].Tag = unique(document.Outbounds[index].Tag, document.Outbounds[index].Type)
	}
	for index := range document.Endpoints {
		document.Endpoints[index].Tag = unique(document.Endpoints[index].Tag, document.Endpoints[index].Type)
	}
}

func Filter(document Document, includePattern, excludePattern string) (Document, error) {
	var include, exclude *regexp.Regexp
	var err error
	if includePattern != "" {
		include, err = regexp.Compile(includePattern)
		if err != nil {
			return Document{}, fmt.Errorf("invalid include expression: %w", err)
		}
	}
	if excludePattern != "" {
		exclude, err = regexp.Compile(excludePattern)
		if err != nil {
			return Document{}, fmt.Errorf("invalid exclude expression: %w", err)
		}
	}
	keep := func(tag string) bool {
		return (include == nil || include.MatchString(tag)) && (exclude == nil || !exclude.MatchString(tag))
	}
	filtered := Document{}
	for _, outbound := range document.Outbounds {
		if keep(outbound.Tag) {
			filtered.Outbounds = append(filtered.Outbounds, outbound)
		}
	}
	for _, endpoint := range document.Endpoints {
		if keep(endpoint.Tag) {
			filtered.Endpoints = append(filtered.Endpoints, endpoint)
		}
	}
	if len(filtered.Outbounds) == 0 && len(filtered.Endpoints) == 0 {
		return Document{}, errors.New("all nodes were removed by filters")
	}
	return filtered, nil
}

func Append(target *Document, source Document) {
	target.Outbounds = append(target.Outbounds, source.Outbounds...)
	target.Endpoints = append(target.Endpoints, source.Endpoints...)
	NormalizeTags(target)
}

func Remove(target *Document, tag string) bool {
	removed := false
	outbounds := target.Outbounds[:0]
	for _, outbound := range target.Outbounds {
		if outbound.Tag == tag {
			removed = true
			continue
		}
		outbounds = append(outbounds, outbound)
	}
	target.Outbounds = outbounds
	endpoints := target.Endpoints[:0]
	for _, endpoint := range target.Endpoints {
		if endpoint.Tag == tag {
			removed = true
			continue
		}
		endpoints = append(endpoints, endpoint)
	}
	target.Endpoints = endpoints
	return removed
}

func Select(document Document, tag string) (Document, bool) {
	selected := Document{}
	for _, outbound := range document.Outbounds {
		if outbound.Tag == tag {
			selected.Outbounds = append(selected.Outbounds, outbound)
		}
	}
	for _, endpoint := range document.Endpoints {
		if endpoint.Tag == tag {
			selected.Endpoints = append(selected.Endpoints, endpoint)
		}
	}
	return selected, len(selected.Outbounds)+len(selected.Endpoints) > 0
}

var summaryDecoderPool = sync.Pool{
	New: func() any {
		return jsontext.NewDecoder(bytes.NewReader(nil))
	},
}

func acquireSummaryDecoder(reader io.Reader) *jsontext.Decoder {
	decoder := summaryDecoderPool.Get().(*jsontext.Decoder)
	decoder.Reset(reader)
	return decoder
}

func releaseSummaryDecoder(decoder *jsontext.Decoder) {
	decoder.Reset(bytes.NewReader(nil))
	summaryDecoderPool.Put(decoder)
}

func sortSummaries(summaries []NodeSummary) {
	slices.SortStableFunc(summaries, func(a, b NodeSummary) int {
		return strings.Compare(a.Tag, b.Tag)
	})
}

func Inspect(document Document) []NodeSummary {
	summaries := make([]NodeSummary, 0, len(document.Outbounds)+len(document.Endpoints))
	for _, outbound := range document.Outbounds {
		summary := NodeSummary{Tag: outbound.Tag, Protocol: outbound.Type}
		if serverOptions, ok := outbound.Options.(option.ServerOptionsWrapper); ok {
			server := serverOptions.TakeServerOptions()
			summary.Server = displayServer(server.Server)
			summary.Port = server.ServerPort
		}
		summaries = append(summaries, summary)
	}
	for _, endpoint := range document.Endpoints {
		summaries = append(summaries, NodeSummary{Tag: endpoint.Tag, Protocol: endpoint.Type})
	}
	sortSummaries(summaries)
	return summaries
}

// InspectFile 流式读取 Provider 的安全摘要，不构造完整协议配置。
// Provider 的完整类型校验由写入事务和 sing-box check 负责；列表读取只需要公开字段。
func InspectFile(ctx context.Context, path string) ([]NodeSummary, error) {
	content, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}
	estimated := max(4, len(content)/128)
	summaries := make([]NodeSummary, 0, estimated)
	err = walkFileSummariesWithCap(ctx, bytes.NewReader(content), estimated, func(summary NodeSummary) bool {
		summaries = append(summaries, summary)
		return true
	})
	if err != nil {
		return nil, err
	}
	sortSummaries(summaries)
	return summaries, nil
}

// FileContainsTag 检查 Provider 是否包含指定节点，不保留其他节点内容。
func FileContainsTag(ctx context.Context, path, tag string) (bool, error) {
	file, err := os.Open(path)
	if err != nil {
		return false, err
	}
	defer file.Close()

	found := false
	err = walkFileSummaries(ctx, file, func(summary NodeSummary) bool {
		found = summary.Tag == tag
		return !found
	})
	return found, err
}

type summaryFields struct {
	Type       string
	Tag        string
	Server     string
	ServerPort uint16
	serverDone bool
}

// serverMaskCache 在单个 Provider 文件内复用最近一次脱敏后的服务器地址，减少同域名/同 IP 节点的重复脱敏分配。
type serverMaskCache struct {
	rawBuf [256]byte
	rawLen int
	masked string
	valid  bool
}

func (c *serverMaskCache) resolve(rawQuoted []byte) (string, error) {
	if len(rawQuoted) < 2 || rawQuoted[0] != '"' {
		return "", errors.New("node field \"server\" must be a string")
	}
	if c.valid && len(rawQuoted) == c.rawLen && bytes.Equal(rawQuoted, c.rawBuf[:c.rawLen]) {
		return c.masked, nil
	}
	unquoted, err := decodeJSONString(rawQuoted)
	if err != nil {
		return "", err
	}
	masked := displayServer(unquoted)
	if len(rawQuoted) <= len(c.rawBuf) {
		c.rawLen = copy(c.rawBuf[:], rawQuoted)
		c.masked = masked
		c.valid = true
	}
	return masked, nil
}

func decodeJSONString(rawQuoted []byte) (string, error) {
	if len(rawQuoted) < 2 || rawQuoted[0] != '"' || rawQuoted[len(rawQuoted)-1] != '"' {
		return "", errors.New("JSON value must be a string")
	}
	inner := rawQuoted[1 : len(rawQuoted)-1]
	if bytes.IndexByte(inner, '\\') < 0 {
		return string(inner), nil
	}
	var decoded string
	if err := json.Unmarshal(rawQuoted, &decoded); err != nil {
		return "", err
	}
	return decoded, nil
}

func decodeProtocolString(rawQuoted []byte) (string, error) {
	if len(rawQuoted) < 2 || rawQuoted[0] != '"' {
		return "", errors.New("node field \"type\" must be a string")
	}
	// 常见协议直接映射静态常量字符串，避免每节点重复分配协议名。
	switch string(rawQuoted) {
	case `"socks"`:
		return "socks", nil
	case `"vmess"`:
		return "vmess", nil
	case `"vless"`:
		return "vless", nil
	case `"trojan"`:
		return "trojan", nil
	case `"shadowsocks"`:
		return "shadowsocks", nil
	case `"hysteria2"`:
		return "hysteria2", nil
	case `"hysteria"`:
		return "hysteria", nil
	case `"tuic"`:
		return "tuic", nil
	case `"naive"`:
		return "naive", nil
	case `"anytls"`:
		return "anytls", nil
	case `"http"`:
		return "http", nil
	case `"wireguard"`:
		return "wireguard", nil
	case `"tailscale"`:
		return "tailscale", nil
	case `"ssh"`:
		return "ssh", nil
	default:
		return decodeJSONString(rawQuoted)
	}
}

// readSummaryFields 在 jsontext.Decoder 默认禁止重复键与非法 UTF-8 的前提下，以最小分配提取节点摘要并严格校验字段类型。
func readSummaryFields(decoder *jsontext.Decoder, section string, cache *serverMaskCache) (summaryFields, error) {
	var fields summaryFields
	token, err := decoder.ReadToken()
	if err != nil {
		return fields, err
	}
	if token.Kind() != jsontext.KindBeginObject {
		return fields, errors.New("node must be a JSON object")
	}
	for decoder.PeekKind() != jsontext.KindEndObject {
		keyRaw, err := decoder.ReadValue()
		if err != nil {
			return fields, err
		}
		var fieldKey string
		switch string(keyRaw) {
		case `"type"`:
			fieldKey = "type"
		case `"tag"`:
			fieldKey = "tag"
		case `"server"`:
			fieldKey = "server"
		case `"server_port"`:
			fieldKey = "server_port"
		default:
			if bytes.IndexByte(keyRaw, '\\') >= 0 {
				unescaped, err := decodeJSONString(keyRaw)
				if err != nil {
					return fields, err
				}
				switch unescaped {
				case "type", "tag", "server", "server_port":
					fieldKey = unescaped
				}
			}
		}
		switch fieldKey {
		case "type":
			valueRaw, err := decoder.ReadValue()
			if err != nil {
				return fields, err
			}
			fields.Type, err = decodeProtocolString(valueRaw)
			if err != nil {
				return fields, err
			}
		case "tag":
			valueRaw, err := decoder.ReadValue()
			if err != nil {
				return fields, err
			}
			if len(valueRaw) < 2 || valueRaw[0] != '"' {
				return fields, errors.New("node field \"tag\" must be a string")
			}
			fields.Tag, err = decodeJSONString(valueRaw)
			if err != nil {
				return fields, err
			}
		case "server":
			valueRaw, err := decoder.ReadValue()
			if err != nil {
				return fields, err
			}
			if len(valueRaw) < 2 || valueRaw[0] != '"' {
				return fields, errors.New("node field \"server\" must be a string")
			}
			if section == "outbounds" {
				fields.Server, err = cache.resolve(valueRaw)
				if err != nil {
					return fields, err
				}
				fields.serverDone = true
			}
		case "server_port":
			valueToken, err := decoder.ReadToken()
			if err != nil {
				return fields, err
			}
			if valueToken.Kind() != jsontext.KindNumber {
				return fields, errors.New("node field \"server_port\" must be a number")
			}
			port, err := valueToken.Uint()
			if err != nil || port > 65535 {
				return fields, errors.New("node field \"server_port\" must be a valid port")
			}
			fields.ServerPort = uint16(port)
		default:
			if err := decoder.SkipValue(); err != nil {
				return fields, err
			}
		}
	}
	if _, err := decoder.ReadToken(); err != nil {
		return fields, err
	}
	return fields, nil
}

func walkFileSummaries(ctx context.Context, reader io.Reader, visit func(NodeSummary) bool) error {
	return walkFileSummariesWithCap(ctx, reader, 16, visit)
}

func walkFileSummariesWithCap(ctx context.Context, reader io.Reader, tagCap int, visit func(NodeSummary) bool) error {
	decoder := acquireSummaryDecoder(reader)
	defer releaseSummaryDecoder(decoder)
	token, err := decoder.ReadToken()
	if err != nil {
		return err
	}
	if token.Kind() != jsontext.KindBeginObject {
		return errors.New("provider document must be a JSON object")
	}
	var seenOutbounds, seenEndpoints bool
	seenTags := make(map[string]struct{}, tagCap)
	var serverCache serverMaskCache
	for decoder.PeekKind() != jsontext.KindEndObject {
		if err := ctx.Err(); err != nil {
			return err
		}
		nameToken, err := decoder.ReadToken()
		if err != nil {
			return err
		}
		name := nameToken.String()
		switch name {
		case "outbounds":
			if seenOutbounds {
				return fmt.Errorf("duplicate provider field %q", name)
			}
			seenOutbounds = true
		case "endpoints":
			if seenEndpoints {
				return fmt.Errorf("duplicate provider field %q", name)
			}
			seenEndpoints = true
		default:
			return fmt.Errorf("unsupported provider field %q", name)
		}
		begin, err := decoder.ReadToken()
		if err != nil {
			return err
		}
		if begin.Kind() != jsontext.KindBeginArray {
			return fmt.Errorf("provider field %q must be an array", name)
		}
		for decoder.PeekKind() != jsontext.KindEndArray {
			if err := ctx.Err(); err != nil {
				return err
			}
			fields, err := readSummaryFields(decoder, name, &serverCache)
			if err != nil {
				return err
			}
			summary, err := validateSummaryFields(fields, name, seenTags)
			if err != nil {
				return err
			}
			if !visit(summary) {
				return nil
			}
		}
		if _, err := decoder.ReadToken(); err != nil {
			return err
		}
	}
	if _, err := decoder.ReadToken(); err != nil {
		return err
	}
	if _, err := decoder.ReadToken(); !errors.Is(err, io.EOF) {
		if err == nil {
			return errors.New("provider document contains multiple JSON values")
		}
		return err
	}
	return nil
}

func validateSummaryFields(fields summaryFields, section string, seenTags map[string]struct{}) (NodeSummary, error) {
	if strings.TrimSpace(fields.Type) == "" {
		return NodeSummary{}, fmt.Errorf("%s node is missing type", section)
	}
	if err := validateTag(fields.Tag, seenTags); err != nil {
		return NodeSummary{}, fmt.Errorf("%s node: %w", section, err)
	}
	summary := NodeSummary{Tag: fields.Tag, Protocol: fields.Type}
	if section == "outbounds" {
		if fields.serverDone {
			summary.Server = fields.Server
		} else {
			summary.Server = displayServer(fields.Server)
		}
		summary.Port = fields.ServerPort
	}
	return summary, nil
}

// mayBeIPLiteral 快速排除不可能为 IPv4/IPv6 字面量的纯域名，避免每节点调用 net.ParseIP。
func mayBeIPLiteral(server string) bool {
	if strings.IndexByte(server, ':') >= 0 {
		return true
	}
	for index := 0; index < len(server); index++ {
		ch := server[index]
		if (ch < '0' || ch > '9') && ch != '.' {
			return false
		}
	}
	return true
}

func displayServer(server string) string {
	server = strings.TrimSpace(server)
	if server == "" {
		return ""
	}
	if mayBeIPLiteral(server) {
		if address := net.ParseIP(server); address != nil {
			if address.To4() != nil {
				first := strings.IndexByte(server, '.')
				if first >= 0 {
					second := strings.IndexByte(server[first+1:], '.')
					if second >= 0 {
						return server[:first+1+second] + ".*.*"
					}
				}
			} else {
				first := strings.IndexByte(server, ':')
				if first >= 0 {
					second := strings.IndexByte(server[first+1:], ':')
					if second >= 0 {
						return server[:first+1+second] + ":*"
					}
				}
			}
		}
	}
	last := strings.LastIndexByte(server, '.')
	if last >= 0 {
		previous := strings.LastIndexByte(server[:last], '.')
		if previous >= 0 {
			return "*." + server[previous+1:]
		}
	}
	return server
}
