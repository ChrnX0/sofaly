// Túnel da TV para a internet (opção E do estudo, 05/11/2026).
//
// Roda o Tailscale INTEIRO dentro deste programa (biblioteca tsnet: rede em "userspace", sem root e sem usar a vaga
// de VPN do Android, que é do AdGuard VPN) e publica, pelo Tailscale Funnel, um único endereço:
//
//	https://<nome>.<sua-rede>.ts.net  ->  http://127.0.0.1:<porta do MCP do launcher>
//
// Só isso: não abre o painel (:8080), não roteia mais nada, não aceita conexão da rede Tailscale (FunnelOnly).
// O launcher (TunelTailscale.kt) sobe este programa, lê a saída e o religa se cair.
//
// Variáveis de ambiente (vindas do launcher):
//
//	TUNEL_DIR      pasta do estado (chave do nó; fica nos dados do launcher)
//	TUNEL_NOME     nome do aparelho na rede Tailscale (ex.: sofaly-sala)
//	TUNEL_ALVO     para onde repassar (ex.: 127.0.0.1:8091)
//	TUNEL_DNS      servidor DNS para resolver o Tailscale (o Android não tem /etc/resolv.conf)
//	TS_AUTHKEY     chave de autenticação (opcional; sem ela o login é pelo QR code: linha LOGIN)
//	SSL_CERT_DIR   /system/etc/security/cacerts (os certificados do Android)
//	TUNEL_PAINEL   opcional (opção "rede Tailscale"): <IP da TV na rede de casa>:8080. Com ela, o painel abre também
//	               pelos aparelhos da conta Tailscale (http://<nome>:8080 e https://<nome>.ts.net:8443, só na rede
//	               Tailscale, nunca pelo Funnel)
//	               e a lista desses aparelhos sai na linha PARES.
//	TUNEL_ATALHOS  opcional (idem): "8096=nas:8096,..." abre 127.0.0.1:8096 NA TV e repassa, pela rede Tailscale, para
//	               a porta 8096 do aparelho "nas" da conta (app de mídia alcançando um servidor que está em outro lugar).
//	TUNEL_DIAG     opcional: pasta onde o adb pede um perfil de CPU do túnel (vigiarPedidoDePerfil, no fim do arquivo).
//
// Linhas que o launcher lê na saída (uma por linha, sempre com prefixo):
//
//	LOGIN <url>    falta entrar no Tailscale: a TV mostra esta URL como QR code (o celular abre e a pessoa entra)
//	ATIVAR <url>   falta ligar HTTPS/Funnel na conta: idem, QR code (a página do Tailscale liga com um clique)
//	CONTA <email>  a conta em que a TV entrou
//	NOME <host>    o Funnel está no ar em https://<host>
//	PARES <json>   (só com TUNEL_PAINEL) aparelhos da conta: [{"nome","so","online","ip"}], a cada minuto
//	ERRO <texto>   falhou (o launcher religa depois)
package main

import (
	"bufio"
	"context"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/http/httputil"
	"net/netip"
	"net/url"
	"os"
	"path/filepath"
	"runtime/pprof"
	"strconv"
	"strings"
	"sync/atomic"
	"time"

	"tailscale.com/client/local"
	// Android: sem netlink nem /proc/net para app comum; este pacote dá a lista de interfaces por outro caminho
	// (e DNS e certificados do Android). Sem ele: "netlinkrib: permission denied" (medido na Sala, 06/11/2026).
	_ "tailscale.com/feature/androidbin"
	// Saída pelo proxy do ambiente (HTTPS_PROXY = a ponte Java do launcher, PonteTunel.kt): sem isto o tsnet ignora o proxy.
	_ "tailscale.com/feature/useproxy"
	"tailscale.com/ipn/ipnstate"
	"tailscale.com/tailcfg"
	"tailscale.com/tsnet"
)

// gravarPid escreve o número do processo onde o launcher o procura para encerrar um túnel antigo.
func gravarPid(dir string, pid int) error {
	return os.WriteFile(filepath.Join(dir, "tunel.pid"), []byte(strconv.Itoa(pid)), 0o600)
}

// lerPonte lê o HTTPS_PROXY. Vazio = sem ponte (nil, nil). Valor que não é endereço com host é erro: antes o erro era
// engolido, a ponte sumia e o DNS e o TCP tentavam sair direto.
func lerPonte(valor string) (*url.URL, error) {
	if valor == "" {
		return nil, nil
	}
	u, err := url.Parse(valor)
	if err != nil {
		return nil, fmt.Errorf("HTTPS_PROXY inválido: %w", err)
	}
	if u.Host == "" {
		return nil, fmt.Errorf("HTTPS_PROXY sem endereço: %q", valor)
	}
	return u, nil
}

func main() {
	dir := os.Getenv("TUNEL_DIR")
	nome := os.Getenv("TUNEL_NOME")
	alvo := os.Getenv("TUNEL_ALVO")
	if dir == "" || nome == "" || alvo == "" {
		fmt.Println("ERRO faltam TUNEL_DIR, TUNEL_NOME ou TUNEL_ALVO")
		os.Exit(2)
	}
	// Só repassa para a própria TV: nada de usar o túnel para alcançar outro endereço.
	if !strings.HasPrefix(alvo, "127.0.0.1:") {
		fmt.Println("ERRO TUNEL_ALVO precisa ser 127.0.0.1:<porta>")
		os.Exit(2)
	}
	// O launcher lê este número para encerrar um túnel antigo que tenha sobrado (dois túneis com o mesmo estado brigam).
	// Sem o pid o launcher não acha um túnel velho para encerrar: avisa em vez de calar (não é fatal, o túnel sobe).
	if err := gravarPid(dir, os.Getpid()); err != nil {
		fmt.Println("AVISO sem gravar tunel.pid:", err)
	}

	// O Android não tem /etc/resolv.conf: sem isto o Go perguntaria a 127.0.0.1:53 e nada resolveria.
	// Com a ponte (HTTPS_PROXY), o DNS também vai por ela: o UDP direto deste processo não sai da TV, como o TCP
	// (medido na Sala, 06/11/2026: o túnel parava antes de usar o proxy). Quem resolve é o Java do launcher.
	dns := os.Getenv("TUNEL_DNS")
	if dns == "" {
		dns = "1.1.1.1"
	}
	ponte, err := lerPonte(os.Getenv("HTTPS_PROXY"))
	if err != nil {
		// Seguir sem a ponte mandaria o tráfego direto, que na TV não sai (medido na Sala, 06/11/2026): melhor parar com o motivo.
		fmt.Println("ERRO", err)
		os.Exit(2)
	}
	net.DefaultResolver = &net.Resolver{
		PreferGo: true,
		Dial: func(ctx context.Context, network, _ string) (net.Conn, error) {
			if ponte != nil && ponte.Host != "" {
				return dnsPelaPonte(ctx, ponte)
			}
			d := net.Dialer{Timeout: 5 * time.Second}
			return d.DialContext(ctx, network, net.JoinHostPort(dns, "53"))
		},
	}

	// As primeiras 120 linhas do log do tsnet vão para o logcat: sem isso não dá para ver onde parou. As "[v1]" (detalhe
	// interno: reconfig, MTU, peerapi...) ficam de fora: eram metade do que o túnel escrevia a cada partida e nunca
	// ajudaram a achar um problema (revisão do log da Sala, 12/11/2026). Erros e o login continuam passando.
	var linhasLog atomic.Int32
	logf := func(f string, a ...any) {
		linha := fmt.Sprintf(f, a...)
		if strings.Contains(linha, "[v1]") || strings.Contains(linha, "[v2]") {
			return
		}
		if linhasLog.Add(1) <= 120 {
			fmt.Println("LOG " + strings.ReplaceAll(linha, "\n", " "))
		}
	}

	s := &tsnet.Server{
		Dir:       dir,
		Hostname:  nome,
		AuthKey:   os.Getenv("TS_AUTHKEY"),
		Ephemeral: false,
		Logf:      logf,
	}
	defer s.Close()

	// Sem chave, o login é interativo: dá tempo de a pessoa pegar o celular.
	limite := 2 * time.Minute
	if s.AuthKey == "" {
		limite = 20 * time.Minute
	}
	ctx, cancelar := context.WithTimeout(context.Background(), limite)
	defer cancelar()
	if err := s.Start(); err != nil {
		fmt.Println("ERRO iniciar:", err)
		os.Exit(3)
	}
	lc, err := s.LocalClient()
	if err != nil {
		fmt.Println("ERRO iniciar:", err)
		os.Exit(3)
	}
	go mostrarLogin(ctx, lc)
	estado, err := s.Up(ctx)
	if err != nil {
		fmt.Println("ERRO login no Tailscale:", err)
		os.Exit(3)
	}
	if estado.Self != nil {
		if u, ok := estado.User[estado.Self.UserID]; ok && u.LoginName != "" {
			fmt.Println("CONTA", u.LoginName)
		}
	}

	// HTTPS e Funnel precisam estar ligados na conta. Conta nova: o Tailscale dá uma página que liga com um clique.
	if err := esperarFunnel(ctx, lc); err != nil {
		fmt.Println("ERRO Funnel:", err)
		os.Exit(4)
	}

	ln, err := s.ListenFunnel("tcp", ":443", tsnet.FunnelOnly())
	if err != nil {
		fmt.Println("ERRO Funnel (ligue HTTPS e Funnel no console do Tailscale):", err)
		os.Exit(4)
	}
	// Sem o nome o launcher não sabe o endereço do túnel (ele só aceita "NOME x.ts.net"); antes o erro era engolido e
	// saía "NOME " vazio, com o túnel de pé e a TV sem mostrar o endereço. Agora é falha: o launcher religa o programa.
	estado, errNome := lc.StatusWithoutPeers(ctx)
	host, errNome := nomeDoHost(estado, errNome)
	if errNome != nil {
		fmt.Println("ERRO nome do aparelho no Tailscale:", errNome)
		os.Exit(4)
	}
	fmt.Println("NOME", host)
	go vigiarSessao(lc)
	if diag := os.Getenv("TUNEL_DIAG"); diag != "" {
		go vigiarPedidoDePerfil(diag)
	}

	if painel := os.Getenv("TUNEL_PAINEL"); painel != "" {
		if err := abrirPainel(s, painel); err != nil {
			fmt.Println("ERRO painel pela rede Tailscale:", err)
		} else {
			go listarPares(lc)
		}
	} else if os.Getenv("TUNEL_PARES") == "1" {
		// Degrau 4 (Sessão junto / Continuar em outra TV): só a LISTA de aparelhos da conta, sem abrir o painel na rede
		// Tailscale. O launcher usa os nomes "sofaly-*" (e "onetv-*", das TVs de antes) para achar as outras TVs da família.
		go listarPares(lc)
	}
	if atalhos := os.Getenv("TUNEL_ATALHOS"); atalhos != "" {
		for _, a := range strings.Split(atalhos, ",") {
			if err := abrirAtalho(s, a); err != nil {
				fmt.Println("ERRO atalho", a+":", err)
			}
		}
	}

	destino, err := url.Parse("http://" + alvo)
	if err != nil {
		fmt.Println("ERRO TUNEL_ALVO inválido:", err)
		os.Exit(2)
	}
	proxy := httputil.NewSingleHostReverseProxy(destino)
	original := proxy.Director
	proxy.Director = func(r *http.Request) {
		host := r.Host // mantém o nome público: o launcher monta os endereços do OAuth com ele
		original(r)
		r.Host = host
	}
	srv := &http.Server{
		// 64 KB basta para o MCP e o OAuth; a foto da Família conectada (/familia/<token>/foto) aceita até 3 MB no
		// launcher (McpServidor.kt), e com 64 KB aqui ela nunca passava pelo Funnel (502). O launcher confere o token.
		Handler: http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			limite := int64(64 << 10)
			prazo := 30 * time.Second
			if strings.HasPrefix(r.URL.Path, "/familia/") && strings.HasSuffix(r.URL.Path, "/foto") {
				limite = 3<<20 + 64<<10
			}
			// Recado em vídeo (degrau 4): até 20 MB (RecadoVideo.MAX_BYTES) em até 240 s (PRAZO_ENVIO_MS). Com 64 KB
			// e 30 s aqui, nenhum vídeo passava pelo Funnel (caça 02/12/2026). O launcher confere o token.
			if strings.HasPrefix(r.URL.Path, "/familia/") && strings.HasSuffix(r.URL.Path, "/video") {
				limite = 20<<20 + 64<<10
				prazo = 240 * time.Second
			}
			pedidos.Add(1)
			if r.TLS != nil && r.TLS.DidResume {
				retomadas.Add(1)
			}
			_ = http.NewResponseController(w).SetReadDeadline(time.Now().Add(prazo))
			r.Body = http.MaxBytesReader(w, r.Body, limite)
			proxy.ServeHTTP(w, r)
		}),
		// Sem ReadTimeout geral: o prazo do corpo é por rota (acima); o cabeçalho continua limitado a 10 s.
		ReadHeaderTimeout: 10 * time.Second,
		// Maior que o pior caso do executar_shell: até 60 s esperando OK na TV + tempo_s até 120 s + 20 s de folga
		// do GuardiaoShizuku. Com 60 s, a resposta de um comando longo se perdia no túnel (o comando já tinha rodado).
		WriteTimeout:   210 * time.Second,
		MaxHeaderBytes: 8 << 10,
		// Contagem para o perfil (vigiarPedidoDePerfil): conexão nova pelo Funnel = um aperto de mão TLS inteiro.
		ConnState: func(_ net.Conn, st http.ConnState) {
			if st == http.StateNew {
				conexoes.Add(1)
			}
		},
	}
	if err := srv.Serve(ln); err != nil {
		fmt.Println("ERRO servidor:", err)
		os.Exit(5)
	}
}

// Enquanto falta login, imprime a URL do Tailscale (muda de vez em quando: imprime de novo quando muda).
func mostrarLogin(ctx context.Context, lc *local.Client) {
	pediu := false
	ultima := ""
	for ctx.Err() == nil {
		st, err := lc.StatusWithoutPeers(ctx)
		if err == nil {
			switch st.BackendState {
			case "Running":
				return
			case "NeedsLogin":
				if st.AuthURL == "" && !pediu {
					pediu = true
					_ = lc.StartLoginInteractive(ctx)
				}
				if st.AuthURL != "" && st.AuthURL != ultima {
					ultima = st.AuthURL
					fmt.Println("LOGIN", st.AuthURL)
				}
			}
		}
		time.Sleep(2 * time.Second)
	}
}

// Depois de no ar, confere a sessão de tempos em tempos. Se ela cair (chave do aparelho venceu, removido no console),
// o Tailscale fica em NeedsLogin com o processo vivo e o Funnel fora do ar sem aviso. Sair com código 6 faz o
// TunelTailscale.kt religar o processo, e o novo mostra o LOGIN <url> para refazer.
func vigiarSessao(lc *local.Client) {
	for {
		time.Sleep(45 * time.Second)
		ctx, cancelar := context.WithTimeout(context.Background(), 10*time.Second)
		st, err := lc.StatusWithoutPeers(ctx)
		cancelar()
		if err == nil && st.BackendState == "NeedsLogin" {
			fmt.Println("ERRO sessão do Tailscale expirou: entre de novo")
			os.Exit(6)
		}
	}
}

// Espera HTTPS + Funnel na conta. Se faltar, mostra (ATIVAR) a página do Tailscale que liga os dois.
func esperarFunnel(ctx context.Context, lc *local.Client) error {
	tem := func() bool {
		st, err := lc.StatusWithoutPeers(ctx)
		return err == nil && st.Self != nil && st.Self.HasCap(tailcfg.CapabilityHTTPS) && st.Self.HasCap(tailcfg.NodeAttrFunnel)
	}
	if tem() {
		return nil
	}
	if info, err := lc.QueryFeature(ctx, "funnel"); err == nil {
		if info.Complete {
			return nil
		}
		if info.URL != "" {
			fmt.Println("ATIVAR", info.URL)
		}
	}
	for ctx.Err() == nil {
		time.Sleep(3 * time.Second)
		if tem() {
			return nil
		}
	}
	return ctx.Err()
}

// Painel pela rede Tailscale: escuta :8080 SÓ na rede Tailscale (Listen, não ListenFunnel) e repassa ao painel no IP
// de casa da TV (o painel só aceita conexão da rede local; daqui ela chega vinda do próprio IP da TV).
func abrirPainel(s *tsnet.Server, alvo string) error {
	h, porta, err := net.SplitHostPort(alvo)
	ip := net.ParseIP(h)
	if err != nil || ip == nil || !ip.IsPrivate() || porta != "8080" {
		return fmt.Errorf("TUNEL_PAINEL inválido")
	}
	ln, err := s.Listen("tcp", ":8080")
	if err != nil {
		return err
	}
	go repassar(ln, alvo, true)
	// O mesmo painel com cadeado (10/11/2026): https://<nome>.ts.net:8443, certificado de verdade do Tailscale
	// (Let's Encrypt), também só na rede Tailscale. O túnel decifra aqui e repassa em http, como o :8080.
	// Falhar aqui não derruba o :8080 (HTTPS desligado na conta, por exemplo): só avisa.
	if lnTLS, err := s.ListenTLS("tcp", ":8443"); err != nil {
		fmt.Println("ERRO painel com HTTPS:", err)
	} else {
		go repassar(lnTLS, alvo, true)
	}
	return nil
}

// Linha do protocolo PROXY v1 com o IP Tailscale de quem conectou, para o painel contar o PIN por aparelho (e não pelo
// IP da TV, que é o que ele vê). "" se a origem não é um IP (nunca escreve nada incerto).
func linhaOrigem(c net.Conn, alvo string) string {
	ap, err := netip.ParseAddrPort(c.RemoteAddr().String())
	if err != nil {
		return ""
	}
	h, _, err := net.SplitHostPort(alvo)
	destino, err2 := netip.ParseAddr(h)
	if err != nil || err2 != nil {
		return ""
	}
	a := ap.Addr().Unmap()
	if a.Is4() && destino.Is4() {
		return fmt.Sprintf("PROXY TCP4 %s %s %d 8080\r\n", a, destino, ap.Port())
	}
	if a.Is6() {
		return fmt.Sprintf("PROXY TCP6 %s %s %d 8080\r\n", a, destino, ap.Port())
	}
	return ""
}

// Aceita conexões de ln e repassa cada uma, byte a byte, para alvo (o painel no IP de casa da TV). Com [comOrigem],
// antes dos bytes do cliente vai a linha PROXY com o IP do aparelho Tailscale.
func repassar(ln net.Listener, alvo string, comOrigem bool) {
	for {
		c, err := ln.Accept()
		if err != nil {
			return
		}
		go func() {
			defer c.Close()
			d := net.Dialer{Timeout: 5 * time.Second}
			t, err := d.Dial("tcp", alvo)
			if err != nil {
				return
			}
			defer t.Close()
			if comOrigem {
				l := linhaOrigem(c, alvo)
				if l == "" {
					return // origem desconhecida: não repassa sem poder contar o PIN por aparelho
				}
				if _, err := t.Write([]byte(l)); err != nil {
					return
				}
			}
			go func() { _, _ = io.Copy(t, c); t.Close() }()
			_, _ = io.Copy(c, t)
		}()
	}
}

type par struct {
	Nome   string `json:"nome"`
	SO     string `json:"so"`
	Online bool   `json:"online"`
	IP     string `json:"ip"`
}

// Aparelhos da conta Tailscale (só leitura), uma linha PARES por minuto.
func listarPares(lc *local.Client) {
	for {
		ctx, cancelar := context.WithTimeout(context.Background(), 10*time.Second)
		st, err := lc.Status(ctx)
		cancelar()
		if err == nil {
			lista := []par{}
			for _, p := range st.Peer {
				ip := ""
				if len(p.TailscaleIPs) > 0 {
					ip = p.TailscaleIPs[0].String()
				}
				lista = append(lista, par{Nome: p.HostName, SO: p.OS, Online: p.Online, IP: ip})
			}
			if b, err := json.Marshal(lista); err == nil {
				fmt.Println("PARES", string(b))
			}
		}
		time.Sleep(time.Minute)
	}
}

// Atalho "local=aparelho:porta": escuta 127.0.0.1:local (só na própria TV) e repassa pela rede Tailscale.
func abrirAtalho(s *tsnet.Server, a string) error {
	local, destino, ok := strings.Cut(a, "=")
	if !ok {
		return fmt.Errorf("formato")
	}
	if _, _, err := net.SplitHostPort(destino); err != nil {
		return err
	}
	ln, err := net.Listen("tcp", "127.0.0.1:"+local)
	if err != nil {
		return err
	}
	go func() {
		for {
			c, err := ln.Accept()
			if err != nil {
				return
			}
			go func() {
				defer c.Close()
				ctx, cancelar := context.WithTimeout(context.Background(), 10*time.Second)
				t, err := s.Dial(ctx, "tcp", destino)
				cancelar()
				if err != nil {
					return
				}
				defer t.Close()
				go func() { _, _ = io.Copy(t, c); t.Close() }()
				_, _ = io.Copy(c, t)
			}()
		}
	}()
	return nil
}

// dnsPelaPonte abre uma conexão "CONNECT dns.ponte:53" na ponte do launcher. Depois do 200, a conexão fala DNS
// sobre TCP (2 bytes de tamanho + mensagem), que é o que o resolvedor do Go usa quando a conexão não é de pacotes.
func dnsPelaPonte(ctx context.Context, ponte *url.URL) (net.Conn, error) {
	d := net.Dialer{Timeout: 5 * time.Second}
	c, err := d.DialContext(ctx, "tcp", ponte.Host)
	if err != nil {
		return nil, err
	}
	_ = c.SetDeadline(time.Now().Add(10 * time.Second))
	senha, _ := ponte.User.Password()
	auth := base64.StdEncoding.EncodeToString([]byte(ponte.User.Username() + ":" + senha))
	fmt.Fprintf(c, "CONNECT dns.ponte:53 HTTP/1.1\r\nHost: dns.ponte:53\r\nProxy-Authorization: Basic %s\r\n\r\n", auth)
	resp, err := http.ReadResponse(bufio.NewReader(c), &http.Request{Method: "CONNECT"})
	if err != nil || resp.StatusCode != 200 {
		c.Close()
		if err == nil {
			err = fmt.Errorf("ponte recusou o DNS: %s", resp.Status)
		}
		return nil, err
	}
	_ = c.SetDeadline(time.Time{})
	return c, nil
}

// Contadores do Funnel, lidos pelo perfil: conexões aceitas, pedidos HTTP e pedidos numa sessão TLS retomada.
var conexoes, pedidos, retomadas atomic.Int64

// Perfil de CPU sob pedido (diagnóstico, 09/12/2026: ~2,9 s de CPU por chamada do MCP na Sala). TUNEL_DIAG é a pasta
// diag do launcher em /sdcard/Android/data/<pacote>/files, onde o adb escreve. Pedir pelo adb:
//
//	echo 60 > .../files/diag/tunel-perfil.pedir
//
// Em até 15 s o túnel apaga o pedido, grava o perfil de CPU dos N segundos (5 a 300) em tunel-perfil.pb.gz e os
// contadores do Funnel do mesmo intervalo em tunel-perfil.txt. Sem o arquivo de pedido, só um stat a cada 15 s.
// O perfil tem só nomes de funções e tempos (nada de dados); ler com `go tool pprof -top <arquivo>`.
func vigiarPedidoDePerfil(pasta string) {
	pedido := filepath.Join(pasta, "tunel-perfil.pedir")
	for {
		time.Sleep(15 * time.Second)
		b, err := os.ReadFile(pedido)
		if err != nil {
			continue
		}
		_ = os.Remove(pedido)
		seg, _ := strconv.Atoi(strings.TrimSpace(string(b)))
		if seg < 5 || seg > 300 {
			seg = 60
		}
		destino := filepath.Join(pasta, "tunel-perfil.pb.gz")
		f, err := os.Create(destino + ".tmp")
		if err != nil {
			continue
		}
		c0, p0, r0 := conexoes.Load(), pedidos.Load(), retomadas.Load()
		inicio := time.Now()
		if err := pprof.StartCPUProfile(f); err != nil {
			f.Close()
			continue
		}
		time.Sleep(time.Duration(seg) * time.Second)
		pprof.StopCPUProfile()
		f.Close()
		_ = os.Rename(destino+".tmp", destino)
		resumo := fmt.Sprintf("inicio=%s segundos=%d conexoes=%d pedidos=%d retomadas=%d\n",
			inicio.UTC().Format(time.RFC3339), seg, conexoes.Load()-c0, pedidos.Load()-p0, retomadas.Load()-r0)
		_ = os.WriteFile(filepath.Join(pasta, "tunel-perfil.txt"), []byte(resumo), 0o660)
	}
}

// nomeDoHost tira o nome público (x.tailnet.ts.net) do estado do Tailscale. Erro ao ler o estado, estado sem o próprio
// aparelho ou nome vazio são falhas, nunca um nome em branco.
func nomeDoHost(estado *ipnstate.Status, err error) (string, error) {
	if err != nil {
		return "", err
	}
	if estado == nil || estado.Self == nil {
		return "", fmt.Errorf("estado do Tailscale sem o próprio aparelho")
	}
	host := strings.TrimSuffix(estado.Self.DNSName, ".")
	if host == "" {
		return "", fmt.Errorf("o Tailscale ainda não deu nome ao aparelho")
	}
	return host, nil
}
