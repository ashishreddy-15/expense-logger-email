#!/usr/bin/env bash
# Create or switch the sibling Codex git worktree off `main` so `agy` and `codex`
# never touch the same working directory concurrently.
#
# Usage:
#   ./scripts/setup-codex-worktree.sh codex/t01-imap-probe
set -euo pipefail

if [[ $# -ne 1 ]]; then
  echo "Usage: $0 <codex-branch-name>  (e.g. codex/t01-imap-probe)" >&2
  exit 1
fi

BRANCH="$1"
REPO_ROOT="$(git rev-parse --show-toplevel)"
WORKTREE_DIR="$(dirname "$REPO_ROOT")/$(basename "$REPO_ROOT")-codex"

if [[ -d "$WORKTREE_DIR" ]]; then
  echo "Updating existing Codex worktree at $WORKTREE_DIR..."
  if git -C "$WORKTREE_DIR" show-ref --verify --quiet "refs/heads/$BRANCH"; then
    git -C "$WORKTREE_DIR" checkout "$BRANCH"
  else
    git -C "$WORKTREE_DIR" checkout -b "$BRANCH" main
  fi
else
  echo "Creating Codex worktree at $WORKTREE_DIR on branch $BRANCH (from main)..."
  if git show-ref --verify --quiet "refs/heads/$BRANCH"; then
    git worktree add "$WORKTREE_DIR" "$BRANCH"
  else
    git worktree add "$WORKTREE_DIR" -b "$BRANCH" main
  fi
fi

echo "Ready! Launch Codex with:"
echo "  cd \"$WORKTREE_DIR\""
echo "  codex \"Read AGENTS.md, docs/ARCHITECTURE.md, and docs/TASKS.md. ...\""
