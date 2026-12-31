#!/usr/bin/env python3
"""Claude Code PreToolUse hook: a `git push` asks the owner, unless it clearly goes to a private repository's origin.

Permission rules see only the text `git push origin main`, not the repository it runs in. Only one plain form passes:
[cd DIR at the start] ... git [-C DIR] push [known flags] origin [refs]. It stops mistakes, not intent.
Self-check: ask-before-push.py --test
"""
import json, os, re, subprocess, sys

PRIVATE = re.compile(r"[:/](CyberHayq/Tatrak-dev|TMelik/tatrak-private-findings)(\.git)?$", re.I)
# wider than PLAIN, so that a miss there asks; the named subcommands only carry the word
PUSH = re.compile(r"\bgit\b(?!\s+(?:commit|log|grep|show|diff|add|stash)\b)[^;&|\n]*?\bpush\b")
# an option of git with quotes or $(...), which may hold a separator PUSH stops at
QUOTED = re.compile(r"\bgit\s+-[^;&|\n]*[\"'`$].*\bpush\b", re.S)
PLAIN = re.compile(r"(?:^|[;&|\n])\s*(?:timeout[ ]+\d+[ ]+)?git(?:[ ]+-C[ ]+([\w./~-]+))?[ ]+push(?:[ ]+(?:-u|--set-upstream|--tags|-q|--quiet|-v|--dry-run))*"
                   r"[ ]+origin(?:[ ]+[\w.][\w./:-]*)*(?:[ ]+2>(?:&1|/dev/null))?[ ]*(?=$|\n|;|&&|\|)")
START = re.compile(r"\s*cd[ ]+([\w./~-]+)[ ]*(?:;|&&|\n)")
# what could move the push elsewhere
UNCLEAR = re.compile(r"\b(?:cd|pushd|popd|eval|source|alias)\s|\bGIT_\w+=|\bgit\b[^;&|\n]*\s(?:remote|config)\s")


def origin(folder):
    run = subprocess.run(["git", "-C", folder, "remote", "get-url", "--push", "--all", "origin"],
                         capture_output=True, text=True, timeout=5)
    return run.stdout.split()


def asks(command, folder, urls=origin):
    command = command.replace("\\\n", " ")
    if QUOTED.search(command):
        return True
    pushes = PUSH.findall(command)
    if not pushes:
        return False
    folders = [folder]  # also the first one: the cd may fail
    start = START.match(command)
    if start:
        folders.append(os.path.join(folder, os.path.expanduser(start.group(1))))
        command = command[start.end():]
    plain = PLAIN.findall(command)
    if len(plain) != len(pushes) or UNCLEAR.search(command):
        return True
    folders += [os.path.join(f, os.path.expanduser(p)) for p in plain if p for f in list(folders)]
    found = [urls(f) for f in folders]
    return not all(found) or not all(PRIVATE.search(url) for each in found for url in each)


def test():
    urls = lambda f: {"/w/dev": ["https://github.com/CyberHayq/Tatrak-dev.git"],
                      "/w/pub": ["https://github.com/CyberHayq/Tatrak.git"]}.get(os.path.normpath(f), [])
    silent = ["git push origin main", "git add a && timeout 60 git push origin main 2>&1 | tail -1", "git push -u origin a:b",
              "cd /w/dev; git push origin main", "cd /w/dev && ls\ngit -C /w/dev push origin main", "git commit -m 'no push here'"]
    ask = ["git push", "cd ../pub; timeout 100 git push origin main", "git -C ../pub push origin v1", "cd $P\ngit push origin main",
           "git push origin main; git -C ../pub push origin main", "bash -c 'cd /w/pub; git push origin main'",
           "(cd /w/pub; git push origin main)", "ls && cd /w/pub && git push origin main", "git push upstream main",
           "git push https://github.com/CyberHayq/Tatrak.git main", "git push --rep=https://x origin", "git push --receive=x origin",
           "git push 2>&1 https://x main", "git push >/dev/null upstream", "git push origin main 2>&1 --repo=x", 'git "push" upstream',
           "git -c remote.origin.pushurl=x push origin main", "git --git-dir /w/pub/.git push origin main",
           "git remote set-url origin x; git push origin main", "GIT_DIR=/w/pub/.git git push origin main", "git push origin $X",
           "git \\\npush upstream main", "git --work-tree \"a b\" push upstream", "env -C ../pub git push origin main", 'git -C "$(cd ../pub && pwd)" push origin main', "git -C 'a;b' push origin main",
           "env --chdir=../pub git push origin main", "git submodule foreach git push origin main", "git commit -m x $(git push upstream)"]
    for command in silent:
        assert not asks(command, "/w/dev", urls), command
    for command in ask:
        assert asks(command, "/w/dev", urls), command
    assert asks("git push origin main", "/w/pub", urls) and not asks("ls; git log", "/w/pub", urls)
    print("ok")


if __name__ == "__main__":
    if sys.argv[1:] == ["--test"]:
        sys.exit(test())
    try:
        call = json.load(sys.stdin)
        ask = asks(call["tool_input"]["command"], call["cwd"])
    except Exception:
        ask = True
    if ask:
        print(json.dumps({"hookSpecificOutput": {"hookEventName": "PreToolUse", "permissionDecision": "ask",
              "permissionDecisionReason": "This push may go to the public repository: it needs the owner's yes."}}))
