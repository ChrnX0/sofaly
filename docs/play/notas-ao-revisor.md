# Notas ao revisor (Play Console › Conteúdo do app / Acesso ao app / Declarações)

Princípio decidido pelo Paulo: **transparência absoluta**. Cada poder vai declarado com o motivo e o caminho descartado.
Texto em inglês (o revisor lê em inglês); colar no campo "Notas para o revisor" e nas declarações de cada permissão.

---

Sofaly is a home screen (launcher) for Google TV / Android TV, built for older and non-technical people: big letters,
fewer buttons, and a family member can help from afar. Everything below is **off by default** and turned on by the
person at the TV, with an on-screen explanation. Sofaly has no user accounts, ads, or analytics or telemetry of its own. The Google ML Kit library bundled for on-device subtitle translation sends Google's standard diagnostics (device model, OS and app version, per-installation ID, event and error codes) to Google; it is declared in Data safety. Our small API (api.sofaly.tv) only relays podcast search,
podcast transcripts and Pro weather to their providers (keys stay server-side); it receives the request, never an account. One opt-in exception, "Help other homes" (off by default, asked once on the TV with a screen that lists what goes and what never leaves): once a day it sends a small package of closed-list fields to api.sofaly.tv: app version, device maker/model, Android version, RAM and disk size, 32/64-bit, a code that changes every day, and up to 20 repair cases (area, cause, what changed before, the package of the app that failed, coarse device state). No free text, no app list, no account. It is declared in Data safety.

**1. Accessibility service (`AccessibilityService`, declared with `isAccessibilityTool=false`)**
- Why: Google TV's own launcher has a higher HOME priority than any third-party launcher, so the HOME button would
  always go back to it. The service (a) sends HOME presses to Sofaly, (b) lets long-press keys open favourite apps,
  (c) lets the family's remote help reach the TV; (d) when the person asks for it from the home web panel (LAN, PIN), takes a
  screenshot of the TV (`takeScreenshot`) to show on the family member's phone; (e) only while the person is pairing the
  shell (item 2), reads the 6-digit pairing code from the Android Settings screen so they do not have to type it. It does
  not read other apps' content for any other purpose, does not log text, and does not send anything off the home network.
- Alternative tried and dropped: `RoleManager.ROLE_HOME` / preferred activity — ignored by Google TV (launcherx has priority 2).
- Prominent disclosure: shown before the system Accessibility settings open; the person must press "Agree" with the remote.

**2. Shell through Wireless debugging (ADB over TLS, paired on the TV itself)**
- Why: the TV has no other way to grant `WRITE_SECURE_SETTINGS` (private DNS), `PACKAGE_USAGE_STATS` (sort apps by use),
  and "Alarms & reminders". Pairing needs the person to open Developer options and type the 6-digit code on Sofaly's
  own keypad, or lets Sofaly read it from the Settings screen through the accessibility service, only during pairing and
  only after the person agreed to the accessibility notice (item 1); the code never leaves the TV
  (`PlayPolicy.Power.READ_PAIRING_CODE`).
- Not in this build: installing APKs (no `REQUEST_INSTALL_PACKAGES`, no `pm install`; when the person sends an APK to the
  TV panel, Sofaly only opens that app's page in the Play Store, and shows an error if the app is not on the Play),
  self-update (the store updates Sofaly), freezing other apps through the shell (`pm disable-user`), a free shell command
  for AI assistants (`executar_shell`). Only when Sofaly is the Device Owner can the person hide an app with the official
  `DevicePolicyManager.setApplicationHidden`, reversible from the same menu (`PlayPolicy.Power.FREEZE_AS_OWNER`).
- Optional start of the official Shizuku app: after the panel PIN, Sofaly can start the Shizuku app installed from the
  Play Store through this same shell (`OFFICIAL_SHIZUKU_START`). Sofaly runs no Shizuku server of its own; Shizuku asks
  the person to authorize each app.

**3. Device Owner (optional, only set by the person through ADB / setup)**
- Why: kiosk-style "simple mode" for an older relative: hide apps, keep Sofaly as HOME, always-on VPN for parental DNS.
  Uses only `DevicePolicyManager` APIs. Never wipes, never transfers ownership. It can be set from a computer with `dpm set-device-owner`, or from the TV itself: that on-TV path
  briefly disables Google Play services so Android's account check lets `dpm set-device-owner` pass, and it runs only after a
  confirmation window that lists exactly what will be done and that the person accepts (`VirarDono.perguntar`,
  `PlayPolicy.Power.DEVICE_OWNER_TRICK`). Play services are enabled again right after, whatever happens.
- The Device Owner can delegate app-management scopes to one app the person picks, through Android's official
  `setDelegatedScopes`, after the panel PIN; the person can revoke it (`DELEGATE_OWNER_SCOPES`).

**4. No lending servers** — this build does not run a Shizuku- or Dhizuku-compatible server and does not share the
shell with other apps (no such components in the manifest). The only related features are the two official mechanisms
named in items 2 and 3 (starting the official Shizuku app, and Android's own delegated scopes). No VPN pinning and no
ad-blocking network engine in this build (`HOME_VPN` stays out).

**4b. Video sources the person brings (IPTV lists and add-ons)** — Sofaly ships **no channel, playlist, add-on or content
of its own**. The person may type the address and login of a TV list (Xtream or M3U) they already have, or install a
Stremio-style add-on whose `stream` feature tells the player where to play from. Both sit behind a notice with an "Agree"
button saying that the person is responsible for the content and rights of what they add (`ListTerms`, add-on terms), and
Sofaly suggests no list and no `stream` add-on. Without a list the feature is empty. The official live TV catalog is made
only of channels the broadcasters publish themselves, played in YouTube's embedded player (IFrame API), with nothing
drawn over the video. Without a list, those screens open empty, so the app can be reviewed with no list at all.

**4c. All files access (`MANAGE_EXTERNAL_STORAGE`)** — declared for core functionality: file manager and backup/restore. The TV has no system file picker (Google TV ships only a stub), so the app has its own Files tab, a network drive (WebDAV/MTP) so a computer can copy files to the TV or to a USB drive, a nightly encrypted backup that can be copied to a USB drive, and recordings saved to a USB drive. The person turns the access on once; nothing is read or uploaded for any other purpose, and the app never lists or sends the files anywhere on its own.

**4d. Storage on Android 10 only (`READ_EXTERNAL_STORAGE` / `WRITE_EXTERNAL_STORAGE`, `maxSdkVersion=29`)** — Android 10 has no all-files access, so the same TV file picker (photos, videos, podcast lists, backups) asks for the ordinary storage permission the first time it is opened. It is not declared on Android 11 and later.

**5. Notification listener** — in this build, OFF until the person agrees. Turning on "Now playing" (screensaver, screen captions) opens a full-screen notice (`NotificacaoAvisoActivity`) that says what is read (notifications of other apps: app, title, text; and what other apps are playing), what for (screensaver, quick panel, "Now playing"), that it stays only in the TV's memory (never on disk, never sent off the TV) and that it can be turned off in Android's Notification access. Nothing is switched on before "I agree" (`NotificationConsent`). After "I agree" Sofaly opens Android's own "Notification access" screen, where the person switches it on; only if that screen does not exist on the device does it fall back to its own shell.

**5b. Page video finder in the browser** — in this build. It looks at the addresses the web page itself loads and offers "Play in Sofaly" for a video the page already shows; it does not download, store or send anything, and does not bypass DRM.

**6. Help from afar (family)**
- The only action is a help request started by the person: holding BACK for 3 s. Consent is given on the TV, with a
  physical remote key, and can be withdrawn at any time. Nothing is sent unless the person presses the button. No
  location, no screen recording, no activity monitoring, and no automatic "TV not turned on" or daily check-in
  messages in this build (`CUIDAR_FAMILIA=false` on Play).

**7. AI assistants (MCP) and web panel** — the person's own Claude/ChatGPT can control the TV through a closed action
catalog, over the person's own Tailscale account. Every action shows a notice on the TV. Shell commands from AI are
blocked by default and need the PIN. **AI never uses the accessibility service in this build**: keys the assistant asks
for go through the paired shell (`input keyevent`), HOME opens Sofaly by Intent, text goes through `input text`, and the
tools that read, photograph or click other apps' screens (`elementos_na_tela`, `tocar_elemento`, `ver_tela`) are not included (`PlayPolicy.kt`), nor is `instalar_apk`. The accessibility service only acts on
the person's own key presses and on routines the person set up.

**8. Payments** — This build has no purchases, subscriptions or external payment links. Every feature is available to every
user.

**9. Family features (off by default)** — "Family TVs" lets TVs on the same Tailscale account sync pause/position
and pass "continue watching" between them; only commands travel, never video. "Sound on headphones" serves the
app's OWN player audio over the home LAN (private IPs only, port 8097) to up to 4 phones while the user keeps it on;
no MediaProjection, no other apps' audio. "Video message" accepts a ≤30 s video from family via the home's own link,
only after the resident turns it on, and stores it on the TV only. No new Android permissions.

Test access: no account needed. To see the help-from-afar flow, open Settings › Care from afar.
