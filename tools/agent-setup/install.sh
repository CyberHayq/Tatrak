#!/usr/bin/env bash
# Sets up a machine's agent tooling for Tatrak outside what git carries
# (see the agent setup runbook). Safe to run again after every pull that changes tools/agent-setup/.
set -euo pipefail
root=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
cd "$root"

for t in perl flock timeout free; do
  command -v "$t" >/dev/null || { echo "install: $t is missing; install it first" >&2; exit 1; }
done

# 1. git hooks (pre-commit, pre-push) for every agent and person committing here
git config core.hooksPath tools/git-hooks
echo "git hooks: core.hooksPath = tools/git-hooks"

# the public repository gets a copy of pre-push only: its commits must be signed (AGENTS.md "Commits")
if [ -d ../tatrak-public/.git ]; then
  install -m 755 tools/git-hooks/pre-push ../tatrak-public/.git/hooks/pre-push
  echo "git hooks: pre-push copied to ../tatrak-public"
fi

# 2. Codex rules: Codex reads them only from its home, one per Codex account under Orca
declare -A seen=()
for h in "${CODEX_HOME:-$HOME/.codex}" "$HOME/.codex" "$HOME"/.config/orca/codex-accounts/*/home; do
  [ -d "$h" ] && [ -z "${seen[$h]:-}" ] || continue
  seen[$h]=1
  mkdir -p "$h/rules"
  cp tools/agent-setup/codex-tatrak.rules "$h/rules/tatrak.rules"
  echo "codex rules: ${h/#$HOME/\~}/rules/tatrak.rules"
done

# 3. Claude Code needs nothing here: .claude/settings.json is in git.
echo "done; check in a new Claude session that /permissions lists the deny rules"
