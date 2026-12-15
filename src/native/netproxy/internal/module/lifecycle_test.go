package module

import (
	"context"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"reflect"
	"slices"
	"strings"
	"testing"
	"time"
)

func TestBootCompletedWaitCommandWaitsForPropertyToLeaveZero(t *testing.T) {
	command := newBootCompletedWaitCommand(context.Background())
	want := []string{"resetprop", "-w", "sys.boot_completed", "0"}
	if !reflect.DeepEqual(command.Args, want) {
		t.Fatalf("boot wait command args = %v, want %v", command.Args, want)
	}
}

func TestWaitForBootCompletedFallsBackWhenResetpropMissing(t *testing.T) {
	originalWait, originalReader, originalInterval := bootCompletedWait, bootPropertyReader, bootPropertyPollInterval
	t.Cleanup(func() {
		bootCompletedWait, bootPropertyReader, bootPropertyPollInterval = originalWait, originalReader, originalInterval
	})
	bootCompletedWait = func(context.Context) error {
		return &exec.Error{Name: "resetprop", Err: exec.ErrNotFound}
	}
	responses := []string{"", "0", "1"}
	reads := 0
	bootPropertyReader = func(context.Context) (string, error) {
		value := responses[min(reads, len(responses)-1)]
		reads++
		return value, nil
	}
	bootPropertyPollInterval = time.Millisecond
	ctx, cancel := context.WithTimeout(context.Background(), time.Second)
	defer cancel()
	if err := waitForBootCompleted(ctx); err != nil {
		t.Fatalf("getprop 回退失败: %v", err)
	}
	if reads != len(responses) {
		t.Fatalf("getprop 读取次数 = %d, want %d", reads, len(responses))
	}
}

func TestWaitForBootCompletedFallsBackOnResetpropError(t *testing.T) {
	originalWait, originalReader, originalInterval := bootCompletedWait, bootPropertyReader, bootPropertyPollInterval
	t.Cleanup(func() {
		bootCompletedWait, bootPropertyReader, bootPropertyPollInterval = originalWait, originalReader, originalInterval
	})
	bootCompletedWait = func(context.Context) error { return errors.New("resetprop failed") }
	read := false
	bootPropertyReader = func(context.Context) (string, error) {
		read = true
		return "1", nil
	}
	if err := waitForBootCompleted(context.Background()); err != nil {
		t.Fatalf("resetprop 失败后未回退到 getprop: %v", err)
	}
	if !read {
		t.Fatal("resetprop 失败后未读取 getprop")
	}
}

func TestWaitForBootCompletedFallbackStopsOnCancel(t *testing.T) {
	originalWait, originalReader, originalInterval := bootCompletedWait, bootPropertyReader, bootPropertyPollInterval
	t.Cleanup(func() {
		bootCompletedWait, bootPropertyReader, bootPropertyPollInterval = originalWait, originalReader, originalInterval
	})
	bootCompletedWait = func(context.Context) error {
		return &exec.Error{Name: "resetprop", Err: exec.ErrNotFound}
	}
	bootPropertyReader = func(context.Context) (string, error) { return "0", nil }
	bootPropertyPollInterval = time.Millisecond
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	if err := waitForBootCompleted(ctx); !errors.Is(err, context.Canceled) {
		t.Fatalf("取消后错误 = %v, want context.Canceled", err)
	}
}

func TestCoreLogCommandCapturesOutputAfterParentHandleCloses(t *testing.T) {
	if os.Getenv("NETPROXY_TEST_CORE_LOG_CHILD") == "1" {
		deadline := time.Now().Add(5 * time.Second)
		for {
			if _, err := os.Stat(os.Getenv("NETPROXY_TEST_CORE_LOG_SIGNAL")); err == nil {
				break
			}
			if time.Now().After(deadline) {
				os.Exit(3)
			}
			time.Sleep(10 * time.Millisecond)
		}
		fmt.Println("fixture stdout")
		fmt.Fprintln(os.Stderr, "FATAL[0000] startup: fixture error")
		panic("fixture panic")
	}
	options := NewOptions(t.TempDir())
	options.SingBoxPath = os.Args[0]
	options.SingBoxDir = options.ModuleDir
	path, err := LogFile(options, "core")
	if err != nil {
		t.Fatal(err)
	}
	if err := os.MkdirAll(options.LogDir, 0o700); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(path, []byte("previous core\n"), 0o600); err != nil {
		t.Fatal(err)
	}
	prepared := PrepareResult{Config: "config.json"}
	command, file, err := newSingBoxCommand(options, prepared)
	if err != nil {
		t.Fatal(err)
	}
	defer file.Close()
	want := []string{os.Args[0], "run", "--disable-color", "-c", prepared.Config}
	if !slices.Equal(command.Args, want) || command.Stdout != file || command.Stderr != file {
		t.Fatalf("核心参数或继承句柄异常: %v", command.Args)
	}
	signal := filepath.Join(options.ModuleDir, "continue")
	command.Args = []string{os.Args[0], "-test.run=^TestCoreLogCommandCapturesOutputAfterParentHandleCloses$"}
	command.Env = append(os.Environ(), "NETPROXY_TEST_CORE_LOG_CHILD=1", "NETPROXY_TEST_CORE_LOG_SIGNAL="+signal)
	if err := command.Start(); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { _ = command.Process.Kill() })
	if err := file.Close(); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(signal, nil, 0o600); err != nil {
		t.Fatal(err)
	}
	if err := command.Wait(); err == nil {
		t.Fatal("异常核心返回成功")
	}
	content, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}
	for _, marker := range []string{"previous core", "fixture stdout", "FATAL[0000] startup: fixture error", "panic: fixture panic"} {
		if strings.Count(string(content), marker) != 1 {
			t.Fatalf("核心输出丢失或重复 %q: %s", marker, content)
		}
	}
}
