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
     * weil der Text als Argument uebergeben wird. Passt die Zeile nicht ins Fenster, faellt der Pfad vorn weg;
     * den ganzen zeigt die Leiste unten.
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
            "$wide = $Host.UI.RawUI.WindowSize.Width; $mark = [string][char]0x2026 + '\\';",
            // Ohne Git-Infos steht die Eingabe in derselben Zeile und braucht auch Platz
            "$room = if ($git) { $wide - 5 - ($git -replace ([char]27 + '\\[[0-9;]*m'), '').Length } else { [int]($wide / 2) };",
            "if ($wide -gt 0 -and $path.Length -gt $room) {",
            "$rest = $path;",
            "while ($rest.Length + 2 -gt $room -and $rest.IndexOf('\\') -ge 0) { $rest = $rest.Substring($rest.IndexOf('\\') + 1) }",
            "if ($rest -and $rest -ne $path) { $path = $mark + $rest }",
            "};",
            "$text = if ($git) { 'PS ' + $path + ' ' + $git + [char]10 + $end + ' ' } else { 'PS ' + $path + $end + ' ' }",
            "}",
            "$global:LASTEXITCODE = $code;",
            // Mehrzeilige Befehle kennt nur die Shell ganz; auf dem Bildschirm stehen Fortsetzungszeichen dazwischen
            "$last = Get-History -Count 1; $full = '';",
            "if ($last -and $last.CommandLine.Contains([string][char]10) -and $last.CommandLine.Length -lt 8000) {",
            "$full = '{0}]1341;gimbal-command;{1}{2}' -f [char]27, ($last.CommandLine -replace '[\\x00-\\x09\\x0b-\\x1f]', '').Replace('\\', '\\\\').Replace([string][char]10, '\\n'), [char]7",
            "};",
            "$full + ('{0}]1341;gimbal-prompt;{1};{2}{3}' -f [char]27, $st, $dir, [char]7) + $text",
            "}");

    /**
     * Meldet in Bash den letzten Befehl aus dem Verlauf; mehrzeilige kennt nur die Shell ganz. Verglichen wird mit dem
     * Bildschirm, deshalb schadet ein alter Eintrag nicht.
     */
    private static final String LAST_COMMAND = String.join(" ",
            "__gimbal_last=\"$(HISTTIMEFORMAT= builtin history 1)\";",
            "if [[ $__gimbal_last =~ ^\\ *[0-9]+\\*?\\ +(.*)$ ]] && (( ${#__gimbal_last} < 8000 )); then",
            "__gimbal_last=\"${BASH_REMATCH[1]//\\\\/\\\\\\\\}\";",
            "__gimbal_last=\"${__gimbal_last//$'\\n'/\\\\n}\";",
            "printf '\\033]1341;gimbal-command;%s\\007' \"${__gimbal_last//[[:cntrl:]]/}\";",
            "fi");

    /**
     * Fuer Bash in WSL, in einer Zeile, weil es als Umgebungsvariable hinueberwandert. Ist das Laufwerk von Windows dort
     * nicht eingebunden, fehlt das Skript; Ordner und Ergebnis melden sich trotzdem.
     */
    static final String WSL = "__gimbal_status=$?; if [ -r \"$GIMBAL_SHELL/wsl.bash\" ]; then . \"$GIMBAL_SHELL/wsl.bash\"; else "
            + "printf '\\033]1341;gimbal-prompt;%s;%s\\007' \"$__gimbal_status\" \"$(wslpath -w \"$PWD\" 2>/dev/null || pwd)\"; fi";

    /**
     * Laeuft als PROMPT_COMMAND. Haengt {@code ${GIMBAL_GIT}} einmalig in PS1 ein: vor den letzten Umbruch,
     * also hinter "(main)", oder als eigene Zeile darueber, wenn der Prompt einzeilig ist.
     */
    static final String BASH = String.join("\n",
            "__gimbal_status=$?",
            "__gimbal_dir=\"$(pwd -W 2>/dev/null || pwd)\"",
            "GIMBAL_GIT=",
            LAST_COMMAND,
            "case \"$PS1\" in *__git_ps1*) __gimbal_branch=1 ;; *) __gimbal_branch=0 ;; esac",
            "if [ -n \"$GIMBAL_PROMPT_PORT\" ] && { exec 9<>\"/dev/tcp/127.0.0.1/$GIMBAL_PROMPT_PORT\"; } 2>/dev/null; then",
            "printf '%s\\t%s\\t%s\\n' \"$GIMBAL_PROMPT_TOKEN\" \"$__gimbal_branch\" \"$__gimbal_dir\" >&9",
            "IFS= read -r -t 1 GIMBAL_GIT <&9",
            "exec 9>&-",
            "fi",
            // Lange Pfade kuerzt Bash selbst; eine eigene Einstellung des Nutzers bleibt
            "if [ -z \"$PROMPT_DIRTRIM\" ] || [ -n \"$__gimbal_trim\" ]; then",
            "__gimbal_plain=$GIMBAL_GIT",
            "while [[ $__gimbal_plain =~ $'\\e'\\[[0-9\\;]*m ]]; do __gimbal_plain=\"${__gimbal_plain/\"${BASH_REMATCH[0]}\"/}\"; done",
            "__gimbal_trim=1",
            "if (( ${#PWD} + ${#__gimbal_plain} + 45 > ${COLUMNS:-80} )); then PROMPT_DIRTRIM=2; else PROMPT_DIRTRIM=0; fi",
            "fi",
            "case \"$PS1\" in",
            "*GIMBAL_GIT*) ;;",
            "*\\\\n*) PS1=\"${PS1%\\\\n*}\"' ${GIMBAL_GIT}\\n'\"${PS1##*\\\\n}\" ;;",
            "*) PS1='${GIMBAL_GIT:+$GIMBAL_GIT\\n}'\"$PS1\" ;;",
            "esac",
            "printf '\\033]1341;gimbal-prompt;%s;%s\\007' \"$__gimbal_status\" \"$__gimbal_dir\"");
}
