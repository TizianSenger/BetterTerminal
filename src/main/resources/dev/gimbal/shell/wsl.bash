# Laeuft in WSL vor jedem Prompt von Bash, siehe ShellScripts.WSL. __gimbal_status ist schon gesetzt.
__gimbal_last="$(HISTTIMEFORMAT= builtin history 1)"
if [[ $__gimbal_last =~ ^\ *[0-9]+\*?\ +(.*)$ ]] && (( ${#__gimbal_last} < 8000 )); then
  __gimbal_last="${BASH_REMATCH[1]//\\/\\\\}"
  __gimbal_last="${__gimbal_last//$'\n'/\\n}"
  printf '\033]1341;gimbal-command;%s\007' "${__gimbal_last//[[:cntrl:]]/}"
fi
case "$PS1" in *__git_ps1*) __gimbal_branch=1 ;; *) __gimbal_branch=0 ;; esac
GIMBAL_GIT="$(sh "$GIMBAL_SHELL/git.sh" "$__gimbal_branch")"
case "$PS1" in
  *GIMBAL_GIT*) ;;
  *\\n*) PS1="${PS1%\\n*}"' ${GIMBAL_GIT}\n'"${PS1##*\\n}" ;;
  *) PS1='${GIMBAL_GIT:+$GIMBAL_GIT\n}'"$PS1" ;;
esac
printf '\033]1341;gimbal-prompt;%s;%s\007' "$__gimbal_status" "$(wslpath -w "$PWD" 2>/dev/null || pwd)"
