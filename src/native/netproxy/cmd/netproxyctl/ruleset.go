package main

import (
	"context"
	"os"
	"strings"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/paths"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/service"
)

func (c *cli) ruleset(ctx context.Context, args []string) error {
	if len(args) == 0 {
		return usageError("ruleset list|update <名称>|update-all")
	}
	options := service.Options{SingBoxConfig: paths.SingBoxConfig(c.options.SingBoxDir)}
	switch args[0] {
	case "list":
		if len(args) != 1 {
			return usageError("ruleset list")
		}
		data, err := service.ListRuleSets(ctx, options)
		if err != nil {
			return err
		}
		writeJSON(os.Stdout, result{Schema: 1, OK: true, Code: "ruleset.list", Message: "远程规则集", Data: data})
		return nil
	case "update":
		if len(args) != 2 || strings.TrimSpace(args[1]) == "" {
			return usageError("ruleset update <名称>")
		}
		data, err := service.UpdateRuleSet(ctx, options, args[1])
		if err != nil {
			return err
		}
		writeJSON(os.Stdout, result{Schema: 1, OK: true, Code: "ruleset.updated", Message: "规则集更新完成", Data: data})
		return nil
	case "update-all":
		if len(args) != 1 {
			return usageError("ruleset update-all")
		}
		data, err := service.UpdateAllRuleSets(ctx, options)
		if err != nil {
			return err
		}
		writeJSON(os.Stdout, result{Schema: 1, OK: true, Code: "ruleset.updated_all", Message: "全部规则集更新完成", Data: data})
		return nil
	default:
		return usageError("ruleset list|update <名称>|update-all")
	}
}
