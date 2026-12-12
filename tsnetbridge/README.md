# tsnetbridge — 内置 Tailscale（tsnet）

把 Tailscale 节点嵌进 KeyCode App 进程，**不申请 `VpnService`**：tsnet 用 userspace netstack
做全部收发，没有 TUN、不改系统路由、不占 Android 唯一的 VPN 槽，可以和别的 VPN 共存。

## 形态

```
KeyCode App (Kotlin)
 └─ tsnetbridge AAR (Go, gomobile bind)
     ├─ tsnet.Server{ Dir=filesDir/tsnet, Hostname=keycode-phone, AuthKey=... }
     └─ 127.0.0.1:<随机端口> 上的 SOCKS5 代理（无认证）
          └─ App 侧把 OkHttp 的 Proxy 指过来
```

为什么是 SOCKS5 而不是 HTTP 代理：OkHttp 对 `http://` 目标走绝对形式请求、对 `https/ws` 走 CONNECT，
两种语义都要处理；SOCKS5 只管字节流，HTTP / WebSocket / TLS 一律自然支持。

## 宿主机原型验证结果（2026-11-21）

| 项目 | 结果 |
|---|---|
| `GOOS=android GOARCH=arm64` 编译 | ✅ 纯 Go，去符号后 19MB |
| `gomobile bind -target=android/arm64` | ✅ AAR 15MB（`jni/arm64-v8a/libgojni.so` 30MB 未压缩） |
| 交互式登录（AuthURL） | ⚠️ 可用，但**发起登录的进程必须活着**到授权完成，否则节点密钥作废、登录态不落盘 |
| 预授权 key（`tskey-auth-...`） | ✅ 推荐路径，一次成功并落盘 |
| `tsnet.Dial → 100.120.121.32:3888/health` | ✅ 200 OK |
| SOCKS5 代理 → daemon | ✅ 200，约 17ms |
| 重启进程后恢复 | ✅ 从 `tailscaled.state` 直接 `running`，无需重新登录 |
| **数据通路预热** | ⚠️ 启动后需 30–60s 才建好直连路径；期间 `Dial` 会 `i/o timeout`，`Status()` 已经是 `running` |

结论：**状态 `running` ≠ 路径就绪**。App 侧必须做「首次探测成功才算连上」的重试逻辑，
不能拿 `status()` 当就绪信号。

## 构建（本地 / CI 同一条命令）

```bash
./build-android.sh      # 等价于下面这条，并校验 AAR 里的 libgojni.so 段对齐
gomobile bind -target=android/arm64 -androidapi 26 \
  -ldflags="-extldflags=-Wl,-z,max-page-size=16384" \
  -o ../android/app/libs/tsnetbridge.aar keycode/tsnetbridge
```

`-Wl,-z,max-page-size=16384` 不能省：Android 15+ / 16 KB 页设备（如 Android 16 的 Pixel）
要求 .so 的 LOAD 段 16 KB 对齐，gomobile 默认按 4 KB 链接，装上后会弹「应用兼容性」
警告，未来只支持 16 KB 的设备会直接拒绝加载。

## 用法（Kotlin）

```kotlin
val authUrl = Tsnetbridge.start(filesDir.resolve("tsnet").path, "keycode-phone", authKey)
if (authUrl.isNotEmpty()) { /* 让用户打开链接授权 */ }

// 路径就绪后
val port = Tsnetbridge.startProxy().toInt()
val client = OkHttpClient.Builder()
    .proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port)))
    .build()

// 退出时
Tsnetbridge.stop()
```

## 重新构建 AAR

```bash
cd tsnetbridge
go get -tool golang.org/x/mobile/cmd/gobind     # 首次
export ANDROID_HOME=/opt/android-sdk
export ANDROID_NDK_HOME=/opt/android-sdk/ndk/<版本>
gomobile bind -target=android/arm64 -androidapi 26 -o tsnetbridge.aar keycode/tsnetbridge
```

宿主机自测（不经过 Android）：

```bash
go run ./cmd/probe -state /tmp/keycode-tsnet -host keycode-phone -probe 100.120.121.32:3888
# 首次会打印 AuthURL；也可以 TS_AUTHKEY=tskey-auth-... 直接登录
```

## Android 上的两个坑（已解决）

1. **`netlinkrib: permission denied`** —— Android 11+ 禁止应用进程 bind `NETLINK_ROUTE`，
   Go 的 `net.Interfaces()` 直接失败，tsnet 读接口表就崩。解法：`netmon.RegisterInterfaceGetter`
   换成 libc 的 `getifaddrs(3)`（见 `ifgetaddrs_android.go`，Java 的 `NetworkInterface` 也是这条路）。
   上游 issue：tailscale/tailscale#17311。
2. **`panic: no safe place found to store log state`** —— Android 没有 `$HOME`/`TMPDIR`，
   tailscale 的 logpolicy 找不到可写目录就 panic。解法：启动前把 App 私有目录设成 `HOME`
   和 `TMPDIR`（`Start()` 里做，state 目录的父目录 + `tmp/`）。

## 已知限制

- **体积**：arm64 单 ABI 的 AAR 15MB（不入库：android/app/libs/.gitignore 已排除 aar 与 sources jar）。`libgojni.so` 未压缩 30MB，已用
  `packaging.jniLibs.useLegacyPackaging = true` 压缩打包 —— Release APK 从 34MB 降到 **18MB**，
  代价是安装时解压一次。若要再小，只能砍 tsnet 依赖或用 `-tags` 裁剪。
- **CI**：已接入 [`.github/workflows/build.yml`](../.github/workflows/build.yml)（每次构建由 Go + gomobile + NDK 现编 `tsnetbridge.aar`）。
- **登录态**：`tailscaled.state` 必须落在 App 私有目录；删掉等于重新登录。
- **后台**：长连接建议挂在既有 `AgentKeepAliveService` 前台通知下，否则进程被杀后要重新预热。
- **节点清理**：原型期间在 tailnet 里留下的节点（如 `keycode-phone`）需在管理后台手动删除。
