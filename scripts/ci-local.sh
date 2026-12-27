#!/usr/bin/env bash
# Runs locally the checks of the hestia CI/CD workflow that gate the image build, so a pull request
# is not the first place they run. Run it before every push.
#
#   scripts/ci-local.sh          deploy preflight, server tests, client tests
#   scripts/ci-local.sh --e2e    additionally the LearningGoalHub browser tests
#
# The three clients are checked at the same time, next to the server tests; each writes its own log,
# shown when the check fails. `npm ci` is skipped while package-lock.json is unchanged.
#
# Needs: Java 21, Node 22, Docker (Testcontainers starts Postgres for the server tests).
# --e2e additionally needs Postgres on localhost:5433 with the roles from
# infra/postgres/init/01-roles.sql, as the test-e2e job sets it up.
set -euo pipefail

cd "$(git rev-parse --show-toplevel)"

e2e=0
for arg in "$@"; do
  case "$arg" in
    --e2e) e2e=1 ;;
    *) echo "usage: $0 [--e2e]" >&2; exit 2 ;;
  esac
done

step() { printf '\n==> %s\n' "$*"; }

step "Deploy preflight"
scripts/deploy-preflight.sh

# After the preflight, which on a runner insists on Docker Compose and skips that part without it here.
# Makes the client tools behave as on the runner (no watch mode, no interactive prompts).
export CI=true

logs=$(mktemp -d)
trap 'rm -rf "$logs"' EXIT

check_client() {
  cd "apps/$1/client"
  # The hash of the lock file the installed packages came from; a failed install leaves none.
  local stamp=node_modules/.ci-local-lock lock
  lock="$(node --version) $(git hash-object package-lock.json)"
  if [ "$(cat "$stamp" 2>/dev/null)" != "$lock" ]; then
    npm ci --no-audit --no-fund && echo "$lock" > "$stamp" || return 1
  fi
  npm run lint || return 1
  if [ "$1" = learninggoalhub ]; then
    npm run typecheck || return 1
  fi
  # The clients and the server share this machine, so a test may take longer than Vitest's 5 s.
  npm test -- --testTimeout=20000
}

step "Client tests (in the background) and server tests (./gradlew testAll)"
apps=(examlense learninggoalhub workshopper)
pids=()
for app in "${apps[@]}"; do
  (check_client "$app") > "$logs/$app" 2>&1 &
  pids+=($!)
done

failed=()
# The Gradle daemon stays, so the next run starts without a cold JVM.
./gradlew testAll || failed+=("server")
for i in "${!apps[@]}"; do
  if wait "${pids[$i]}"; then
    echo "client tests passed: ${apps[$i]}"
  else
    step "FAILED client: ${apps[$i]}"
    cat "$logs/${apps[$i]}"
    failed+=("${apps[$i]}")
  fi
done
if [ "${#failed[@]}" -gt 0 ]; then
  printf '\nFailed: %s\n' "${failed[*]}" >&2
  exit 1
fi

if [ "$e2e" -eq 1 ]; then
  step "LearningGoalHub browser tests"
  ./gradlew --no-daemon :server:bootJar
  (cd apps/learninggoalhub/client && npx playwright install chromium && npm run e2e)
fi

printf '\nAll local CI checks passed.\n'
