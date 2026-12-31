#!/usr/bin/env python3
"""Claude Code PreToolUse hook: a `git push` asks the owner, unless it clearly goes to a private repository's origin.

Permission rules see only the text `git push origin main`, not the repository it runs in. Anything unclear asks.
Self-check: ask-before-push.py --test
"""
import json, os, re, subprocess, sys

PRIVATE = re.compile(r"[:/](CyberHayq/Tatrak-dev|TMelik/tatrak-private-findings)(\.git)?$", re.I)
STEP = re.compile(r"""(?:^|[\s;&|('"`])(?:cd\s+([^\s;&|)]+)|git((?:\s+-\S+(?:\s+[^-\s]\S*)??)*)\s+push\b([^;&|\n)]*))""")


def origin(folder):
    run = subprocess.run(["git", "-C", folder, "remote", "get-url", "--push", "--all", "origin"],
                         capture_output=True, text=True, timeout=5)
    return run.stdout.split()


def asks(command, folder, urls=origin):
    steps = list(STEP.finditer(command))
    if not any(step.group(1) is None for step in steps):
        return False
    if re.search(r"\(\s*cd\s|\bpushd\b|\bpopd\b", command):
        return True
    enter = lambda path: os.path.join(folder, os.path.expanduser(path.strip("'\"")))
    for step in steps:
        if step.group(1):
            folder = enter(step.group(1))
            continue
        where, options = folder, step.group(2).split()
        if options:
            if len(options) != 2 or options[0] != "-C":
                return True
            where = enter(options[1])
        words = [w.strip("'\"") for w in step.group(3).split() if not re.match(r"\d*>", w)]
        if any(w.startswith(("--repo", "-o", "--push-option", "--receive-pack", "--exec")) for w in words):
            return True
        names = [w for w in words if w and not w.startswith("-")]
        if names and names[0] != "origin":
            return True
        found = urls(where)
        if not found or not all(PRIVATE.search(url) for url in found):
            return True
    return False


def test():
    urls = lambda f: {"/w/dev": ["https://github.com/CyberHayq/Tatrak-dev.git"],
                      "/w/pub": ["https://github.com/CyberHayq/Tatrak.git"]}.get(os.path.normpath(f), [])
    for command, folder, expected in [
        ("git push origin main", "/w/dev", False),
        ("git add a && timeout 60 git push origin main 2>&1 | tail -1", "/w/dev", False),
        ("git push", "/w/dev", False),
        ("cd /w/dev; git push origin main", "/w/pub", False),
        ("ls; git log", "/w/pub", False),
        ("git push origin main", "/w/pub", True),
        ("cd ../pub; timeout 100 git push origin main", "/w/dev", True),
        ("git -C ../pub push origin v1", "/w/dev", True),
        ("git push origin main; git -C ../pub push", "/w/dev", True),
        ("cd $P\ngit push origin main", "/w/dev", True),
        ("bash -c 'cd /w/pub; git push'", "/w/dev", True),
        ("(cd /w/dev; ls); git push", "/w/pub", True),
        ("git push https://github.com/CyberHayq/Tatrak.git main", "/w/dev", True),
        ("git push upstream main", "/w/dev", True),
        ("git commit -m 'no push here'", "/w/pub", False),
        ("git --git-dir /w/pub/.git push origin", "/w/dev", True),
        ("git -c remote.origin.pushurl=x push origin", "/w/dev", True),
    ]:
        assert asks(command, folder, urls) == expected, command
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
