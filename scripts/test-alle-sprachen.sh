#!/usr/bin/env bash
# Startet "mvn test" mit den Werkzeugen aus scripts/sprach-werkzeuge.sh im Suchpfad.
# Optional: anderer Werkzeug-Ordner als erster Parameter, weitere Parameter gehen an Maven.
set -eu
cd "$(dirname "$0")/.."
T="${1:-$PWD/.cache/tools}"; [ $# -gt 0 ] && shift
[ -d "$T" ] || { echo "Erst scripts/sprach-werkzeuge.sh ausfuehren" >&2; exit 1; }
w() { cygpath -w "$1"; }
CLANGD=$(ls -d "$T"/clangd_* 2>/dev/null | head -1)
LLVM=$(ls -d "$T"/llvm-mingw-* 2>/dev/null | head -1)
CMAKE=$(ls -d "$T"/cmake-* 2>/dev/null | head -1)
export PATH="$T/go/bin:$T/gopath/bin:$T/cargo/bin:$CLANGD/bin:$LLVM/bin:$CMAKE/bin:$T/netcoredbg:$T/dotnet:$T/dotnettools:$PATH"
export GOPATH="$(w "$T/gopath")" GOCACHE="$(w "$T/gocache")" GOTOOLCHAIN=local
export RUSTUP_HOME="$(w "$T/rustup")" CARGO_HOME="$(w "$T/cargo")"
export DOTNET_ROOT="$(w "$T/dotnet")" DOTNET_CLI_HOME="$(w "$T/dotnethome")" DOTNET_CLI_TELEMETRY_OPTOUT=1
mvn -B -Dbuild.dir=build test "$@"
