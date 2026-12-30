# What an auto-compact window costs: context size, compactions and weighted tokens per request of the main sessions.
# Usage: python3 -I tools/agent-usage/window.py <from> <to> <Claude projects dir of this repo> [<more dirs>]
#   times are UTC, as in the transcripts: 2026-12-23 or 2026-12-30T18:00
# Weighted: input 1, cache write 2 (one-hour cache), cache read 0.1, output 5. Subagents are not counted.
import glob, json, os, sys

since, until, dirs = sys.argv[1], sys.argv[2], {os.path.realpath(d) for d in sys.argv[3:]}
requests, compactions = {}, {}
for path in (f for d in dirs for f in glob.glob(d + '/*.jsonl')):
    for line in open(path, errors='ignore'):
        if '"usage"' not in line and 'compact_boundary' not in line: continue
        try: d = json.loads(line)
        except ValueError: continue
        if d.get('isSidechain') or not since <= d.get('timestamp', '') < until: continue
        if d.get('subtype') == 'compact_boundary':
            compactions[d['uuid']] = (d.get('compactMetadata') or {}).get('trigger')
            continue
        m = d.get('message') or {}
        u = m.get('usage')
        if not u or not m.get('id') or 'synthetic' in str(m.get('model')): continue
        # a message is logged once per content block; the last line has the final output count
        requests[m['id']] = (path, u.get('input_tokens', 0), u.get('cache_creation_input_tokens', 0),
                             u.get('cache_read_input_tokens', 0), u.get('output_tokens', 0))
if not requests: sys.exit('no requests')
rows, n = list(requests.values()), len(requests)
context = sorted(sum(r[1:4]) for r in rows)
S = lambda i, weight: sum(r[i] for r in rows) * weight / n
auto = sum(t == 'auto' for t in compactions.values())
print(f'sessions {len({r[0] for r in rows})}  requests {n}  auto compactions {auto} ({100 * auto / n:.1f} per 100 requests)')
print(f'context: median {context[n // 2] // 1000}K  p90 {context[n * 9 // 10] // 1000}K  max {context[-1] // 1000}K')
print(f'weighted per request {S(1, 1) + S(2, 2) + S(3, .1) + S(4, 5):,.0f}: write {S(2, 2):,.0f}  read {S(3, .1):,.0f}  output {S(4, 5):,.0f}')
