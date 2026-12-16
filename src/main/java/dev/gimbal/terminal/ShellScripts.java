package dev.gimbal.terminal;

/**
 * Kleine Skripte, die den Shells beim Start mitgegeben werden. Sie melden nach jedem Befehl Exit-Code und
 * Ordner (OSC 1341) und holen die Git-Infos beim {@link PromptServer}.
 */
final class ShellScripts {
    private ShellScripts() {}

    /**
     * Umhuellt die vorhandene prompt-Funktion. Nur der unveraenderte Standard-Prompt bekommt die Git-Infos;
     * eigene Prompts (oh-my-posh, posh-git ...) bleiben, wie sie sind. Ohne doppelte Anfuehrungszeichen,
     * weil der Text als Argument uebergeben wird.
     */
    static final String POWERSHELL = String.join(" ",
            "$global:__GimbalPrompt = $function:prompt;",
            "function global:__GimbalGit($dir) {",
            "$c = $null;",
            "try {",
            "$c = [Net.Sockets.TcpClient]::new(); $c.ReceiveTimeout = 1000;",
            "$c.Connect('127.0.0.1', [int]$env:GIMBAL_PROMPT_PORT); $s = $c.GetStream();",
            "$b = [Text.Encoding]::UTF8.GetBytes((($env:GIMBAL_PROMPT_TOKEN, '0', $dir) -join [char]9) + [char]10);",
            "$s.Write($b, 0, $b.Length);",
            "[IO.StreamReader]::new($s, [Text.Encoding]::UTF8).ReadLine()",
            "} catch { '' } finally { if ($c) { $c.Dispose() } }",
            "};",
            "function global:prompt {",
            "$ok = $?; $code = $global:LASTEXITCODE;",
            "$st = if ($ok) { 0 } elseif ($code) { $code } else { 1 };",
            "$text = -join (& $global:__GimbalPrompt);",
            "$dir = $executionContext.SessionState.Path.CurrentFileSystemLocation.ProviderPath;",
            "if ($env:GIMBAL_PROMPT_PORT -and $text -match '^PS (.*?)(>+) ?$') {",
            "$path = $Matches[1]; $end = $Matches[2]; $git = __GimbalGit $dir;",
            "if ($git) { $text = 'PS ' + $path + ' ' + $git + [char]10 + $end + ' ' }",
            "}",
            "$global:LASTEXITCODE = $code;",
            "('{0}]1341;gimbal-prompt;{1};{2}{3}' -f [char]27, $st, $dir, [char]7) + $text",
            "}");

    /**
     * Laeuft als PROMPT_COMMAND. Haengt {@code ${GIMBAL_GIT}} einmalig in PS1 ein: vor den letzten Umbruch,
     * also hinter "(main)", oder als eigene Zeile darueber, wenn der Prompt einzeilig ist.
     */
    static final String BASH = String.join("\n",
            "__gimbal_status=$?",
            "__gimbal_dir=\"$(pwd -W 2>/dev/null || pwd)\"",
            "GIMBAL_GIT=",
            "case \"$PS1\" in *__git_ps1*) __gimbal_branch=1 ;; *) __gimbal_branch=0 ;; esac",
            "if [ -n \"$GIMBAL_PROMPT_PORT\" ] && { exec 9<>\"/dev/tcp/127.0.0.1/$GIMBAL_PROMPT_PORT\"; } 2>/dev/null; then",
            "printf '%s\\t%s\\t%s\\n' \"$GIMBAL_PROMPT_TOKEN\" \"$__gimbal_branch\" \"$__gimbal_dir\" >&9",
            "IFS= read -r -t 1 GIMBAL_GIT <&9",
            "exec 9>&-",
            "fi",
            "case \"$PS1\" in",
            "*GIMBAL_GIT*) ;;",
            "*\\\\n*) PS1=\"${PS1%\\\\n*}\"' ${GIMBAL_GIT}\\n'\"${PS1##*\\\\n}\" ;;",
            "*) PS1='${GIMBAL_GIT:+$GIMBAL_GIT\\n}'\"$PS1\" ;;",
            "esac",
            "printf '\\033]1341;gimbal-prompt;%s;%s\\007' \"$__gimbal_status\" \"$__gimbal_dir\"");
}
