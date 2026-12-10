"""Run the trusted publisher against local Git branches and a mocked PR API."""

import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest


BIN = Path(__file__).resolve().parent
MIGRATIONS = Path("src/main/resources/db/migration/ddl")
ORIGINAL = MIGRATIONS / "V1_2__candidate.sql"
RENAMED = MIGRATIONS / "V1_3__candidate.sql"
PR_BRANCH = "codex/fixture"
REPOSITORY = "hmcts/opal-maintenance-service"


class PublicationTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.remote = self.root / "origin.git"
        self.repo = self.root / "clone"
        # Every Git transport in this fixture must terminate at a local file.
        self.env = dict(os.environ, GIT_ALLOW_PROTOCOL="file", GIT_CONFIG_NOSYSTEM="1",
                        GIT_CONFIG_GLOBAL=os.devnull, GIT_TERMINAL_PROMPT="0")
        self.git(self.root, "init", "--bare", "--initial-branch=master", self.remote)
        self.git(self.root, "clone", self.remote, self.repo)
        self.git(self.repo, "config", "user.email", "author@example.invalid")
        self.git(self.repo, "config", "user.name", "Fixture Author")
        (self.repo / MIGRATIONS).mkdir(parents=True)
        (self.repo / MIGRATIONS / "V1_2__target.sql").write_text("SELECT 1;\n")
        self.git(self.repo, "add", ".")
        self.git(self.repo, "commit", "-m", "Create the target migration")
        self.git(self.repo, "push", "origin", "HEAD:refs/heads/master")
        self.base = self.git(self.repo, "rev-parse", "HEAD")
        self.git(self.repo, "switch", "-c", PR_BRANCH)
        (self.repo / ORIGINAL).write_text(f"/*\n * MODULE : {ORIGINAL.name}\n */\nSELECT 2;\n")
        self.git(self.repo, "add", ".")
        self.git(self.repo, "commit", "-m", "Propose an overlapping migration")
        self.git(self.repo, "push", "origin", "HEAD:refs/heads/" + PR_BRANCH)
        self.head = self.git(self.repo, "rev-parse", "HEAD")

    def git(self, directory, *args):
        return subprocess.run(["git", "-C", str(directory), *map(str, args)], env=self.env,
                              capture_output=True, check=True, text=True).stdout.strip()

    def refs(self):
        return self.git(self.remote, "show-ref", "--heads")

    def install_mock_api(self, **options):
        self.state = self.root / "pr.json"
        self.state.write_text(json.dumps(options))
        gh = self.root / "gh"
        gh.write_text(f"#!{sys.executable}\n"
                      "import runpy\n"
                      f"runpy.run_path({str(Path(__file__).resolve())!r})['mock_api']()\n")
        gh.chmod(0o755)
        self.env.update(PATH=str(self.root) + os.pathsep + self.env["PATH"], GH_TOKEN="fixture",
                        GITHUB_REPOSITORY=REPOSITORY, PR_NUMBER="7", HEAD_REF=PR_BRANCH,
                        HEAD_SHA=self.head, BASE_REF="master", BASE_SHA=self.base,
                        DEFAULT_BRANCH="master", MOCK_STATE=str(self.state), MOCK_ORIGIN=str(self.remote))

    def publish(self):
        return subprocess.run([sys.executable, "-I", str(BIN / "publish-flyway-renames.py")],
                              cwd=self.repo, env=self.env, capture_output=True, text=True)

    def retry_from_fresh_checkout(self):
        self.repo = self.root / "retry"
        self.git(self.root, "clone", self.remote, self.repo)
        self.git(self.repo, "switch", "--detach", self.head)
        return self.publish()

    def assert_success(self, result):
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_publish_then_retry_without_an_extra_commit_or_comment(self):
        self.install_mock_api()
        self.assert_success(self.publish())
        head = self.git(self.remote, "rev-parse", PR_BRANCH)
        self.assertEqual(self.head, self.git(self.remote, "rev-parse", f"{head}^"))
        self.assertEqual(self.base, self.git(self.remote, "rev-parse", "master"))
        files = self.git(self.remote, "ls-tree", "-r", "--name-only", head).splitlines()
        self.assertIn(str(RENAMED), files)
        self.assertNotIn(str(ORIGINAL), files)
        comments = json.loads(self.state.read_text())["comments"]
        self.assertEqual(1, len(comments))
        for filename in (ORIGINAL.name, RENAMED.name):
            self.assertIn(filename, comments[0]["body"])
        self.assert_success(self.retry_from_fresh_checkout())
        self.assertEqual(head, self.git(self.remote, "rev-parse", PR_BRANCH))
        self.assertEqual(comments, json.loads(self.state.read_text())["comments"])

    def test_checkout_without_a_collision_needs_no_commit_or_comment(self):
        self.git(self.repo, "mv", ORIGINAL, RENAMED)
        (self.repo / RENAMED).write_text("SELECT 2;\n")
        self.git(self.repo, "commit", "-am", "Choose an unused number")
        self.git(self.repo, "push", "origin", "HEAD:refs/heads/" + PR_BRANCH)
        self.head = self.git(self.repo, "rev-parse", "HEAD")
        self.install_mock_api()
        refs = self.refs()
        self.assert_success(self.publish())
        self.assertEqual(refs, self.refs())
        self.assertFalse(json.loads(self.state.read_text()).get("comments"))

    def test_ineligible_prs_leave_every_branch_untouched(self):
        for mode in ("opt_out", "fork", "protected", "shared_source"):
            with self.subTest(mode):
                self.install_mock_api(**{mode: True})
                refs = self.refs()
                self.assert_success(self.publish())
                self.assertEqual(refs, self.refs())
                self.assertFalse(json.loads(self.state.read_text()).get("comments"))

    def test_stale_head_or_closed_pr_fails_without_pushing(self):
        for mode in ("stale_head", "closed"):
            with self.subTest(mode):
                self.install_mock_api(**{mode: True})
                refs = self.refs()
                result = self.publish()
                self.assertNotEqual(0, result.returncode, result.stdout + result.stderr)
                self.assertEqual(refs, self.refs())
                self.assertFalse(json.loads(self.state.read_text()).get("comments"))

    def prepare_target_advance(self):
        target = self.root / "target-update"
        self.git(self.root, "clone", "--branch", "master", self.remote, target)
        self.git(target, "config", "user.email", "second@example.invalid")
        self.git(target, "config", "user.name", "Second author")
        (target / MIGRATIONS / "V1_3__merged.sql").write_text("SELECT 3;\n")
        self.git(target, "add", ".")
        self.git(target, "commit", "-m", "Advance the target to version 3")
        return target

    def test_stale_pr_base_uses_current_target_for_new_number(self):
        # The event payload and PR metadata both still describe the older base commit.
        target = self.prepare_target_advance()
        self.git(target, "push", "origin", "HEAD:refs/heads/master")
        self.install_mock_api(recorded_base=self.base)
        self.assert_success(self.publish())
        head = self.git(self.remote, "rev-parse", PR_BRANCH)
        files = self.git(self.remote, "ls-tree", "-r", "--name-only", head).splitlines()
        self.assertIn(str(MIGRATIONS / "V1_4__candidate.sql"), files)
        self.assertNotIn(str(RENAMED), files)
        self.assertEqual(self.git(target, "rev-parse", "HEAD"), self.git(self.remote, "rev-parse", "master"))

    def test_target_change_during_publication_invalidates_mapping(self):
        target = self.prepare_target_advance()
        self.install_mock_api(other_checkout=str(target), other_branch="master", recorded_base=self.base)
        result = self.publish()
        self.assertNotEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual(self.head, self.git(self.remote, "rev-parse", PR_BRANCH))
        self.assertEqual(self.git(target, "rev-parse", "HEAD"), self.git(self.remote, "rev-parse", "master"))
        self.assertFalse(json.loads(self.state.read_text()).get("comments"))

    def test_new_pr_commit_during_publication_is_preserved(self):
        # The independent author is another local clone of the same fake remote.
        other = self.root / "other"
        self.git(self.root, "clone", "--branch", PR_BRANCH, self.remote, other)
        self.git(other, "config", "user.email", "second@example.invalid")
        self.git(other, "config", "user.name", "Second author")
        (other / "new-work").write_text("Another push during renumbering\n")
        self.git(other, "add", "new-work")
        self.git(other, "commit", "-m", "Independent author update")
        self.install_mock_api(other_checkout=str(other))
        result = self.publish()
        self.assertNotEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual(self.git(other, "rev-parse", "HEAD"), self.git(self.remote, "rev-parse", PR_BRANCH))
        self.assertEqual(self.base, self.git(self.remote, "rev-parse", "master"))
        self.assertFalse(json.loads(self.state.read_text()).get("comments"))

    def assert_last_moment_ref_change_survives(self, replacement):
        self.install_mock_api()
        self.env.update(REAL_GIT=shutil.which("git"), REPLACEMENT=replacement)
        wrapper = self.root / "git"
        wrapper.write_text("""#!/bin/sh
# Change the real remote ref between the final API check and Git transport.
for argument in "$@"; do
    if [ "$argument" = "push" ]; then
        if [ -n "$REPLACEMENT" ]; then
            "$REAL_GIT" -C "$MOCK_ORIGIN" update-ref "refs/heads/$HEAD_REF" "$REPLACEMENT" "$HEAD_SHA" || exit 1
        else
            "$REAL_GIT" -C "$MOCK_ORIGIN" update-ref -d "refs/heads/$HEAD_REF" "$HEAD_SHA" || exit 1
        fi
        break
    fi
done
exec "$REAL_GIT" "$@"
""")
        wrapper.chmod(0o755)
        result = self.publish()
        self.assertNotEqual(0, result.returncode, result.stdout + result.stderr)
        expected = {f"{self.base} refs/heads/master"}
        if replacement:
            expected.add(f"{replacement} refs/heads/{PR_BRANCH}")
        self.assertEqual(expected, set(self.refs().splitlines()))
        self.assertFalse(json.loads(self.state.read_text()).get("comments"))

    def test_push_does_not_recreate_a_deleted_source(self):
        self.assert_last_moment_ref_change_survives("")

    def test_push_does_not_restore_commits_discarded_by_a_rewind(self):
        self.assert_last_moment_ref_change_survives(self.base)

    def test_retry_repairs_missing_comment_after_a_successful_push(self):
        self.install_mock_api(reject_comment_once=True)
        result = self.publish()
        self.assertNotEqual(0, result.returncode, result.stdout + result.stderr)
        published = self.git(self.remote, "rev-parse", PR_BRANCH)
        self.assertNotEqual(published, self.head, result.stdout + result.stderr)
        self.assertFalse(json.loads(self.state.read_text()).get("comments"))
        self.assert_success(self.retry_from_fresh_checkout())
        self.assertEqual(published, self.git(self.remote, "rev-parse", PR_BRANCH))
        self.assertEqual(1, len(json.loads(self.state.read_text())["comments"]))


def mock_api():
    """Implement just the GitHub reads and comment write used by the publisher."""
    args = sys.argv[1:]
    if not args or args[0] != "api":
        raise SystemExit("Unexpected gh command")
    endpoint = next((arg for arg in args if arg.startswith("repos/")), None)
    state_path = Path(os.environ["MOCK_STATE"])
    state = json.loads(state_path.read_text())
    prefix = "repos/" + REPOSITORY
    remote = os.environ["MOCK_ORIGIN"]

    def remote_sha(branch):
        return subprocess.check_output(["git", "-C", remote, "rev-parse", "refs/heads/" + branch],
                                       text=True).strip()

    head = "0" * 40 if state.get("stale_head") else remote_sha(PR_BRANCH)
    if endpoint == f"{prefix}/pulls/7":
        if state.get("other_checkout") and state.get("pr_read"):
            destination = "HEAD:refs/heads/" + state.get("other_branch", PR_BRANCH)
            subprocess.run(["git", "-C", state["other_checkout"], "push", "origin", destination],
                           check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            head = remote_sha(PR_BRANCH)
        state["pr_read"] = True
        state_path.write_text(json.dumps(state))
        base = state.get("recorded_base") or remote_sha("master")
        response = {
            "number": 7, "state": "closed" if state.get("closed") else "open",
            "head": {"ref": PR_BRANCH, "sha": head,
                     "repo": {"full_name": "fork/opal-maintenance-service" if state.get("fork") else REPOSITORY}},
            "base": {"ref": "master", "sha": base, "repo": {"full_name": REPOSITORY}},
            "labels": [{"name": "disable_migration_update"}] if state.get("opt_out") else [],
        }
    elif endpoint == f"{prefix}/pulls?state=open&head=hmcts%3Acodex%2Ffixture&per_page=100" and "--slurp" in args:
        head_record = {"ref": PR_BRANCH, "repo": {"full_name": REPOSITORY}}
        response = [[{"number": 7, "head": head_record}]]
        if state.get("shared_source"):
            response.append([{"number": 8, "head": head_record}])
    elif endpoint == f"{prefix}/branches/codex%2Ffixture":
        response = {"protected": state.get("protected", False), "commit": {"sha": head}}
    elif endpoint == f"{prefix}/issues/7/comments?per_page=100" and "--slurp" in args:
        response = [state.get("comments", [])]
    elif endpoint == f"{prefix}/issues/7/comments" and "POST" in args:
        if state.pop("reject_comment_once", False):
            state_path.write_text(json.dumps(state))
            raise SystemExit("Simulated GitHub comment failure")
        comment = {"body": json.load(sys.stdin)["body"], "user": {"login": "github-actions[bot]"}}
        state.setdefault("comments", []).append(comment)
        state_path.write_text(json.dumps(state))
        response = comment
    else:
        raise SystemExit(f"Unexpected gh request: {args}")
    print(json.dumps(response))


if __name__ == "__main__":
    unittest.main()
