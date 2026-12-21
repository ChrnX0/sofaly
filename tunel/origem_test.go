package main

import (
	"errors"
	"net"
	"testing"

	"tailscale.com/ipn/ipnstate"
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

func TestNomeDoHost(t *testing.T) {
	ok := &ipnstate.Status{Self: &ipnstate.PeerStatus{DNSName: "sofaly-sala.tail1234.ts.net."}}
	if got, err := nomeDoHost(ok, nil); err != nil || got != "sofaly-sala.tail1234.ts.net" {
		t.Fatalf("nome válido: %q, %v", got, err)
	}
	// Cada um destes já saía como "NOME " vazio; agora tem de ser falha.
	casos := map[string]struct {
		st  *ipnstate.Status
		err error
	}{
		"erro do Tailscale": {ok, errors.New("socket fechado")},
		"estado nulo":       {nil, nil},
		"sem o próprio nó":  {&ipnstate.Status{}, nil},
		"nome ainda vazio":  {&ipnstate.Status{Self: &ipnstate.PeerStatus{DNSName: ""}}, nil},
		"só o ponto final":  {&ipnstate.Status{Self: &ipnstate.PeerStatus{DNSName: "."}}, nil},
	}
	for nome, c := range casos {
		if got, err := nomeDoHost(c.st, c.err); err == nil || got != "" {
			t.Errorf("%s: esperava falha, veio %q, %v", nome, got, err)
		}
	}
}
