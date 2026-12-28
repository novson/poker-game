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
backend_stopped=false
frontend_changed=false
state_files=()

# Resolve only the persisted game files from the running service's real environment.
# Do not source or print the environment file (it contains credentials).
resolve_state() {
  local pid cwd entry accounts='' database='' state=''
  pid=$(systemctl show -p MainPID --value poker-game)
  [[ $pid =~ ^[1-9][0-9]*$ && -r /proc/$pid/environ ]]
  cwd=$(readlink -f "/proc/$pid/cwd")
  while IFS= read -r -d '' entry; do
    case "$entry" in
      POKER_ACCOUNTS_FILE=*) accounts=${entry#*=} ;;
      POKER_DATABASE_FILE=*) database=${entry#*=} ;;
      STATE_DIRECTORY=*) state=${entry#*=} ;;
    esac
  done < "/proc/$pid/environ"
  accounts=${accounts:-${state:-data}/accounts.json}
  [[ $accounts = /* ]] || accounts="$cwd/$accounts"
  if [[ -n $database && $database != /* ]]; then database="$cwd/$database"; fi
  state_files=("$accounts" "$accounts.tmp")
  local file suffix
  for file in "$accounts.tournaments.db" "$database"; do
    [[ -n $file ]] || continue
    for suffix in '' -wal -shm -journal; do state_files+=("$file$suffix"); done
  done
}

snapshot_state() {
  mkdir -m 700 "$backup/state"
  local i file
  for i in "${!state_files[@]}"; do
    file=${state_files[i]}
    if [[ -e $file ]]; then
      cp -aL -- "$file" "$backup/state/$i"
    fi
  done
  printf '%s\n' "${state_files[@]}" > "$backup/state/paths"
  echo STATE_SNAPSHOT_OK
}

state_unchanged() {
  local i file copy
  for i in "${!state_files[@]}"; do
    file=${state_files[i]}
    copy="$backup/state/$i"
    if [[ -e $file || -e $copy ]]; then
      [[ -f $file && -f $copy ]] && cmp -s -- "$file" "$copy" || return 1
    fi
  done
}

healthy() {
  for ((i=0;i<30;i++)); do
    if curl -fsS --max-time 2 "$api/actuator/health" 2>/dev/null | grep -Eq '"status"[[:space:]]*:[[:space:]]*"UP"' &&
       curl -fsS --max-time 3 "$api/api/settings" | grep -q '"bigBlind"'; then return 0; fi
    sleep 2
  done
  return 1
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
      # The previous binary cannot read a migrated schema. Public requests may
      # already have changed persisted data. Never overwrite that data with an
      # older snapshot; only roll back the binary when state remains identical.
      if systemctl stop poker-game && state_unchanged; then
        if cp -a "$backup/$poker" "$jar.restore" && mv -f "$jar.restore" "$jar" &&
           systemctl start poker-game && healthy; then
          echo BACKEND_RESTORED
        else
          echo BACKEND_RESTORE_FAILED
        fi
      else
        echo STATE_CHANGED_ROLLBACK_BLOCKED
        systemctl start poker-game && healthy && echo BACKEND_NEW_VERSION_RETAINED ||
          echo BACKEND_RECOVERY_REQUIRED
      fi
    elif $backend_stopped; then
      systemctl start poker-game && healthy || echo BACKEND_RECOVERY_REQUIRED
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
  resolve_state
  backend_stopped=true
  systemctl stop poker-game
  snapshot_state
  backend_changed=true
  mv -f "$jar.new" "$jar"
  systemctl start poker-game
  backend_stopped=false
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
