#!/usr/bin/env bash
# Faehrt automatisch durch die App (UiTour). In Git Bash starten. Jeder Lauf bekommt einen eigenen
# Ordner im Temp-Verzeichnis (nicht unter target: "mvn clean" scheitert an schreibgeschuetzten Git-Objekten).
# Eigene Medien zum Testen (film.mp4, ton.wav, bild.webp): Ordner als ersten Parameter angeben.
set -eu
cd "$(dirname "$0")/.."
PROJECT="$PWD"
RUN="$(mktemp -d -t gimbal-tour-XXXXXX)"
MEDIA="$RUN/media"
mvn -q -B -Dbuild.dir=build test-compile dependency:build-classpath -Dmdep.outputFile=build/cp.txt
mkdir -p "$MEDIA" "$RUN/work" "$RUN/home"
if [ $# -gt 0 ]; then cp "$1"/* "$MEDIA/"; fi
cp src/main/resources/dev/gimbal/icon/gimbal-256.png "$MEDIA/bild.png"
cd "$RUN/work"
G="git -c user.name=Test -c user.email=test@example.invalid -c init.defaultBranch=main"
$G init -q --bare remote.git; $G clone -q remote.git demo-app 2>/dev/null; cd demo-app; $G switch -q -c main 2>/dev/null || true
mkdir -p src "mit leer'zeichen"; echo x > "mit leer'zeichen/a.txt"
cat > src/Main.java <<'J'
import java.util.List;

/** Beispielprogramm fuer den Rundgang. */
public class Main {
    record Person(String name, int age) {}

    public static void main(String[] args) {
        var people = List.of(new Person("Ada", 36), new Person("Linus", 54));
        for (Person p : people) {
            // freundlich bleiben
            System.out.println("Hallo " + p.name() + ", " + p.age());
        }
    }
}
J
printf '{\n  "name": "demo",\n  "ok": true,\n  "n": 12\n}\n' > config.json; printf '# Demo\n\nText\n' > README.md; echo a > a.txt; echo b > b.txt
$G add -A; $G commit -qm "Projekt angelegt"; $G push -q -u origin main
cd ..; $G clone -q remote.git other; cd other; echo r > remote.txt; $G add -A; $G commit -qm "Änderung vom Server"; $G push -q; cd ../demo-app
$G switch -q main; echo c >> README.md; $G commit -qam "Readme ergänzt"; echo d >> README.md; $G commit -qam "Noch ein lokaler Commit"
echo mod >> a.txt; echo mod >> config.json; echo st >> b.txt; $G add b.txt; echo neu > neu.txt; $G stash list >/dev/null
echo '{"weather":{"city":"Hamburg","latitude":53.5507,"longitude":9.993},"window":{"width":1320,"height":840}}' > "$RUN/home/settings.json"
cd "$PROJECT"
java -cp "build/test-classes;build/classes;$(cat build/cp.txt)" \
  -Dgimbal.home="$(cygpath -w "$RUN/home")" -Dtour.repo="$(cygpath -w "$RUN/work/demo-app")" \
  -Dtour.media="$(cygpath -w "$MEDIA")" -Dtour.out="$(cygpath -w "$RUN/shots")" 'dev.gimbal.UiTour$Start'
echo "Bilder: $RUN/shots"
