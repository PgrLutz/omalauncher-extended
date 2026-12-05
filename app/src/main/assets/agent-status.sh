#!/bin/bash
set -u
inbox=${OMALAUNCHER_AGENT_INBOX:-/run/user/0/agent-status}
if [ ! -d "$inbox" ]; then
  [ "${1:-}" = agy ] && printf '{}\n'
  exit 0
fi
[ $# -ge 1 ] || exit 2
id="${EPOCHREALTIME/[.,]/}-$$"

if [ "$1" = answer ]; then
  if [ $# -ne 3 ] || { [ "$3" != allow ] && [ "$3" != deny ]; }; then
    echo "usage: omalauncher-agent-status answer <request> allow|deny" >&2
    exit 2
  fi
  printf 'answer\n%s\n%s\n' "$2" "$3" >"$inbox/$id.req"
  chmod 666 "$inbox/$id.req" 2>/dev/null || true
  exit 0
fi

agent=$1
if [ $# -ge 2 ]; then
  payload=${!#}
else
  IFS= read -r -d '' payload || true
fi

pids=$$
p=$PPID
for ((i = 0; i < 32 && p > 1; i++)); do
  pids+=" $p"
  { read -r stat <"/proc/$p/stat"; } 2>/dev/null || break
  stat=${stat##*) }
  read -r _ p _ <<<"$stat"
done

wait=-
[[ $payload =~ \"hook_event_name\"[[:space:]]*:[[:space:]]*\"PermissionRequest\" ]] && wait=wait
if [ $wait = wait ]; then
  fifo=$inbox/$id.fifo
  mkfifo -m 666 "$fifo" 2>/dev/null && chmod 666 "$fifo" 2>/dev/null && exec 3<>"$fifo" || wait=-
fi

printf 'report\n%s\n%s\n%s\n%s' "$agent" "$pids" "$wait" "$payload" >"$inbox/$id.req"
chmod 666 "$inbox/$id.req" 2>/dev/null || true
if [ $wait != wait ]; then
  [ "$agent" = agy ] && printf '{}\n'
  exit 0
fi

trap 'rm -f "$fifo"' EXIT
answer=
read -r -t 300 answer <&3
case $answer in
  allow)
    printf '{"hookSpecificOutput":{"hookEventName":"PermissionRequest","decision":{"behavior":"allow"}}}\n'
    ;;
  deny)
    printf '{"hookSpecificOutput":{"hookEventName":"PermissionRequest","decision":{"behavior":"deny","message":"The user denied this from their phone."}}}\n'
    ;;
esac
exit 0
