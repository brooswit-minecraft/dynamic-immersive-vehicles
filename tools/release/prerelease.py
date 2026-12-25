#!/usr/bin/env python3
"""Plan, assemble and publish DIV's automatic experimental prereleases.

Used by .github/workflows/auto-prerelease.yml (publishes), release-rehearsal.yml (dry run on
pull requests) and ci.yml's `changelog` job. The rules are in changelog.d/README.md.
Standard library only.

  check     PR rule: a change to what ships needs a changelog.d entry
  pick      find the newest commit on main that passed CI, whichever run got here first
  plan      decide whether a commit gets a prerelease, and which version
  assemble  audit the built jar, write the checksum, manifest and release notes
  publish   create the GitHub prerelease once, or verify the one that already exists
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time
import tomllib
import urllib.error
import urllib.parse
import urllib.request
import zipfile

MOD = "dynamic-immersive-vehicles"
FRAGMENTS = "changelog.d"
TAG = re.compile(r"v(\d+)\.(\d+)\.(\d+)-experimental\.(\d+)")
BASE = re.compile(r"(\d+)\.(\d+)\.(\d+)")
MARKER = "<!-- div-auto-prerelease -->"
# Everything that ends up in the jar, or decides what it needs at runtime.
SHIPPED = re.compile(r"src/main/|(build\.gradle|settings\.gradle|gradle\.properties|LICENSE|THIRD_PARTY_NOTICES\.md)$")
JAR_ENTRY = re.compile(
    r"(META-INF/(MANIFEST\.MF|neoforge\.mods\.toml|accesstransformer\.cfg)|io/github/brooswitminecraft/.+"
    r"|(assets|data)/.+|div\.mixins\.json|pack\.mcmeta|LICENSE|THIRD_PARTY_NOTICES\.md)")
RELEASES = ("experimental", "with-next", "none")
GAMEPLAY = ("untested", "checked")


class Stop(Exception):
    """A reason not to release, worded for the person reading the workflow log."""


def git(*args):
    return subprocess.run(["git", *args], check=True, capture_output=True, text=True).stdout.strip()


def lines(text):
    return [line for line in text.splitlines() if line]


# --- changelog entries -------------------------------------------------------------------------

def parse_fragment(path, text):
    head, _, body = text.replace("\r\n", "\n").partition("\n\n")
    fields = {}
    for line in head.splitlines():
        key, colon, value = line.partition(":")
        key = key.strip()
        if not colon or key not in ("release", "gameplay", "evidence") or key in fields:
            raise Stop(f"{path}: unexpected header line {line!r}")
        fields[key] = value.strip()
    body = body.strip()
    release, gameplay, evidence = (fields.get(k, "") for k in ("release", "gameplay", "evidence"))
    if release not in RELEASES:
        raise Stop(f"{path}: 'release:' must be one of {', '.join(RELEASES)}")
    if not body:
        raise Stop(f"{path}: the entry is empty")
    if release == "none":
        if gameplay or evidence:
            raise Stop(f"{path}: 'release: none' takes no gameplay or evidence line")
        return {"path": path, "release": release, "body": body}
    if gameplay not in GAMEPLAY:
        raise Stop(f"{path}: 'gameplay:' must be one of {', '.join(GAMEPLAY)}")
    if gameplay == "checked" and "https://" not in evidence:
        raise Stop(f"{path}: 'gameplay: checked' needs an 'evidence:' line saying what was checked, with a link")
    if gameplay == "untested" and evidence:
        raise Stop(f"{path}: 'evidence:' only goes with 'gameplay: checked'")
    if not re.match(r"### \S", body) or not re.search(r"^- \S", body, re.M):
        raise Stop(f"{path}: start with a '### ' heading and list the changes as '- ' lines")
    return {"path": path, "release": release, "gameplay": gameplay, "evidence": evidence, "body": body}


def is_fragment(path):
    return re.fullmatch(FRAGMENTS + r"/[^/]+\.md", path) is not None and path != FRAGMENTS + "/README.md"


def changed(base, head, kinds=None):
    args = ["diff", "--name-only", "--no-renames"] + ([f"--diff-filter={kinds}"] if kinds else [])
    return lines(git(*args, base, head))


# --- versions ----------------------------------------------------------------------------------

def parse_tag(tag):
    match = TAG.fullmatch(tag)
    return tuple(map(int, match.groups())) if match else None


def release_tags(*args):
    return [t for t in lines(git("tag", *args)) if parse_tag(t)]


def next_version(base, tags):
    """`base` is div_version_base; the counter runs on across every tag with that base."""
    match = BASE.fullmatch(base)
    if not match:
        raise Stop(f"div_version_base must look like 0.1.0, not {base!r}")
    base = tuple(map(int, match.groups()))
    released = [parse_tag(t) for t in tags]
    newest = max(released, default=(0, 0, 0, 0))
    if base < newest[:3]:
        raise Stop(f"div_version_base {match.group()} is older than the newest release {newest}")
    number = max((r[3] for r in released if r[:3] == base), default=0) + 1
    return f"{match.group()}-experimental.{number}"


def version_base(sha):
    found = re.findall(r"^div_version_base=(.*)$", git("show", f"{sha}:gradle.properties"), re.M)
    if len(found) != 1:
        raise Stop("gradle.properties must set div_version_base exactly once")
    return found[0].strip()


def make_plan(sha, rehearse=False):
    """action: publish (a new version), verify (this commit is already released) or none."""
    sha = git("rev-parse", f"{sha}^{{commit}}")
    here = release_tags("--points-at", sha)
    if here and not rehearse:
        tag = max(here, key=parse_tag)
        return {"action": "verify", "commit": sha, "tag": tag, "version": tag[1:], "reason": f"already tagged {tag}"}
    later = release_tags("--contains", sha)
    if later and not rehearse:
        return {"action": "none", "commit": sha,
                "reason": f"already part of {min(later, key=parse_tag)}, released from a later commit"}
    reachable = release_tags("--merged", sha)
    if not reachable:
        raise Stop("no earlier v*-experimental.* tag is reachable; fetch the full history and tags")
    previous = max(reachable, key=parse_tag)
    entries = [parse_fragment(p, git("show", f"{sha}:{p}")) for p in changed(previous, sha, "A") if is_fragment(p)]
    noted = [e for e in entries if e["release"] != "none"]
    triggers = [e["path"] for e in entries if e["release"] == "experimental"]
    ships = [p for p in changed(previous, sha) if SHIPPED.match(p)]
    if triggers and not ships:
        raise Stop(f"{triggers[0]} asks for a release, but nothing that ships changed since {previous}")
    plan = {"commit": sha, "previous": previous, "entries": noted, "triggers": triggers}
    version = next_version(version_base(sha), release_tags("--list"))
    if rehearse:
        version += "-rehearsal"
    elif not triggers:
        waiting = f"; {len(noted)} entries wait for the next one" if noted else ""
        return {**plan, "action": "none",
                "reason": f"no new 'release: experimental' entry since {previous}{waiting}"}
    return {**plan, "action": "publish", "version": version, "tag": f"v{version}",
            "reason": f"{len(triggers)} entries ask for a release since {previous}"}


def check_pull_request(base, head):
    files = changed(base, head)
    previous = max(release_tags("--merged", head), key=parse_tag, default=None)
    if previous is None:
        raise Stop("no earlier v*-experimental.* tag is reachable; fetch the full history and tags")
    shipped_entries = set(lines(git("ls-tree", "--name-only", previous, FRAGMENTS + "/")))
    for path in changed(base, head, "MD"):
        if is_fragment(path) and path in shipped_entries:
            raise Stop(f"{path} is already part of {previous}; add a new entry instead of changing it")
    entries = [p for p in changed(base, head, "AM") if is_fragment(p)]
    ships = [p for p in files if SHIPPED.match(p)]
    if ships and not entries:
        raise Stop(f"this changes what ships ({', '.join(ships[:3])}{', ...' if len(ships) > 3 else ''}) "
                   f"but adds no {FRAGMENTS}/<name>.md entry. Use 'release: none' with a reason if it "
                   f"shouldn't be released. See {FRAGMENTS}/README.md")
    for path in entries:
        parse_fragment(path, git("show", f"{head}:{path}"))
    return ships, entries


# --- files and notes ---------------------------------------------------------------------------

def digest(path, algorithm="sha256"):
    return hashlib.new(algorithm, Path(path).read_bytes()).hexdigest()


def audit_jar(jar, version, commit):
    """Only DIV's own files, with the planned version and commit. Returns the mods it requires."""
    with zipfile.ZipFile(jar) as archive:
        strays = [n for n in archive.namelist()
                  if not n.endswith("/") and (n.endswith(".jar") or not JAR_ENTRY.fullmatch(n))]
        if strays:
            raise Stop(f"{jar.name} holds files that aren't DIV's own: {strays[:5]}")
        mods = tomllib.loads(archive.read("META-INF/neoforge.mods.toml").decode())
        manifest = archive.read("META-INF/MANIFEST.MF").decode().replace("\r\n", "\n").replace("\n ", "")
    if [(m["modId"], m["version"]) for m in mods["mods"]] != [("dynamicimmersivevehicles", version)]:
        raise Stop(f"{jar.name} doesn't declare dynamicimmersivevehicles {version}")
    if f"DIV-Commit: {commit}\n" not in manifest:
        raise Stop(f"{jar.name} wasn't built from {commit}")
    return {d["modId"]: d["versionRange"] for d in mods["dependencies"]["dynamicimmersivevehicles"]
            if d["type"] == "required"}


def runtime_requirements(declared, pins):
    """Each pinned mod with the range the jar really declares, so notes and jar can't disagree."""
    missing = declared.keys() - {p["id"] for p in pins} - {"neoforge", "minecraft"}
    if missing:
        raise Stop(f"the jar requires mods that aren't pinned: {sorted(missing)}")
    return [{**p, "supported": declared.get(p["id"])} for p in pins]


def gameplay_label(entries):
    return "PARTLY CHECKED" if any(e["gameplay"] == "checked" for e in entries) else "UNTESTED"


def render_notes(plan, manifest, repo):
    commit, label, tree = plan["commit"], manifest["gameplay"]["label"], f"https://github.com/{repo}"
    out = [f"## Experimental prerelease, gameplay {label}", "",
           "Built and published automatically after CI passed on `main`. **Nobody has played this exact jar.** "
           "CI only proves that it compiles, that the unit tests pass, that a headless server boots with it, and "
           "that the required mods resolve. It doesn't cover spawning, boarding, driving, physics or how "
           "anything looks. Don't put it on a world you care about."]
    if label != "UNTESTED":
        out += ["", "Entries marked *checked* were tried in the game on a build of that change before it was "
                    "merged, only as far as their evidence says. Everything else is untested."]
    out += ["", f"## Changes since {plan['previous']}"]
    for entry in plan["entries"]:
        note = f"checked: {entry['evidence']}" if entry["gameplay"] == "checked" else "untested"
        out += ["", entry["body"], "", f"*Gameplay {note}*"]
    if not plan["entries"]:
        out += ["", "No changelog entries."]
    jar = manifest["jar"]
    out += ["", "## Build", "",
            f"- Commit: `{commit}`",
            f"- CI: {manifest['ci_run']}",
            f"- Jar: `{jar['file']}`",
            f"- SHA-256: `{jar['sha256']}`",
            f"- All changes: {tree}/compare/{plan['previous']}...{commit}",
            "- `RELEASE_MANIFEST.json` has the same facts for tools.",
            "", "## Required at runtime, on client and server (not included)", "",
            f"Minecraft `{manifest['minecraft']}`, NeoForge `{manifest['neoforge']}`, and:", "",
            "| Mod | Loader ID | Supported | Built and booted with |", "| --- | --- | --- | --- |"]
    for dep in manifest["requires"]:
        pin = f"[{dep['version']}]({dep['url']})" if dep.get("url") else dep["version"]
        supported = f"`{dep['supported']}`" if dep["supported"] else "needed by the Layered mods here"
        out.append(f"| {dep['name']} | `{dep['id']}` | {supported} | {pin} |")
    out += ["", "`REQUIRED_DEPENDENCIES.txt` has the download links and sha512s.", "",
            f"Setup: [README]({tree}/blob/{commit}/README.md#configuration). Licensing: "
            f"[THIRD_PARTY_NOTICES.md]({tree}/blob/{commit}/THIRD_PARTY_NOTICES.md).", "", MARKER, ""]
    return "\n".join(out)


def assemble(plan, build, out, ci_run, repo):
    version = plan["version"]
    jar = build / "libs" / f"{MOD}-{version}.jar"
    built = sorted(p.name for p in (build / "libs").glob("*.jar"))
    if built != [jar.name]:
        raise Stop(f"expected only {jar.name} in build/libs, found {built}")
    declared = audit_jar(jar, version, plan["commit"])
    requires = runtime_requirements(
        declared, json.loads((build / "REQUIRED_DEPENDENCIES.json").read_text()))
    if out.exists():
        raise Stop(f"{out} already exists")
    assets = out / "assets"
    assets.mkdir(parents=True)
    shutil.copy2(jar, assets)
    sha256 = digest(jar)
    (assets / f"{jar.name}.sha256").write_text(f"{sha256}  {jar.name}\n")
    shutil.copy2(build / "REQUIRED_DEPENDENCIES.txt", assets)
    manifest = {
        "schema": 1, "mod": "dynamicimmersivevehicles", "version": version, "tag": plan["tag"],
        "commit": plan["commit"], "previous": plan["previous"], "ci_run": ci_run,
        "jar": {"file": jar.name, "size": jar.stat().st_size, "sha256": sha256, "sha512": digest(jar, "sha512")},
        "minecraft": declared["minecraft"], "neoforge": declared["neoforge"], "requires": requires,
        "gameplay": {
            "label": gameplay_label(plan["entries"]), "this_jar_played": False,
            "entries": [{k: e[k] for k in ("path", "gameplay", "evidence")} for e in plan["entries"]]},
    }
    (assets / "RELEASE_MANIFEST.json").write_text(json.dumps(manifest, indent=2) + "\n")
    (out / "notes.md").write_text(render_notes(plan, manifest, repo))
    return manifest


# --- GitHub ------------------------------------------------------------------------------------

class GitHub:
    def __init__(self, repo, token, api="https://api.github.com"):
        self.root, self.token = f"{api}/repos/{repo}", token

    def call(self, method, url, body=None, content_type="application/json", missing_ok=False):
        url = url if url.startswith("http") else self.root + url
        data = json.dumps(body).encode() if isinstance(body, dict) else body
        request = urllib.request.Request(url, data=data, method=method, headers={
            "Authorization": f"Bearer {self.token}", "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28", "User-Agent": "div-auto-prerelease",
            **({"Content-Type": content_type} if data is not None else {})})
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                raw = response.read()
        except urllib.error.HTTPError as error:
            if error.code == 404 and missing_ok:
                return None
            raise Stop(f"{method} {url}: HTTP {error.code} {error.read(500).decode(errors='replace')}")
        return json.loads(raw) if raw else None

    def tag_commit(self, tag):
        ref = self.call("GET", f"/git/ref/tags/{tag}", missing_ok=True)
        return ref and ref["object"]["sha"]

    def drafts(self, tag):
        found, page = [], 1
        while batch := self.call("GET", f"/releases?per_page=100&page={page}"):
            found += [r for r in batch if r["draft"] and r["tag_name"] == tag]
            page += 1
        return found

    def published(self, tag):
        return self.call("GET", f"/releases/tags/{tag}", missing_ok=True)


def pick(github, main, trigger, trigger_run):
    """The newest commit on main that CI passed on, and that CI run.

    GitHub keeps one waiting run per concurrency group and CI can finish out of commit order, so the
    run that gets to publish may have been started by an older commit. Whichever survives releases
    the newest tested commit; one still being tested starts its own run when it passes."""
    page = github.call("GET", "/actions/workflows/ci.yml/runs?branch=main&event=push&status=success&per_page=100")
    green = {run["head_sha"]: run["html_url"] for run in reversed(page["workflow_runs"])
             if run["conclusion"] == "success" and run["event"] == "push" and run["head_branch"] == "main"}
    green.setdefault(trigger, trigger_run)
    for sha in lines(git("rev-list", "--first-parent", main)):
        if sha in green:
            return sha, green[sha]
    raise Stop(f"no commit on {main} has passed CI")


def check_assets(tag, assets, expected):
    """Exactly the files that were built, byte for byte. A digest GitHub doesn't give is a failure."""
    found = {a["name"]: a for a in assets}
    if sorted(found) != sorted(expected):
        raise Stop(f"{tag} has the wrong files: {sorted(found)}")
    for name, sha256 in expected.items():
        if found[name]["state"] != "uploaded" or found[name].get("digest") != f"sha256:{sha256}":
            raise Stop(f"{tag}: {name} on GitHub isn't confirmed to match the file that was built")


def verify_published(github, tag, commit, expected=None):
    release = github.published(tag)
    if release is None:
        raise Stop(f"{tag} exists but has no published release. Finish or remove it by hand; nothing was changed")
    if github.tag_commit(tag) != commit:
        raise Stop(f"{tag} doesn't point at {commit}")
    if MARKER not in (release["body"] or ""):
        return release  # made by hand: this commit is released, and its files aren't ours to judge
    assets = {a["name"]: a for a in release["assets"]}
    jar = f"{MOD}-{tag[1:]}.jar"
    names = {jar, f"{jar}.sha256", "REQUIRED_DEPENDENCIES.txt", "RELEASE_MANIFEST.json"}
    if set(assets) != names or any(a["state"] != "uploaded" for a in assets.values()):
        raise Stop(f"{tag} is published with the wrong files: {sorted(assets)}. Nothing was changed")
    if not release["prerelease"]:
        raise Stop(f"{tag} isn't marked as a prerelease")
    if expected:
        check_assets(tag, release["assets"], expected)
    return release


def publish(github, plan, out):
    tag, commit = plan["tag"], plan["commit"]
    if parse_tag(tag) is None:
        raise Stop(f"{tag} is not a release version; rehearsals are never published")
    files = sorted((out / "assets").iterdir())
    expected = {f.name: digest(f) for f in files}
    if github.tag_commit(tag) or github.published(tag):
        raise Stop(f"{tag} was created while this run was building; nothing was changed")
    for draft in github.drafts(tag):
        # An earlier run that died before publishing. Someone's own draft is never touched.
        if MARKER not in (draft["body"] or ""):
            raise Stop(f"there is already a hand-made draft for {tag}; nothing was changed")
        github.call("DELETE", f"/releases/{draft['id']}")
    label = json.loads((out / "assets" / "RELEASE_MANIFEST.json").read_text())["gameplay"]["label"]
    # Draft first: the tag and the release appear together, only once every file is uploaded.
    draft = github.call("POST", "/releases", {
        "tag_name": tag, "target_commitish": commit, "draft": True, "prerelease": True, "make_latest": "false",
        "name": f"{tag}: experimental, gameplay {label}", "body": (out / "notes.md").read_text()})
    upload = draft["upload_url"].split("{")[0]
    for file in files:
        github.call("POST", f"{upload}?name={urllib.parse.quote(file.name)}", file.read_bytes(),
                    "application/octet-stream")
    # Read the draft back and compare every file before anyone can see it. GitHub may need a moment to
    # work out a digest; if one never comes, the release stays a draft and the run fails.
    for attempt in range(5):
        assets = github.call("GET", f"/releases/{draft['id']}")["assets"]
        if all(a["state"] == "uploaded" and a.get("digest") for a in assets):
            break
        time.sleep(3)
    check_assets(f"the draft for {tag}", assets, expected)
    github.call("PATCH", f"/releases/{draft['id']}", {"draft": False, "prerelease": True, "make_latest": "false"})
    return verify_published(github, tag, commit, expected)


# --- command line ------------------------------------------------------------------------------

def report(text):
    print(text)
    if path := os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(path, "a") as summary:
            summary.write(text + "\n")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    sub = commands.add_parser("check")
    sub.add_argument("--base", required=True)
    sub.add_argument("--head", default="HEAD")
    sub = commands.add_parser("pick")
    sub.add_argument("--main", default="origin/main")
    sub.add_argument("--trigger", required=True, help="the commit whose CI run started this")
    sub.add_argument("--trigger-run", required=True)
    sub = commands.add_parser("plan")
    sub.add_argument("--commit", default="HEAD")
    sub.add_argument("--require-on", help="fail unless the commit is on this branch")
    sub.add_argument("--rehearse", action="store_true", help="always plan a version, marked so it can't be published")
    sub.add_argument("--out", type=Path)
    sub = commands.add_parser("assemble")
    sub.add_argument("--plan", type=Path, required=True)
    sub.add_argument("--build", type=Path, default=Path("build"))
    sub.add_argument("--out", type=Path, required=True)
    sub.add_argument("--ci-run", required=True)
    sub = commands.add_parser("publish")
    sub.add_argument("--plan", type=Path, required=True)
    sub.add_argument("--out", type=Path)
    args = parser.parse_args(argv)
    repo = os.environ.get("GITHUB_REPOSITORY", "brooswit-minecraft/dynamic-immersive-vehicles")

    def connect():
        return GitHub(repo, os.environ["GH_TOKEN"], os.environ.get("GITHUB_API_URL", "https://api.github.com"))

    def output(**values):
        if path := os.environ.get("GITHUB_OUTPUT"):
            with open(path, "a") as file:
                file.writelines(f"{key}={value}\n" for key, value in values.items())

    if args.command == "check":
        ships, entries = check_pull_request(args.base, args.head)
        report(f"Changes what ships: {'yes' if ships else 'no'}. Changelog entries: {', '.join(entries) or 'none'}.")
    elif args.command == "pick":
        commit, ci_run = pick(connect(), args.main, args.trigger, args.trigger_run)
        report(f"Newest commit on main that passed CI: {commit} ({ci_run}).")
        output(commit=commit, ci_run=ci_run)
    elif args.command == "plan":
        if args.require_on and subprocess.run(
                ["git", "merge-base", "--is-ancestor", args.commit, args.require_on]).returncode:
            raise Stop(f"{args.commit} is not on {args.require_on}")
        plan = make_plan(args.commit, args.rehearse)
        version = plan.get("version", "")
        report(f"Prerelease plan for {plan['commit'][:7]}: {plan['action']} {version} ({plan['reason']}).")
        if args.out:
            args.out.write_text(json.dumps(plan, indent=2) + "\n")
        output(action=plan["action"], version=version)
    elif args.command == "assemble":
        plan = json.loads(args.plan.read_text())
        assemble(plan, args.build, args.out, args.ci_run, repo)
        report((args.out / "notes.md").read_text())
    else:
        plan = json.loads(args.plan.read_text())
        github = connect()
        if plan["action"] == "verify":
            release = verify_published(github, plan["tag"], plan["commit"])
            report(f"Already released, nothing to do: {release['html_url']}")
        elif plan["action"] == "publish":
            release = publish(github, plan, args.out)
            report(f"Published {release['html_url']}")
        else:
            raise Stop("the plan has nothing to publish")


if __name__ == "__main__":
    try:
        main()
    except Stop as stop:
        print(f"::error::{stop}")
        sys.exit(1)
