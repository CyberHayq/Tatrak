# How well agents kept the delegation rules between two moments, from Claude Code transcripts and
# the knowledge log. Transcripts are kept about 30 days. Codex sessions are not counted.
# Usage: python3 -I tools/agent-usage/rules.py <claude projects dir of this repo> <from> <to>
#        (local time, 2026-12-20T12:00); --self-test
import datetime as dt, glob, json, os, re, statistics, sys

PAGE = 'ops/delegation.md'
# shortcut: matches command text, so a launch inside a script file is missed; parse shells if it matters
START = r'(?:^|[\n;&|(])\s*(?:(?:nohup|setsid|timeout(?: -\S+)* \S+|[A-Z_]+=\S+)\s+)*'
GRADLE = re.compile(START + r'\S*gradlew(?!\s+--(?:stop|status)\b)\s')  # those two build nothing
LAUNCH = re.compile(START + r'(?:codex exec|orca agent launch|orca worktree create\b.*--agent|orca terminal send)\b(?!.*--help)')
HEREDOC = re.compile(r"<<-?\s*(['\"]?)(\w+)\1.*?\n\s*\2(?=\n|$)", re.S)


def bare(cmd):
    return HEREDOC.sub('', cmd)


def self_test():
    assert GRADLE.search(bare('cd x && timeout 60 ./gradlew -q test'))
    assert not GRADLE.search(bare('tools/run-heavy.sh -- ./gradlew -q test'))
    assert not GRADLE.search(bare("cat > a <<'E'\n./gradlew test\nE\nls"))
    assert not GRADLE.search(bare('git add gradlew x'))
    assert not GRADLE.search(bare('JAVA_HOME= timeout 60 ./gradlew --stop | tail -1'))
    assert LAUNCH.search(bare('orca agent launch --agent codex'))
    assert not LAUNCH.search(bare('orca agent launch --help'))
    assert not LAUNCH.search(bare('grep "codex exec" a.md'))
    print('ok')


def main(root, start, end):
    start, end = (dt.datetime.fromisoformat(x).astimezone() for x in (start, end))
    first_ctx, sessions, agents, no_model, no_effort, heavy_bare = [], 0, 0, 0, 0, []
    delegating, unread = 0, []
    for f in glob.glob(os.path.join(root, '**', '*.jsonl'), recursive=True):
        sub = '/subagents/' in f
        ctx = began = None; seen = set(); read = launched = missed = False
        for line in open(f, errors='ignore'):
            try: d = json.loads(line)
            except ValueError: continue
            m = d.get('message')
            if d.get('type') != 'assistant' or not isinstance(m, dict) or 'timestamp' not in d: continue
            now = dt.datetime.fromisoformat(d['timestamp'].replace('Z', '+00:00'))
            began = began or now; inside = start <= now < end
            u = m.get('usage') or {}
            if ctx is None and u:
                ctx = sum(u.get(k) or 0 for k in ('input_tokens', 'cache_creation_input_tokens', 'cache_read_input_tokens'))
                if inside and not sub and ctx: sessions += 1; first_ctx.append(ctx)
            for b in m.get('content') or []:
                if not isinstance(b, dict) or b.get('type') != 'tool_use' or b.get('id') in seen: continue
                seen.add(b.get('id'))
                i = b.get('input') or {}
                if PAGE in str(i.get('file_path', '')) + str(i.get('command', '')): read = True
                if not inside: continue
                launch = False
                if b['name'] in ('Agent', 'Task') and i.get('subagent_type') not in ('fork', 'web-fetch'):
                    launch = True; agents += 1
                    no_model += not i.get('model'); no_effort += not i.get('effort')
                elif b['name'] == 'Bash':
                    cmd = bare(i.get('command', ''))
                    launch = bool(LAUNCH.search(cmd))
                    if GRADLE.search(cmd): heavy_bare.append(os.path.basename(f)[:8])
                if launch:
                    launched = True; missed |= not read
        if launched and not sub and began >= start:  # an older session loaded the older AGENTS.md
            delegating += 1
            if missed: unread.append(os.path.basename(f)[:8])
    print(f'main sessions started: {sessions}; median context of the first request: '
          f'{int(statistics.median(first_ctx)) if first_ctx else 0:,} tokens')
    print(f'subagents started: {agents}; without explicit model {no_model}, without explicit effort {no_effort}')
    print(f'Gradle outside run-heavy.sh: {len(heavy_bare)} {heavy_bare}')
    print(f'main sessions that handed work over: {delegating}; before reading {PAGE}: {len(unread)} {unread}')

    # the log only has dates: whole days from the start date to the end date, both included
    entries = outcome = 0; marks = []; day = None; log = os.path.join(os.path.dirname(__file__), '../../knowledge')
    for f in [os.path.join(log, 'log.md'), *glob.glob(os.path.join(log, 'log', '*.md'))]:
        day = None
        for line in open(f):
            h = re.match(r'## (\d{4}-\d\d-\d\d)', line)
            if h: day = dt.date.fromisoformat(h[1])
            if day is None or not start.date() <= day <= end.date(): continue
            entries += line.startswith('### '); outcome += line.startswith('Outcome:')
            if re.match(r'(- )?Missed (rule|goal point):', line): marks.append(f'{day} {line.strip()}')
    print(f'log entries: {entries}; Outcome lines: {outcome}; missed marks: {len(marks)}')
    for m in marks: print('  ' + m)


if sys.argv[1:] == ['--self-test']: self_test()
elif len(sys.argv) == 4: main(*sys.argv[1:])
else: sys.exit('usage: rules.py <projects dir> <from> <to> | --self-test')
