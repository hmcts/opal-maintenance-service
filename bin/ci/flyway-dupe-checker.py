"""Check PR-added Flyway migrations against a pinned target tree."""

import argparse
from collections import defaultdict
from dataclasses import dataclass
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile


MIGRATIONS = "src/main/resources/db/migration"
VERSIONED_NAME = re.compile(r"V([0-9]+)_([0-9]+)__(.+)\.sql")


class ComparisonError(Exception):
    """The checker cannot establish a valid migration order."""


def git(*args):
    return subprocess.check_output(["git", *args])


def commit(ref):
    return git("rev-parse", "--verify", "--end-of-options", f"{ref}^{{commit}}").decode().strip()


@dataclass(frozen=True)
class Migration:
    path: Path
    mode: str
    blob: str
    version: tuple
    minor_width: int
    description: str

    def renumber(self, minor):
        name = f"V{self.version[0]}_{minor:0{self.minor_width}d}__{self.description}.sql"
        return self.path.with_name(name)


def migration_tree(revision):
    migrations = {}
    entries = git("ls-tree", "-r", "-z", "--full-tree", revision, "--", MIGRATIONS)
    for entry in entries.split(b"\0"):
        if not entry:
            continue
        metadata, raw_path = entry.split(b"\t", 1)
        path = Path(os.fsdecode(raw_path))
        if not path.match("V*.sql"):
            continue
        match = VERSIONED_NAME.fullmatch(path.name)
        # The mapping exchanged with the reference updater has one tab-separated pair per line.
        if not match or any(ord(c) < 32 or ord(c) == 127 for c in str(path)):
            raise ComparisonError(f"Unsupported Flyway migration filename: {str(path)!r}")
        mode, kind, blob = metadata.decode().split()
        if kind != "blob" or mode not in {"100644", "100755"}:
            raise ComparisonError(f"Expected a regular migration file: {path}")
        major, minor, description = match.groups()
        migrations[path] = Migration(path, mode, blob, (int(major), int(minor)), len(minor), description)
    return migrations


def unique_versions(migrations, source):
    versions = defaultdict(list)
    for migration in migrations:
        versions[migration.version].append(migration)
    for version, group in versions.items():
        if len(group) > 1:
            paths = "\n".join(f"  {item.path}" for item in group)
            raise ComparisonError(
                f"Duplicate flyway migration scripts found on {source} at V{version[0]}_{version[1]}:\n"
                f"{paths}\nResolve the intended order before renumbering."
            )
    return {version: group[0] for version, group in versions.items()}


def rename_plan(target_sha, head_sha):
    ancestors = git("merge-base", "--all", target_sha, head_sha).decode().splitlines()
    if len(ancestors) != 1:
        raise ComparisonError("A single common ancestor is required to identify PR-added migrations.")
    ancestor = migration_tree(ancestors[0])
    target = migration_tree(target_sha)
    head = migration_tree(head_sha)
    for path, original in ancestor.items():
        if head.get(path) != original:
            raise ComparisonError(f"Protected migration changed or removed on the PR: {path}")
        if target.get(path) != original:
            raise ComparisonError(f"Protected migration changed or removed on the target: {path}")

    additions = sorted((item for path, item in head.items() if path not in ancestor),
                       key=lambda item: item.version)
    for item in additions:
        if item.path in target:
            raise ComparisonError(f"The target and PR independently added the same protected path: {item.path}")

    by_version = unique_versions(target.values(), "the target")
    if not by_version:
        raise ComparisonError(f"No base Flyway migration files found under {MIGRATIONS}")
    highest = by_version[max(by_version)]
    unique_versions(additions, "the PR")
    majors = {item.version[0] for item in (*target.values(), *additions)}
    if len(majors) != 1:
        raise ComparisonError(f"Multiple Flyway major versions are not supported: {sorted(majors)}")

    conflicts = [item for item in additions if item.version <= highest.version]
    for item in conflicts:
        existing = by_version.get(item.version)
        if existing:
            print(f"Duplicate flyway migration scripts found: {item.path} conflicts with {existing.path}")
        else:
            print(f"Out-of-sequence migration {item.path} must follow {highest.path}")
    if not conflicts:
        return {}
    mapping = {}
    for minor, item in enumerate(additions, start=highest.version[1] + 1):
        destination = item.renumber(minor)
        if item.path != destination:
            mapping[item.path] = destination
    return mapping


def check_worktree(mapping):
    # Never silently pass a local check on a committed tree that differs from the migration files on disk.
    for destination in mapping.values():
        if destination not in mapping and os.path.lexists(destination):
            raise ComparisonError(f"Refusing to overwrite existing migration file: {destination}")
    changed = git("status", "--porcelain=v1", "--untracked-files=all", "--", MIGRATIONS)
    if changed:
        raise ComparisonError(f"Commit or move aside local migration changes before comparison:\n{os.fsdecode(changed)}")


def validate_report_path(path, root):
    # A report must never overwrite a protected migration or another tracked file, even on a no-op.
    if path.is_symlink() or (path.exists() and not path.is_file()):
        raise ComparisonError(f"Expected a regular summary file: {path}")
    resolved = path.resolve()
    if resolved.is_relative_to(root):
        relative = str(resolved.relative_to(root))
        if (resolved.is_relative_to(root / MIGRATIONS) or resolved.is_relative_to(root / ".git")
                or git("--literal-pathspecs", "ls-files", "--", relative)):
            raise ComparisonError(f"Refusing to use a repository or migration file as the summary: {path}")


def write_summary(path, summary):
    # Replace the directory entry atomically; existing hard links must not expose unrelated files to writes.
    with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=path.parent, delete=False) as out:
        try:
            out.write(summary)
            out.flush()
            os.replace(out.name, path)
        finally:
            Path(out.name).unlink(missing_ok=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mode", choices=("check-only", "auto-update"), default="check-only")
    parser.add_argument("--base-ref", default="origin/master")
    parser.add_argument("--summary-file", type=Path)
    args = parser.parse_args()

    # Relative summary paths belong to the invoking shell, even when run below the repository root.
    summary_path = args.summary_file.absolute() if args.summary_file else None
    root = Path(os.fsdecode(git("rev-parse", "--show-toplevel")).rstrip("\n"))
    os.chdir(root)
    if summary_path:
        validate_report_path(summary_path, root)
    target = commit(args.base_ref)
    head = commit("HEAD")
    mapping = rename_plan(target, head)
    check_worktree(mapping)

    summary = "".join(f"- `{old}` -> `{new}`\n" for old, new in mapping.items())
    if mapping:
        print(f"Proposed renames against {args.base_ref}:\n{summary}", end="", flush=True)

    # The report describes a proposal. A report I/O error must precede any mutation.
    if summary_path:
        write_summary(summary_path, summary)
    if args.mode == "auto-update" and mapping:
        if commit("HEAD") != head or commit(args.base_ref) != target:
            raise ComparisonError("The PR or target moved during comparison. Rerun against the current revisions.")
        updater = Path(__file__).with_name("flyway-renumber-references.py")
        pairs = "".join(f"{old}\t{new}\n" for old, new in mapping.items())
        subprocess.run([sys.executable, "-I", str(updater), "--apply", "--base-ref", target, "--expected-head", head],
                       input=pairs.encode(), check=True)
    if not mapping:
        print(f"Migration numbers are valid against {args.base_ref}.")
    elif args.mode == "check-only":
        print("The PR needs renumbering. Resolve preview eligibility and rerun the check against the latest target.")
        return 1
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (ComparisonError, OSError, subprocess.CalledProcessError, ValueError) as error:
        sys.exit(f"Flyway comparison failed: {error}")
