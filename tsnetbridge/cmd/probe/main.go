package main

import (
	"flag"
	"fmt"
	"io"
	"net"
	"os"
	"os/signal"
	"strconv"
	"strings"
	"syscall"
	"time"

	"keycode/tsnetbridge"
)

// 宿主机上的命令行原型：验证 tsnet 连接与 SOCKS5 代理。
func main() {
	dir := flag.String("state", "/tmp/keycode-tsnet", "tsnet 状态目录")
	host := flag.String("host", "keycode-phone", "节点名")
	auth := flag.String("authkey", os.Getenv("TS_AUTHKEY"), "预授权 key（可留空走交互登录）")
	target := flag.String("probe", "100.120.121.32:3888", "授权后用它验证连通性")
	port := flag.Int("port", 0, "仅启动某端口上的代理（占位）")
	flag.Parse()
	_ = port

	url, err := tsnetbridge.Start(*dir, *host, *auth)
	if err != nil {
		fmt.Println("start error:", err)
		os.Exit(1)
	}
	if url != "" {
		fmt.Println("需要授权，请在浏览器打开：")
		fmt.Println(url)
		for i := 0; i < 150; i++ {
			time.Sleep(2 * time.Second)
			if tsnetbridge.Status() == "running" {
				break
			}
		}
	}
	fmt.Println("status:", tsnetbridge.Status(), "address:", tsnetbridge.Address())
	if tsnetbridge.Status() != "running" {
		fmt.Println("未就绪，退出")
		return
	}
	p, err := tsnetbridge.StartProxy()
	if err != nil {
		fmt.Println("proxy error:", err)
		os.Exit(1)
	}
	fmt.Printf("SOCKS5 代理已就绪: 127.0.0.1:%d\n", p)
	fmt.Println("预热中，等待数据通路建立…")
	for i := 1; i <= 12; i++ {
		time.Sleep(5 * time.Second)
		fmt.Printf("  第 %d 次探测 %s /health\n", i, *target)
		if resp, err := httpCheck(p, *target); err == nil {
			fmt.Println("  响应:", strings.ReplaceAll(resp, "\r\n", " | ")[:200])
			break
		}
	}
	fmt.Println("代理保持中，Ctrl-C 退出…")
	ch := make(chan os.Signal, 1)
	signal.Notify(ch, os.Interrupt, syscall.SIGTERM)
	<-ch
	tsnetbridge.Stop()
	fmt.Println("已停止并保存状态")
}

// httpCheck 通过本地 SOCKS5 代理访问目标 /health。
func httpCheck(port int, target string) (string, error) {
	c, err := socks5Dial(fmt.Sprintf("127.0.0.1:%d", port), target)
	if err != nil {
		return "", err
	}
	defer c.Close()
	_, _ = fmt.Fprintf(c, "GET /health HTTP/1.1\r\nHost: %s\r\nConnection: close\r\n\r\n", target[:strings.Index(target, ":")])
	buf := make([]byte, 512)
	n, err := c.Read(buf)
	if err != nil {
		return "", err
	}
	return string(buf[:n]), nil
}

// socks5Dial 走本地 SOCKS5 代理（无认证）连到 target（host:port）。
func socks5Dial(proxyAddr, target string) (net.Conn, error) {
	c, err := net.DialTimeout("tcp", proxyAddr, 5*time.Second)
	if err != nil {
		return nil, err
	}
	host, portStr, err := net.SplitHostPort(target)
	if err != nil {
		c.Close()
		return nil, err
	}
	portNum, err := strconv.Atoi(portStr)
	if err != nil {
		c.Close()
		return nil, err
	}
	// 握手：仅支持无认证
	if _, err := c.Write([]byte{0x05, 0x01, 0x00}); err != nil {
		c.Close()
		return nil, err
	}
	reply := make([]byte, 2)
	if _, err := io.ReadFull(c, reply); err != nil || reply[0] != 0x05 || reply[1] != 0x00 {
		c.Close()
		return nil, fmt.Errorf("socks 握手失败")
	}
	// 请求：CONNECT + 域名/IPv4
	req := []byte{0x05, 0x01, 0x00}
	if ip := net.ParseIP(host); ip != nil && ip.To4() != nil {
		req = append(req, 0x01)
		req = append(req, ip.To4()...)
	} else {
		req = append(req, 0x03, byte(len(host)))
		req = append(req, []byte(host)...)
	}
	req = append(req, byte(portNum>>8), byte(portNum))
	if _, err := c.Write(req); err != nil {
		c.Close()
		return nil, err
	}
	head := make([]byte, 4)
	if _, err := io.ReadFull(c, head); err != nil || head[1] != 0x00 {
		c.Close()
		return nil, fmt.Errorf("socks CONNECT 被拒绝")
	}
	switch head[3] {
	case 0x01:
		_, _ = io.ReadFull(c, make([]byte, 4+2))
	case 0x04:
		_, _ = io.ReadFull(c, make([]byte, 16+2))
	case 0x03:
		l := make([]byte, 1)
		if _, err := io.ReadFull(c, l); err != nil {
			c.Close()
			return nil, err
		}
		_, _ = io.ReadFull(c, make([]byte, int(l[0])+2))
	}
	return c, nil
}
