#!/usr/bin/env bash
set -euo pipefail
case "$1" in
  check|frontend|backend|both) echo "$1"; exit 0 ;;
  auto) ;;
  *) exit 2 ;;
esac
base=${2:?Missing push base}
git rev-parse --verify --quiet "$base^{commit}" >/dev/null || {
  echo "Missing comparison commit. Select release scope manually." >&2
  exit 1
}
changes=$(git diff --no-renames --name-only "$base" HEAD)
front=false
back=false
while IFS= read -r path; do
  case "$path" in
    *.test.js|*.md) ;;
    backend/src/main/*|backend/pom.xml) back=true ;;
    frontend/src/*|frontend/public/*|frontend/index.html|frontend/package*.json|frontend/vite.config.*) front=true ;;
  esac
done <<< "$changes"
if $front && $back; then echo both
elif $front; then echo frontend
elif $back; then echo backend
else echo check
fi
