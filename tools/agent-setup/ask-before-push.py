#!/usr/bin/env python3
"""Claude Code PreToolUse hook: a `git push` asks the owner only when it may leave the private repositories.

Permission rules see only the text `git push origin main`, not the repository it runs in, so this follows the `cd`s and
looks at origin there. It stops mistakes, not intent. Self-check: ask-before-push.py --test
"""
import json, os, re, subprocess, sys

PRIVATE = re.compile(r"[:/](CyberHayq/Tatrak-(dev|icons|security-skill)|TMelik/tatrak-private-findings)(\.git)?$", re.I)
PUSH = re.compile(r"\bgit\b(?!\s+(?:commit|log|grep|show|diff|add|stash)\b).*?\bpush\b(.*)")
CD = re.compile(r"\s*(?:cd|pushd)\s+[\"']?([^\"'\s]+)")
DIR = re.compile(r"\s-C\s+[\"']?([^\"'\s]+)")
# another destination than origin: an address, the public clone, another remote, or origin itself changed
ELSEWHERE = re.compile(r"://|\w@[\w.]+:|tatrak-public|\bupstream\b|--git-dir|--repo\b|GIT_DIR=|pushurl|--chdir|\bsubmodule\b"
                       r"|\bpush(?:\s+-\S+)*\s+[\"']?[$`]", re.I)
# a folder or option worked out by the shell, which the split below would cut in two
COMPUTED = re.compile(r"\bgit\s+-[^;|\n]*(?:\$\(|`)[^\n]*\bpush\b")


def origin(folder):
    run = subprocess.run(["git", "-C", folder, "remote", "get-url", "--push", "--all", "origin"],
                         capture_output=True, text=True, timeout=5)
    # where a push without a remote goes when the branch follows another one; reads the settings, no network
    default = subprocess.run(["git", "-C", folder, "ls-remote", "--get-url"], capture_output=True, text=True, timeout=5)
    return run.stdout.split() and run.stdout.split() + default.stdout.split()


def asks(command, folder, urls=origin):
    command = command.replace("\\\n", " ")
    if COMPUTED.search(command):
        return True
    changed = re.search(r"\bremote\s+set-url\b", command)
    for part in re.split(r"[;&|\n()]+", command):
        cd = CD.search(part)
        if cd:
            folder = os.path.join(folder, os.path.expanduser(cd.group(1)))
        push = PUSH.search(part)
        if not push:
            continue
        named = DIR.search(part)
        target = os.path.join(folder, os.path.expanduser(named.group(1))) if named else folder
        found = urls(target)
        if changed or ELSEWHERE.search(part.replace("--set-upstream", "")) or not found or not all(map(PRIVATE.search, found)):
            return True
    return False


def test():
    urls = lambda f: {"/w/dev": ["https://github.com/CyberHayq/Tatrak-dev.git"], "/w/icons": ["git@github.com:CyberHayq/Tatrak-icons.git"],
                      "/w/pub": ["https://github.com/CyberHayq/Tatrak.git"]}.get(os.path.normpath(f), [])
    silent = ["git push", "git push -q", "git push origin main", "git push -u origin a:b", "git push origin $X", "git push --set-upstream origin a",
              "git add a && timeout 60 git push origin main 2>&1 | tail -1", "ls /w/pub; cd /w/icons && git push; cd /w/dev; git push",
              "git commit -q -m \"Merge upstream\n\nCo-Authored-By: A <a@b.c>\" && git push -q; git status -sb", "cd /w/pub; git log",
              "cd /w/pub; git log; cd /w/dev; git push", "git -C \"/w/dev\" push origin main", "git commit -m 'no push here'"]
    ask = ["cd ../pub; timeout 100 git push origin main", "git -C ../pub push origin v1", "cd $P\ngit push origin main",
           "git push origin main; git -C ../pub push origin main", "bash -c 'cd /w/pub; git push origin main'",
           "(cd /w/pub; git push origin main)", "git push upstream main", "git push https://github.com/CyberHayq/Tatrak.git main",
           "git push git@github.com:CyberHayq/Tatrak.git", "git -c remote.origin.pushurl=x push origin main",
           "git --git-dir /w/pub/.git push origin main", "git remote set-url origin x; git push origin main",
           "GIT_DIR=/w/pub/.git git push", "git \\\npush upstream main", "env -C ../pub git push origin main",
           "env --chdir=../pub git push origin main", "git submodule foreach git push origin main", "git push $R main", "git push -q \"$R\"",
           "git -C \"$(cd ../pub && pwd)\" push origin main", "git commit -m x $(git push upstream)"]
    for command in silent:
        assert not asks(command, "/w/dev", urls), command
    for command in ask:
        assert asks(command, "/w/dev", urls), command
    assert asks("git push", "/w/pub", urls) and not asks("ls; git log", "/w/pub", urls)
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
              "permissionDecisionReason": "This push may leave the private repositories: it needs the owner's yes."}}))
