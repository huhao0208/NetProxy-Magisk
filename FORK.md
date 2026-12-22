# 个人分支说明（huhao0208/NetProxy-Magisk）

本分支基于上游 [Fanju6/NetProxy-Magisk](https://github.com/Fanju6/NetProxy-Magisk) 的 `main` 维护，目标是隐私优先、可验证的性能改进和更宽的 Root 环境兼容性。

## 变更

### 1. 完全移除遥测与残留清理

- 删除 `internal/telemetry` 包及 Worker 中的统计协程、`RecordActivity`/`RecordStart` 调用和 Android ID 查询。
- 删除 CI/构建脚本中的 PostHog Project Token、Ingestion Host 注入与相关校验，并移除文档站中的第三方 PostHog 嵌入仪表盘；模块与文档均不再连接任何第三方分析服务。
- 保留数据覆盖升级（`customize.sh` `preserve`）时自动清理历史残留的 `config/telemetry` 目录，同时保留诊断包对 `config/telemetry/state.json` 的排除保护；模块卸载时同步清理 `/dev/netproxy` 运行态目录。
- 保留数据升级时自动把旧版默认远程规则的两处 `path` 迁移为 `initial_path`（仅匹配 `./rules/remote/Ads_AWAvenue.json` 与 `./rules/remote/{tag}.srs`），避免替换内置规则后旧缓存哈希失效而联网下载；无可用节点时下载走 `Proxy -> block` 会导致 `operation not permitted` 启动失败。
- 模块管理器操作按钮失败时保留简要结论并展示 `netproxyctl` 的脱敏错误输出，便于直接定位配置或核心启动失败。
- 旧版配置保留 `geosite/category-ads-all` DNS 广告拒绝时，升级迁移与运行时副本会自动补齐 `no_drop: true`，避免高频广告查询触发 sing-box 静默丢包保护；Android 路由规则编辑器同步支持独立设置域名 DNS 与识别该字段。
- 重构默认 `singbox/config.json` 与 `inbound/inbound.json`（稳健优先、防断流、防误杀）：节点域名解析独立使用纯 UDP `dns-resolver` 防 DoH 死锁，直连 DNS 提供 DoH + UDP 兜底并将 `dns.final` 设为 `dns-direct`，内网后缀走 `dns-local`，关闭 `optimistic` 过期缓存；默认路由仅启用轻量 `Ads_AWAvenue` 去广告并对海外代理流量拦截 QUIC 自动回退 TCP；默认入站 `root_policy` 设为 `exclude`，TUN 默认纯 IPv4、`mtu: 1400`、`udp_timeout: "5m"` 并排除内网与组播网段。
- 新增打包测试与热升级测试守卫，防止 PostHog 依赖、遥测包或旧遥测目录残留回归。

### 2. 性能优化与 Root 安卓运行期减负

- 常驻 Go Worker 内存与线程预算收敛：Android 端自动迁入 `/sys/fs/cgroup/cgroup.procs` 根组防 Freezer 冻结，同时将默认 `GOMAXPROCS` 收敛为 `2`、`GOGC=50`、软内存上限 `GOMEMLIMIT=20 MiB`（原 64 MiB），并在开机首轮与订阅更新完成后进入长休眠前主动调用 `debug.FreeOSMemory()`（`MADV_DONTNEED`）归还空闲物理页。
- 修复 SSE 无客户端时的快照常驻泄漏：客户端全部断开后立即清空 `eventHub.latest` 与 `Server.events` 引用并触发节流物理页回收，消除数百 KB 至数 MB 策略组 JSON 快照的长期驻留；Service API 实时流引入 4 KiB 缓冲读取与 64 KiB 帧缓冲复用。
- 零分配 `/proc/stat` 与进程 CPU 采样：使用栈上固定缓冲直接按字节解析顶部连续 `cpu*` 行并在遇到 `intr` 中断矩阵前立即终止，彻底消除每秒实时状态下对 800+ 中断号大行的 `strings.Fields` 堆分配。
- 订阅转换峰值内存消减：明文 URI 订阅利用 Base64 字符集不含 `:` 的性质 $O(1)$ 短路跳过全文压缩与 4 轮无效解码；Base64 订阅按特征单次判定编码器并用 `SplitSeq` 流式逐行解析；转换完成后立即释放原始 HTTP 响应体（最大 20 MiB）与 Clash 首轮诊断切片。
- Android `/proc` 进程检查快路径与 Netlink 待机过滤：优先按 `service.json` 记录 PID 执行单次 `readlink` $O(1)$ 校验（兜底采用无排序 `Readdirnames(-1)`）；后台 netlink 忽略非默认路由、`tun`/`lo` 虚拟链路及链路本地地址刷新，策略路由评估按 `rule.Table` 去重。
- Provider 与 Catalog 热路径：流式 `jsontext.Decoder` 池化复用、常见协议静态驻留、域名跳过 `net.ParseIP`、`ProgressDir` 单次 `ReadDir` 预扫、HTTP API 零 map 分配 Query 校验与 64 KiB 响应缓冲池化、日志脱敏特征守卫。
- Android 管理器端减负：离开仪表盘标签页或进入子页时立即停止 1 秒流量/运行时间轮询；分应用列表图标按 `40.dp` 渲染尺寸在解码期 `inSampleSize` 降采样至 128px 量级，缓存上限由 8 MiB 收敛至 4 MiB。

本机基准环境：Apple M1 / Go 1.27.0，同条件 `-benchmem` 实测：

| 基准 | 原实现 / 上游基线 | 当前版本 | 实测变化 |
|---|---:|---:|---:|
| `SubDecodePlain500`（500 节点明文订阅预判） | 108,632 ns/op，180,224 B，5 allocs | **2.83 ns/op，0 B，0 allocs** | 速度提升 **约 38,385×**，分配 **-100%** |
| `ParseCPUTicks`（8 核 Android `/proc/stat` + 进程 stat） | 8,684 ns/op，21,056 B，18 allocs | **386.5 ns/op，0 B，0 allocs** | 速度提升 **约 22.5×**，堆分配 **-100%** |
| `SubDecodeBase64Std500`（500 节点标准 Base64 解码） | 174,412 ns/op，245,768 B，6 allocs | **101,877 ns/op，98,304 B，2 allocs** | 耗时 **-42%（1.71×）**，内存 **-60%** |
| `ScanSummary/with-nodes`（40 组 × 250 节点） | 6.66 ms/op，52,720 allocs | **2.62 ms/op，11,294 allocs** | 耗时 **-61%（2.54×）**，分配次数 **-79%** |
| `ScanSummary/one-provider` | 0.85 ms/op，1,930 allocs | **0.82 ms/op，777 allocs** | 分配次数 **-60%**，内存 **-16%** |
| `HTTPRead/ModuleSection` | 18.1 µs/op，56 allocs | **19.41 µs/op，3,828 B，45 allocs** | 分配次数 **-20%**，单次内存 **-24%** |

Android arm64 `netproxyctl`（`-trimpath -pgo=auto -ldflags="-s -w -buildid="`）：约 14.3 MiB，二进制中已无 `posthog` 字符串。

说明：以上是桌面环境 Go 层微基准，不代表真机端到端代理吞吐；网络转发性能主要取决于内核与 sing-box，本分支没有宣称也无法验证“端到端提升 100 倍”。真机上的耗电、吞吐、eBPF/TUN 稳定性仍需实际设备验证。

### 3. 兼容性与稳定性

- 开机等待不再强依赖 `resetprop`：`resetprop` 不存在或执行失败时，回退到 `/system/bin/getprop sys.boot_completed` 轮询，避免部分 KernelSU/APatch 环境服务阶段直接失败。
- 新增对应单元测试（缺失回退、非缺失错误传播、取消退出）。
- 内置 `sing-box` 补充 `with_dhcp`、`with_wireguard`、`with_acme` 与 `with_naive_outbound`，并保留原有代理能力与 `with_ebpf`；订阅中的 Naive h2/h3 节点不再因为内核缺少该出站而启动失败，同时避免引入 OpenVPN/OpenConnect 等低频能力造成约 19 MiB 的体积膨胀。
- Android 端 `with_naive_outbound` 需要 CGO 与 Android NDK，因此内核改为使用 NDK r28 构建；每周资源更新工作流会同步配置 NDK、校验 `with_naive_outbound` 标签，并在宿主机重新生成兼容 Schema。
- Android 管理器与平台辅助 Dex（`bin/android-platform.dex`）统一使用本分支专属签名密钥从当前 `src/android` 源码实时编译签名，彻底禁用回退拉取上游旧版 Release APK，避免前后端接口或路由契约升级时出现版本错位。
- `main` 分支构建成功后自动更新 `fork-latest` Release，提供固定名称的模块包 `NetProxy-Magisk.zip`、本分支源码构建并签名的 `NetProxy.apk`、在线更新清单 `update.json` 和版本化模块包。
- 管理器关于页、KernelSU 元数据、README、用户文档和 CI 当前入口均已切到本分支；停用上游 `NetProxy-Releases` 分发与 Telegram 通知，仅通过本仓库 Release 发布 ZIP、APK 与 `update.json`。GPL 署名、`NOTICE`、Go module 路径与 Android 包名保持兼容不变。

### 4. 长期运行省电默认

- 默认 `log.level` 由 `info` 改为 `warn`，避免每个连接产生多条 `info` 日志持续写入 `logs/sing-box.log`；需要排查问题时可在管理器改回 `info` 或 `debug`。
- 默认 `route.find_process` 由 `true` 改为 `false`：默认配置没有进程规则，开启它会让 sing-box 在每个连接上执行 socket 诊断查询和进程路径/包名查询，仅用于连接日志展示。存在 `process_name`、`process_path`、`process_path_regex` 或 `package_name` 规则时，sing-box 会自动启用所需查询；Android 分应用分流由 eBPF/TUN 按 UID 执行，不依赖该选项。
- 默认 `Auto`（`urltest`）策略组显式配置 `"url": "https://www.gstatic.com/generate_204", "interval": "5m", "tolerance": 50, "idle_timeout": "30m", "interrupt_exist_connections": false`：兼顾失效节点切换速度与长连接稳定性，避免后台测速切换打断存量连接，同时闲置 30 分钟后自动休眠。
- 保留数据覆盖升级时，脚本会把旧默认的 `log.level: info`、`find_process: true` 与未自定义参数的默认 `Auto` 策略组自动迁移为上述省电默认；已经由用户自定义的配置保持原样。
- 同源 `sing-box` 主机实测（200 个本地 mixed 代理连接，含启动日志）：`info` + `find_process: true` 写入 804 行 / 106,730 字节（约每连接 4 行 / 534 字节）；`info` + `false` 为 604 行 / 81,710 字节；`warn` + `false` 为 0 行 / 0 字节。该结果只证明逐连接日志写盘被消除，不代表端到端代理吞吐或整机续航提升 100 倍。
- 长期运行的主要耗电仍是数据面（TUN/eBPF、加密协议、流量量与弱网重传）和屏幕/射频；控制面已无遥测、无定时轮询网络状态（使用 netlink 事件）、订阅默认 24 小时更新一次，规则集默认 24 小时更新一次。真机耗电、发热、待机电流仍需在 Android 设备上用系统电池统计实测，不能从主机基准外推。

## 验证

- `go test ./...`：959 项通过（21 个包）。
- `go vet ./...`：通过。
- `go test -race ./internal/catalog`：通过。
- `.github/scripts/*.test.mjs`：37 项通过。
- 新内核 `sing-box`：ARM64 ELF、`CGO_ENABLED=1`、包含 `with_naive_outbound`、`with_wireguard`、`with_dhcp`、`with_acme` 和 `with_ebpf`；旧版“naive outbound is not included in this build”占位错误已消失。
- 使用相同标签在宿主机执行 `sing-box check` 验证 Naive 出站配置：通过；同标签 Schema 生成：通过。
- `tests/runtime_catalog_test.sh`、`tests/module_scripts_test.sh`、`tests/customize_hot_update_test.sh`、`tests/module_packaging_test.sh`、`tests/release_notes_test.sh`：修复 `find -printf`、`sed -i`、`stat -c` 与步骤名断言后，在 macOS 本机与 Linux CI 下均可执行通过（macOS 未安装 `7z`/`7zz` 时跳过最终 ZIP/XZ 归档抽检，CI 强制执行）。
- 主机同源 `sing-box` 日志基准：`info` + `find_process: true` 每连接约 4 行 / 534 字节；省电默认 `warn` + `find_process: false` 为 0 行 / 0 字节（200 连接样本）。
- 尚未在真实 Android 设备上验证 eBPF/TUN 启动、分应用代理与共享网络；相关改动不影响代理数据面，但首次真机使用仍建议先备份并优先使用 TUN 后端。

## 下载与安装

- 模块包（Magisk / KernelSU / APatch 刷入）：`https://github.com/huhao0208/NetProxy-Magisk/releases/latest/download/NetProxy-Magisk.zip`
- 管理器 APK（可选，本分支源码签名构建）：`https://github.com/huhao0208/NetProxy-Magisk/releases/latest/download/NetProxy.apk`
- 自更新清单：`https://github.com/huhao0208/NetProxy-Magisk/releases/latest/download/update.json`
- 发布页：`https://github.com/huhao0208/NetProxy-Magisk/releases/tag/fork-latest`
- 手机端推荐下载页：`https://huhao0208.github.io/NetProxy-Magisk/download.html`

模块的 `updateJson` 指向本分支 `fork-latest` Release，构建完成后可在 KernelSU 管理器的模块更新入口直接下载本分支的模块包，不会回退到上游正式版。

GitHub Release 下载响应实际返回 `content-type: application/octet-stream`，而 KernelSU 的模块选择器按 `application/zip` 过滤；部分浏览器会把该类型原样写入 Android 下载库，于是 ZIP 呈灰色无法选中。推荐通过 Pages 下载页保存文件，该页面用 `application/zip` 构造 Blob 后再交给系统下载。若仍无法选择，可把文件移动到其他目录后重新选择、经 LocalSend / `adb push` 重新传入，或使用 Root 终端执行：

```sh
su -c 'ksud module install /sdcard/Download/NetProxy-Magisk.zip'
```

## 构建

原生组件与模块（需 Go 1.27、Node 24；模块压缩需 7z）：

```sh
cd src/native/netproxy
go test ./...
CGO_ENABLED=0 GOOS=android GOARCH=arm64 go build -trimpath -pgo=auto \
  -ldflags="-s -w -buildid=" -o ../../module/bin/netproxyctl ./cmd/netproxyctl
```

重新构建带 Naive 支持的 Android `sing-box`（需 Android NDK r28）：

```sh
git clone --depth=1 --branch v1.15.0-beta.1-reF1nd \
  https://github.com/reF1nd/sing-box.git /tmp/sing-box-source
cd /tmp/sing-box-source
TAGS='with_quic,with_dhcp,with_wireguard,with_utls,with_acme,with_clash_api,with_tailscale,with_naive_outbound,badlinkname,tfogo_checklinkname0,with_ebpf'
CGO_ENABLED=1 GOOS=android GOARCH=arm64 \
  CC="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/darwin-x86_64/bin/aarch64-linux-android23-clang" \
  CXX="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/darwin-x86_64/bin/aarch64-linux-android23-clang++" \
  go build -trimpath -tags "$TAGS" \
  -ldflags "-X 'github.com/sagernet/sing-box/constant.Version=v1.15.0-beta.1-reF1nd' \
    -X runtime.godebugDefault=multipathtcp=0,tlssha1=1 -checklinkname=0 -s -w -buildid=" \
  -o /path/to/NetProxy-Magisk/src/module/bin/sing-box ./cmd/sing-box
```

Linux 构建时将 NDK 工具链路径中的 `darwin-x86_64` 换成 `linux-x86_64`；新内核约 77 MiB（旧版约 65 MiB），主要增量来自静态链接的 Cronet/Naive 运行时。

CI 构建工作流强制要求配置本分支专属的 `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` 四个 Actions Secrets，确保模块内置的 `NetProxy.apk` 与 `android-platform.dex` 始终由本分支最新源码编译签名。若设备此前安装过上游签名的管理器，首次切换到本分支签名包前需先卸载旧版 NetProxy 管理器应用（卸载应用不会清除 `/data/adb/modules/netproxy` 中的节点、订阅与模块配置）。

## 与上游同步

仓库每周一 01:00（北京时间）运行 `.github/workflows/sync-upstream.yml` 检查上游 `Fanju6/NetProxy-Magisk` 的 `main`：

- 已包含上游最新提交时不产生变更。
- 可无冲突合并且通过分支契约校验时，自动创建 `sync/upstream-<短 SHA>` PR，不直接修改 `main`；PR 审阅合并后由 CI 重新构建和发布。
- 存在合并冲突或遥测、证书指纹、打包契约校验失败时，只把冲突文件与提交摘要写入 Actions 运行页面并标记失败，不回退分支定制。

需要立即检查时，可在 Actions 中手动运行该工作流，或使用 `dry_run` 只生成报告。人工合并：

```sh
git fetch upstream
git merge upstream/main
```

合入时保持 `internal/telemetry` 已移除、`Main.java` 中的 `MANAGER_CERTIFICATE_SHA256` 为本分支证书指纹、CI 中不回退拉取上游 APK 且无 PostHog 注入，并重跑 `go test ./...` 与 `sh tests/module_packaging_test.sh`。
