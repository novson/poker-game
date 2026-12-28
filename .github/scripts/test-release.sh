#!/usr/bin/env bash
set -euo pipefail
scripts=$(cd "$(dirname "$0")" && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cd "$tmp"
mkdir repo
(
  cd repo
  git init -q
  git config user.name test
  git config user.email test@example.com
  touch README.md
  git add . && git commit -qm initial
  base=$(git rev-parse HEAD)
  mkdir -p frontend/src backend/src/{test,main}
  touch frontend/src/a.test.js backend/src/test/A.java
  git add . && git commit -qm tests
  [[ $(bash "$scripts/scope.sh" auto "$base") == check ]]
  touch frontend/src/a.js
  git add . && git commit -qm front
  [[ $(bash "$scripts/scope.sh" auto "$base") == frontend ]]
  touch backend/src/main/A.java
  git add . && git commit -qm back
  [[ $(bash "$scripts/scope.sh" auto HEAD~1) == backend ]]
  [[ $(bash "$scripts/scope.sh" auto "$base") == both ]]
  [[ $(bash "$scripts/scope.sh" check) == check ]]
  if bash "$scripts/scope.sh" auto missing 2>/dev/null; then exit 1; fi
)
export POKER_ROOT=$tmp/host POKER_ACCOUNTS_FILE=$tmp/state/accounts.json POKER_DATABASE_FILE=$tmp/state/game.db
export PATH="$tmp/bin:$PATH"
mkdir -p bin frontend/dist backend/target "$POKER_ROOT"/{frontend/dist,backend/target}
jar=backend/target/poker-backend-1.0.0.jar
echo new > "$jar"
echo new > frontend/dist/index.html
cat >bin/curl <<'SH'
#!/usr/bin/env bash
case "${!#}" in
  */health)
    if [[ -f bad-health ]] && grep -q new "$POKER_ROOT"/backend/target/*.jar; then exit 1; fi
    echo '{"status":"UP"}' ;;
  */settings) echo '{"bigBlind":20}' ;;
  */index.html) [[ ! -f bad-front ]] && cat "$POKER_ROOT/frontend/dist/index.html" ;;
  *) exit 1 ;;
esac
SH
cat >bin/systemctl <<'SH'
#!/usr/bin/env bash
case "$1" in
  show) echo "$PPID" ;;
  stop) echo stop >> restarts ;;
  start)
    echo start >> restarts
    if [[ -f migrate-state ]] && grep -q new "$POKER_ROOT"/backend/target/*.jar; then
      echo migrated > "$POKER_DATABASE_FILE"
    fi ;;
  *) exit 1 ;;
esac
SH
printf '#!/bin/sh\nexit 0\n' >bin/mvn
cp bin/mvn bin/sleep
chmod +x bin/*
reset_host() {
  echo old > "$POKER_ROOT/$jar"
  echo old > "$POKER_ROOT/frontend/dist/index.html"
  : > restarts
  mkdir -p "$(dirname "$POKER_DATABASE_FILE")"
  echo original > "$POKER_DATABASE_FILE"
}
verify() {
  [[ $(cat "$POKER_ROOT/$jar") == "$1" ]]
  [[ $(cat "$POKER_ROOT/frontend/dist/index.html") == "$2" ]]
  [[ $(wc -l <restarts) == "$3" ]]
}
release() { bash "$scripts/release.sh" "$1" test; }
reset_host
# Releases never query or close tables, even without admin credentials.
release both
verify new new 2
reset_host
release frontend
verify old new 0
reset_host
touch bad-health
if release both; then exit 1; fi
verify old old 4
rm bad-health
reset_host
touch bad-front
if release both; then exit 1; fi
verify old old 4
rm bad-front
reset_host
release backend
verify new old 2
reset_host
touch migrate-state bad-front
if release both; then exit 1; fi
verify new old 4
[[ $(cat "$POKER_DATABASE_FILE") == migrated ]]
# Migration backup is retained, but must not overwrite post-upgrade writes.
find "$POKER_ROOT/backups" -path '*/state/*' -type f -exec grep -l '^original$' {} + | grep -q .
rm migrate-state bad-front
echo 'Release checks passed'
