#!/bin/sh
# Noite do emulador: liga um Android TV 14 sem tela, instala o APK mais novo da Release pública, abre cada tela do
# launcher, tira foto, procura crash e manda tudo ao Worker (UPLOAD_URL, com UPLOAD_TOKEN). Provado à mão em 27/11/2026.
# Variáveis (vindas do Worker): UPLOAD_URL, UPLOAD_TOKEN, RUN_ID, APK_REPO (ex.: ChrnX0/sofaly).
t0=$(date +%s)
LOG=/log.txt
el() { echo "[$(( $(date +%s) - t0 ))s] $*" | tee -a $LOG; }
put() {  # put <nome> <arquivo> <content-type>
  curl -s -m 60 -X PUT -H "Authorization: Bearer $UPLOAD_TOKEN" -H "Content-Type: $3" --data-binary "@$2" \
    "$UPLOAD_URL/$RUN_ID/$1" > /dev/null || echo "upload falhou: $1" >> $LOG
}
finish() { el "FIM ($1)"; put log.txt $LOG text/plain; [ -f /report.json ] && put report.json /report.json application/json; exit 0; }

export ANDROID_HOME=/sdk ANDROID_SDK_ROOT=/sdk
SM=/sdk/cmdline-tools/latest/bin/sdkmanager
A=/sdk/platform-tools/adb
IMG="system-images;android-34;android-tv;x86"

mkdir -p /sdk/cmdline-tools /sdk/licenses && cd /sdk/cmdline-tools
curl -sSLo t.zip https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip && unzip -q t.zip && mv cmdline-tools latest
# Aceitar as licenças do SDK gravando o hash delas (o "yes | sdkmanager --licenses" travou dentro do container).
printf '\n24333f8a63b6825ea9c5514f83c2829b004d1fee\n' > /sdk/licenses/android-sdk-license
timeout 1200 $SM "platform-tools" "emulator" "$IMG" > /dev/null 2>&1
[ -x /sdk/emulator/emulator ] || finish "sdk não instalou"
el "sdk ok"

# AVD feito à mão (o avdmanager travou dentro do container).
mkdir -p /root/.android/avd/tv.avd
printf 'avd.ini.encoding=UTF-8\npath=/root/.android/avd/tv.avd\ntarget=android-34\n' > /root/.android/avd/tv.ini
cat > /root/.android/avd/tv.avd/config.ini <<CFG
image.sysdir.1=system-images/android-34/android-tv/x86/
tag.id=android-tv
abi.type=x86
hw.cpu.arch=x86
hw.cpu.ncore=2
hw.ramSize=2048
hw.lcd.width=1920
hw.lcd.height=1080
hw.lcd.density=320
hw.keyboard=yes
hw.dPad=yes
disk.dataPartition.size=4G
hw.gpu.enabled=yes
hw.gpu.mode=swiftshader_indirect
CFG
# Chave do adb criada ANTES do boot: o emulador já nasce confiando nela (sem a janela "Permitir depuração USB?",
# que na rodada de 29/11 cobriu 4 das 7 fotos).
$A start-server > /dev/null 2>&1
/sdk/emulator/emulator -avd tv -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot -accel on > /emu.log 2>&1 &
timeout 300 $A wait-for-device
b=0; for i in $(seq 1 120); do b=$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r'); [ "$b" = "1" ] && break; sleep 5; done
[ "$b" = "1" ] || { tail -30 /emu.log >> $LOG; finish "emulador não iniciou"; }
el "android pronto"
$A root > /dev/null 2>&1; sleep 3; $A wait-for-device
ROOT=$($A shell id -u | tr -d '\r')

# APK: a Release mais nova (inclui o canal teste), o mesmo arquivo que as TVs baixam.
# A mais nova pela lista pública (releases.atom, sem limite da API): inclui o canal teste, como a Sala.
NEWEST=$(curl -s -m 30 "https://github.com/$APK_REPO/releases.atom" | grep -o 'releases/tag/v[0-9]*' | head -1 | sed 's#.*/##')
if [ -n "$NEWEST" ]; then
  REL='[{"tag_name":"'$NEWEST'","assets":[{"name":"sofaly-launcher.apk","browser_download_url":"https://github.com/'$APK_REPO'/releases/download/'$NEWEST'/sofaly-launcher.apk"}]}]'
else
  REL=$(curl -s -m 30 "https://api.github.com/repos/$APK_REPO/releases?per_page=1")
fi
# A API sem token tem limite de 60 pedidos/hora por IP (e o IP do Cloudflare é compartilhado):
# se ela recusar, usa o link direto da última Release estável, que não passa pela API.
TAG=$(echo "$REL" | jq -r '.[0].tag_name? // empty' 2>/dev/null)
URL=$(echo "$REL" | jq -r '.[0].assets[]? | select(.name=="sofaly-launcher.apk") | .browser_download_url' 2>/dev/null)
if [ -z "$URL" ]; then
  el "API do GitHub: $(echo "$REL" | jq -r '.message? // "sem resposta"' 2>/dev/null | head -c 120)"
  TAG=latest
  URL="https://github.com/$APK_REPO/releases/latest/download/sofaly-launcher.apk"
fi
curl -sSfLo /app.apk "$URL" || finish "sem APK na Release ($URL)"
INST=$(timeout 300 $A install -r /app.apk 2>&1 | tail -1)
el "instalado $TAG: $INST"
PKG=tv.sofaly.launcher
NS=br.paulo.tvlauncher
VC=$($A shell dumpsys package $PKG | grep -m1 versionCode | sed 's/.*versionCode=\([0-9]*\).*/\1/')

# As telas: todas as activities do manifesto (com root dá para abrir até as não exportadas).
ACTS=$($A shell dumpsys package $PKG | grep -o "$PKG/[A-Za-z0-9_.]*Activity" | sed "s#$PKG/##" | sort -u)
$A logcat -c
echo '{"run":"'$RUN_ID'","tag":"'$TAG'","version_code":"'$VC'","root":"'$ROOT'","screens":[' > /report.json
first=1; n=0; bad=0
for act in $ACTS; do
  case "$act" in .*) full="$NS$act" ;; *) full="$act" ;; esac
  short=$(echo "$full" | sed 's/.*\.//')
  $A shell am force-stop $PKG > /dev/null 2>&1
  out=$($A shell am start -W -n "$PKG/$full" 2>&1 | tr -d '\r' | grep -m1 "Status\|Error" )
  sleep 6
  # Janela do sistema por cima (ex.: depuração USB): fecha e espera de novo.
  if $A shell dumpsys activity activities | grep -m1 topResumedActivity | grep -q systemui; then
    $A shell input keyevent KEYCODE_BACK; sleep 3; fi
  front=$($A shell dumpsys activity activities | grep -m1 "topResumedActivity" | sed 's/.*{[^ ]* [^ ]* \([^ ]*\).*/\1/' | tr -d '\r')
  $A exec-out screencap -p > "/s-$short.png" && put "screens/$short.png" "/s-$short.png" image/png
  crash=$($A logcat -d -b crash | grep -c "FATAL EXCEPTION")
  [ "$crash" -gt 0 ] && { bad=$((bad+1)); $A logcat -d -b crash | tail -40 > "/c-$short.txt"; put "crashes/$short.txt" "/c-$short.txt" text/plain; $A logcat -c; }
  [ $first = 1 ] || echo ',' >> /report.json; first=0
  printf '{"screen":"%s","start":"%s","front":"%s","crash":%s}' "$short" "$out" "$front" "$crash" >> /report.json
  n=$((n+1))
done
echo '],"count":'$n',"crashed":'$bad',"seconds":'$(( $(date +%s) - t0 ))'}' >> /report.json
el "telas: $n, com crash: $bad"
# Como uma pessoa: abre o launcher, aceita a 1ª opção ("Essencial") e fotografa a tela inicial que aparece.
$A shell am force-stop $PKG > /dev/null 2>&1
$A shell am start -W -n "$PKG/$NS.MainActivity" > /dev/null 2>&1; sleep 6
$A shell input keyevent KEYCODE_DPAD_CENTER; sleep 10
# No emulador o adbd escuta na rede, então o shell próprio do Sofaly pede "Permitir depuração USB?" (numa TV real a
# depuração sem fio começa desligada). A foto guarda a janela como prova; depois ela é fechada e a home é fotografada.
if $A shell dumpsys activity activities | grep -m1 topResumedActivity | grep -q systemui; then
  $A exec-out screencap -p > /s-dlg.png && put screens/Home-system-dialog.png /s-dlg.png image/png
  $A shell input keyevent KEYCODE_BACK; sleep 4; fi
$A exec-out screencap -p > /s-home.png && put screens/Home-after-setup.png /s-home.png image/png
hc=$($A logcat -d -b crash | grep -c "FATAL EXCEPTION")
[ "$hc" -gt 0 ] && { $A logcat -d -b crash | tail -40 > /c-home.txt; put crashes/Home-after-setup.txt /c-home.txt text/plain; }
el "tela inicial depois da escolha: crash=$hc"
finish ok
