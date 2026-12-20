# Token use of Claude Code sessions started in the last N days.
# Usage: python3 -I tools/agent-usage/usage.py <claude projects dir of this repo> <days>
import json, sys, glob, os, datetime as dt
root = sys.argv[1]; days = int(sys.argv[2])
cut = dt.datetime.now(dt.timezone.utc) - dt.timedelta(days=days)
rows = []
for f in glob.glob(os.path.join(root, '*.jsonl')):
    seen = set(); first = None; cc = cr = out = inp = 0; turns = 0; cold10 = 0; model = None
    for line in open(f, errors='ignore'):
        try: d = json.loads(line)
        except: continue
        m = d.get('message') or {}
        u = m.get('usage') if isinstance(m, dict) else None
        if not u or m.get('id') in seen: continue
        seen.add(m.get('id'))
        ts = dt.datetime.fromisoformat(d['timestamp'].replace('Z', '+00:00'))
        first = first or ts; model = model or m.get('model')
        turns += 1
        cc += u.get('cache_creation_input_tokens', 0); cr += u.get('cache_read_input_tokens', 0)
        out += u.get('output_tokens', 0); inp += u.get('input_tokens', 0)
        if turns <= 10: cold10 += u.get('cache_creation_input_tokens', 0)
    if first and first >= cut: rows.append((first, model, turns, cc, cr, out, cold10))
n = len(rows)
if not n: sys.exit('no sessions')
S = lambda i: sum(r[i] for r in rows)
print(f'sessions {n} over {days} d; turns {S(2)}')
print(f'cache_write {S(3):,}  cache_read {S(4):,}  output {S(5):,}')
print(f'per session: cache_write {S(3)//n:,}, of it in first 10 turns {S(6)//n:,}; turns {S(2)//n}')
from collections import Counter; print(Counter(r[1] for r in rows).most_common())
