package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guardas da pilha de privilégio antes de ela sair do :app (Refatoração G, 02/12/2026; plano em
 * refatoracao-g/privilegio-plano-2026-12-02.md). Nada aqui muda o app: os testes só travam o que uma TV instalada
 * precisa que continue igual quando os arquivos mudarem de módulo.
 *
 * - Todo componente do manifesto aponta para uma classe que existe, com o mesmo nome e pacote, em algum módulo.
 * - Os atributos dos componentes do privilégio (permissões, ações, processos, autoridades) ficam iguais ao guardado em
 *   `privilege-manifest-golden.txt`. Mudou de propósito? Apague o arquivo, rode o teste e copie o que ele gravar.
 * - Os caminhos que rodam ANTES do CoreHooks.connect() (provedores chamados na partida, migração de pacote, empréstimo
 *   do dono) não usam ganchos do :core: antes da ligação eles não fazem nada.
 * - AdminReceiver, AutorizaShizukuService, LauncherApp e CoreHooks continuam no :app: mover um deles é decisão, não acaso.
 */
class PrivilegeGuardsTest {
    private val repo = CodeSource.repo
    private val manifesto = File(repo, "app/src/main/AndroidManifest.xml").readText()
    private val manifestoPlay = File(repo, "app/src/play/AndroidManifest.xml").readText()

    /** Todo .kt e .java do launcher em qualquer módulo (o .java da ponte do conscrypt também). */
    private fun fontes(): Sequence<File> = (CodeSource.roots + File(repo, "app/src/main/java")).asSequence()
        .filter { it.isDirectory }
        .flatMap { r -> r.walkTopDown().filter { it.isFile && (it.name.endsWith(".kt") || it.name.endsWith(".java")) } }

    /** Os nomes curtos (".X" ou ".area.X") dos componentes declarados (sem activity-alias, cujo nome não é classe). */
    private fun componentes(xml: String): List<String> =
        Regex("""<(activity|service|receiver|provider)\s[^>]*?android:name="(\.[^"]+)"""", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml).map { it.groupValues[2] }.distinct().toList()

    @Test fun todoComponenteDoManifestoTemClasse() {
        val pacotes = HashMap<String, MutableSet<String>>()   // pacote -> classes declaradas (inclusive aninhadas no mesmo arquivo)
        for (f in fontes()) {
            val t = f.readText()
            val pkg = Regex("""^package\s+([\w.]+)""", RegexOption.MULTILINE).find(t)?.groupValues?.get(1) ?: continue
            Regex("""\b(?:class|object)\s+(\w+)""").findAll(t).forEach { pacotes.getOrPut(pkg) { HashSet() }.add(it.groupValues[1]) }
        }
        val nomes = componentes(manifesto) + componentes(manifestoPlay)
        assertTrue("o manifesto tem que ter componentes", nomes.size > 50)
        val faltam = nomes.distinct().filter { curto ->
            val completo = AppIdentity.NAMESPACE + curto
            // ".Atualizador$Resultado": classe aninhada; basta a de dentro existir no pacote.
            val pkg = completo.substringBeforeLast('.'); val cls = completo.substringAfterLast('.').substringAfterLast('$')
            cls !in pacotes[pkg].orEmpty()
        }
        assertTrue("componentes do manifesto sem classe com o mesmo nome e pacote: $faltam", faltam.isEmpty())
    }

    @Test fun nomesFixosBatemComAsClasses() {
        assertEquals(MainActivity::class.java.name, AppIdentity.className(TvScreens.MAIN))
        assertEquals(AutorizaShizukuService::class.java.name, AppIdentity.className(TvScreens.ACCESSIBILITY_SERVICE))
        assertEquals(AdminReceiver::class.java.name, AppIdentity.ADMIN_CLASS)
        assertEquals(LauncherApp::class.java.name, AppIdentity.className("LauncherApp"))
    }

    /** O elemento inteiro (da abertura ao fechamento) que declara [curto], com o espaço em branco normalizado. */
    private fun elemento(xml: String, curto: String): String {
        val marca = "android:name=\"$curto\""
        val i = xml.indexOf(marca)
        check(i >= 0) { "$curto não está no manifesto" }
        val ini = xml.lastIndexOf('<', i)
        val tag = Regex("""<([\w-]+)""").find(xml, ini)!!.groupValues[1]
        val fimAbertura = xml.indexOf('>', i)
        val fim = if (xml[fimAbertura - 1] == '/') fimAbertura + 1 else xml.indexOf("</$tag>", fimAbertura) + tag.length + 3
        return xml.substring(ini, fim)
            .replace(Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("""\s+"""), " ").replace("> <", "><").trim()
    }

    @Test fun componentesDoPrivilegioNaoMudam() {
        val nomes = listOf(".AdminReceiver", ".AutorizaShizukuService", ".ControleShizukuAdbReceiver", ".PareamentoReceiver",
            ".ProvedorShizuku", ".PedidoShizukuActivity", ".ProvedorDhizuku", ".PedidoDhizukuActivity",
            ".ServicoUsuarioDhizuku", ".MigrationProvider", ".OwnerAdminService")
        val atual = buildString {
            for (n in nomes) appendLine(elemento(manifesto, n))
            appendLine("play:")
            for (n in nomes) if ("android:name=\"$n\"" in manifestoPlay) appendLine(elemento(manifestoPlay, n))
        }
        val ouro = File(repo, "app/src/test/resources/privilege-manifest-golden.txt")
        if (!ouro.isFile) {
            val saida = File(repo, "app/build/privilege-manifest-golden.txt").apply { parentFile.mkdirs(); writeText(atual) }
            error("sem o arquivo de referência: copie ${saida.path} para ${ouro.path}")
        }
        assertEquals("componentes do privilégio mudaram no manifesto (Device Owner, adb, empréstimo, migração)", ouro.readText(), atual)
    }

    @Test fun caminhosDeAntesDoConnectNaoUsamGanchos() {
        // MigrationProvider e ProvedorDhizuku atendem chamadas que podem chegar antes do LauncherApp.onCreate ligar os
        // ganchos (CoreHooks.connect); a migração e o empréstimo do dono rodam dentro deles. Ali o gancho é null e a
        // chamada some sem erro: o dono não passaria, a checagem de dono diria "não". Esses arquivos chamam direto.
        val arquivos = listOf("PackageMigration.kt", "MigrationProvider.kt", "ProvedorDhizuku.kt", "DonoEmprestado.kt", "FiltroDpm.kt")
        val ganchos = Regex("""\b(TvOwner|TvShell|TvAccessibility|TvNotice|TvActions)\.""")
        val achados = arquivos.flatMap { nome ->
            CodeSource.file(nome).readLines().withIndex()
                .filter { (_, l) -> !l.trimStart().startsWith("*") && !l.trimStart().startsWith("//") && ganchos.containsMatchIn(l.substringBefore("//")) }
                .map { (i, l) -> "$nome:${i + 1}: ${l.trim()}" }
        }
        assertTrue("gancho do :core em caminho que roda antes do connect():\n" + achados.joinToString("\n"), achados.isEmpty())
    }

    @Test fun osQuatroFixosFicamNoApp() {
        for (nome in listOf("AdminReceiver.kt", "AutorizaShizukuService.kt", "LauncherApp.kt", "CoreHooks.kt")) {
            val f = CodeSource.file(nome)
            assertTrue("$nome saiu do :app (${f.path}): o Device Owner, a acessibilidade e a ligação dos ganchos moram lá",
                f.canonicalPath.startsWith(File(repo, "app/src/main").canonicalPath))
        }
    }
}
