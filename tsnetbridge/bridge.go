// Package tsnetbridge 把 Tailscale（tsnet）嵌进 KeyCode App 进程。
//
// 供 gomobile bind 生成 AAR；宿主机调试用 cmd/probe。
//
// 用 tsnet（userspace netstack）把一个 Tailscale 节点嵌进 App 进程：
// 不创建 TUN、不改路由、不申请 VpnService，因此可以与其它 VPN 共存。
//
// 对 Kotlin 暴露的形态是一个 HTTP CONNECT 代理：Go 侧在 127.0.0.1 上监听，
// 每个 CONNECT 请求都通过 tsnet 的 Dial 走 tailnet，App 侧只要让 OkHttp 走这个代理即可。
//
// 同一个文件也可以直接 `go run .` 当命令行原型用（用于在宿主机上验证连通性）。
package tsnetbridge

import (
	"context"
	"errors"
	"fmt"
	"io"
	"log"
	"net"
	"os"
	"path/filepath"
	"strconv"
	"sync"
	"time"

	"tailscale.com/tsnet"
)

var (
	logMu    sync.Mutex
	logBuf   []string
	mu       sync.Mutex
	server   *tsnet.Server
	proxyLn  net.Listener
	proxyAt  string
	stateDir string
)

// Start 启动（或复用）嵌入的 tailnet 节点。
// 返回空串表示已登录；否则返回用户需要打开授权的登录 URL。
func Start(dir string, hostname string, authKey string) (string, error) {
	mu.Lock()
	defer mu.Unlock()
	if server != nil {
		return pollAuthURL(5 * time.Second), nil
	}
	if dir == "" {
		return "", errors.New("state dir 不能为空")
	}
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return "", err
	}
	// Android 没有 $HOME / TMPDIR，tailscale 的 logpolicy 找不到可写目录会直接 panic
	// （"no safe place found to store log state"）。把 App 私有目录伪装成 HOME 和临时目录。
	root := filepath.Dir(dir)
	tmpDir := filepath.Join(root, "tmp")
	if err := os.MkdirAll(tmpDir, 0o700); err != nil {
		return "", err
	}
	os.Setenv("HOME", root)
	os.Setenv("TMPDIR", tmpDir)
	stateDir = dir
	srv := &tsnet.Server{
		Dir:      dir,
		Hostname: hostname,
		AuthKey:  authKey,
		// 打到 stderr，gomobile 会把 Go 的 stderr 转发到 logcat（tag: GoLog），
		// 出问题时有据可查；正常运行时噪声不大。
		Logf:      func(format string, args ...any) { log.Printf("[tsnet] "+format, args...) },
		UserLogf:  func(format string, args ...any) { log.Printf("[tsnet-user] "+format, args...) },
		Ephemeral: false,
	}
	server = srv

	// 新节点通常几秒内进入 NeedsLogin；网络差时给到 30 秒，避免误判成"已登录"。
	return pollAuthURL(30 * time.Second), nil
}

// pollAuthURL 轮询节点状态，返回交互式登录 URL（已登录或超时则返回空串）。
func pollAuthURL(wait time.Duration) string {
	srv := server
	if srv == nil {
		return ""
	}
	lc, err := srv.LocalClient()
	if err != nil {
		appendLog("LocalClient error: " + err.Error())
		return ""
	}
	deadline := time.Now().Add(wait)
	for {
		st, err := lc.Status(context.Background())
		if err != nil {
			appendLog("Status error: " + err.Error())
		} else if st != nil {
			appendLog("state=" + st.BackendState + " auth=" + st.AuthURL + " ips=" + fmt.Sprint(st.TailscaleIPs))
			if st.AuthURL != "" {
				return st.AuthURL
			}
			if st.BackendState == "Running" {
				return ""
			}
		}
		if time.Now().After(deadline) {
			return ""
		}
		time.Sleep(500 * time.Millisecond)
	}
}

// appendLog 把 tsnet 的日志留在内存环里：gomobile 的 stderr 不会进 logcat，
// 出问题时 App 侧可以调 Logs() 取回来打日志或上报。
func appendLog(line string) {
	logMu.Lock()
	defer logMu.Unlock()
	logBuf = append(logBuf, line)
	if len(logBuf) > 400 {
		logBuf = logBuf[len(logBuf)-400:]
	}
}

// Logs 返回最近的 tsnet 日志（含错误原因），用于 App 侧排查。
//
//export Logs
func Logs() string {
	logMu.Lock()
	defer logMu.Unlock()
	out := ""
	for _, line := range logBuf {
		out += line + "\n"
	}
	return out
}

// AuthURL 返回当前挂起的交互式登录 URL（未处于需要登录状态时为空）。
func AuthURL() string {
	return pollAuthURL(0)
}

// Status 返回节点状态摘要：needs-login / starting / running / stopped。
func Status() string {
	mu.Lock()
	srv := server
	mu.Unlock()
	if srv == nil {
		return "stopped"
	}
	lc, err := srv.LocalClient()
	if err != nil {
		return "starting"
	}
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	st, err := lc.Status(ctx)
	if err != nil || st == nil {
		return "starting"
	}
	if st.AuthURL != "" {
		return "needs-login"
	}
	if st.BackendState == "Running" || len(st.TailscaleIPs) > 0 {
		return "running"
	}
	return "starting"
}

// Address 返回本节点在 tailnet 里的 IP（未就绪时为空）。
func Address() string {
	mu.Lock()
	srv := server
	mu.Unlock()
	if srv == nil {
		return ""
	}
	lc, err := srv.LocalClient()
	if err != nil {
		return ""
	}
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	st, err := lc.Status(ctx)
	if err != nil || st == nil || len(st.TailscaleIPs) == 0 {
		return ""
	}
	return st.TailscaleIPs[0].String()
}

// StartProxy 在 127.0.0.1 上起一个 SOCKS5 代理（无认证），返回端口号。
// 所有连接都会从 tailnet 内部发起；App 侧把 OkHttp 的 Proxy 指过来即可，
// HTTP / WebSocket / TLS 全部自然支持，不需要额外解析请求行。
func StartProxy() (int, error) {
	mu.Lock()
	defer mu.Unlock()
	if server == nil {
		return 0, errors.New("请先调用 Start")
	}
	if proxyLn != nil {
		_, port, _ := net.SplitHostPort(proxyAt)
		p, _ := strconv.Atoi(port)
		return p, nil
	}
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return 0, err
	}
	proxyLn = ln
	proxyAt = ln.Addr().String()
	go func() {
		for {
			conn, err := ln.Accept()
			if err != nil {
				return
			}
			go handleSocks(conn)
		}
	}()
	_, port, _ := net.SplitHostPort(proxyAt)
	p, _ := strconv.Atoi(port)
	return p, nil
}

// handleSocks 处理一条 SOCKS5 连接（仅支持 CONNECT，无认证）。
func handleSocks(client net.Conn) {
	defer client.Close()
	_ = client.SetDeadline(time.Now().Add(30 * time.Second))

	// 握手：VER NMETHODS METHODS...
	buf := make([]byte, 512)
	if _, err := io.ReadFull(client, buf[:2]); err != nil || buf[0] != 0x05 {
		return
	}
	n := int(buf[1])
	if _, err := io.ReadFull(client, buf[:n]); err != nil {
		return
	}
	if _, err := client.Write([]byte{0x05, 0x00}); err != nil {
		return
	}

	// 请求：VER CMD RSV ATYP ADDR PORT
	if _, err := io.ReadFull(client, buf[:4]); err != nil || buf[0] != 0x05 || buf[1] != 0x01 {
		return
	}
	var host string
	switch buf[3] {
	case 0x01: // IPv4
		if _, err := io.ReadFull(client, buf[:4]); err != nil {
			return
		}
		host = net.IP(buf[:4]).String()
	case 0x03: // 域名
		if _, err := io.ReadFull(client, buf[:1]); err != nil {
			return
		}
		l := int(buf[0])
		if _, err := io.ReadFull(client, buf[:l]); err != nil {
			return
		}
		host = string(buf[:l])
	case 0x04: // IPv6
		if _, err := io.ReadFull(client, buf[:16]); err != nil {
			return
		}
		host = net.IP(buf[:16]).String()
	default:
		return
	}
	if _, err := io.ReadFull(client, buf[:2]); err != nil {
		return
	}
	port := int(buf[0])<<8 | int(buf[1])
	target := net.JoinHostPort(host, strconv.Itoa(port))

	srv := server
	if srv == nil {
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	defer cancel()
	upstream, err := srv.Dial(ctx, "tcp", target)
	if err != nil {
		// 0x05 = connection refused
		_, _ = client.Write([]byte{0x05, 0x05, 0x00, 0x01, 0, 0, 0, 0, 0, 0})
		return
	}
	defer upstream.Close()

	// 成功回包：BND.ADDR 用 0.0.0.0，客户端不关心
	if _, err := client.Write([]byte{0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0}); err != nil {
		return
	}
	_ = client.SetDeadline(time.Time{})

	done := make(chan struct{}, 2)
	go func() { _, _ = io.Copy(upstream, client); done <- struct{}{} }()
	go func() { _, _ = io.Copy(client, upstream); done <- struct{}{} }()
	<-done
}

// Stop 关闭代理并离开 tailnet。
func Stop() {
	mu.Lock()
	defer mu.Unlock()
	if proxyLn != nil {
		_ = proxyLn.Close()
		proxyLn = nil
		proxyAt = ""
	}
	if server != nil {
		_ = server.Close()
		server = nil
	}
}
