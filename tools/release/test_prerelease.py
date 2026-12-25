"""python3 -m unittest discover -s tools/release

Real git repositories and a small stand-in for GitHub's release API; no network, nothing published."""
import contextlib
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import io
import json
import os
from pathlib import Path
import subprocess
import tempfile
import threading
import unittest
from unittest import mock
from urllib.parse import parse_qs, urlparse
import zipfile

import prerelease as p

ROOT = Path(__file__).resolve().parents[2]
ENTRY = "release: {}\ngameplay: untested\n\n### Change\n\n- Something.\n"


class Repo(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.dir = Path(temp.name)
        self.addCleanup(os.chdir, os.getcwd())
        os.chdir(self.dir)
        p.git("init", "-q", "-b", "main")
        p.git("config", "user.name", "t")
        p.git("config", "user.email", "t@example.invalid")
        p.git("config", "commit.gpgsign", "false")
        self.commit({"gradle.properties": "div_version_base=0.1.0\n", "src/main/A.java": "0"})
        p.git("tag", "v0.1.0-experimental.7")

    def commit(self, files):
        for name, text in files.items():
            path = self.dir / name
            if text is None:
                path.unlink()
                continue
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text)
        p.git("add", "-A")
        p.git("commit", "-q", "-m", "c")
        return p.git("rev-parse", "HEAD")

    def change(self, name="a", release="experimental"):
        return self.commit({"src/main/A.java": name, f"changelog.d/{name}.md": ENTRY.format(release)})


class PlanTest(Repo):
    def test_production_change_with_entry_is_released_as_the_next_number(self):
        plan = p.make_plan(self.change())
        self.assertEqual(("publish", "v0.1.0-experimental.8"), (plan["action"], plan["tag"]))

    def test_nothing_is_released_without_an_entry_that_asks(self):
        self.assertEqual("none", p.make_plan(self.commit({"src/main/A.java": "1"}))["action"])
        self.assertEqual("none", p.make_plan(self.commit({"README.md": "docs"}))["action"])
        self.assertEqual("none", p.make_plan(self.change("x", "with-next"))["action"])

    def test_waiting_entries_come_along_and_none_entries_dont(self):
        self.change("waits", "with-next")
        self.commit({"changelog.d/skip.md": "release: none\n\nRefactor.\n", "changelog.d/README.md": "rules"})
        plan = p.make_plan(self.change("asks"))
        self.assertEqual(["changelog.d/asks.md", "changelog.d/waits.md"], [e["path"] for e in plan["entries"]])

    def test_switching_a_waiting_entry_releases_it(self):
        self.change("a", "with-next")
        self.assertEqual("publish", p.make_plan(self.commit({"changelog.d/a.md": ENTRY.format("experimental")}))["action"])

    def test_entry_without_a_production_change_fails(self):
        with self.assertRaisesRegex(p.Stop, "nothing that ships changed"):
            p.make_plan(self.commit({"changelog.d/a.md": ENTRY.format("experimental")}))

    def test_two_quick_merges_are_one_release_and_the_older_commit_is_then_skipped(self):
        first = self.change("one")
        second = self.change("two")
        plan = p.make_plan(second)
        self.assertEqual(2, len(plan["entries"]))
        p.git("tag", plan["tag"], second)
        self.assertEqual("none", p.make_plan(first)["action"])
        self.assertEqual("verify", p.make_plan(second)["action"])

    def test_released_entries_are_not_released_again(self):
        p.git("tag", "v0.1.0-experimental.8", self.change("one"))
        plan = p.make_plan(self.change("two"))
        self.assertEqual(("v0.1.0-experimental.9", ["changelog.d/two.md"]),
                         (plan["tag"], [e["path"] for e in plan["entries"]]))

    def test_rehearsal_version_cant_be_published(self):
        plan = p.make_plan(self.commit({"README.md": "docs"}), rehearse=True)
        self.assertEqual("0.1.0-experimental.8-rehearsal", plan["version"])
        with self.assertRaisesRegex(p.Stop, "never published"):
            p.publish(None, plan, None)

    def test_commit_off_main_is_refused(self):
        p.git("checkout", "-q", "-b", "side")
        sha = self.change()
        with self.assertRaisesRegex(p.Stop, "is not on main"):
            p.main(["plan", "--commit", sha, "--require-on", "main"])


class VersionTest(unittest.TestCase):
    def test_versions(self):
        tags = ["v0.1.0-experimental.2", "v0.1.0-experimental.10", "test-build/x", "v0.1.0"]
        released = [t for t in tags if p.parse_tag(t)]
        self.assertEqual("0.1.0-experimental.11", p.next_version("0.1.0", released))
        self.assertEqual("0.2.0-experimental.1", p.next_version("0.2.0", released))
        for bad in ("0.0.9", "0.1", "0.1.0-beta"):
            with self.assertRaises(p.Stop):
                p.next_version(bad, released)


class EntryTest(unittest.TestCase):
    def test_bad_entries_are_refused(self):
        body = "\n\n### T\n\n- x\n"
        for head in ("release: patch\ngameplay: untested", "release: experimental", "release: none\ngameplay: untested",
                     "release: experimental\ngameplay: verified", "release: experimental\ngameplay: checked",
                     "release: experimental\ngameplay: checked\nevidence: I drove it",
                     "release: experimental\ngameplay: untested\nevidence: https://x", "bump: minor"):
            with self.subTest(head), self.assertRaises(p.Stop):
                p.parse_fragment("f", head + body)
        for text in ("release: none\n\n", "release: experimental\ngameplay: untested\n\nplain words\n"):
            with self.subTest(text), self.assertRaises(p.Stop):
                p.parse_fragment("f", text)

    def test_entries_in_this_repository_are_valid(self):
        for path in (ROOT / "changelog.d").glob("*.md"):
            if path.name != "README.md":
                p.parse_fragment(path.name, path.read_text())


class PullRequestCheckTest(Repo):
    def check_change(self, files):
        base = p.git("rev-parse", "HEAD")
        return p.check_pull_request(base, self.commit(files))

    def test_shipped_change_needs_an_entry(self):
        with self.assertRaisesRegex(p.Stop, "adds no changelog.d"):
            self.check_change({"src/main/A.java": "1"})

    def test_moving_a_file_out_of_the_mod_needs_an_entry(self):
        with self.assertRaises(p.Stop):
            self.check_change({"src/main/A.java": None, "docs/A.java": "0"})

    def test_entry_or_unshipped_change_passes(self):
        self.check_change({"src/main/A.java": "1", "changelog.d/a.md": ENTRY.format("experimental")})
        self.check_change({"src/main/A.java": "2", "changelog.d/b.md": "release: none\n\nRefactor.\n"})
        self.check_change({"README.md": "x", "src/test/T.java": "x", "tools/x": "x"})

    def test_released_entry_is_frozen(self):
        self.change("a")
        self.check_change({"changelog.d/a.md": ENTRY.format("with-next")})
        p.git("tag", "v0.1.0-experimental.8")
        for text in (ENTRY.format("experimental"), None):
            with self.assertRaisesRegex(p.Stop, "already part of"):
                self.check_change({"changelog.d/a.md": text})


class FakeGitHub(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def answer(self, code, body=None):
        self.send_response(code)
        self.end_headers()
        if body is not None:
            self.wfile.write(json.dumps(body).encode())

    def handle_any(self):
        hub, url = self.server, urlparse(self.path)
        raw = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        path = url.path.removeprefix("/repos/o/r")
        if self.command != "GET":
            hub.writes.append((self.command, path))
        if path.startswith("/git/ref/tags/"):
            sha = hub.tags.get(path.rsplit("/", 1)[1])
            return self.answer(200, {"object": {"sha": sha}}) if sha else self.answer(404)
        if path.startswith("/releases/tags/"):
            found = [r for r in hub.releases if not r["draft"] and r["tag_name"] == path.rsplit("/", 1)[1]]
            return self.answer(200, found[0]) if found else self.answer(404)
        if path == "/actions/workflows/ci.yml/runs":
            return self.answer(200, {"workflow_runs": hub.ci_runs})
        if path == "/releases" and self.command == "GET":
            return self.answer(200, hub.releases if parse_qs(url.query)["page"] == ["1"] else [])
        if path == "/releases":
            release = {**json.loads(raw), "id": len(hub.writes) + 100, "assets": [], "html_url": "https://release"}
            release["upload_url"] = f"{hub.url}/upload/{release['id']}{{?name,label}}"
            hub.releases.append(release)
            return self.answer(201, release)
        release = next(r for r in hub.releases if str(r["id"]) == path.rsplit("/", 1)[1])
        if path.startswith("/upload/"):
            if hub.fail_upload:
                return self.answer(502)
            asset = {"name": parse_qs(url.query)["name"][0], "state": "uploaded",
                     "digest": "sha256:" + hashlib.sha256(raw).hexdigest(), **hub.asset_fault}
            release["assets"].append(asset)
            return self.answer(201, asset)
        if self.command == "GET":
            hub.reads += 1
            if hub.reads == hub.digest_after:
                for asset in release["assets"]:
                    asset["digest"] = "sha256:" + hub.digests[asset["name"]]
            return self.answer(200, release)
        if self.command == "DELETE":
            hub.releases.remove(release)
            return self.answer(204)
        release.update(json.loads(raw))
        hub.tags[release["tag_name"]] = release["target_commitish"]
        return self.answer(200, release)

    do_GET = do_POST = do_PATCH = do_DELETE = handle_any


class PublishTest(Repo):
    def setUp(self):
        super().setUp()
        self.hub = ThreadingHTTPServer(("127.0.0.1", 0), FakeGitHub)
        self.hub.url = f"http://127.0.0.1:{self.hub.server_port}"
        self.hub.tags, self.hub.releases, self.hub.writes, self.hub.fail_upload = {}, [], [], False
        self.hub.ci_runs, self.hub.asset_fault = [], {}
        self.hub.reads, self.hub.digest_after, self.hub.digests = 0, None, {}
        threading.Thread(target=self.hub.serve_forever, daemon=True).start()
        self.addCleanup(self.hub.server_close)
        self.addCleanup(self.hub.shutdown)
        env = {"GITHUB_REPOSITORY": "o/r", "GITHUB_API_URL": self.hub.url, "GH_TOKEN": "t",
               "no_proxy": "127.0.0.1", "GITHUB_OUTPUT": "", "GITHUB_STEP_SUMMARY": ""}
        patch = mock.patch.dict(os.environ, env)
        patch.start()
        self.addCleanup(patch.stop)
        self.out = self.dir / ".git" / "release"
        self.plan_file = self.dir / ".git" / "plan.json"

    def run_tool(self, *args):
        with contextlib.redirect_stdout(io.StringIO()) as output:
            p.main(list(args))
        return output.getvalue()

    def build(self, plan, extra=(), requires=("smoothslopes",)):
        build = self.dir / ".git" / "build"
        (build / "libs").mkdir(parents=True, exist_ok=True)
        toml = f'[[mods]]\nmodId="dynamicimmersivevehicles"\nversion="{plan["version"]}"\n'
        for mod in ("minecraft", "neoforge", *requires):
            toml += f'[[dependencies.dynamicimmersivevehicles]]\nmodId="{mod}"\ntype="required"\nversionRange="[1,)"\n'
        with zipfile.ZipFile(build / "libs" / f"{p.MOD}-{plan['version']}.jar", "w") as jar:
            jar.writestr("META-INF/MANIFEST.MF", f"Manifest-Version: 1.0\r\nDIV-Commit: {plan['commit']}\r\n\r\n")
            jar.writestr("META-INF/neoforge.mods.toml", toml)
            jar.writestr("io/github/brooswitminecraft/div/A.class", "x")
            for name in extra:
                jar.writestr(name, "x")
        (build / "REQUIRED_DEPENDENCIES.txt").write_text("deps\n")
        (build / "REQUIRED_DEPENDENCIES.json").write_text(json.dumps([
            {"id": "smoothslopes", "name": "Layered Block Generation", "version": "0.4.0", "url": "https://pin",
             "sha512": "s"},
            {"id": "layeredslopes", "name": "Layered Blocks", "version": "0.8.0", "url": "https://pin2"}]))
        return build

    def prepare(self, **jar):
        self.run_tool("plan", "--out", str(self.plan_file))
        plan = json.loads(self.plan_file.read_text())
        if plan["action"] == "publish":
            build = self.build(plan, **jar)
            self.run_tool("assemble", "--plan", str(self.plan_file), "--build", str(build), "--out", str(self.out),
                          "--ci-run", "https://ci/1")
        return plan

    def publish(self):
        return self.run_tool("publish", "--plan", str(self.plan_file), "--out", str(self.out))

    def test_publish_then_rerun_changes_nothing(self):
        sha = self.change()
        plan = self.prepare()
        self.publish()
        [release] = self.hub.releases
        self.assertEqual({"v0.1.0-experimental.8": sha}, self.hub.tags)
        self.assertEqual((False, True, "false"), (release["draft"], release["prerelease"], release["make_latest"]))
        self.assertIn("UNTESTED", release["name"])
        jar = self.out / "assets" / f"{p.MOD}-0.1.0-experimental.8.jar"
        manifest = json.loads((self.out / "assets" / "RELEASE_MANIFEST.json").read_text())
        for text in (sha, p.digest(jar), "https://ci/1", "https://pin"):
            self.assertIn(text, release["body"])
        self.assertEqual((sha, p.digest(jar), False),
                         (manifest["commit"], manifest["jar"]["sha256"], manifest["gameplay"]["this_jar_played"]))
        # Rerun: once with the tag fetched, once by a run that planned before the tag existed.
        before = list(self.hub.writes)
        with self.assertRaisesRegex(p.Stop, "was created while"):
            self.publish()
        p.git("tag", plan["tag"], sha)
        self.assertEqual("verify", self.prepare()["action"])
        self.assertIn("Already released", self.publish())
        self.assertEqual(before, self.hub.writes)

    def test_failed_upload_publishes_nothing_and_a_rerun_recovers(self):
        self.change()
        self.prepare()
        self.hub.fail_upload = True
        with self.assertRaisesRegex(p.Stop, "HTTP 502"):
            self.publish()
        self.assertEqual({}, self.hub.tags)
        self.hub.fail_upload = False
        self.publish()
        self.assertEqual(1, len(self.hub.releases))
        self.assertEqual(4, len(self.hub.releases[0]["assets"]))

    def test_draft_with_an_unconfirmed_or_wrong_file_is_never_made_public(self):
        self.change()
        self.prepare()
        for fault in ({"digest": None}, {"digest": "sha256:" + "0" * 64}, {"state": "starter"}, {"name": "other"}):
            self.hub.asset_fault = fault
            with self.subTest(fault), mock.patch("time.sleep"), self.assertRaises(p.Stop):
                self.publish()
            self.assertEqual({}, self.hub.tags)
            self.assertNotIn("PATCH", [method for method, _ in self.hub.writes])
            self.assertEqual([True], [r["draft"] for r in self.hub.releases])

    def test_digest_that_arrives_late_is_waited_for(self):
        self.change()
        self.prepare()
        self.hub.asset_fault = {"digest": None}
        self.hub.digest_after = 3
        self.hub.digests = {f.name: p.digest(f) for f in (self.out / "assets").iterdir()}
        with mock.patch("time.sleep") as sleep:
            self.publish()
        self.assertEqual(2, sleep.call_count)
        self.assertFalse(self.hub.releases[0]["draft"])

    def pick(self, trigger):
        output = self.dir / ".git" / "output"
        output.write_text("")
        with mock.patch.dict(os.environ, {"GITHUB_OUTPUT": str(output)}):
            self.run_tool("pick", "--main", "main", "--trigger", trigger, "--trigger-run", "https://ci/trigger")
        return dict(line.split("=", 1) for line in output.read_text().splitlines())

    def ci(self, sha, conclusion="success", event="push", branch="main"):
        # Newest run first, like GitHub.
        self.hub.ci_runs.insert(0, {"head_sha": sha, "conclusion": conclusion, "event": event, "head_branch": branch,
                                    "html_url": f"https://ci/{sha}"})

    def test_older_run_that_replaced_a_waiting_newer_one_releases_the_newer_commit(self):
        # Both passed; the newer commit's CI finished first, then the older one's run took its place.
        older, newer = self.change("one"), self.change("two")
        self.ci(newer)
        self.ci(older)
        picked = self.pick(older)
        self.assertEqual({"commit": newer, "ci_run": f"https://ci/{newer}"}, picked)
        self.run_tool("plan", "--commit", picked["commit"], "--out", str(self.plan_file))
        plan = json.loads(self.plan_file.read_text())
        self.assertEqual(("publish", newer, 2), (plan["action"], plan["commit"], len(plan["entries"])))

    def test_untested_or_failed_tip_is_never_picked(self):
        good, red, untested = self.change("one"), self.change("two"), self.change("three")
        self.ci(good)
        self.ci(red, "failure")
        self.ci(untested, None)
        self.ci(untested, event="pull_request")
        self.assertEqual(good, self.pick(good)["commit"])

    def test_trigger_counts_even_if_the_run_list_lags(self):
        older, newer = self.change("one"), self.change("two")
        self.ci(older)
        self.assertEqual({"commit": newer, "ci_run": "https://ci/trigger"}, self.pick(newer))

    def test_hand_made_draft_is_never_touched(self):
        self.change()
        self.prepare()
        self.hub.releases.append({"id": 1, "draft": True, "tag_name": "v0.1.0-experimental.8", "body": "mine"})
        with self.assertRaisesRegex(p.Stop, "hand-made draft"):
            self.publish()
        self.assertEqual([], self.hub.writes)

    def test_tag_without_a_release_fails(self):
        sha = self.change()
        p.git("tag", "v0.1.0-experimental.8", sha)
        self.hub.tags["v0.1.0-experimental.8"] = sha
        self.prepare()
        with self.assertRaisesRegex(p.Stop, "no published release"):
            self.publish()
        self.assertEqual([], self.hub.writes)

    def test_jar_with_other_mods_or_unpinned_requirement_is_refused(self):
        self.change()
        for jar in ({"extra": ["META-INF/jarjar/sable.jar"]}, {"extra": ["dev/ryanhcode/sable/S.class"]},
                    {"requires": ["smoothslopes", "newmod"]}):
            with self.subTest(jar), self.assertRaises(p.Stop):
                self.prepare(**jar)

    def test_checked_entry_shows_its_evidence_and_the_rest_stays_untested(self):
        self.change("plain")
        self.commit({"src/main/A.java": "z", "changelog.d/z.md":
                     "release: experimental\ngameplay: checked\nevidence: one drive (https://e)\n\n### Z\n\n- z\n"})
        self.prepare()
        notes = (self.out / "notes.md").read_text()
        self.assertIn("gameplay PARTLY CHECKED", notes)
        self.assertIn("*Gameplay checked: one drive (https://e)*", notes)
        self.assertIn("*Gameplay untested*", notes)
        self.assertIn("Nobody has played this exact jar", notes)


class WorkflowTest(unittest.TestCase):
    """The parts of the workflows that keep publishing safe, so an edit can't drop them unnoticed."""

    def read(self, name):
        return (ROOT / ".github" / "workflows" / name).read_text()

    def test_only_the_prerelease_job_can_write_and_only_after_ci_on_main(self):
        writers = [f.name for f in (ROOT / ".github" / "workflows").glob("*.yml") if "contents: write" in f.read_text()]
        self.assertEqual(["auto-prerelease.yml"], writers)
        text = self.read("auto-prerelease.yml")
        self.assertRegex(text, r"workflows: \[CI\]")
        self.assertRegex(self.read("ci.yml"), r"(?m)^name: CI$")
        for guard in ("conclusion == 'success'", "event == 'push'", "head_branch == 'main'", "--require-on origin/main",
                      "cancel-in-progress: false", "persist-credentials: false"):
            self.assertIn(guard, text)
        # The token goes to picking and publishing, never to the Gradle build.
        with_token = [step.split("\n")[0] for step in text.split("- name: ") if "github.token" in step]
        self.assertEqual(["Pick the newest commit on main that passed CI", "Publish or verify the prerelease"], with_token)
        self.assertNotRegex(text, r"secrets\.|workflow_dispatch:")


if __name__ == "__main__":
    unittest.main()
