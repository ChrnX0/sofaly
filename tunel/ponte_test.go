package main

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestLerPonte(t *testing.T) {
	if u, err := lerPonte(""); u != nil || err != nil {
		t.Fatalf("vazio deve ser sem ponte: %v %v", u, err)
	}
	u, err := lerPonte("http://127.0.0.1:8123")
	if err != nil || u.Host != "127.0.0.1:8123" {
		t.Fatalf("valor bom: %v %v", u, err)
	}
	// Antes estes viravam ponte nula em silêncio.
	for _, ruim := range []string{"127.0.0.1:8123x%zz", "http://", "::::"} {
		if u, err := lerPonte(ruim); err == nil {
			t.Fatalf("%q devia falhar, veio %v", ruim, u)
		}
	}
}

func TestGravarPid(t *testing.T) {
	dir := t.TempDir()
	if err := gravarPid(dir, 4242); err != nil {
		t.Fatal(err)
	}
	b, _ := os.ReadFile(filepath.Join(dir, "tunel.pid"))
	if strings.TrimSpace(string(b)) != "4242" {
		t.Fatalf("pid gravado: %q", b)
	}
	// Pasta que não existe: o erro tem de chegar a quem chama (antes era descartado).
	if err := gravarPid(filepath.Join(dir, "nao-existe"), 1); err == nil {
		t.Fatal("devia devolver o erro")
	}
}
