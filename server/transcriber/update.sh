#!/usr/bin/env bash
# Installs the transcriber from the main branch of the Voice repo. voice-updater.timer runs it
# every 5 minutes, so a merged change reaches the server with no one at the desktop.
set -euo pipefail
REPO_URL=${REPO_URL:-https://github.com/cml5129/Voice.git}
BRANCH=${BRANCH:-main}
ROOT=${ROOT:-/opt/voice-transcriber}
REQUESTS=${REQUESTS:-/mnt/f/Transcripts/requests}
SRC=$ROOT/repo
APP=$ROOT/app
NEW=$SRC/server/transcriber

if [ ! -d "$SRC/.git" ]; then
  git clone --quiet --filter=blob:none --no-checkout --branch "$BRANCH" "$REPO_URL" "$SRC"
  git -C "$SRC" sparse-checkout set server/transcriber
fi
git -C "$SRC" fetch --quiet origin "$BRANCH"
git -C "$SRC" reset --quiet --hard FETCH_HEAD
commit=$(git -C "$SRC" rev-parse --short HEAD)

restart_worker=false
restart_speech=false

# Dependencies first, so new code never starts without them. A failed install stops here and
# is tried again on the next run.
if ! cmp -s "$NEW/requirements.txt" "$APP/requirements.txt"; then
  echo "$commit: installing requirements"
  "$ROOT/venv/bin/pip" install --quiet -r "$NEW/requirements.txt"
  cp "$NEW/requirements.txt" "$APP/requirements.txt"
  restart_worker=true
  restart_speech=true
fi

for file in "$NEW"/*.py "$NEW/run.sh"; do
  name=$(basename "$file")
  cmp -s "$file" "$APP/$name" && continue
  echo "$commit: installing $name"
  cp "$file" "$APP/.$name.new"
  mv "$APP/.$name.new" "$APP/$name"
  [ "$name" = speech_server.py ] && restart_speech=true
done
chmod +x "$APP/run.sh"

units_changed=false
for unit in "$NEW"/*.service "$NEW"/*.timer; do
  name=$(basename "$unit")
  cmp -s "$unit" "/etc/systemd/system/$name" && continue
  echo "$commit: installing $name"
  cp "$unit" "/etc/systemd/system/$name"
  units_changed=true
  [ "$name" = voice-transcriber.service ] && restart_worker=true
  [ "$name" = voice-speech.service ] && restart_speech=true
done
$units_changed && systemctl daemon-reload

# The worker restarts itself between books when its code changes (see queue_worker.py), so a
# changed unit or library only has to look like a code change.
$restart_worker && touch "$APP/queue_worker.py"
$restart_speech && systemctl try-restart voice-speech

# redo.txt: each new line asks the worker to transcribe that book again, once.
done_file=$ROOT/redo-done.txt
touch "$done_file"
if [ -f "$NEW/redo.txt" ]; then
  while IFS= read -r line || [ -n "$line" ]; do
    line=$(printf '%s' "$line" | sed 's/^[[:space:]]*//; s/[[:space:]]*$//')
    case "$line" in '' | '#'*) continue ;; esac
    grep -qxF -- "$line" "$done_file" && continue
    mkdir -p "$REQUESTS"
    id=$(printf '%s' "$line" | sha1sum | cut -c1-16)
    "$ROOT/venv/bin/python" -c 'import json, sys; print(json.dumps({"name": sys.argv[1], "force": True}))' \
      "${line%.m4b}" >"$REQUESTS/.redo-$id.tmp"
    mv "$REQUESTS/.redo-$id.tmp" "$REQUESTS/redo-$id.json"
    printf '%s\n' "$line" >>"$done_file"
    echo "$commit: asked to transcribe again: $line"
  done <"$NEW/redo.txt"
fi

echo "$commit" >"$APP/.installed-commit"
