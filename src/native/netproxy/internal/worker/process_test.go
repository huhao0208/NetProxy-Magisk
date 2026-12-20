//go:build !windows

package worker

import (
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strings"
	"testing"
	"time"
)

func TestStopWithinForceKillsUnresponsiveWorker(t *testing.T) {
	if runtime.GOOS != "linux" {
		t.Skip("需要 /proc 才能验证进程等待")
	}
	directory := t.TempDir()
	readyFile := filepath.Join(directory, "ready")
	command := exec.Command(
		"/bin/sh", "-c",
		`trap '' TERM; : > "$1"; while :; do sleep 0.1; done`,
		"sh", readyFile,
	)
	if err := command.Start(); err != nil {
		t.Skipf("当前环境无法启动测试进程: %v", err)
	}
	t.Cleanup(func() { _ = command.Process.Kill() })
	waited := make(chan error, 1)
	go func() { waited <- command.Wait() }()
	readyDeadline := time.Now().Add(3 * time.Second)
	for {
		if _, err := os.Stat(readyFile); err == nil {
			break
		}
		if time.Now().After(readyDeadline) {
			t.Fatal("测试进程未在限定时间内安装 SIGTERM 忽略并进入运行状态")
		}
		time.Sleep(10 * time.Millisecond)
	}

	pidFile := filepath.Join(directory, "worker.pid")
	if err := os.WriteFile(pidFile, []byte(fmt.Sprintf("%d\n", command.Process.Pid)), 0o600); err != nil {
		t.Fatal(err)
	}
	logFile := filepath.Join(directory, "service.log")
	original := workerProcessPID
	workerProcessPID = func(pid int) bool { return pid == command.Process.Pid }
	defer func() { workerProcessPID = original }()

	started := time.Now()
	if err := StopWithin(Options{PIDFile: pidFile, LogFile: logFile}, 150*time.Millisecond); err != nil {
		t.Fatalf("StopWithin 未结束无响应 Worker: %v", err)
	}
	if elapsed := time.Since(started); elapsed > 3*time.Second {
		t.Fatalf("强杀耗时过长: %s", elapsed)
	}
	select {
	case err := <-waited:
		if err == nil {
			t.Fatal("无响应 Worker 仍正常退出，未验证强杀路径")
		}
	case <-time.After(3 * time.Second):
		t.Fatal("无响应 Worker 未在强杀后退出")
	}
	content, err := os.ReadFile(logFile)
	if err != nil || !strings.Contains(string(content), "worker.stop_forced") {
		t.Fatalf("缺少强制结束日志: %q, %v", content, err)
	}
}
