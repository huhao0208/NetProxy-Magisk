package module

import (
	"context"
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"fmt"
	"os"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/paths"
)

func writeEffectiveConfig(ctx context.Context, singBoxDir, destination string, inbounds []jsontext.Value, providers []jsontext.Value) error {
	content, err := os.ReadFile(paths.SingBoxConfig(singBoxDir))
	if err != nil {
		return err
	}
	document, err := configObject(content)
	if err != nil {
		return err
	}
	if err := normalizeDNSRejectRules(document); err != nil {
		return err
	}
	if err := validateConfiguredCatalogProviders(document, providers); err != nil {
		return err
	}
	for key, entries := range map[string][]jsontext.Value{
		"inbounds": inbounds, "providers": providers,
	} {
		if err := appendConfigEntries(document, key, entries); err != nil {
			return err
		}
	}
	content, err = json.Marshal(document, json.Deterministic(true), jsontext.WithIndent("  "))
	if err != nil {
		return err
	}
	if err := ctx.Err(); err != nil {
		return err
	}
	return writeConfigAtomic(destination, append(content, '\n'), 0o600)
}

// 旧版默认 DNS 广告拒绝缺少 no_drop，高频查询会被核心转为静默丢包；仅在运行时补齐该字段。
func normalizeDNSRejectRules(document map[string]jsontext.Value) error {
	rawDNS, ok := document["dns"]
	if !ok {
		return nil
	}
	var dns map[string]jsontext.Value
	if err := json.Unmarshal(rawDNS, &dns); err != nil {
		return fmt.Errorf("invalid dns: %w", err)
	}
	rawRules, ok := dns["rules"]
	if !ok {
		return nil
	}
	var rules []jsontext.Value
	if err := json.Unmarshal(rawRules, &rules); err != nil {
		return fmt.Errorf("invalid dns.rules: %w", err)
	}
	changed := false
	for index, rawRule := range rules {
		var rule map[string]jsontext.Value
		if err := json.Unmarshal(rawRule, &rule); err != nil {
			return fmt.Errorf("invalid dns.rules[%d]: %w", index, err)
		}
		var action string
		if rawAction, ok := rule["action"]; !ok || json.Unmarshal(rawAction, &action) != nil || action != "reject" {
			continue
		}
		var ruleSet string
		if rawRuleSet, ok := rule["rule_set"]; !ok || json.Unmarshal(rawRuleSet, &ruleSet) != nil || ruleSet != "geosite/category-ads-all" {
			continue
		}
		if _, exists := rule["no_drop"]; exists {
			continue
		}
		rule["no_drop"] = jsontext.Value("true")
		encoded, err := json.Marshal(rule, json.Deterministic(true))
		if err != nil {
			return err
		}
		rules[index] = encoded
		changed = true
	}
	if !changed {
		return nil
	}
	encodedRules, err := json.Marshal(rules)
	if err != nil {
		return err
	}
	dns["rules"] = encodedRules
	encodedDNS, err := json.Marshal(dns, json.Deterministic(true))
	if err != nil {
		return err
	}
	document["dns"] = encodedDNS
	return nil
}

// Append only managed arrays; keep unrelated native JSON and array ordering intact.
func appendConfigEntries(document map[string]jsontext.Value, key string, managed []jsontext.Value) error {
	if len(managed) == 0 {
		return nil
	}
	var entries []jsontext.Value
	if raw, ok := document[key]; ok {
		if err := json.Unmarshal(raw, &entries); err != nil {
			return fmt.Errorf("invalid %s: %w", key, err)
		}
	}
	content, err := json.Marshal(append(entries, managed...))
	if err != nil {
		return err
	}
	document[key] = content
	return nil
}
