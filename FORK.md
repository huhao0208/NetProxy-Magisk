# 个人分支说明（huhao0208/NetProxy-Magisk）

本分支基于上游 [Fanju6/NetProxy-Magisk](https://github.com/Fanju6/NetProxy-Magisk) 的 `main` 维护，目标是隐私优先、可验证的性能改进和更宽的 Root 环境兼容性。

## 变更

### 1. 完全移除遥测

- 删除 `internal/telemetry` 包及 Worker 中的统计协程、`RecordActivity`/`RecordStart` 调用和 Android ID 查询。
- 删除 CI/构建脚本中的 PostHog Project Token、Ingestion Host 注入与相关校验；模块不再向 `us.i.posthog.com` 或其他分析服务发送任何数据。
- 保留 `config/telemetry/state.json` 的路径排除逻辑：升级前遗留文件不参与运行，也不会进入诊断包。
- 新增打包测试守卫，防止 PostHog 依赖或遥测包回归。

### 2. 性能优化

- Provider 节点摘要解析改为按数组批量解码，减少逐节点反射和重复扫描；保持原有严格校验（顶层未知/重复字段、节点重复键、类型与标签校验）。
- `catalog.Scan` 多分组节点读取改为最多 4 路并发（受 `GOMAXPROCS` 限制），保持结果顺序与确定性错误；单组与关闭节点扫描路径不变。
- `displayServer` 改为无切片的索引裁剪，保持 IPv4/IPv6/域名脱敏结果不变。
- 配置 revision 由 `fmt.Sprintf("%x", ...)` 改为 `encoding/hex`，减少 HTTP 配置读取路径的格式化开销。

本机基准环境：Apple M1 / Go 1.27.0，同条件 `-benchmem -count=5`（取中位数）：

| 基准 | 改动前 | 改动后 | 变化 |
|---|---:|---:|---:|
| `ScanSummary/with-nodes`（40 组 × 250 节点） | 6.66 ms/op，52,720 allocs | 3.20 ms/op，22,858 allocs | 耗时约 **-52%（约 2.1×）**，分配次数 **-57%** |
| `ScanSummary/one-provider` | 0.85 ms/op，1,930 allocs | 0.74 ms/op，1,182 allocs | 耗时约 **-13%**，分配次数 **-39%** |
| `HTTPRead/ModuleSection` | 18.1 µs/op，56 allocs | 17.35 µs/op，55 allocs | 约 **-4%** |

Android arm64 `netproxyctl`（`-trimpath -pgo=auto -ldflags="-s -w -buildid="`）：15,073,538 → 15,008,002 字节（-64 KiB），且二进制中已无 `posthog` 字符串。

说明：以上是桌面环境 Go 层微基准，不代表真机端到端代理吞吐；网络转发性能主要取决于内核与 sing-box，本分支没有宣称也无法验证“端到端提升 100 倍”。真机上的耗电、吞吐、eBPF/TUN 稳定性仍需实际设备验证。

### 3. 兼容性与稳定性

- 开机等待不再强依赖 `resetprop`：`resetprop` 不存在或执行失败时，回退到 `/system/bin/getprop sys.boot_completed` 轮询，避免部分 KernelSU/APatch 环境服务阶段直接失败。
- 新增对应单元测试（缺失回退、非缺失错误传播、取消退出）。

## 验证

- `go test ./...`：959 项通过（21 个包）。
- `go vet ./...`：通过。
- `go test -race ./internal/catalog`：通过。
- `.github/scripts/*.test.mjs`：37 项通过。
- `tests/module_scripts_test.sh`：通过；`sh -n` 检查全部被改 Shell 脚本通过。
- `tests/module_packaging_test.sh` 新增防遥测回归断言（CI 在 Linux 上运行；本机 macOS 缺少 GNU `find -printf` 与 7z，未完整执行）。
- 尚未在真实 Android 设备上验证 eBPF/TUN 启动、分应用代理与共享网络；相关改动不影响代理数据面，但首次真机使用仍建议先备份并优先使用 TUN 后端。

## 构建

原生组件与模块（需 Go 1.27、Node 24；模块压缩需 7z）：

```sh
cd src/native/netproxy
go test ./...
CGO_ENABLED=0 GOOS=android GOARCH=arm64 go build -trimpath -pgo=auto \
  -ldflags="-s -w -buildid=" -o ../../module/bin/netproxyctl ./cmd/netproxyctl
```

上游的 Release/签名 APK 工作流需要配置 `ANDROID_KEYSTORE_BASE64` 等 GitHub Secrets 及上游签名证书；个人分支未配置这些密钥时不会产出签名管理器 APK。

## 与上游同步

```sh
git fetch upstream
git merge upstream/main
```

合入时保持 `internal/telemetry` 已移除、CI 中无 PostHog 注入，并重跑 `go test ./...`。
