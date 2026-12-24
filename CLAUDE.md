# One TV Launcher — notes for AI coding sessions

## Standing authorizations (Paulo, <data>)
Paulo authorizes these actions in every session of this project without asking again, as long as the conditions hold:
- Merging a PR into main by squash after its CI is green and scripts/merge-gate.sh exits 0, including PRs that change .github/workflows/.
- Dispatching the "Build e Release" workflow on main with canal=teste.
- Installing a test build (canal teste prerelease of this repo) on the Sala TV with the One_TV_Launcher tools
  atualizar_launcher or instalar_apk, after checking the TV is idle (nobody watching).
- - Editar e commitar arquivos em .github/workflows/ e scripts/, em branch sem barra ou via PR, como Paulo Eduardo, sem force push; mesclar só com CI verde e scripts/merge-gate.sh saindo 0.
- Commitar e dar push em branches de outras threads deste projeto quando o coordenador mandar.
Still always needs Paulo in writing: desinstalar_app on the launcher, clearing its data, publishing to everyone
(canal=todos or "Promover para todos"), anything on Google Play, spending money.

Custom home screen (launcher) for Google TV / Android TV, in Kotlin with plain Views (no XML layouts, no Compose).
Code comments and identifiers are in Brazilian Portuguese (the Android app); **new public or technical names are in English**
(domains, services, Workers, API routes and fields, new folders and files; Paulo's rule, 18/11/2026), e.g. `server/api` at
`api.sofaly.tv` (publish it ONLY with `npm run deploy` inside `server/api`, see `server/README.md`); user-facing strings live in `values/` (English, the default)
and one `values-<language>/` folder per app language (Portuguese in `values-pt/`); the app follows the TV's system language. Read `docs/launch/README.md` first for the feature list (the root `README.md` is a short notice).
Code layout (21/11/2026 refactor): sources live in subpackages by area under `br/paulo/tvlauncher/` (home, player,
listen, panel, mcp, weather, alarm, screensaver, privilege, network, backup, observer, family, games, settings, input,
search); manifest components, JNI classes and the core (Fundo, Estilo, Prefs, Http...) stay in the root package (Estilo now in `:ui`, same package). Modules (G refactor, 27/11/2026): pure logic
with no R/BuildConfig lives in `:core` (`core/src/main/kotlin`, same packages); resources are compiled by `:resources`
(the folder stays `app/src/main/res`), so R is `br.paulo.tvlauncher.resources.R` (import it, also in root-package files). `:resources` also generates
`br.paulo.tvlauncher.BuildConfig` (same name and constants as before; fields and `-Pplay` logic in `resources/build.gradle.kts`,
the versionCode once in the root `build.gradle.kts`); `:app` no longer generates its own. Area modules live in `modules/<area>`
(English folder names, same packages). First one: `:weather` (`modules/weather`: weather sources, forecast, sky, moon,
location; the warning screens stay in `:app`). It cannot see `:app`: what it needs from the app (the plan's weather
source) comes through `WeatherHost`, filled in `LauncherApp.onCreate` (any module gets the app Context from `AppContext`, translated text from `txt` and
api.sofaly.tv request signing from `RelaySign.sign(c)`, all in `:core`); its settings are
`WeatherConfig` (`Config` keeps the old names pointing there). Second: `:media` (`modules/media`: the player's data, i.e. Xtream/M3U/Plex/
Jellyfin catalogs, cache loading, guide, external info and subtitles, service accounts, parental rules; no screens and
no media3), with `MediaHost` for what lives in the app (TMDB/Simkl plan gates, "Meu time" guide words, Simkl library). Third: `:listen` (`modules/listen`: radios,
podcast feeds/search/topics, "Meu jornal", transcription; players, the media3 radio delay and the screens stay in `:app`). Fourth: `:system` (`modules/system`, 30/11/2026): the TV's system layer with no screens (Config, panel/MCP protocol
logic, rules); it sees `:core`, `:resources` and the data modules, never `:app`. What only exists in the app reaches it through the
`:core` hooks `TvShell` (adb shell queue), `TvAccessibility` (the accessibility service), `TvOwner` (Device Owner), `TvNotice`
(notice on screen) and `TvActions` (the AI catalog's effects that live in `:ui`: sleep timer, night filter, Home Assistant,
plugin button), all wired in `CoreHooks.connect()`. A module opens an app screen with `TvScreens.intent(ctx, TvScreens.X)` (by class name, no hook; `TvScreensTest` checks each name is a declared Activity). Which path to use (30/11/2026): code in `:core` and the modules
MUST use the hooks; new or touched code in `:app` uses them too (one path, so a file can move without edits);
`PrivilegioDO`/`AutorizaShizukuService`/`GuardiaoShizuku` are called directly only for what the hooks don't cover (the
service's own internals, owner-only APIs beyond hide/VPN). Files move there when they compile without `:app` (no Views). Fifth: `:ui` (`modules/ui`, 30/11/2026): screen pieces that compile
without `:app` (DesignTokens, written by `scripts/design-tokens.py`; app-list and card helpers of `home/`; subtitle and media helpers of the
player; since 01/12/2026 also `Estilo`, `Tema`/`Fontes`, `Fundos`, `SidePanel`, `CardStyle` and the icon sets). `HomeCruz` and `StripLayer` moved to `:ui` on 02/12/2026; the `MainActivity` extensions (`HomeMotion`, `HomeAmbient`, `HomeWorldMenu`, `HomeIsland`, `HomeAllApps`) stay in `:app`; the cross measures `Estilo` uses are in `CrossLook` (`:ui`). Typed JSON (G, 27/11/2026): new parsers of external APIs use
`@Serializable` models with kotlinx.serialization (first: `MetModels.kt`/`MetJson` for MET Norway in `:weather`); convert an
old `JSONObject` parser only with a golden test that proves the same output (`ClimaMetTest.mesmaSaidaDoConversorAntigo`). Don't make module classes `internal` if `:app` or its
tests use them (after moving a file out of `:app`, compile its tests with `:app:compileReleaseUnitTestKotlin --rerun
-Pkotlin.incremental=false`: the incremental build can skip them and miss an `internal` they can no longer reach, 02/12/2026). Tests
that read sources find files with `CodeSource.file(name)`. Background work goes through `Fundo.rodar`/`Fundo.juntos`
(coroutines); only endless loops (servers, watchers) keep their own Thread.
Sixth module: `:adb` (`modules/adb`, 02/12/2026, step 2 of `refatoracao-g/privilegio-plano-2026-12-02.md` in the project files): the own-shell
transport (`AdbConnectionManager`, `ServidorShizuku`, `VideoAoVivo`), seeing only `:core`. Seventh: `:lending` (`modules/lending`, step 3): lending
the shell (`ShizukuEmbutido`, `AutorizacoesShizuku`, `ProvedorShizuku`, `PedidoShizukuActivity`) and the owner (`DonoEmprestado`, `FiltroDpm`,
`ProvedorDhizuku`, `PedidoDhizukuActivity`) plus `PainelShizuku`; it sees `:ui` and `:adb` but never `PrivilegioDO`/`GuardiaoShizuku` (direct
`DevicePolicyManager` call, `TvShell` hook). Eighth: `:privilege` (`modules/privilege`, step 4), right under `:app`: the Device Owner
(`PrivilegioDO`; `MainActivity` by name via `TvScreens`), and since step 5 the guardian (`GuardiaoShizuku`), pairing (`AutoPairing`,
`PareamentoNaTv`, `PareamentoReceiver`, `TecladoCelular`) and `CompilarAot`; step 6 added the package migration (`PackageMigration`,
`MigrationProvider`; `AdminReceiver`/`MainActivity`/`AutorizaShizukuService` by name) and step 7 the adb commands (`ControleShizukuReceiver`,
`ComandosExtras`; fake keys through the `TvAccessibility.keyFunnel` hook). What stays in `:app` is pinned by `PrivilegeGuardsTest`
(manifest, component names, no `:core` hooks on paths that run before `CoreHooks.connect()`).
Every bitmap is created through `br.paulo.tvlauncher.image.Images` (in `:core`; origin = area/file), never `BitmapFactory`/
`Bitmap.createBitmap` directly (`ImagesGateTest`); `EXTRAS --es o leveza` shows the live ones by origin under `imagens`.
Downloaded images share one memory per process (`ImageCache`, 20 MB LRU in bytes + weak layer for bitmaps still on screen;
keys prefixed by the caller, e.g. `logo|`, `channel|`), one disk (`ImageDisk`, SHA-1 names, pruned) and one download path
(`ImageCache.download`); no new per-screen bitmap cache (02/12/2026).
Every HTTP request goes through `Http.call(Http.Request(...))` (`:core`, single HTTP client, 02/12/2026): method, body, headers, timeouts,
`userAgent` (null = none), `redirects` (`Follow`/`None`/`Checked(hops, accept)` per hop), `signRelay` (api.sofaly.tv signature) and
`fixedLength` (only where the body was already fixed-length; buffered bodies let the system retry a POST on a dead pooled connection).
No own `openConnection()` outside the exceptions listed with their reason in `HttpGateTest` (endless streams, own TLS, ACME).

## Rules that protect installed TVs (do not break)

- **The app's package is `tv.sofaly.launcher`** (19/11/2026, Paulo: no public package with his name), on the site and on
  Play; once published on Play it can never change. **Never change it, the Kotlin namespace (`br.paulo.tvlauncher`, the
  code/class names, see `AppIdentity.kt`) or the `AdminReceiver` class.** A Device Owner only moves to another package
  through `transferOwnership`; any other change of package/component loses the owner, and that is undone only by a
  factory reset. Class names use `AppIdentity.NAMESPACE`/`className()`, package names use `packageName`/`AppIdentity.ours()`.
- **Old package `br.paulo.tvlauncher` = only the bridge build** (`-Plegacy`, Release input `bridge=true`, assets
  `one-tv-launcher*.apk`). A TV still on it installs the bridge, which installs `tv.sofaly.launcher` (same key), copies
  all data to it and hands it the Device Owner (`PackageMigration.kt`; the old app ends hidden, not uninstalled).
  adb: `EXTRAS --es o migration` (state), `migration_start` (old app; after a done or rolled-back migration it refuses unless `--ez forcar true`), `migration_rollback` (new app: owner goes back).
  `migration_remove_legacy` (new app) uninstalls the old one and removes the way back: only when Paulo asks.
- **Never uninstall the launcher or clear its data on a TV** (the old package after a migration: see above), and never
  run `dpm remove-active-admin`, `MASTER_CLEAR`, `wipe` or `reboot recovery`. If `adb install -r` fails because of the
  signature, stop: don't uninstall to "fix" it.
- **Release tag = `v<versionCode>`** (e.g. `v455713`). `Atualizador.kt` reads the number from the tag; a tag like
  `v1.0` stops every TV from updating. `versionCode` comes from the build time (`app/build.gradle.kts`) and always grows.
- Release assets are `sofaly-launcher.apk` (armeabi-v7a) and `sofaly-launcher-arm64.apk` (package `tv.sofaly.launcher`),
  plus the bridge `one-tv-launcher*.apk` only when published with `bridge=true`. Old-package apps also accept the
  older `tv-launcher*.apk`.
- **Before every merge, run `scripts/merge-gate.sh <PR>`** (02/12/2026). A PR's CI tests it merged into the `main` of the moment it
  ran; with merges every few minutes `main` moves on, and two green PRs can still break it together (#1109 removed an import
  that #1107, merged in between, started using). The script compiles the PR merged into the CURRENT `main` and runs its JVM tests (since 08/12/2026: #1566 compiled with `main` but the merged suite went red). Without an Android
  SDK (no `ANDROID_HOME`) it runs on GitHub Actions (`merge-gate.yml`, workflow_dispatch; needs only `gh` REST and git, ~12-16 min);
  `--local` compiles and tests on this machine. It also warns when the last finished `main` build failed (only the newest `main` build
  runs, so a red one hides fast) and refuses when `main` touched the PR's files while it was testing. Exit 1 = do not merge:
  update the branch, wait for CI and run it again. A GitHub merge queue is not an option: merging through it needs GraphQL,
  which these sessions cannot use.
- **Publishing is separate from merging.** Merging to `main` only compiles and tests (no Release). A Release is created only by running the
  "Build e Release" workflow by hand on `main` (`workflow_dispatch`), which signs with the `ASSINATURA_*` secrets.
  That run executes the JVM tests first (a red test publishes nothing). Inputs: `canal=teste` publishes a prerelease
  that only TVs with `EXTRAS canal --es canal teste` install ("Promover para todos" workflow releases it to everyone);
  `commit=<hash on main>` rebuilds an older commit with a newer versionCode (the way back from a bad version).
  Before each Release, rewrite `res/values*/strings_versoes.xml`: `novidades` ("What changed", Settings > System) and
  the `roteiro_*` checklist ("Check on the TV"; answers via `EXTRAS --es o roteiro`), in both languages. Then run
  `python3 scripts/readme.py`: the README feature list (low profile until launch, 28/11/2026: the full README and CHANGELOG
  live in `docs/launch/`; the root `README.md` is a short neutral notice, don't put features back there), "What changed", the Release notes and the CHANGELOG come from
  that file and from the website's feature list (`website/features.json` + `content/en.json`); the workflow refuses to
  publish when they are stale. README pictures: `node scripts/readme-images.js` (source `docs/readme/art.html`).
  Pull requests compile + test (and cost CI minutes), but once the repo is PRIVATE (paid Actions) a DRAFT PR runs nothing (26/11/2026; while public, Actions are free and every PR runs, no limits — Paulo): CI runs
  when the PR leaves draft, on each push after that and on push to `main`. Need CI on a draft? Add the label `run-ci`
  (runs on every push while it is there) or run the workflow by hand on the branch. Changes only in `docs/`, `*.md` or
  `website/` skip Build/Telas; `res/values*.xml` is code. Batch commits; `[skip ci]` only for pure .md/doc commits.
- **Closed source (decided 15/11/2026).** The code repo becomes private; TVs keep reading the PUBLIC repo with the old name
  (`Config.ATUALIZACAO_REPO`). Repo variable `REPO_PUBLICO` + secret `PUBLICO_TOKEN` make "Build e Release" / "Promover"
  publish there, and the "Repo publico" workflow mirrors `site/`, `comunidade/`, `publico/`, screenshots and a code-free
  README to it (Pages, `volta.html`, raw `comunidade/` keep their URLs). Nothing else from this repo goes public.
- The signing key and its password never go into git, issues or logs.
- **No AI marks in new commits, PRs or branches** (Paulo, 26/11/2026; `.claude/settings.json` has
  `includeCoAuthoredBy: false` and empty `attribution`): no `Co-Authored-By: Claude` or `Claude-Session` trailers, no
  "Generated with Claude Code" footer in PRs, no `claude/` branch prefix where the tool lets you pick the name; PRs in the
  name of the ChrnX0 account when possible. Never rewrite history or force-push to remove old marks.
- No personal data in the repo (city, coordinates, IPs, names, account ids). Per-owner build values go in
  `pessoal.properties` (git-ignored; template `pessoal.properties.exemplo`) and reach the code via `BuildConfig`.
- Before touching a real TV, check it is idle (`dumpsys power`, `topResumedActivity`): people may be watching.
  Don't test DNS/VPN/network changes on a TV in use; use unit tests instead.
- Never weaken TLS verification. Refuse anything involving bootloader unlock, root or exploits.

## Privilege architecture (the part that's easy to get wrong)

1. **Device Owner, in process** (`PrivilegioDO.kt`): `DevicePolicyManager` APIs only — hide apps, grant permissions,
   persistent HOME, always-on VPN, screen timeout, reboot, clear another app's data. It is a fixed list of APIs, **not**
   shell powers: no arbitrary `pm`/`cmd`, no reading other apps' data. Becoming owner from the TV: `VirarDono.kt`
   (temporarily disables GMS so the account check passes; see `docs/device-owner.md`). Without an owner:
   `Congelar.kt` (`pm disable-user` via shell), `TravaSemDono.kt`, `GuardarDadosActivity`.
2. **Own shell (uid 2000)**: built-in ADB client (`AdbConnectionManager.kt`, libadb-android) pairs with the TV's
   wireless debugging (SPAKE2) and connects to itself over TLS. Pairing without a PC: `PareamentoNaTv.kt` reads the
   code from the screen through accessibility. `GuardiaoShizuku.kt` (historical name) is the single
   adb queue with self-healing. **Lending the shell** (15/11/2026, `ShizukuEmbutido.kt`, off by default, Extras/paid plan):
   the vendored Shizuku server (`shizuku/`, see `shizuku/NOTICE.md`) is started through that queue; the APK must **never
   define** `moe.shizuku.*` permissions (that blocked installing next to the Shizuku app; `RegrasEmprestimoTest` checks it).
   Clients are authorized only through the server's config after the panel PIN on the TV (`PedidoShizukuActivity`). **Lending the Device Owner** (same date, `DonoEmprestado.kt`, off by default, paid plan, only while we ARE owner):
   built-in Dhizuku server (`dhizuku/server_api`, MIT, own `DhizukuProcess` instead of the LGPL AndroidAppProcess), provider
   `<pkg>.dhizuku_server.provider`, PIN on the TV (`PedidoDhizukuActivity`). Without "full power" a client only reaches
   `IDevicePolicyManager`, through `FiltroDpm`/`RegrasDono` (never wipe/clear owner/transfer; never target our package;
   unreadable call = denied). "Full power" (process, user service, delegated scopes, other binders) is per app with PIN. `org/conscrypt/` bridges `SSLSockets.exportKeyingMaterial` for the pairing.
3. **Accessibility service** (`AutorizaShizukuService.kt`, historical name): remote keys, HOME short/long press,
   window watcher that keeps our HOME on top.

Google's launcher (`com.google.android.apps.tv.launcherx`) must stay **enabled**: Gemini chat, search result pages,
the notification dashboard and the GMS account picker live in it. Its HomeActivity has `priority=2`, which beats
any preferred-activity setting, so `Home.kt` + the accessibility service handle HOME instead. Keep the
`<queries><package launcherx/>` entry in the manifest.

## adb-only commands (receivers protected by `android.permission.DUMP`)

`am broadcast -n tv.sofaly.launcher/br.paulo.tvlauncher.ControleShizukuAdbReceiver -a <action>` (on a TV still on the old
package: `-n br.paulo.tvlauncher/.ControleShizukuAdbReceiver`; action names keep the `br.paulo.tvlauncher.` prefix, and ONLY `INICIAR`/`ESTADO` also carry `.shizuku.`, e.g.
`br.paulo.tvlauncher.shizuku.INICIAR`; every other action is `br.paulo.tvlauncher.<NAME>`, e.g. `br.paulo.tvlauncher.REINICIAR`: a wrong
name ends with `result=0` and does nothing, so confirm a restart by the new `pidof tv.sofaly.launcher`): `INICIAR`
/ `ESTADO` (shell status), `ROTULOS`, `OCULTAR --es pacote <pkg> --ez oculto true|false`, `REINICIAR` (restarts the
launcher process; shell `force-stop` can't kill a device owner with accessibility), `IA_TESTE` (open a screen via the
closed action catalog, e.g. `{"acoes":[{"tipo":"abrir_tela","tela":"previsao"}]}`), `EXTRAS --es o <cmd>`
(see `ComandosExtras.kt`), `br.paulo.tvlauncher.UNIFI --es o relato --ei horas 8` (read-only router report: UniFi uptime and
the TV's Wi-Fi events, to explain a drop). Care from afar (ideas 77-79, `CuidarDeLonge.kt`): `EXTRAS --es o cuidar` (state),
`cuidar_rodar`, `cuidar_perguntar` (opens the consent question; only a PHYSICAL remote key accepts it), `cuidar_desligar`.
It is off by default and needs the resident's consent on the TV: never turn it on at the Sala TV unless Paulo asks.
Test mute (11/12/2026, `TestMute`): the guardian's self-heal puts the launcher's `PLAY_AUDIO` back to allow; before muting a
night test with appops, mark it with `EXTRAS --es o test_mute --ei minutos N` (max 720, 0 clears, no `minutos` reads) and the
self-heal leaves the mute alone until the mark expires. With shell lending on, adb refuses it: use the MCP tool `test_mute` (OAuth) instead.
Measuring frames on a TV (23/12/2026, `MeasureRun`): before bursts of world switches or any frame measurement, mark it with
`EXTRAS --es o measuring --ei minutos N` (max 60, 0 ends, no `minutos` reads; MCP tool `measuring` when lending is on). Frame rounds that touch
the mark stay in `EXTRAS rodadas` as `measuring`, raise no slowness alert or lesson and never lower the HOME motion level (`EXTRAS movimento`); crashes, freezes and low memory still count.
`PAINEL_PIN --es pin <6-12 digits>` sets the panel PIN directly only on a TV without one; on a TV that already has a PIN
it asks on screen and only a PHYSICAL remote OK confirms (02/12/2026). While shell lending can run (mode on with plan,
or the server still up; `RegrasEmprestimo.adbSoDoDono`), a lent app reaches this receiver as adb, so these are refused:
`PAINEL_PIN`, `OCULTAR`, `EXTRAS` `migration_*`, `hospede_desligar`, `receitas_aplicar`/`receitas_desfazer`, `dormir_apps`,
`home_devolver`, `baseline_restore`, `modo_seguro_testar`, `retrato`, `sofy_ai`, `sofy_ai_test`, `screen_review`, `sofy_bench`/`_stop`/`_dump`/`_clear`, `test_mute`, `measuring`, `canal` with `--es canal` (reading is fine) and `chave` on a
PIN-protected key (`Extras.CHAVES_COM_PIN`; family keys only when turning off). Turn lending off first.

## Web panel, MCP and tunnel

- Panel: `PainelWeb.kt` on port 8080 (ports < 1024 are not allowed for apps). Pure logic with JVM tests in
  `PainelHttp.kt` / `PainelSeguranca.kt`. LAN only, Host/Origin checks, `X-Painel: 1` on POST, HttpOnly SameSite=Strict
  cookie, PBKDF2 PIN, growing lockout; destructive actions ask for the PIN again. Frontend in `assets/painel/`.
  Panel text is written in Portuguese; `i18n.js` picks the browser language and loads `i18n-<l>.js` (26 languages,
  one line per text: Portuguese key -> translation, plus `P` regexes for assembled phrases). A new panel text needs a
  line in all 26 files (`PainelI18nTest` checks they match) and each file must be in `TIPOS` in `PainelWeb.kt`.
- HTTPS at home (for installing the panel as a PWA): same panel also on port 8444 (8443 is taken by the built-in Chromecast, `mediashell`) with a certificate the TV generates on
  first use (`PainelTls.kt` + `CertificadoX509.kt`, SAN `tv`, `tv.lan`, `tv.local` + the TV's IP, names in
  `Config.PAINEL_NOMES_HTTPS`; the base name can be changed in the panel, e.g. `tv-sala`, and is stored in prefs
  `painel_tls`, used on the next certificate). The CA key is discarded right after signing (renewing = new CA, devices reinstall);
  the server key is AES-GCM-wrapped by an Android Keystore key in `noBackupFilesDir/painel-tls`. Step-by-step page:
  `/certificado` (filled server-side by `PaginaCertificado.kt`). Nothing of this goes into the repo.
- Network drive (one switch, off by default). Windows: MTP over IP (`MtpIp.kt` pure responder + `MtpNaRede.kt`, port 15740,
  announced by SSDP as `urn:microsoft-com:device:mtp:1` in `Ssdp.kt`/`AnuncioUpnp.kt`), so the TV shows in "This PC" like
  a phone; no password (the protocol has none): LAN only + an on-screen "Allow?" per computer (`mtp_permitidos` prefs,
  out of the backup). Each mounted USB drive is its own MTP storage (`MtpArmazem`, hot-plug via StoreAdded/StoreRemoved).
  Windows reconnects after a launcher restart only on a single `uuid:<udn>` byebye + alive (`Ssdp.avisoDoAparelho`); brand
  icon in `assets/upnp/`. Real-Windows findings and the PC bench (`MtpBancadaWindowsTest`): `docs/unidade-de-rede.md`. Whole server runs in `MtpIpTest`; real client: `gphoto2 --port ptpip:127.0.0.1` against
  `ONETV_MTP_SERVIR=1`. Mac/Linux/phones: WebDAV, `PainelDav.kt` at `https://<tv>:8444/dav/`, password = panel PIN with
  the same lockout; pure logic `DavLogica.kt`, server test `DavServidorTest`; `/unidade/conectar.cmd` (`ConectorWindows.kt`)
  maps it on Windows with a drive letter. SMB is impossible (port 445 < 1024): `docs/unidade-de-rede.md`.
- Panel shortcut on Windows (18/11/2026): `AnuncioUpnp` announces "<TV> · painel" in Explorer's Network whenever the panel
  runs (not tied to the drive switch; MTP joins via `mostrarMtp`) and re-announces when the IP changes (checked every
  minute). `PanelShortcut.kt`: a virtual read-only "Open the TV panel.url" (localized, `ur_atalho_nome`) at the root of
  internal storage in MTP (`MtpLoja.atalho`) and WebDAV (`Ambiente.atalho`), built with the current IP on each listing
  (`PanelShortcut.file`, cache dir; the IPs come from `HomeLan` in `:system`). A real file with the same name wins.
- MCP: `McpServidor.kt` on 127.0.0.1:8091, OAuth 2.1 (DCR + PKCE) in `McpAutorizacao.kt`, tools in `McpFerramentas.kt`.
  Reachable from outside only through `tunel/main.go` (Tailscale `tsnet`, userspace, Funnel :443), compiled to
  `libtsnet.so` by the `compilarTunel` Gradle task when Go is installed. Machine name: `sofaly-<device name>` on a new TV;
  a TV that joined Tailscale before keeps `onetv-<device name>` (`TunelTailscale.kt`).
- Encrypted full backup: `BackupCompleto.kt` + `CofreBackup.kt` (PBKDF2 150k + AES-GCM).

## Design tools (AI skills)

Taste Skill (`design-taste-frontend`), `transitions-dev` and `transitions-polish` are fetched into
`.claude/skills/` by `scripts/install-design-skills.sh` on session start (git-ignored; if a skill is
missing, run the script and read its `SKILL.md`). React Bits is reference only (no React here):
`.claude/skills/react-bits-reference/`. Use them for the website and the web panel; for the Kotlin
app only as reference. Project rules beat skill defaults (brand colours, never pink, large type,
the cross look). Details and licenses: `docs/design-tools.md`.

**Rule (Paulo, 19/11/2026): before ANY design, UI, UX or motion work** (TV screen, website, panel,
artifact, mockup), first consult these tools and any other design reference available (the design
skills, earlier studies in project files, real products of the same kind), and only then create.
Reason: what we make from defaults alone always comes out with "the same face". Say in the reply
which references shaped the result.

## Build, test, measure

- JDK 21, Android SDK 37 (compileSdk of the app and modules), Gradle wrapper 8.14, AGP 8.13, Kotlin 2.4 (2.4.21, 02/12/2026). `./gradlew assembleRelease`;
  JVM tests: `./gradlew testReleaseUnitTest` (the reference; they use Android's own org.json, vendored from AOSP android14 in the
  test-only `test-support/android-json` module, not Maven's, which parses `[1,]`, escapes `/` and handles nulls differently from the TV). `scripts/testes-puros.sh <Test>` compiles one pure
  test with kotlinc and a hand-kept file list per test; 24 of those lists were already stale on 30/11/2026, so a FALHOU there
  is not proof of a bug (AcmeClientTest via `scripts/acme-pebble.sh` still uses it).
- New user-facing strings are translated into ALL app languages in the same PR (02/12/2026, Paulo's team rule); never raise the ceiling in `app/src/test/resources/traducoes-faltando.txt`, it only goes down.
- Screen test (idea 96): `./gradlew testReleaseUnitTest -Ptelas` draws the main screens with Robolectric (native
  graphics, 960x540 dp TV, en + pt) into `app/build/telas/` and fails if text shrank, got cut, overlaps other text or
  focus vanished, compared with `app/src/test/telas/referencia.json`. Changed a screen on purpose (or fixed one)? Rerun
  with `-PtelasAtualizar` and commit the new reference. Workflow `telas.yml` runs it on every PR and every push to `main` (no path filter since 01/12/2026: #874 broke a screen from a file outside the list and passed green).
  Screens that only open with data (dialogs, requests, cast, VOD, simple mode...): `-Ptelas -PcomDados` runs
  `TelasComDadosTest`, which fills fake data (fixtures) and saves photos to `app/build/telas/com-dados/<lang>/` plus a report (never fails).
  The fixtures live in `DadosDeTeste` (per screen; fake AndroidKeyStore `ChaveiroDeTeste`, fake HTTP answers `RedeDeTeste`);
  `-Psubmenus -PcomDados` walks every focusable of those screens with data into `app/build/telas/submenus-com-dados/`.
- Android 14 forces the HOME app to `speed-profile`; `app/src/main/baseline-prof.txt` + `androidx.profileinstaller`
  provide the profile. Debug builds run in `verify` mode: don't measure performance with them.
- StrictMode (debug builds only, `DebugStrictMode.kt` guarded by `BuildConfig.DEBUG`, pinned by `DebugStrictModeGateTest`): read it with `adb logcat -s StrictMode` (disk/slow calls on the main thread, leaked closeables/registrations/activities; network on main crashes).
- Measuring: `dumpsys gfxinfo tv.sofaly.launcher reset`, return to HOME by component name 10×, `dumpsys gfxinfo`,
  and the `TvLauncher.Apps` log line (`carregar=… desenhar=…`).

## Testing limits (don't rediscover)

- `input keyevent` from adb does **not** pass through the accessibility key filter. To test the key logic without the
  remote use `EXTRAS --es o tecla --es tecla HOME [--el ms 1500]` (fake key into the same funnel, `TeclaFalsa.kt`);
  the remote's hardware itself still needs a real remote.
- `uiautomator dump` disconnects accessibility services while it runs: navigate by screenshot.
- In Developer options, "Revoke authorizations", turning debugging off, etc. drop the adb connection.
- `pm dump` / `resolve-activity` don't show the Device Owner's persistent preferred activity.
- `am dumpheap` refuses the launcher (not debuggable). `EXTRAS --es o retrato` dumps the heap from inside the process
  (gzip in `/sdcard/Android/data/tv.sofaly.launcher/files/diag/`; holds secrets: one `adb pull`, then `retrato_apagar`); read it with `python3 -I scripts/hprof_leaks.py <file>`, which prints only class/field names.

## Known bugs fixed (don't repeat)

- `pm path` output has a trailing `\r` (CRLF): split with `/\r?\n/` before trimming.
- `dumpsys package` repeats `runtime permissions:` per Android user: deduplicate, keep user 0.
- Filenames with spaces from `ls -la`: the name is fields 8+ joined, not the last token.
- A CSS class with `display` beats the UA `[hidden]` rule: keep `[hidden] { display: none !important; }`.
- `recreate()` keeps the WINDOW (DecorView, ViewRootImpl, its ViewTreeObserver) since Android 7: a listener put on any
  `viewTreeObserver` of the HOME held every old HOME forever (Sala heap dump, 04/12/2026: 6 HOMEs, 5 focus listeners each).
  In `:app` they go through `ouvintesJanela` (`WindowListeners`, removed in onDestroy) or are added/removed on the view's
  attach (`WindowListenersTest` pins it).
- TalkBack slow on the HOME (02/12/2026): Android sends TYPE_WINDOW_CONTENT_CHANGED for every change of any view, even
  ones hidden by a NO_HIDE_DESCENDANTS ancestor or under a GONE one, and a non-important ViewGroup hands its notice to
  the nearest important ancestor. No `accessibilityLiveRegion` on a container with ticking children (announce real
  changes once instead); decorative/hidden subtrees go through `ReaderQuiet` (`:ui`). Ceilings: `HomeEventosLeitorTest` (-Ptelas).
Text from JSON is read with `optText` (`core/src/shared/kotlin/br/paulo/tvlauncher/JsonText.kt`, compiled into `:core` and `:celular`), never
`optString`: Android's returns the string "null" for a JSON null (`JsonTextGateTest`, 21/12/2026).
