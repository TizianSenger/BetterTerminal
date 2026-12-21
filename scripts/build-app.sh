#!/usr/bin/env bash
# Wie build-app.ps1, aber fuer Linux. Muss auf einem Linux-Rechner laufen (JDK 21, Maven), denn JavaFX und
# jpackage bauen nur fuer das System, auf dem sie gestartet werden. Noch nicht auf echtem Linux erprobt.
set -euo pipefail
cd "$(dirname "$0")/.."
[ "$(uname -s)" = Linux ] || { echo "Dieses Skript ist fuer Linux. Unter Windows: scripts/build-app.ps1" >&2; exit 1; }
[ -d "${JAVA_HOME:?JAVA_HOME muss auf ein JDK 21 zeigen}/jmods" ] || { echo "JAVA_HOME ist kein vollstaendiges JDK" >&2; exit 1; }

[ ! -d .cache/bundle ] || rm -r ./.cache/bundle
SRC=src/main/java/dev/gimbal/lsp/JavaServer.java
VERSION=$(grep -oP 'VERSION = "\K[^"]+' "$SRC")
FILE=$(grep -oP 'jdt-language-server-[^"]+\.tar\.gz' "$SRC")
SHA=$(grep -oP 'SHA256 = "\K[0-9a-f]{64}' "$SRC")
mkdir -p .cache ".cache/bundle/jdtls-$VERSION"
[ -f ".cache/$FILE" ] || { curl -fSL -o ".cache/$FILE.part" "https://download.eclipse.org/jdtls/milestones/$VERSION/$FILE"; mv ".cache/$FILE.part" ".cache/$FILE"; }
echo "$SHA  .cache/$FILE" | sha256sum -c --quiet
tar -xzf ".cache/$FILE" -C ".cache/bundle/jdtls-$VERSION"

# Node und die Sprachserver fuer Python, TypeScript, HTML, CSS, JSON, YAML und Bash
NODE=$(grep -oP '"version": "\K[^"]+' scripts/servers/node.json)
NODE_SHA=$(grep -oP '"linux": "\K[^"]+' scripts/servers/node.json)
NODE_FILE="node-$NODE-linux-x64.tar.xz"
[ -f ".cache/$NODE_FILE" ] || { curl -fSL -o ".cache/$NODE_FILE.part" "https://nodejs.org/dist/$NODE/$NODE_FILE"; mv ".cache/$NODE_FILE.part" ".cache/$NODE_FILE"; }
echo "$NODE_SHA  .cache/$NODE_FILE" | sha256sum -c --quiet
mkdir -p .cache/bundle/node
tar -xJf ".cache/$NODE_FILE" -C .cache/bundle/node --strip-components=2 "node-$NODE-linux-x64/bin/node"
(cd scripts/servers && npm ci --ignore-scripts --no-audit --no-fund --silent)
node scripts/servers/pack.js .cache/bundle/servers

# FFmpeg zum Bearbeiten von Videos und Ton (LGPL-Fassung)
FFMPEG_FILE=$(node -p 'require("./scripts/servers/ffmpeg.json").linux.file')
FFMPEG_URL=$(node -p 'require("./scripts/servers/ffmpeg.json").linux.url')
FFMPEG_SHA=$(node -p 'require("./scripts/servers/ffmpeg.json").linux.sha256')
[ -f ".cache/$FFMPEG_FILE" ] || { curl -fSL -o ".cache/$FFMPEG_FILE.part" "$FFMPEG_URL"; mv ".cache/$FFMPEG_FILE.part" ".cache/$FFMPEG_FILE"; }
echo "$FFMPEG_SHA  .cache/$FFMPEG_FILE" | sha256sum -c --quiet
mkdir -p .cache/bundle/ffmpeg
tar -xJf ".cache/$FFMPEG_FILE" -C .cache/bundle/ffmpeg --strip-components=2 "${FFMPEG_FILE%.tar.xz}/bin/ffmpeg"
tar -xJf ".cache/$FFMPEG_FILE" -C .cache/bundle/ffmpeg --strip-components=1 "${FFMPEG_FILE%.tar.xz}/LICENSE.txt"

# Modelle fuer die Bildbearbeitung; Quellen, Lizenzen und Pruefsummen in scripts/servers/ai.json
mkdir -p .cache/bundle/ai
node -p 'require("./scripts/servers/ai.json").models.map(m => [m.file, m.url, m.sha256].join(" ")).join("\n")' | while read -r FILE URL SHA; do
  [ -f ".cache/ai-$FILE" ] || { curl -fSL -o ".cache/ai-$FILE.part" "$URL"; mv ".cache/ai-$FILE.part" ".cache/ai-$FILE"; }
  echo "$SHA  .cache/ai-$FILE" | sha256sum -c --quiet
  cp ".cache/ai-$FILE" ".cache/bundle/ai/$FILE"
done
cp scripts/servers/ai-licenses/* .cache/bundle/ai/

mvn -q -B clean package -Dbuild.dir=build

# Schneller starten (AppCDS), wie in build-app.ps1
"$JAVA_HOME/bin/jlink" --add-modules ALL-MODULE-PATH --no-man-pages --no-header-files --compress zip-6 --generate-cds-archive --output build/runtime
if [ -f "$JAVA_HOME/lib/src.zip" ]; then cp "$JAVA_HOME/lib/src.zip" build/runtime/lib/; fi
[ ! -d dist/gimbal ] || rm -r ./dist/gimbal
JAR=$(basename build/app/gimbal-*.jar)
"$JAVA_HOME/bin/jpackage" --type app-image --name gimbal --app-version 1.0.0 --vendor Gimbal \
  --runtime-image build/runtime --input build/app --main-jar "$JAR" --main-class dev.gimbal.Launcher \
  --app-content .cache/bundle --icon src/main/resources/dev/gimbal/icon/gimbal-256.png --dest dist \
  --java-options '-Xmx2g' --java-options '-Dgimbal.bundle=$ROOTDIR/lib/bundle' \
  --java-options '-XX:+AutoCreateSharedArchive' --java-options '-XX:SharedArchiveFile=$ROOTDIR/lib/app/gimbal.jsa' --java-options '-Xlog:cds=off,cds+dynamic=off'
echo "Fertig: dist/gimbal/bin/gimbal"
