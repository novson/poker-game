#!/usr/bin/env bash
set -euo pipefail
scripts=$(cd "$(dirname "$0")" && pwd)
tmp=$(mktemp -d)
trap 'if [[ -n ${server:-} ]]; then kill "$server" || true; fi; rm -rf "$tmp"' EXIT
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
export POKER_ROOT=$tmp/host POKER_ENV_FILE=$tmp/config
export PATH="$tmp/bin:$PATH"
mkdir -p bin frontend/dist backend/target "$POKER_ROOT"/{frontend/dist,backend/target}
jar=backend/target/poker-backend-1.0.0.jar
echo new > "$jar"
echo new > frontend/dist/index.html
echo 'POKER_ADMIN_TOKEN="test-only"' > config
echo '[]' > tables
python3 - <<'PY' &
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path != '/api/admin/tables' or self.headers.get('X-Admin-Token') != 'test-only':
            self.send_error(403)
            return
        self.send_response(200)
        self.end_headers()
        self.wfile.write(Path('tables').read_bytes())
    def log_message(self, *args): pass
server = HTTPServer(('127.0.0.1', 0), Handler)
Path('port').write_text(str(server.server_port))
server.serve_forever()
PY
server=$!
for i in {1..100}; do [[ -s port ]] && break; sleep .02; done
export POKER_LOCAL_API="http://127.0.0.1:$(cat port)"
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
printf '#!/bin/sh\necho restart >> restarts\n' >bin/systemctl
printf '#!/bin/sh\nexit 0\n' >bin/mvn
cp bin/mvn bin/sleep
chmod +x bin/*
reset_host() {
  echo old > "$POKER_ROOT/$jar"
  echo old > "$POKER_ROOT/frontend/dist/index.html"
  : > restarts
}
verify() {
  [[ $(cat "$POKER_ROOT/$jar") == "$1" ]]
  [[ $(cat "$POKER_ROOT/frontend/dist/index.html") == "$2" ]]
  [[ $(wc -l <restarts) == "$3" ]]
}
release() { bash "$scripts/release.sh" "$1" test; }
reset_host
echo '[{"privateTable":true,"phase":"FLOP"}]' > tables
if release both; then exit 1; fi
verify old old 0
release frontend
verify old new 0
reset_host
echo '[]' > tables
touch bad-health
if release both; then exit 1; fi
verify old old 2
rm bad-health
reset_host
touch bad-front
if release both; then exit 1; fi
verify old old 2
rm bad-front
reset_host
release both
verify new new 1
reset_host
release backend
verify new old 1
echo 'Release checks passed'
