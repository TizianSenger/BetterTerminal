# Meldet Gimbal nach jedem Befehl, wie er ausging und in welchem Ordner die Shell steht.
if status is-interactive; and set -q GIMBAL_SHELL
    set -g __gimbal_status 0

    function __gimbal_done --on-event fish_postexec
        set -g __gimbal_status $status
        set -l text (string replace -a '\\' '\\\\' -- $argv[1] | string collect)
        set text (string replace -a \n '\\n' -- $text | string collect)
        set text (string replace -ra '[[:cntrl:]]' '' -- $text | string collect)
        test (string length -- "$text") -lt 8000; and printf '\e]1341;gimbal-command;%s\a' "$text"
    end

    function __gimbal_prompt --on-event fish_prompt
        printf '\e]1341;gimbal-prompt;%s;%s\a' $__gimbal_status (wslpath -w "$PWD" 2>/dev/null; or pwd)
        set -l shown 0
        functions fish_prompt | string match -rq 'fish_(git|vcs)_prompt'; and set shown 1
        set -l text (sh "$GIMBAL_SHELL/git.sh" $shown)
        test -n "$text"; and printf '%s\n' "$text"
    end
end
