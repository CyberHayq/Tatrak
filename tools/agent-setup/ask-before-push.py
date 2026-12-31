#!/usr/bin/env python3
"""Claude Code PreToolUse hook: a `git push` asks the owner only when it may leave the private repositories.

Permission rules see only the text `git push origin main`, not the repository it runs in, so this follows the `cd`s and
looks at origin there. It stops mistakes, not intent. Self-check: ask-before-push.py --test
"""
import json, os, re, subprocess, sys

PRIVATE = re.compile(r"[:/](CyberHayq/Tatrak-(dev|icons|security-skill)|TMelik/tatrak-private-findings)(\.git)?$", re.I)
PUSH = re.compile(r"\bgit\b(?!\s+(?:commit|log|grep|show|diff|add|stash)\b).*?\bpush\b(.*)")
CD = re.compile(r"(?:^|[\s\"'])(?:cd|pushd)\s+[\"']?([^\"'\s]+)")
DIR = re.compile(r"\s-C\s+[\"']?([^\"'\s]+)")
# another destination than origin: an address, the public clone, another remote, or origin itself changed
ELSEWHERE = re.compile(r"://|\w@[\w.]+:|tatrak-public|\bupstream\b|--git-dir|--repo\b|GIT_DIR=|pushurl|--chdir|\bsubmodule\b"
                       r"|\bpush(?:\s+-\S+)*\s+[\"']?[$`]", re.I)
# a folder or option worked out by the shell, which the split below would cut in two
COMPUTED = re.compile(r"(?:\bgit\s+-|\bGIT_\w+=|\benv\s)[^;|\n]*(?:\$\(|`)[^\n]*\bpush\b")


def addresses(folder, name):
    """Where a push to this remote goes. Empty: no such remote."""
    git = lambda *a: subprocess.run(["git", "-C", folder, *a], capture_output=True, text=True, timeout=5).stdout.split()
    if name:
        return git("remote", "get-url", "--push", "--all", name)
    # no remote named: origin, and the one the settings choose for this branch
    branch = "".join(git("branch", "--show-current"))
    names = {"origin", *git("config", f"branch.{branch}.pushRemote"), *git("config", "remote.pushDefault"),
             *git("config", f"branch.{branch}.remote")}
    found = [git("remote", "get-url", "--push", "--all", n) for n in names]
    return sum(found, []) if all(found) else []


def asks(command, folder, urls=addresses):
    command = command.replace("\\\n", " ")
    if COMPUTED.search(command):
        return True
    changed = re.search(r"\bremote\s+(?:set-url|add|rename)\b|\bpopd\b|\bgit\s+config\b", command)
    outer = []  # a cd inside ( ) ends with it
    for part in re.split(r"([;&|\n()])", command):
        if part == "(":
            outer.append(folder)
        elif part == ")" and outer:
            folder = outer.pop()
        cd = CD.search(part)
        if cd:
            folder = os.path.join(folder, os.path.expanduser(cd.group(1)))
        push = PUSH.search(part)
        if not push:
            continue
        target = folder
        for named in DIR.findall(part[:push.start(1)]):
            target = os.path.join(target, os.path.expanduser(named))
        if changed or ELSEWHERE.search(part.replace("--set-upstream", "")):
            return True
        name = next((w.strip("\"'") for w in push.group(1).split() if w[0] != "-" and ">" not in w), "")
        # a name that is no remote (the value of an option, a variable) finds nothing and asks
        found = urls(target, name)
        if not found or not all(map(PRIVATE.search, found)):
            return True
    return False


def test():
    remotes = {"/w/dev": "https://github.com/CyberHayq/Tatrak-dev.git", "/w/icons": "git@github.com:CyberHayq/Tatrak-icons.git",
               "/w/pub": "https://github.com/CyberHayq/Tatrak.git"}

    def urls(folder, name):
        if name == "public":
            return [remotes["/w/pub"]]
        return [remotes[f] for f in [os.path.normpath(folder)] if f in remotes and name in ("", "origin")]

    silent = ["git push", "git push -q", "git push origin main", "git push -u origin a:b", "git push origin $X", "git push --set-upstream origin a",
              "git add a && timeout 60 git push origin main 2>&1 | tail -1", "ls /w/pub; cd /w/icons && git push; cd /w/dev; git push",
              "git commit -q -m \"Merge upstream\n\nCo-Authored-By: A <a@b.c>\" && git push -q; git status -sb", "cd /w/pub; git log", "(cd /w/pub; git log); git push",
              "cd /w/pub; git log; cd /w/dev; git push", "git -C \"/w/dev\" push origin main", "git commit -m 'no push here'"]
    ask = ["cd ../pub; timeout 100 git push origin main", "git -C ../pub push origin v1", "cd $P\ngit push origin main",
           "git push origin main; git -C ../pub push origin main", "bash -c 'cd /w/pub; git push origin main'",
           "(cd /w/pub; git push origin main)", "git push upstream main", "git push https://github.com/CyberHayq/Tatrak.git main",
           "git push git@github.com:CyberHayq/Tatrak.git", "git -c remote.origin.pushurl=x push origin main",
           "git --git-dir /w/pub/.git push origin main", "git remote set-url origin x; git push origin main",
           "GIT_DIR=/w/pub/.git git push", "git \\\npush upstream main", "env -C ../pub git push origin main",
           "env --chdir=../pub git push origin main", "git submodule foreach git push origin main", "git push $R main", "git push -q \"$R\"",
           "git push public main", "git push -o ci.skip $R main", "git push -o ci.skip public main",
           "GIT_DIR=$(realpath ../pub/.git) git push", "env -C $(realpath ../pub) git push", "git config remote.pushDefault public; git push", "git push -q public", "cd /w/pub; (cd /w/dev; ls); git push", "git -C /w -C pub push", "pushd /w/dev; popd; git push",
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
