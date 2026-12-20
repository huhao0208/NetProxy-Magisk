//go:build !windows

package worker

import (
	"bytes"
	"errors"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"
	"time"
)

func detachCommand(command *exec.Cmd) {
	command.SysProcAttr = &syscall.SysProcAttr{Setpgid: true}
}

func isProcessRunningPID(pid int) bool {
	if pid <= 0 {
		return false
	}
	if _, err := os.Stat("/proc/" + itoa(pid)); err != nil {
		return false
	}
	return true
}

func isWorkerProcessPID(pid int) bool {
	if !isProcessRunningPID(pid) {
		return false
	}
	content, err := os.ReadFile("/proc/" + itoa(pid) + "/cmdline")
	if err != nil {
		return false
	}
	arguments := strings.Split(string(content), "\x00")
	for index, argument := range arguments {
		if argument == "worker" && index+1 < len(arguments) && arguments[index+1] == "run" {
			return true
		}
	}
	return false
}

func isProcessRunning(binary string) bool {
	cleanTarget := filepath.Clean(binary)
	if binary == "" || cleanTarget == "." {
		return false
	}
	procDir, err := os.Open("/proc")
	if err != nil {
		return false
	}
	names, err := procDir.Readdirnames(-1)
	_ = procDir.Close()
	if err != nil {
		return false
	}
	selfPID := itoa(os.Getpid())
	for _, pid := range names {
		if pid == "" || pid[0] < '1' || pid[0] > '9' || pid == selfPID || !allDigits(pid) {
			continue
		}
		// 优先读取内核 exe 符号链接，避免遍历全机进程读取 cmdline 内存页。
		if target, err := os.Readlink("/proc/" + pid + "/exe"); err == nil {
			if filepath.Clean(strings.TrimSuffix(target, " (deleted)")) == cleanTarget {
				return true
			}
			continue
		}
		content, err := os.ReadFile("/proc/" + pid + "/cmdline")
		if err != nil || len(content) == 0 {
			continue
		}
		arg0 := content
		if nul := bytes.IndexByte(content, 0); nul >= 0 {
			arg0 = content[:nul]
		}
		if len(arg0) > 0 && filepath.Clean(string(arg0)) == cleanTarget {
			return true
		}
	}
	return false
}

func terminateProcess(pid int) error {
	process, err := os.FindProcess(pid)
	if err != nil {
		return err
	}
	return process.Signal(syscall.SIGTERM)
}

func killProcess(pid int) error {
	process, err := os.FindProcess(pid)
	if err != nil {
		return err
	}
	err = process.Signal(syscall.SIGKILL)
	if errors.Is(err, syscall.ESRCH) {
		return nil
	}
	return err
}

func waitProcessStop(pid int, timeout time.Duration) bool {
	deadline := time.Now().Add(timeout)
	for time.Now().Before(deadline) {
		if !isProcessRunningPID(pid) {
			return true
		}
		time.Sleep(100 * time.Millisecond)
	}
	return !isProcessRunningPID(pid)
}

func allDigits(value string) bool {
	return value != "" && strings.IndexFunc(value, func(r rune) bool { return r < '0' || r > '9' }) == -1
}

func itoa(value int) string {
	return strconv.Itoa(value)
}
