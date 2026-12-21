# Gimbal startet zsh mit diesem Ordner als ZDOTDIR. Danach gilt sofort wieder der eigene, zsh liest dort alles Weitere.
if [[ -n $GIMBAL_ZDOTDIR ]]; then
  ZDOTDIR=$GIMBAL_ZDOTDIR
else
  unset ZDOTDIR
fi
[[ -r ${ZDOTDIR:-$HOME}/.zshenv ]] && source ${ZDOTDIR:-$HOME}/.zshenv
[[ -o interactive && -n $GIMBAL_SHELL ]] || return 0

__gimbal_preexec() {
  local text=${1//\\/\\\\}
  text=${text//$'\n'/\\n}
  typeset -g __gimbal_command=${text//[[:cntrl:]]/}
}

__gimbal_precmd() {
  local code=$? shown=0 text esc=$'\e' from='%{' to='%}'
  setopt localoptions extendedglob noshwordsplit
  if [[ -n $__gimbal_command ]] && (( ${#__gimbal_command} < 8000 )); then
    printf '\033]1341;gimbal-command;%s\007' "$__gimbal_command"
  fi
  __gimbal_command=
  printf '\033]1341;gimbal-prompt;%s;%s\007' $code "$(wslpath -w "$PWD" 2>/dev/null || pwd)"
  # Eine Zeile ueber dem Prompt. Setzt ihn ein eigenes Thema danach neu, bleibt es bei dem
  [[ $PROMPT == "$__gimbal_shown" && -n $__gimbal_shown ]] || typeset -g __gimbal_plain=$PROMPT
  [[ $__gimbal_plain == *(git_prompt_info|vcs_info)* ]] && shown=1
  text=$(sh "$GIMBAL_SHELL/git.sh" $shown)
  if [[ -n $text ]]; then
    text=${text//\%/%%}
    # Farben zaehlen nicht zur Breite, das muss zsh gesagt bekommen
    text=${text//(#b)($esc\[[0-9;]#m)/$from${match[1]}$to}
    PROMPT=$text$'\n'$__gimbal_plain
  else
    PROMPT=$__gimbal_plain
  fi
  typeset -g __gimbal_shown=$PROMPT
}

typeset -ga preexec_functions precmd_functions
preexec_functions+=(__gimbal_preexec)
precmd_functions+=(__gimbal_precmd)
