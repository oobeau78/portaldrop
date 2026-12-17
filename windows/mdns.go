package main

import (
	"bytes"
	"context"
	"encoding/binary"
	"net"
	"strings"
	"time"
)

// Lightweight zero-dependency RFC 6762 / RFC 6763 mDNS responder for `_portaldrop._tcp.local.`
// Enables Android Free & Pro clients to discover Windows PCs over local Wi-Fi automatically.

const (
	mdnsGroupIPv4 = "224.0.0.251:5353"
	dnsTypeA      = 1
	dnsTypePTR    = 12
	dnsTypeTXT    = 16
	dnsTypeSRV    = 33
	dnsTypeANY    = 255
	dnsClassIN    = 1
)

func detectPrimaryLANIPv4() net.IP {
	// Fast UDP dial (no packets sent) discovers the OS routing table's preferred outbound LAN IPv4
	conn, err := net.Dial("udp4", "1.1.1.1:80")
	if err == nil {
		defer conn.Close()
		if udpAddr, ok := conn.LocalAddr().(*net.UDPAddr); ok {
			if ip4 := udpAddr.IP.To4(); ip4 != nil && !ip4.IsLoopback() {
				return ip4
			}
		}
	}
	ifaces, err := net.Interfaces()
	if err != nil {
		return nil
	}
	for _, iface := range ifaces {
		if iface.Flags&net.FlagUp == 0 || iface.Flags&net.FlagLoopback != 0 {
			continue
		}
		addrs, err := iface.Addrs()
		if err != nil {
			continue
		}
		for _, addr := range addrs {
			if ipNet, ok := addr.(*net.IPNet); ok {
				if ip4 := ipNet.IP.To4(); ip4 != nil && !ip4.IsLoopback() && !ip4.IsLinkLocalUnicast() {
					return ip4
				}
			}
		}
	}
	return nil
}

func sanitizeDNSLabel(raw string) string {
	var b strings.Builder
	for _, r := range raw {
		switch {
		case (r >= 'a' && r <= 'z') || (r >= 'A' && r <= 'Z') || (r >= '0' && r <= '9') || r == '-':
			b.WriteRune(r)
		case r == ' ' || r == '_':
			b.WriteByte('-')
		}
		if b.Len() >= 48 {
			break
		}
	}
	out := strings.Trim(b.String(), "-")
	if out == "" {
		return "portaldrop-pc"
	}
	return out
}

func encodeDNSName(fqdn string) []byte {
	trimmed := strings.TrimSuffix(fqdn, ".")
	parts := strings.Split(trimmed, ".")
	var buf bytes.Buffer
	for _, p := range parts {
		if len(p) == 0 {
			continue
		}
		if len(p) > 63 {
			p = p[:63]
		}
		buf.WriteByte(byte(len(p)))
		buf.WriteString(p)
	}
	buf.WriteByte(0)
	return buf.Bytes()
}

func buildMDNSAnnouncement(macName, pairHash string, ip4 net.IP, port uint16) []byte {
	ip4 = ip4.To4()
	if ip4 == nil {
		return nil
	}
	label := sanitizeDNSLabel(macName)
	serviceName := "_portaldrop._tcp.local."
	instanceName := label + "-" + pairHash[:6] + "._portaldrop._tcp.local."
	hostName := label + ".local."

	var pkt bytes.Buffer
	// DNS Header: ID=0, Flags=0x8400 (QR=1, AA=1), QDCOUNT=0, ANCOUNT=4, NSCOUNT=0, ARCOUNT=0
	header := [12]byte{0x00, 0x00, 0x84, 0x00, 0x00, 0x00, 0x00, 0x04, 0x00, 0x00, 0x00, 0x00}
	pkt.Write(header[:])

	writeRR := func(name string, rrType uint16, cacheFlush bool, ttl uint32, rdata []byte) {
		pkt.Write(encodeDNSName(name))
		var meta [10]byte
		binary.BigEndian.PutUint16(meta[0:2], rrType)
		cls := uint16(dnsClassIN)
		if cacheFlush {
			cls |= 0x8000
		}
		binary.BigEndian.PutUint16(meta[2:4], cls)
		binary.BigEndian.PutUint32(meta[4:8], ttl)
		binary.BigEndian.PutUint16(meta[8:10], uint16(len(rdata)))
		pkt.Write(meta[:])
		pkt.Write(rdata)
	}

	// 1. PTR: _portaldrop._tcp.local. -> <instance>._portaldrop._tcp.local.
	writeRR(serviceName, dnsTypePTR, false, 120, encodeDNSName(instanceName))

	// 2. SRV: <instance> -> priority=0, weight=0, port, target=hostName
	var srv bytes.Buffer
	var srvHead [6]byte
	binary.BigEndian.PutUint16(srvHead[0:2], 0)
	binary.BigEndian.PutUint16(srvHead[2:4], 0)
	binary.BigEndian.PutUint16(srvHead[4:6], port)
	srv.Write(srvHead[:])
	srv.Write(encodeDNSName(hostName))
	writeRR(instanceName, dnsTypeSRV, true, 120, srv.Bytes())

	// 3. TXT: pairHash=..., macName=..., v=1
	var txt bytes.Buffer
	writeKV := func(kv string) {
		if len(kv) > 255 {
			kv = kv[:255]
		}
		txt.WriteByte(byte(len(kv)))
		txt.WriteString(kv)
	}
	writeKV("pairHash=" + pairHash)
	writeKV("macName=" + macName)
	writeKV("v=1")
	writeRR(instanceName, dnsTypeTXT, true, 120, txt.Bytes())

	// 4. A: <host>.local. -> IPv4
	writeRR(hostName, dnsTypeA, true, 120, []byte(ip4))

	return pkt.Bytes()
}

func packetMentionsPortalDrop(pkt []byte) bool {
	if len(pkt) < 12 {
		return false
	}
	// QR bit must be 0 (query)
	if pkt[2]&0x80 != 0 {
		return false
	}
	lower := bytes.ToLower(pkt[12:])
	return bytes.Contains(lower, []byte("_portaldrop"))
}

func startMDNSAdvertiser(ctx context.Context, macName, pairHash string, port uint16) {
	groupAddr, err := net.ResolveUDPAddr("udp4", mdnsGroupIPv4)
	if err != nil {
		return
	}

	var primaryIface *net.Interface
	ifaces, _ := net.Interfaces()
	for i := range ifaces {
		iface := &ifaces[i]
		if iface.Flags&net.FlagUp != 0 && iface.Flags&net.FlagLoopback == 0 && iface.Flags&net.FlagMulticast != 0 {
			addrs, _ := iface.Addrs()
			for _, a := range addrs {
				if ipNet, ok := a.(*net.IPNet); ok && ipNet.IP.To4() != nil {
					primaryIface = iface
					break
				}
			}
		}
		if primaryIface != nil {
			break
		}
	}

	conn, err := net.ListenMulticastUDP("udp4", primaryIface, groupAddr)
	if err != nil {
		return
	}

	go func() {
		<-ctx.Done()
		_ = conn.Close()
	}()

	sendAnnouncement := func() {
		ip4 := detectPrimaryLANIPv4()
		if ip4 == nil {
			return
		}
		pkt := buildMDNSAnnouncement(macName, pairHash, ip4, port)
		if len(pkt) > 0 {
			_, _ = conn.WriteToUDP(pkt, groupAddr)
		}
	}

	// Initial unsolicited mDNS announcements + periodic refresh
	go func() {
		sendAnnouncement()
		time.Sleep(1 * time.Second)
		sendAnnouncement()

		ticker := time.NewTicker(45 * time.Second)
		defer ticker.Stop()
		for {
			select {
			case <-ctx.Done():
				return
			case <-ticker.C:
				sendAnnouncement()
			}
		}
	}()

	// Respond immediately whenever Android NsdManager queries `_portaldrop._tcp.local.`
	go func() {
		buf := make([]byte, 2048)
		for {
			n, _, err := conn.ReadFromUDP(buf)
			if err != nil {
				return
			}
			if packetMentionsPortalDrop(buf[:n]) {
				sendAnnouncement()
			}
		}
	}()
}
