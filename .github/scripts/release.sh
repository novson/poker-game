#!/usr/bin/env bash
# Executed on the host from a unique, private staging directory.
set -Eeuo pipefail
scope=$1
revision=$2
root=${POKER_ROOT:-/opt/poker-game}
poker=poker-backend-1.0.0.jar
jar=$root/backend/target/$poker
dist=$root/frontend/dist
api=${POKER_LOCAL_API:-http://127.0.0.1:18080}
case "$scope" in frontend|backend|both) ;; *) exit 2 ;; esac
exec 9>"$root/.release.lock"
flock -n 9 || { echo 'Another release is running'; exit 1; }
mkdir -p "$root/backups"
backup=$(mktemp -d "$root/backups/$(date +%Y%m%d-%H%M%S)-actions-XXXXXX")
echo "$revision" > "$backup/target-commit"
echo "Backup: $backup"
backend_changed=false
frontend_changed=false

healthy() {
  for ((i=0;i<30;i++)); do
    if curl -fsS --max-time 2 "$api/actuator/health" 2>/dev/null | grep -Eq '"status"[[:space:]]*:[[:space:]]*"UP"' &&
       curl -fsS --max-time 3 "$api/api/settings" | grep -q '"bigBlind"'; then return 0; fi
    sleep 2
  done
  return 1
}

check_tables() {
  # Use the existing server-side admin configuration. Never print the token or table details.
  python3 - "${POKER_ENV_FILE:-/etc/poker-game.env}" "$api" <<'PY'
import http.client, json, shlex, sys, urllib.parse
with open(sys.argv[1]) as config:
    values = dict(line.strip().split('=', 1) for line in config if line.startswith('POKER_ADMIN_TOKEN='))
token, = shlex.split(values['POKER_ADMIN_TOKEN'])
if not token:
    sys.exit('Missing admin configuration')
url = urllib.parse.urlsplit(sys.argv[2])
if url.hostname != '127.0.0.1':
    sys.exit('Expected loopback API')
import os, time
def snapshot():
    conn = http.client.HTTPConnection(url.hostname, url.port, timeout=5)
    conn.request('GET', '/api/admin/tables', headers={'X-Admin-Token': token})
    response = conn.getresponse()
    if response.status != 200:
        sys.exit('Table check failed')
    tables = json.load(response)
    conn.close()
    if not isinstance(tables, list):
        sys.exit('Invalid table list')
    return tables

tables = snapshot()
if os.environ.get('CLOSE_FINISHED_ONCE') == '1':
    if any(not isinstance(t, dict) or t.get('phase') != 'SHOWDOWN' or not t.get('id') for t in tables):
        sys.exit('Deployment blocked: not all tables are at showdown.')
    time.sleep(3)
    if snapshot() != tables:
        sys.exit('Deployment blocked: tables changed.')
    # Legacy server settles at showdown. Restart closes its in-memory seats together.
    print('SHOWDOWN_ONLY verified twice: total=%d private=%d' %
          (len(tables), sum(t['privateTable'] is True for t in tables)))
elif tables:
    sys.exit('Deployment blocked: tables still exist. Retry after all tables close.')
PY
}

rollback() {
  rc=$?
  trap - EXIT
  set +e
  if ((rc != 0)); then
    if [[ $scope != frontend ]]; then rm -f "$jar.new"; fi
    if $frontend_changed; then
      if [[ -d "$backup/dist" ]]; then
        if [[ -d "$dist" ]]; then mv "$dist" "$backup/failed-dist"; fi
        mv "$backup/dist" "$dist" && echo FRONTEND_RESTORED || echo FRONTEND_RESTORE_FAILED
      fi
    fi
    if $backend_changed; then
      if cp -a "$backup/$poker" "$jar.restore" && mv -f "$jar.restore" "$jar" &&
         systemctl restart poker-game && healthy; then
        echo BACKEND_RESTORED
      else
        echo BACKEND_RESTORE_FAILED
      fi
    fi
  fi
  exit "$rc"
}
trap rollback EXIT
trap 'exit 130' INT TERM HUP

if [[ $scope != backend ]]; then
  test -s frontend/dist/index.html
  test -d "$dist"
  cp -a frontend/dist "$backup/new-dist"
  chmod -R a+rX "$backup/new-dist"
fi
if [[ $scope != frontend ]]; then
  export JAVA_HOME=/usr/lib/jvm/java-17-alibaba-dragonwell-17.0.19.0.20.10-1.alnx4.x86_64
  export PATH="$JAVA_HOME/bin:$PATH"
  (cd backend && { mvn -o -B -q -DskipTests package || mvn -B -q -DskipTests package; })
  test -s "backend/target/$poker"
  cp -a "$jar" "$backup/"
  cp "backend/target/$poker" "$jar.new"
  chmod --reference="$jar" "$jar.new"
  chown --reference="$jar" "$jar.new"
  check_tables
  backend_changed=true
  mv -f "$jar.new" "$jar"
  systemctl restart poker-game
  healthy
  echo BACKEND_DEPLOY_OK
fi
if [[ $scope != backend ]]; then
  frontend_changed=true
  mv "$dist" "$backup/dist"
  mv "$backup/new-dist" "$dist"
  curl -fsS --max-time 5 http://127.0.0.1/index.html | cmp - "$dist/index.html"
  echo FRONTEND_DEPLOY_OK
fi
echo "DEPLOY_OK $revision $scope"
