"""Publish a trusted checker result to the eligible same-repository PR branch."""

import json
from html import escape
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
from urllib.parse import quote


BOT = "github-actions[bot]"
EMAIL = "41898282+github-actions[bot]@users.noreply.github.com"


def git(*args, input_text=None):
    return subprocess.run(["git", "-c", "core.hooksPath=/dev/null", *args], input=input_text,
                          check=True, stdout=subprocess.PIPE, encoding="utf-8").stdout


def api(*args, body=None):
    proc = subprocess.run(["gh", "api", *args], input=None if body is None else json.dumps(body),
                          check=True, stdout=subprocess.PIPE, encoding="utf-8")
    return json.loads(proc.stdout)


class Ineligible(Exception):
    """A deliberate check-only condition."""


def sha(value):
    if not isinstance(value, str) or not re.fullmatch(r"[0-9a-f]{40}", value):
        raise ValueError("Expected a full GitHub commit SHA")
    return value


class PullRequest:
    def __init__(self):
        self.repo = os.environ["GITHUB_REPOSITORY"]
        self.number = os.environ["PR_NUMBER"]
        if not re.fullmatch(r"[\w.-]+/[\w.-]+", self.repo) or not re.fullmatch(r"[1-9]\d*", self.number):
            raise ValueError("Invalid repository or pull request number")
        self.prefix = f"repos/{self.repo}"
        self.head = os.environ["HEAD_REF"]
        self.base = os.environ["BASE_REF"]
        self.original = sha(os.environ["HEAD_SHA"])
        self.target = None
        self.default = os.environ["DEFAULT_BRANCH"]
        for branch in (self.head, self.base, self.default):
            git("check-ref-format", f"refs/heads/{branch}")
        if self.head in {self.base, self.default}:
            raise Ineligible("The source is the target or default branch")

    def eligible_head(self):
        pr = api(f"{self.prefix}/pulls/{self.number}")
        if pr["state"] != "open":
            raise ValueError("The pull request is no longer open")
        if pr["head"]["repo"]["full_name"] != self.repo:
            raise Ineligible("The pull request comes from a fork")
        if (pr["head"]["ref"] != self.head or pr["base"]["ref"] != self.base
                or pr["base"]["repo"]["full_name"] != self.repo):
            raise ValueError("The PR source or target changed. Recheck the current revisions")
        labels = pr["labels"]
        if not isinstance(labels, list) or not all(isinstance(label["name"], str) for label in labels):
            raise ValueError("Could not verify the pull request labels")
        if any(label["name"].casefold() == "disable_migration_update" for label in labels):
            raise Ineligible("Automatic renumbering is disabled on this PR")
        owner = self.repo.split("/", 1)[0]
        source = quote(f"{owner}:{self.head}", safe="")
        pages = api("--paginate", "--slurp", f"{self.prefix}/pulls?state=open&head={source}&per_page=100")
        owners = [str(item["number"]) for page in pages for item in page
                  if item["head"]["ref"] == self.head and item["head"]["repo"]["full_name"] == self.repo]
        if owners != [self.number]:
            raise Ineligible("The branch is not exclusively owned by this open pull request")
        head = sha(pr["head"]["sha"])
        branch = api(f"{self.prefix}/branches/{quote(self.head, safe='')}")
        if branch["protected"] is not False:
            raise Ineligible("The PR source branch is protected or protection is unknown")
        if sha(branch["commit"]["sha"]) != head:
            raise ValueError("The PR branch moved during verification")
        refs = git("ls-remote", "--refs", "origin", f"refs/heads/{self.head}", f"refs/heads/{self.base}")
        revisions = dict(line.split("\t")[::-1] for line in refs.splitlines())
        # GitHub's PR base SHA can be older than the current target branch.
        # Pin the live target ref, then compare it again before publishing.
        current_target = sha(revisions.get(f"refs/heads/{self.base}"))
        if revisions.get(f"refs/heads/{self.head}") != head or (
                self.target is not None and current_target != self.target):
            raise ValueError("The remote source or target moved. Recheck the current revisions")
        self.target = current_target
        return head

    def comment(self, revision, summary):
        marker = f"<!-- opal-flyway-renumber:{self.number}:{revision} -->"
        endpoint = f"{self.prefix}/issues/{self.number}/comments"
        pages = api("--paginate", "--slurp", f"{endpoint}?per_page=100")
        if any(c["user"]["login"] == BOT and marker in c["body"] for page in pages for c in page):
            print("The PR already has the rename report.")
            return
        # Filenames originate on the PR. Render the report as literal text in a preformatted block.
        body = (f"Renumbered the following Flyway migrations in `{revision}`.\n\n"
                f"<pre>{escape(summary.rstrip())}</pre>\n\n{marker}")
        api("--method", "POST", endpoint, "--input", "-", body={"body": body})


def prepare(pr, summary_path):
    if git("rev-parse", "HEAD").strip() != pr.original or git("status", "--porcelain", "--untracked-files=all"):
        raise ValueError("Expected a clean checkout of the exact original PR head")
    # The target may have advanced between Actions checkout and the live PR check.
    git("fetch", "--no-tags", "--no-recurse-submodules", "origin", f"refs/heads/{pr.base}")
    if git("rev-parse", "FETCH_HEAD^{commit}").strip() != pr.target:
        raise ValueError("The target advanced during fetch. Rerun against its latest revision")
    checker = Path(__file__).resolve().with_name("flyway-dupe-checker.py")
    if checker.is_relative_to(Path.cwd().resolve()):
        raise ValueError("The trusted checker must run from outside the proposal checkout")
    subprocess.run([sys.executable, "-I", str(checker), "--mode=auto-update", "--base-ref", pr.target,
                    "--summary-file", str(summary_path)], check=True)
    summary = summary_path.read_text(encoding="utf-8")
    changed = git("diff", "--cached", "--no-renames", "--name-only", "-z").split("\0")[:-1]
    if bool(changed) != bool(summary):
        raise ValueError("The checker report and staged changes disagree")
    for path in changed:
        if not ((path.startswith("src/main/resources/db/migration/") and path.endswith(".sql"))
                or (path.startswith("src/dbUnitTest/") and path.endswith(".sql"))):
            raise ValueError("Checker proposed changing a file outside the migration/test allowlist")
    if git("diff", "--name-only") or git("ls-files", "--others", "--exclude-standard"):
        raise ValueError("The checker left unstaged or untracked changes")
    return summary


def main():
    pr = PullRequest()
    current = pr.eligible_head()
    with tempfile.TemporaryDirectory(prefix="flyway-publish-") as directory:
        summary = prepare(pr, Path(directory) / "renames.md")
    if not summary:
        if current != pr.original:
            raise ValueError("The PR head moved. Rerun for its current revision")
        print("No renumbering required.")
        return
    # This deterministic commit can be reconstructed on a retry. Only that exact
    # commit is eligible for comment recovery after a successful push.
    date = git("show", "-s", "--format=%cI", pr.original).strip()
    for role in ("AUTHOR", "COMMITTER"):
        os.environ.update({f"GIT_{role}_NAME": BOT, f"GIT_{role}_EMAIL": EMAIL, f"GIT_{role}_DATE": date})
    tree = git("write-tree").strip()
    message = f"Renumber Flyway migrations for PR #{pr.number}\n\nFlyway target: {pr.target}\n"
    revision = git("commit-tree", tree, "-p", pr.original, input_text=message).strip()
    if current not in {pr.original, revision} or pr.eligible_head() != current:
        raise ValueError("PR changed before publication. Rerun for the current revisions")
    if current == pr.original:
        destination = f"refs/heads/{pr.head}"
        if git("rev-list", "--parents", "-n", "1", revision).split() != [revision, pr.original]:
            raise ValueError("The rename commit must be a direct child of the verified PR head")
        # A normal push could recreate a branch deleted after the final read or
        # advance a rewound one. This exact lease permits only the verified fast-forward.
        git("push", f"--force-with-lease={destination}:{pr.original}", "origin", f"{revision}:{destination}")
    # Recheck even on recovery before posting a report about this PR head.
    if pr.eligible_head() != revision:
        raise ValueError("The API has not confirmed the published commit. Rerun to reconcile the PR report")
    pr.comment(revision, summary)
    print("Verified the renumbering commit and its pull request report.")


if __name__ == "__main__":
    try:
        main()
    except Ineligible as reason:
        print(f"Check-only: {reason}.")
    except (ValueError, KeyError, TypeError, OSError, subprocess.CalledProcessError) as error:
        sys.exit(f"Flyway publication stopped: {error}")
