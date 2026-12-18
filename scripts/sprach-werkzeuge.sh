#!/usr/bin/env bash
# Laedt die Werkzeuge fuer Go (samt Delve), Rust, C/C++ und C# nach .cache/tools (rund 2 GB), damit deren Tests nicht
# uebersprungen werden. In Git Bash starten. Am System aendert sich nichts.
set -eu
cd "$(dirname "$0")/.."
T="$PWD/.cache/tools"; mkdir -p "$T"; cd "$T"
w() { cygpath -w "$1"; }
if [ ! -d clangd_* ] 2>/dev/null; then
  U=$(curl -s https://api.github.com/repos/clangd/clangd/releases/latest | grep -oE 'https://[^"]+clangd-windows-[^"]+\.zip' | head -1)
  curl -sSfL -o clangd.zip "$U" && unzip -qo clangd.zip && rm clangd.zip
fi
if [ ! -x go/bin/go.exe ]; then
  G=$(curl -s 'https://go.dev/dl/?mode=json' | grep -oE 'go[0-9.]+\.windows-amd64\.zip' | head -1)
  curl -sSfL -o go.zip "https://go.dev/dl/$G" && unzip -qo go.zip && rm go.zip
fi
GOPATH="$(w "$T/gopath")" GOCACHE="$(w "$T/gocache")" GOTOOLCHAIN=local ./go/bin/go.exe install golang.org/x/tools/gopls@latest
# Delve fuer den Debugger
GOPATH="$(w "$T/gopath")" GOCACHE="$(w "$T/gocache")" GOTOOLCHAIN=local ./go/bin/go.exe install github.com/go-delve/delve/cmd/dlv@latest
if [ ! -x cargo/bin/rust-analyzer.exe ]; then
  curl -sSfL -o rustup-init.exe https://static.rust-lang.org/rustup/dist/x86_64-pc-windows-gnu/rustup-init.exe
  RUSTUP_HOME="$(w "$T/rustup")" CARGO_HOME="$(w "$T/cargo")" ./rustup-init.exe -y --no-modify-path --profile minimal \
    --default-host x86_64-pc-windows-gnu -c rust-analyzer -c rust-src
fi
if [ ! -x dotnettools/csharp-ls.exe ]; then
  curl -sSfL -o dotnet-install.ps1 https://dot.net/v1/dotnet-install.ps1
  powershell.exe -NoProfile -ExecutionPolicy Bypass -File dotnet-install.ps1 -Channel 10.0 -InstallDir "$(w "$T/dotnet")" -NoPath
  # 0.29 und neuer lassen sich derzeit nicht installieren (Paket fehlerhaft)
  DOTNET_ROOT="$(w "$T/dotnet")" DOTNET_CLI_HOME="$(w "$T/dotnethome")" ./dotnet/dotnet.exe tool install csharp-ls --version 0.28.0 --tool-path "$(w "$T/dotnettools")"
fi
echo "Werkzeuge liegen in $T. Tests mit allen Sprachen: scripts/test-alle-sprachen.sh"
