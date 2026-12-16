#!/usr/bin/env bash
# Erneuert docs/bilder. In Git Bash starten, vorher scripts/fetch-bundle.ps1 ausfuehren.
# Ein voruebergehendes Laufwerk N: sorgt fuer neutrale Pfade in den Bildern.
set -eu
cd "$(dirname "$0")/.."
PROJECT="$PWD"
[ -d .cache/bundle ] || { echo "Erst scripts/fetch-bundle.ps1 ausfuehren" >&2; exit 1; }
[ ! -e /n ] && [ ! -e N:/ ] || { echo "Laufwerk N: ist schon belegt" >&2; exit 1; }
RUN="$(mktemp -d -t gimbal-docs-XXXXXX)"
mkdir -p "$RUN/home/projekte" "$RUN/home/dokumente" "$RUN/home/downloads" "$RUN/profil" "$RUN/server"
mvn -q -B -Dbuild.dir=build test-compile dependency:build-classpath -Dmdep.outputFile=build/cp.txt

G="git -c user.name=Ada -c user.email=ada@example.invalid -c init.defaultBranch=main -c core.safecrlf=false"
$G init -q --bare "$RUN/server/demo.git"
$G clone -q "$RUN/server/demo.git" "$RUN/demo" 2>/dev/null
cd "$RUN/demo"
printf '<project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion>\n<groupId>demo</groupId><artifactId>demo</artifactId><version>1</version>\n<properties><maven.compiler.release>21</maven.compiler.release></properties></project>\n' > pom.xml
printf 'target/\n' > .gitignore; printf 'Demo\n' > LIESMICH.txt
$G add -A; $G commit -qm "Projekt angelegt"; $G push -q -u origin HEAD
printf 'Version 2\n' >> LIESMICH.txt; $G commit -qam "Anleitung ergaenzt"
printf 'Version 3\n' >> LIESMICH.txt; printf 'logs/\n' >> .gitignore; $G add .gitignore
cd "$PROJECT"

printf '{"version":2,"weather":{"city":"Hamburg","latitude":53.5507,"longitude":9.993},"window":{"width":1180,"height":740},"lsp":{"trusted":["N:\\\\demo"]}}' > "$RUN/profil/settings.json"
subst.exe N: "$(cygpath -w "$RUN")"
trap 'MSYS_NO_PATHCONV=1 subst.exe N: /d' EXIT # sonst macht Git Bash aus /d einen Pfad
java -cp "build/test-classes;build/classes;$(cat build/cp.txt)" -Duser.home='N:\home' -Dgimbal.home='N:\profil' \
  -Dgimbal.bundle="$(cygpath -w "$PROJECT/.cache/bundle")" -Dtour.repo='N:\demo' -Dtour.out="$(cygpath -w "$RUN/shots")" 'dev.gimbal.DocsTour$Start'
mkdir -p docs/bilder
for f in "$RUN"/shots/*.png; do
  case "$(basename "$f")" in x-*|*-popup.png) ;; *) cp "$f" docs/bilder/ ;; esac
done
ls docs/bilder
