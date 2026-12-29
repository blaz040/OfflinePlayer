#!/usr/bin/env bash
set -euo pipefail

STATUS_FILE="docs/swarm-status.md"
COMMIT_MSG=""
NO_PUSH=false

usage() {
  cat <<'EOF'
Usage: commit_swarm_status.sh [options]

Validate, stage, commit, and push the swarm status file.

Options:
  --no-push         Commit locally without pushing to origin
  --file <path>     Path to status file (default: docs/swarm-status.md)
  --message <msg>   Custom git commit message
  -h, --help        Show this help text
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --no-push)
      NO_PUSH=true
      shift
      ;;
    --file)
      if [[ $# -lt 2 ]]; then
        echo "Error: --file requires a path argument." >&2
        exit 1
      fi
      STATUS_FILE="$2"
      shift 2
      ;;
    --message)
      if [[ $# -lt 2 ]]; then
        echo "Error: --message requires a message argument." >&2
        exit 1
      fi
      COMMIT_MSG="$2"
      shift 2
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Error: unknown option '$1'." >&2
      usage >&2
      exit 1
      ;;
  esac
done

if ! git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "Error: not inside a git repository." >&2
  exit 1
fi

REPO_ROOT="$(git rev-parse --show-toplevel)"
cd "$REPO_ROOT"

if [[ ! -f "$STATUS_FILE" ]]; then
  echo "Error: status file '$STATUS_FILE' does not exist." >&2
  exit 1
fi

if [[ ! -s "$STATUS_FILE" ]]; then
  echo "Error: status file '$STATUS_FILE' is empty." >&2
  exit 1
fi

# Validate required structure markers.
for marker in "updated:" "## Agent Swarm Status" "## Next Exact Step"; do
  if ! grep -Fq "$marker" "$STATUS_FILE"; then
    echo "Error: '$STATUS_FILE' is missing required marker: '$marker'." >&2
    exit 1
  fi
done

# Guard against accidental secret commits.
SECRET_PATTERN='BEGIN [A-Z0-9 ]*PRIVATE KEY|ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|AIza[0-9A-Za-z_-]{30,}|sk-[A-Za-z0-9]{20,}'
if grep -Eq "$SECRET_PATTERN" "$STATUS_FILE"; then
  echo "Error: potential secret detected in '$STATUS_FILE'. Remove it before committing." >&2
  exit 1
fi

git add -- "$STATUS_FILE"

if git diff --cached --quiet -- "$STATUS_FILE"; then
  echo "No changes in $STATUS_FILE; nothing to commit."
  exit 0
fi

if [[ -z "$COMMIT_MSG" ]]; then
  TIMESTAMP="$(date -u '+%Y-%m-%d %H:%M UTC')"
  COMMIT_MSG="chore(swarm): update swarm status (${TIMESTAMP})"
fi

git commit -m "$COMMIT_MSG" -- "$STATUS_FILE"

if [[ "$NO_PUSH" == true ]]; then
  echo "Committed '$STATUS_FILE' locally (--no-push set)."
  exit 0
fi

BRANCH="$(git branch --show-current)"
if [[ -z "$BRANCH" ]]; then
  echo "Warning: detached HEAD; commit saved locally, skipping push." >&2
  exit 1
fi

if ! git push origin "$BRANCH"; then
  cat >&2 <<EOF
Error: commit saved locally on '$BRANCH', but push to 'origin/$BRANCH' failed.
Recovery steps:
  1. Check network connectivity and git credentials.
  2. If the remote is ahead, run: git pull --rebase origin $BRANCH
  3. Retry: git push origin $BRANCH
EOF
  exit 1
fi

echo "Committed and pushed '$STATUS_FILE' to origin/$BRANCH."
