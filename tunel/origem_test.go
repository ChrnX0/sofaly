package main

import (
	"net"
	"testing"
)

type connFalsa struct {
	net.Conn
	de net.Addr
}

func (c connFalsa) RemoteAddr() net.Addr { return c.de }

func TestLinhaOrigem(t *testing.T) {
	v4 := &net.TCPAddr{IP: net.ParseIP("100.101.102.103"), Port: 51234}
	if got, want := linhaOrigem(connFalsa{de: v4}, "192.168.1.50:8080"), "PROXY TCP4 100.101.102.103 192.168.1.50 51234 8080\r\n"; got != want {
		t.Fatalf("v4: %q != %q", got, want)
	}
	v6 := &net.TCPAddr{IP: net.ParseIP("fd7a:115c:a1e0::1"), Port: 7}
	if got := linhaOrigem(connFalsa{de: v6}, "192.168.1.50:8080"); got != "PROXY TCP6 fd7a:115c:a1e0::1 192.168.1.50 7 8080\r\n" {
		t.Fatalf("v6: %q", got)
	}
	// Origem que não é IP:porta: nada é escrito (o túnel não repassa sem origem).
	if got := linhaOrigem(connFalsa{de: &net.UnixAddr{Name: "x", Net: "unix"}}, "192.168.1.50:8080"); got != "" {
		t.Fatalf("unix: %q", got)
	}
}
