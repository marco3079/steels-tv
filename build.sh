#!/bin/bash
# Compila o Steel's TV sem Gradle: aapt2 -> javac -> d8 -> zipalign -> apksigner.
# A versão é o commit: o hash e o número de commits entram no APK (Version.java).
#
# Ferramentas:
#   - GitHub Actions / Linux: usa $ANDROID_HOME e o java do PATH.
#   - Windows (Git Bash): usa a pasta $STEELS_SDK (padrão %LOCALAPPDATA%/steels-tv-sdk) com
#     jdk-17*/ e android-11/ (build-tools 30.0.3 + android.jar). Veja o README.
# Assinatura: KEYSTORE_FILE + KEYSTORE_PASS (+ KEY_ALIAS), ou keystore.properties local,
#   ou, na falta dos dois, uma chave de teste gerada na hora (debug.keystore).
set -e
P="$(cd "$(dirname "$0")" && (pwd -W 2>/dev/null || pwd))"
cd "$P"

if [ -n "$ANDROID_HOME" ] && [ -d "$ANDROID_HOME/build-tools" ]; then
  BT="$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)"
  AJ="$(ls -d "$ANDROID_HOME"/platforms/android-* | sort -V | tail -1)/android.jar"
  X=""; JAVA=java; JAVAC=javac; KEYTOOL=keytool
else
  SDK="${STEELS_SDK:-$(cygpath -m "$LOCALAPPDATA" 2>/dev/null || echo "$HOME")/steels-tv-sdk}"
  BT="$SDK/android-11"; AJ="$SDK/android-11/android.jar"; X=".exe"
  J="$(ls -d "$SDK"/jdk-17* | head -1)/bin"
  JAVA="$J/java.exe"; JAVAC="$J/javac.exe"; KEYTOOL="$J/keytool.exe"
fi
[ -f "$AJ" ] || { echo "Android SDK não encontrado (veja o README)"; exit 1; }

# ---- versão = commit ----
SHA="$(git rev-parse HEAD 2>/dev/null || echo desconhecido)"
NUM="$(git rev-list --count HEAD 2>/dev/null || echo 1)"
DATE="$(git log -1 --format=%cI 2>/dev/null || echo '')"
MSG="$(git log -1 --format=%s 2>/dev/null | sed -e 's/[\\]/&&/g' -e 's/"/\\"/g')"
REPO="${GITHUB_REPOSITORY:-$(git remote get-url origin 2>/dev/null | sed -E 's#^.*github\.com[:/]+##; s#\.git$##; s#/$##')}"
REPO="${REPO:-marco3079/steels-tv}"

rm -rf out; mkdir -p out/gen/br/steels/tv out/cls out/dex
cat > out/gen/br/steels/tv/Version.java <<JAVA
package br.steels.tv;

/** Gerado pelo build.sh: a versão instalada é o commit. */
final class Version {
    static final String COMMIT = "$SHA";
    static final int NUMBER = $NUM;
    static final String DATE = "$DATE";
    static final String MESSAGE = "$MSG";
    static final String REPO = "$REPO";
}
JAVA

"$BT/aapt2$X" compile --dir res -o out/res.zip
"$BT/aapt2$X" link -o out/base.apk -I "$AJ" --manifest AndroidManifest.xml --java out/gen \
  --min-sdk-version 21 --target-sdk-version 30 --version-code "$NUM" --version-name "${SHA:0:7}" out/res.zip
"$JAVAC" -encoding UTF-8 -source 8 -target 8 -nowarn -Xlint:-options -bootclasspath "$AJ" \
  -classpath "$BT/core-lambda-stubs.jar" -d out/cls $(find src out/gen -name '*.java')
"$JAVA" -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 21 --lib "$AJ" \
  --output out/dex $(find out/cls -name '*.class')
if command -v zip >/dev/null 2>&1; then (cd out/dex && zip -q -j ../base.apk classes.dex)
else (cd out/dex && "$BT/aapt$X" add ../base.apk classes.dex >/dev/null); fi
"$BT/zipalign$X" -f 4 out/base.apk out/aligned.apk

# ---- assinatura ----
if [ -z "$KEYSTORE_FILE" ] && [ -f keystore.properties ]; then . ./keystore.properties; fi
if [ -z "$KEYSTORE_FILE" ]; then
  KEYSTORE_FILE=debug.keystore; KEYSTORE_PASS=android; KEY_ALIAS=steels
  [ -f debug.keystore ] || "$KEYTOOL" -genkeypair -keystore debug.keystore -storepass android -keypass android \
    -alias steels -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=SteelsTV" >/dev/null 2>&1
  echo "AVISO: assinado com chave de teste (não atualiza por cima da versão oficial)."
fi
"$JAVA" -jar "$BT/lib/apksigner.jar" sign --ks "$KEYSTORE_FILE" --ks-key-alias "${KEY_ALIAS:-steels}" \
  --ks-pass "pass:$KEYSTORE_PASS" --key-pass "pass:$KEYSTORE_PASS" --out SteelsTV.apk out/aligned.apk
rm -f SteelsTV.apk.idsig
printf '{"commit":"%s","numero":%s,"data":"%s","mensagem":"%s","repositorio":"%s"}\n' \
  "$SHA" "$NUM" "$DATE" "$MSG" "$REPO" > out/versao.json
echo "OK: SteelsTV.apk  versão ${SHA:0:7} (nº $NUM)"
