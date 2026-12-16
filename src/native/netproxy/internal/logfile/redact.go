package logfile

import (
	"regexp"
	"strings"

	"encoding/json/jsontext"
	json "encoding/json/v2"
)

const maxMessageRunes = 1024

var (
	urlCredentialPattern = regexp.MustCompile(`(https?://)[^/@\s]+@`)
	querySecretPattern   = regexp.MustCompile(`(?i)([?&](?:token|key|secret|password|auth|uuid|hwid)=)[^&\s]+`)
	authorizationPattern = regexp.MustCompile(`(?i)((?:authorization|proxy-authorization)\s*:\s*(?:bearer|basic)\s+)[^\r\n\s,;，；。]+`)
	lineSecretPattern    = regexp.MustCompile(`(?i)((?:["']?(?:x-hwid|hwid|uuid|token|password|secret|auth(?:[_-]?(?:str|key))?|p(?:re)?[_-]?shared[_-]?key|psk|private[_-]?key|public[_-]?key|short[_-]?id|custom[_-]?headers)["']?\s*[:=]\s*["']?))[^"'\r\n\s,;}，；。]+`)
	httpURLPattern       = regexp.MustCompile(`(?i)\bhttps?://[^\s\p{Cc}<>"'，；。]+`)
	otherURLPattern      = regexp.MustCompile(`(?i)\b[a-z][a-z0-9+.-]*://[^\s\p{Cc}<>"'，；。]+`)
	pemPrivateKeyStart   = regexp.MustCompile(`(?i)-----BEGIN (?:[A-Z0-9]+ )*PRIVATE KEY-----`)
	pemPrivateKeyEnd     = regexp.MustCompile(`(?i)-----END (?:[A-Z0-9]+ )*PRIVATE KEY-----`)
	pemPrivateKeyPattern = regexp.MustCompile(`(?s)` + pemPrivateKeyStart.String() + `.*?(?:` + pemPrivateKeyEnd.String() + `|\z)`)
	sensitiveJSONKeys    = map[string]struct{}{
		"access_token": {}, "api_key": {}, "auth": {}, "auth_key": {}, "auth_str": {},
		"authorization": {}, "client_secret": {}, "custom_headers": {}, "headers": {},
		"hwid": {}, "password": {}, "pre_shared_key": {}, "private_key": {},
		"private_key_passphrase": {}, "private_key_path": {}, "proxy_authorization": {},
		"psk": {}, "public_key": {}, "secret": {}, "short_id": {}, "token": {},
		"url": {}, "user_agent": {}, "username": {}, "uuid": {},
		"proxy_apps": {}, "bypass_apps": {}, "include_package": {}, "exclude_package": {},
	}
)

// RedactText 对日志、配置和诊断文本使用统一的凭据脱敏规则。
func RedactText(value string) string {
	if trimmed := strings.TrimSpace(value); strings.HasPrefix(trimmed, "{") || strings.HasPrefix(trimmed, "[") {
		var document any
		if json.Unmarshal([]byte(trimmed), &document) == nil {
			switch document.(type) {
			case map[string]any, []any:
				redactJSON(document, "")
				if encoded, err := json.Marshal(document, json.Deterministic(true), jsontext.WithIndent("  ")); err == nil {
					value = string(encoded) + "\n"
				}
			}
		}
	}
	value = redactPEM(value)
	hasScheme := strings.Contains(value, "://")
	hasColon := strings.IndexByte(value, ':') >= 0
	hasEquals := strings.IndexByte(value, '=') >= 0
	if hasScheme {
		value = urlCredentialPattern.ReplaceAllString(value, `$1***@`)
	}
	if hasEquals {
		value = querySecretPattern.ReplaceAllString(value, `${1}***`)
	}
	if hasColon {
		value = authorizationPattern.ReplaceAllString(value, `${1}***`)
	}
	if hasColon || hasEquals {
		value = lineSecretPattern.ReplaceAllString(value, `${1}***`)
	}
	if hasScheme {
		value = httpURLPattern.ReplaceAllString(value, "[订阅链接已隐藏]")
		value = otherURLPattern.ReplaceAllString(value, "[节点链接已隐藏]")
	}
	return value
}

func isSingleLineCleanSpaces(value string) bool {
	if value == "" {
		return true
	}
	prevSpace := true
	for index := 0; index < len(value); index++ {
		ch := value[index]
		if ch < 0x20 || ch == 0x7f {
			return false
		}
		if ch == ' ' {
			if prevSpace {
				return false
			}
			prevSpace = true
			continue
		}
		if ch >= 0x80 {
			// 多字节字符可能包含 Unicode 空白（如 \u00a0、\u3000），检测到潜在空白首字节时回退标准路径。
			if ch == 0xc2 || ch == 0xe1 || ch == 0xe2 || ch == 0xe3 || ch == 0xef {
				return false
			}
		}
		prevSpace = false
	}
	return !prevSpace
}

// RedactMessage 返回适合单行落盘的脱敏短消息。
func RedactMessage(value string) string {
	value = RedactText(value)
	if !isSingleLineCleanSpaces(value) {
		value = strings.Join(strings.Fields(value), " ")
	}
	// UTF-8 字节数不超过字符上限时，rune 数量必定不超过上限，无需分配 []rune。
	if len(value) <= maxMessageRunes {
		return value
	}
	runes := []rune(value)
	if len(runes) <= maxMessageRunes {
		return value
	}
	return string(runes[:maxMessageRunes]) + "…"
}

func redactJSON(value any, context string) any {
	switch item := value.(type) {
	case map[string]any:
		for key, child := range item {
			normalized := strings.ReplaceAll(strings.ToLower(key), "-", "_")
			if normalized == "wifi" {
				if policy, ok := child.(map[string]any); ok {
					for _, name := range []string{"blacklist", "whitelist"} {
						if _, exists := policy[name]; exists {
							policy[name] = "***"
						}
					}
				}
			}
			_, sensitive := sensitiveJSONKeys[normalized]
			if sensitive || ((context == "tls" || context == "ech") &&
				(normalized == "key" || normalized == "key_path" || normalized == "client_key" || normalized == "client_key_path")) {
				item[key] = "***"
				continue
			}
			item[key] = redactJSON(child, normalized)
		}
	case []any:
		for index, child := range item {
			item[index] = redactJSON(child, context)
		}
	case string:
		return redactPEM(item)
	}
	return value
}

func redactPEM(value string) string {
	if !strings.Contains(value, "-----") {
		return value
	}
	const hidden = "[私钥已隐藏]"
	// A bounded log read may start inside a key, with only its closing delimiter visible.
	if end := pemPrivateKeyEnd.FindStringIndex(value); end != nil {
		if start := pemPrivateKeyStart.FindStringIndex(value[:end[0]]); start == nil {
			value = hidden + value[end[1]:]
		}
	}
	return pemPrivateKeyPattern.ReplaceAllString(value, hidden)
}
