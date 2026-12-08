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
  screenshot of the TV (`takeScreenshot`) to show on the family member's phone. It does not read other apps' content for
  any other purpose, does not log text, and does not send anything off the home network.
- Alternative tried and dropped: `RoleManager.ROLE_HOME` / preferred activity — ignored by Google TV (launcherx has priority 2).
- Prominent disclosure: shown before the system Accessibility settings open; the person must press "Agree" with the remote.

**2. Shell through Wireless debugging (ADB over TLS, paired on the TV itself)**
- Why: the TV has no other way to grant `WRITE_SECURE_SETTINGS` (private DNS), `PACKAGE_USAGE_STATS` (sort apps by use),
  and "Alarms & reminders". Pairing needs the person to open Developer options and type the 6-digit code on Sofaly's
  own keypad (this build never reads it from the Settings screen); the code never leaves the TV.
- Not in this build: installing APKs (no `REQUEST_INSTALL_PACKAGES`, no `pm install`), self-update (the store updates
  Sofaly), freezing other apps through the shell (`pm disable-user`). Only when Sofaly is the Device Owner can the person
  hide an app with the official `DevicePolicyManager.setApplicationHidden`, reversible from the same menu.

**3. Device Owner (optional, only set by the person through ADB / setup)**
- Why: kiosk-style "simple mode" for an older relative: hide apps, keep Sofaly as HOME, always-on VPN for parental DNS.
  Uses only `DevicePolicyManager` APIs. Never wipes, never transfers ownership. This build cannot make itself Device Owner (the
  on-TV trick that briefly disables Google Play services is removed here, `PlayPolicy.Power.DEVICE_OWNER_TRICK`); it is set from a computer with `dpm set-device-owner`.

**4. No lending of powers** — this build does not share the shell or Device Owner with other apps (no Shizuku- or
Dhizuku-compatible server components in the manifest).

**4c. All files access (`MANAGE_EXTERNAL_STORAGE`)** — declared for core functionality: file manager and backup/restore. The TV has no system file picker (Google TV ships only a stub), so the app has its own Files tab, a network drive (WebDAV/MTP) so a computer can copy files to the TV or to a USB drive, a nightly encrypted backup that can be copied to a USB drive, and recordings saved to a USB drive. The person turns the access on once; nothing is read or uploaded for any other purpose, and the app never lists or sends the files anywhere on its own.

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
tools that read, photograph or click other apps' screens (`elementos_na_tela`, `tocar_elemento`, `ver_tela`) are not included (`PlayPolicy.kt`). The accessibility service only acts on
the person's own key presses and on routines the person set up.

**8. Payments** — This build has no purchases, subscriptions or external payment links. Every feature is available to every
user.

**9. Family features (off by default)** — "Family TVs" lets TVs on the same Tailscale account sync pause/position
and pass "continue watching" between them; only commands travel, never video. "Sound on headphones" serves the
app's OWN player audio over the home LAN (private IPs only, port 8097) to up to 4 phones while the user keeps it on;
no MediaProjection, no other apps' audio. "Video message" accepts a ≤30 s video from family via the home's own link,
only after the resident turns it on, and stores it on the TV only. No new Android permissions.

Test access: no account needed. To see the help-from-afar flow, open Settings › Care from afar.
