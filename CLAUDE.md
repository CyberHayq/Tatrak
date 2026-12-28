@AGENTS.md

## Claude Code specifics

- All project rules are in `AGENTS.md` above; keep them there, not here, so other agents get
  them too. This file only adds what is specific to Claude Code.
- The owner hereby asks for subagents wherever `knowledge/ops/delegation.md` gives work to one
  (owner, 2026-12-28). This is the user's request that the built-in rule "do not spawn agents unless
  the user asks" waits for, so that rule is no reason to do such work yourself. Reading reference apps
  and long logs goes to a reader: Haiku, or Sonnet when it must judge.
- A Claude subagent does not see this conversation: its brief carries the `AGENTS.md` rules
  the task needs, and those of `knowledge/ops/delegation.md` on reporting.
- The built-in `Explore` agent runs on the main session's model (Opus), not Haiku: for the reading
  row of the model table (`knowledge/ops/delegation.md`) pass `model: "haiku"` (or `"sonnet"`). The
  main session still reads the diffs it re-checks and the review findings it decides on itself.
