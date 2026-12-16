#!/usr/bin/env bash
# Prueft die IDE-Funktionen (IdeTour) gegen den echten Java-Sprachserver. In Git Bash starten.
# Optionaler Parameter: Ordner mit schon geladenem Sprachserver, sonst werden 50 MB von eclipse.org geholt.
set -eu
cd "$(dirname "$0")/.."
RUN="$(mktemp -d -t gimbal-ide-XXXXXX)"
mkdir -p "$RUN/home" "$RUN/projekt"
if [ $# -gt 0 ]; then mkdir -p "$RUN/home/lsp"; cp -r "$1"/jdtls-* "$RUN/home/lsp/"; fi
mvn -q -B -Dbuild.dir=build test-compile dependency:build-classpath -Dmdep.outputFile=build/cp.txt
java -cp "build/test-classes;build/classes;$(cat build/cp.txt)" \
  -Dgimbal.home="$(cygpath -w "$RUN/home")" -Dtour.repo="$(cygpath -w "$RUN/projekt")" \
  -Dtour.out="$(cygpath -w "$RUN/shots")" 'dev.gimbal.IdeTour$Start'
echo "Ordner: $RUN"
