#!/bin/bash
# Monta a galeria de mentira só com as ferramentas do SDK (sem Gradle). Saída: prova/galeria.apk
set -euo pipefail
cd "$(dirname "$0")"
B=$ANDROID_HOME/build-tools/36.0.0; J=$ANDROID_HOME/platforms/android-36/android.jar
rm -rf m && mkdir -p m/assets m/c
python3 - <<'P'
import os, random
from PIL import Image
random.seed(7)
def foto(nome, l, a, orient=None):
    im = Image.effect_noise((l, a), 90).convert('RGB')
    for x in range(l // 2):                       # metade esquerda do arquivo vermelha: diz se girou certo
        pass
    im.paste((220, 20, 20), (0, 0, l // 2, a))
    ex = Image.Exif()
    if orient: ex[0x0112] = orient
    im.save('m/assets/' + nome, quality=90, exif=ex)
foto('emPe.jpg', 1600, 1200, 6)                   # guardada deitada, com "gire 90 graus"
for n in ('a.jpg', 'b.jpg', 'c.jpg', 'd.jpg', 'e.jpg', 'f.jpg', 'nuvem.jpg'): foto(n, 1400 + 40 * ord(n[0]) % 300, 900)
P
$B/aapt2 link -o m/base.apk -I "$J" --manifest AndroidManifest.xml -A m/assets
javac -nowarn -source 11 -target 11 -classpath "$J" -d m/c *.java 2>&1 | grep -v warning || true
$B/d8 --min-api 29 --lib "$J" --output m $(find m/c -name '*.class')
(cd m && zip -q base.apk classes.dex)
$B/zipalign -f 4 m/base.apk m/al.apk
keytool -genkeypair -keystore m/k.jks -storepass provaprova -keypass provaprova -alias k -keyalg RSA -keysize 2048 -validity 5 -dname CN=prova 2>/dev/null
$B/apksigner sign --ks m/k.jks --ks-pass pass:provaprova --out ../galeria.apk m/al.apk
ls -l ../galeria.apk
