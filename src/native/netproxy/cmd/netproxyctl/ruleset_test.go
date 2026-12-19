package main

import (
	"context"
	"errors"
	"testing"
	"time"

	moduleapp "github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/module"
)

func TestRuleSetUsageRejectsMissingTargets(t *testing.T) {
	command := &cli{options: moduleapp.NewOptions(t.TempDir())}
	for _, args := range [][]string{nil, {"list", "extra"}, {"update"}, {"update", " "}, {"update-all", "extra"}} {
		err := command.ruleset(context.Background(), args)
		typed, ok := errors.AsType[*resultError](err)
		if !ok || typed.Code != "usage.invalid" {
			t.Fatalf("参数 %v 未返回 usage.invalid: %v", args, err)
		}
	}
}

func TestRuleSetUpdateUsesBoundedDefaultTimeout(t *testing.T) {
	for _, args := range [][]string{{"ruleset", "update", "geosite/google"}, {"ruleset", "update-all"}} {
		if got := defaultTimeoutFor(args); got != 5*time.Minute {
			t.Fatalf("规则集更新超时 = %s, want 5m", got)
		}
	}
	if got := defaultTimeoutFor([]string{"ruleset", "list"}); got != defaultCommandTimeout {
		t.Fatalf("规则集列表超时 = %s, want %s", got, defaultCommandTimeout)
	}
}
