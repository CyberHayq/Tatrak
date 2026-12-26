@AGENTS.md

## Claude Code specifics

- All project rules are in `AGENTS.md` above; keep them there, not here, so other agents get
  them too. This file only adds what is specific to Claude Code.
- A Claude subagent does not see this conversation: its brief carries the `AGENTS.md` rules
  the task needs, and those of `knowledge/ops/delegation.md` on reporting.
- The built-in `Explore` agent runs on the main session's model (Opus), not Haiku: for the reading
  row of the model table (`knowledge/ops/delegation.md`) pass `model: "haiku"` (or `"sonnet"`). The
  main session still reads the diffs it re-checks and the review findings it decides on itself.
