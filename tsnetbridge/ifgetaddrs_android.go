//go:build android && cgo

// Android 11+ 禁止应用进程 bind NETLINK_ROUTE，Go 的 net.Interfaces() 会直接
// `netlinkrib: permission denied`，tsnet 启动时读接口表就会失败。
// 这里改用 libc 的 getifaddrs(3) 实现 netmon.InterfaceGetter（Java 的
// NetworkInterface 走的也是这条路），注册后 tsnet 不再碰 netlink。
package tsnetbridge

/*
#include <ifaddrs.h>
#include <net/if.h>
#include <netinet/in.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <unistd.h>

static int kc_getifaddrs(void **out) {
	return getifaddrs((struct ifaddrs **)out);
}

static void kc_freeifaddrs(void *p) {
	freeifaddrs((struct ifaddrs *)p);
}

static struct ifaddrs *kc_next(struct ifaddrs *a) { return a->ifa_next; }
static const char *kc_name(struct ifaddrs *a) { return a->ifa_name; }
static unsigned int kc_flags(struct ifaddrs *a) { return a->ifa_flags; }
static int kc_family(struct ifaddrs *a) { return a->ifa_addr ? a->ifa_addr->sa_family : -1; }

static int kc_addr_len(struct ifaddrs *a) {
	if (!a->ifa_addr) return 0;
	if (a->ifa_addr->sa_family == AF_INET) return 4;
	if (a->ifa_addr->sa_family == AF_INET6) return 16;
	return 0;
}

static void kc_addr_bytes(struct ifaddrs *a, unsigned char *dst) {
	if (!a->ifa_addr) return;
	if (a->ifa_addr->sa_family == AF_INET) {
		struct sockaddr_in *s = (struct sockaddr_in *)a->ifa_addr;
		memcpy(dst, &s->sin_addr, 4);
	} else if (a->ifa_addr->sa_family == AF_INET6) {
		struct sockaddr_in6 *s = (struct sockaddr_in6 *)a->ifa_addr;
		memcpy(dst, &s->sin6_addr, 16);
	}
}

static int kc_prefix_len(struct ifaddrs *a) {
	if (!a->ifa_netmask) return 0;
	int bits = 0;
	if (a->ifa_netmask->sa_family == AF_INET) {
		unsigned int m = ((struct sockaddr_in *)a->ifa_netmask)->sin_addr.s_addr;
		for (int i = 0; i < 32; i++) if (m & (1u << i)) bits++;
	} else if (a->ifa_netmask->sa_family == AF_INET6) {
		unsigned char *m = ((struct sockaddr_in6 *)a->ifa_netmask)->sin6_addr.s6_addr;
		for (int i = 0; i < 16; i++) for (int b = 0; b < 8; b++) if (m[i] & (1 << b)) bits++;
	}
	return bits;
}

static int kc_mtu(const char *name) {
	int fd = socket(AF_INET, SOCK_DGRAM, 0);
	if (fd < 0) return 0;
	struct ifreq ifr;
	memset(&ifr, 0, sizeof(ifr));
	strncpy(ifr.ifr_name, name, IFNAMSIZ - 1);
	int mtu = 0;
	if (ioctl(fd, SIOCGIFMTU, &ifr) == 0) mtu = ifr.ifr_mtu;
	close(fd);
	return mtu;
}

static unsigned int kc_if_index(const char *name) { return if_nametoindex(name); }
*/
import "C"

import (
	"fmt"
	"net"
	"unsafe"

	"tailscale.com/net/netmon"
)

// registerAndroidInterfaceGetter 让 tsnet 用 getifaddrs 而不是 netlink 读接口表。
func init() {
	netmon.RegisterInterfaceGetter(androidInterfaces)
}

func androidInterfaces() ([]netmon.Interface, error) {
	var list unsafe.Pointer
	if rc := C.kc_getifaddrs(&list); rc != 0 {
		return nil, fmt.Errorf("getifaddrs 失败: %d", int(rc))
	}
	defer C.kc_freeifaddrs(list)

	type acc struct {
		ifi   *net.Interface
		addrs []net.Addr
	}
	order := make([]string, 0, 8)
	byName := make(map[string]*acc)

	for a := (*C.struct_ifaddrs)(list); a != nil; a = C.kc_next(a) {
		name := C.GoString(C.kc_name(a))
		if name == "" {
			continue
		}
		entry, ok := byName[name]
		if !ok {
			cName := C.CString(name)
			mtu := int(C.kc_mtu(cName))
			ifIndex := int(C.kc_if_index(cName))
			C.free(unsafe.Pointer(cName))
			if mtu <= 0 {
				mtu = 1500
			}
			entry = &acc{
				ifi: &net.Interface{
					Name:  name,
					Index: ifIndex,
					MTU:   mtu,
					Flags: net.Flags(C.kc_flags(a)),
				},
			}
			byName[name] = entry
			order = append(order, name)
		}
		n := int(C.kc_addr_len(a))
		if n == 0 {
			continue
		}
		var raw [16]byte
		C.kc_addr_bytes(a, (*C.uchar)(unsafe.Pointer(&raw[0])))
		ip := make(net.IP, n)
		copy(ip, raw[:n])
		family := int(C.kc_family(a))
		if family == int(C.AF_INET) {
			entry.addrs = append(entry.addrs, &net.IPNet{IP: ip, Mask: net.CIDRMask(int(C.kc_prefix_len(a)), 32)})
		} else if family == int(C.AF_INET6) {
			entry.addrs = append(entry.addrs, &net.IPNet{IP: ip, Mask: net.CIDRMask(int(C.kc_prefix_len(a)), 128)})
		}
	}

	out := make([]netmon.Interface, 0, len(order))
	for _, name := range order {
		entry := byName[name]
		if entry.ifi.Flags == 0 {
			entry.ifi.Flags = net.FlagUp
		}
		// AltAddrs 非空时 netmon 不会再调 iface.Addrs()（那会回到 netlink）。
		addrs := entry.addrs
		if addrs == nil {
			addrs = []net.Addr{}
		}
		out = append(out, netmon.Interface{Interface: entry.ifi, AltAddrs: addrs})
	}
	return out, nil
}
