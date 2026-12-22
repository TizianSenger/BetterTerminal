# Holt bei Gimbal den Git-Teil fuer den Prompt. Aufruf: sh git.sh <1, wenn der Prompt den Branch schon zeigt>
# Ausserhalb von Repositorys kostet das nichts: Dann startet hier kein einziges Programm.
[ -n "$GIMBAL_PROMPT_PORT" ] || exit 0
root=$PWD
while [ ! -e "$root/.git" ]; do
  [ -n "$root" ] || exit 0
  root=${root%/*}
done

dir=$(wslpath -w "$PWD" 2>/dev/null || pwd)
status=
case $dir in
  '\\'*)
    # Das Repository liegt in Linux. Git unter Windows braeuchte dafuer lange und traute dem Besitzer nicht, also fragt
    # Linux selbst; Gimbal macht daraus nur noch den Text. Git soll dabei kein Programm aus dem Repository starten,
    # auch keins, das ueber extensions.worktreeConfig in .git/config.worktree steht; das liest --local nicht.
    [ -z "$(git config --local --name-only --get-regexp '^(core\.fsmonitor|filter\.|include|extensions\.worktreeconfig)' 2>/dev/null)" ] || exit 0
    status=$(git -c core.fsmonitor=false --no-optional-locks status --porcelain=v2 --branch --show-stash -z 2>/dev/null | head -c 60000 | base64 | tr -d '\n')
    [ -n "$status" ] || exit 0
    ;;
esac
line=$(printf '%s\t%s\t%s\t%s' "$GIMBAL_PROMPT_TOKEN" "${1:-0}" "$dir" "$status")

# Direkt geht es ohne WSL und dort, wo WSL sich das Netz mit Windows teilt
if bash -c 'exec 9<>"/dev/tcp/127.0.0.1/$GIMBAL_PROMPT_PORT" || exit 1
    printf "%s\n" "$1" >&9; IFS= read -r -t 1 answer <&9; printf %s "$answer"' _ "$line" 2>/dev/null; then
  exit 0
fi
# Sonst ist Windows nur ueber ein Programm von Windows zu erreichen
curl=$(command -v curl.exe || wslpath 'C:\Windows\System32\curl.exe') 2>/dev/null
[ -x "$curl" ] && printf '%s\n' "$line" | "$curl" -s -m 1 "telnet://127.0.0.1:$GIMBAL_PROMPT_PORT" 2>/dev/null | tr -d '\r\n'
exit 0
