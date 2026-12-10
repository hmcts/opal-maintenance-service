"""Prepare one Git patch for a batch of PR-added migration filenames and their references."""
import argparse
from collections import Counter
from dataclasses import dataclass
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile

MIGRATIONS = Path("src/main/resources/db/migration")
TESTS = Path("src/dbUnitTest")
VERSIONED = re.compile(r"V([0-9]+)_([0-9]+)__(.+\.sql)")
MODULE = re.compile(r"([ \t]*\*[ \t]*MODULE[ \t]*:[ \t]*)(\S+)([ \t]*)", re.I)
DECLARATION = re.compile(r"(\s*-- OPAL-DB-UPGRADE )(.*)")
JSON_STRING = re.compile(r'"(?:[^"\\]|\\.)*"')
INCLUDE = re.compile(r"""(\s*\\(?:i|ir|include|include_relative)\s+)(['"]?)([^'"\s]+)\2(\s*)""")
HISTORY_SCRIPT = re.compile(r"(\bFROM\s+(?:public\.)?flyway_schema_history\s+WHERE\s+script\s*=\s*')([^']+)(')", re.I)


def git(*args, data=None, env=None):
    return subprocess.run(["git", *args], check=True, input=data, stdout=subprocess.PIPE, env=env).stdout


def tree(revision):
    entries = {}
    for entry in git("ls-tree", "-r", "-z", revision).split(b"\0"):
        if entry:
            meta, name = entry.split(b"\t", 1)
            mode, _, blob = meta.split()
            entries[Path(os.fsdecode(name))] = (mode, blob)
    return entries


def read_mapping(target, head):
    result = {}
    for line in sys.stdin:
        source, dest = map(Path, line.rstrip("\n").split("\t"))
        before, after = VERSIONED.fullmatch(source.name), VERSIONED.fullmatch(dest.name)
        if (not before or not after or source == dest or source.parent != dest.parent
                or source not in head or head[source][0] not in {b"100644", b"100755"}
                or MIGRATIONS not in source.parents or ".." in source.parts
                or before[3] != after[3] or int(before[1]) != int(after[1])
                or source in target or dest in target or source in result or dest in result.values()):
            raise ValueError(f"Invalid or protected migration mapping: {source} -> {dest}")
        result[source] = dest
    for dest in result.values():
        if dest not in result and os.path.lexists(dest):
            raise ValueError(f"Refusing to overwrite existing migration file: {dest}")
    return result


def no_duplicate_keys(pairs):
    values = dict(pairs)
    if len(values) != len(pairs):
        raise ValueError("Duplicate field in upgrade declaration")
    return values


@dataclass(frozen=True)
class References:
    candidates: dict
    inputs: dict
    inventory: set
    includes: dict
    scripts: dict
    filenames: re.Pattern
    versions: re.Pattern

    def reject_unknown(self, line):
        if self.filenames.search(line):
            raise ValueError("Unrecognised reference to a renamed migration")


def rewrite_declaration(match, refs):
    body = match[2]
    original = json.loads(body, object_pairs_hook=no_duplicate_keys)
    if not isinstance(original, dict):
        raise ValueError("Expected a JSON object in the upgrade declaration")
    expected = dict(original)
    candidate = original.get("candidate")
    inputs = original.get("inputs", [])
    if not isinstance(candidate, str) or not isinstance(inputs, list) or not all(isinstance(i, str) for i in inputs):
        raise ValueError("Invalid candidate or inputs in upgrade declaration")
    if candidate not in refs.inventory:
        raise ValueError(f"Unknown migration candidate: {candidate}")
    for entry in inputs:
        if entry.startswith(str(MIGRATIONS) + "/") and entry[len(str(MIGRATIONS)) + 1:] not in refs.inventory:
            raise ValueError(f"Unknown migration input: {entry}")
    expected["candidate"] = refs.candidates.get(candidate, candidate)
    if "inputs" in original:
        expected["inputs"] = [refs.inputs.get(entry, entry) for entry in inputs]

    # Preserve formatting. Verify that only the candidate/inputs fields changed.
    def replace_token(token):
        value = json.loads(token[0])
        if value in refs.candidates or value in refs.inputs:
            return json.dumps(refs.candidates.get(value) or refs.inputs[value], ensure_ascii=False)
        refs.reject_unknown(value)
        return token[0]

    updated = JSON_STRING.sub(replace_token, body)
    if json.loads(updated) != expected:
        raise ValueError("Filename appears outside the candidate or inputs fields")
    return match[1] + updated


def rewrite(path, content, mapping, refs):
    suite = TESTS in path.parents and path.suffix == ".sql" and TESTS / "framework" not in path.parents
    lines = []
    offset = 0
    header_end = content.find("*/") if path in mapping and content.lstrip().startswith("/*") else -1
    for number, raw in enumerate(content.splitlines(keepends=True), 1):
        line = raw.rstrip("\r\n")
        end = raw[len(line):]
        try:
            header = MODULE.fullmatch(line) if offset < header_end else None
            declaration = DECLARATION.fullmatch(line) if suite else None
            include = INCLUDE.fullmatch(line) if suite else None
            if header and header[2] == path.name:
                line = header[1] + mapping[path].name + header[3]
            elif header and VERSIONED.fullmatch(header[2]):
                raise ValueError("File-level MODULE names a different migration")
            elif declaration:
                line = rewrite_declaration(declaration, refs)
            elif include and include[3] in refs.includes:
                line = include[1] + include[2] + refs.includes[include[3]] + include[2] + include[4]
            else:
                # The Maintenance suite asserts Flyway history by exact script
                # basename. Other SQL literals can represent data or expectations.
                history = HISTORY_SCRIPT.search(line) if suite else None
                if history and history[2] in refs.scripts:
                    refs.reject_unknown(line[:history.start(2)] + line[history.end(2):])
                    line = line[:history.start(2)] + refs.scripts[history[2]] + line[history.end(2):]
                else:
                    refs.reject_unknown(line)
                if (suite or path in mapping) and refs.versions.search(line):
                    raise ValueError("Literal migration version needs manual review")
        except (ValueError, TypeError) as error:
            raise ValueError(f"{path}:{number}: {error}") from error
        lines.append(line + end)
        offset += len(raw)
    return "".join(lines)


def reference_map(mapping, head, target):
    names = re.compile("|".join(re.escape(path.name) for path in mapping))
    numbers = [VERSIONED.fullmatch(path.name).groups()[:2] for path in mapping]
    versions = "|".join(fr"0*{int(major)}\.0*{int(minor)}" for major, minor in numbers)
    versions = re.compile(fr"""(?:['"](?:{versions})['"]|\\set\s+opal_(?:candidate|predecessor)_version\s+(?:{versions})(?![\d.]))""")
    candidates = {str(old.relative_to(MIGRATIONS)): str(new.relative_to(MIGRATIONS)) for old, new in mapping.items()}
    inputs_map = {str(old): str(new) for old, new in mapping.items()}
    inventory = {str(p.relative_to(MIGRATIONS)) for p in head if MIGRATIONS in p.parents}
    name_counts = Counter(p.name for p in head.keys() | target.keys() if MIGRATIONS in p.parents)
    scripts = {old.name: new.name for old, new in mapping.items() if name_counts[old.name] == 1}
    includes = {"/tmp/opal-db-migrations/" + old: "/tmp/opal-db-migrations/" + new
                for old, new in candidates.items()}
    includes.update(inputs_map)
    return References(candidates, inputs_map, inventory, includes, scripts, names, versions)


def prepare_patch(mapping, head, target, revision):
    refs = reference_map(mapping, head, target)
    # Git chooses the matching tracked text files. A clean index is required by the caller.
    args = ["git", "grep", "--cached", "-I", "-l", "-z", "-F"]
    for old in mapping:
        args.extend(["-e", old.name])
    result = subprocess.run([*args, "--"], stdout=subprocess.PIPE, check=False)
    if result.returncode not in (0, 1):
        raise ValueError("Could not inspect tracked migration references")
    files = {Path(os.fsdecode(name)) for name in result.stdout.split(b"\0") if name} | mapping.keys()
    files.update(p for p in head if TESTS in p.parents and p.suffix == ".sql"
                 and TESTS / "framework" not in p.parents)
    changes = {}
    for path in sorted(files):
        mode, blob = head[path]
        if mode not in {b"100644", b"100755"}:
            raise ValueError(f"Cannot rewrite non-regular file: {path}")
        raw = git("cat-file", "blob", blob)
        updated = rewrite(path, raw.decode("utf-8"), mapping, refs).encode("utf-8")
        if path in mapping or updated != raw:
            dest = mapping.get(path, path)
            changes[dest] = (mode, git("hash-object", "-w", "--stdin", data=updated).strip())

    # Build the complete change against HEAD in a private index. Git checks the
    # complete patch before touching any real file or staging the resulting batch.
    with tempfile.TemporaryDirectory(prefix="flyway-index-") as tmp:
        env = dict(os.environ, GIT_INDEX_FILE=str(Path(tmp) / "index"))
        git("read-tree", revision, env=env)
        null_oid = b"0" * len(revision)
        records = [b"0 " + null_oid + b"\t" + os.fsencode(path) for path in mapping]
        records.extend(mode + b" " + blob + b"\t" + os.fsencode(path) for path, (mode, blob) in changes.items())
        git("update-index", "-z", "--index-info", data=b"\0".join(records) + b"\0", env=env)
        return git("diff", "--cached", "--binary", "--no-renames", "--no-ext-diff", "--no-textconv",
                   "--src-prefix=a/", "--dst-prefix=b/", revision, env=env)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-ref", required=True)
    parser.add_argument("--expected-head")
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    revision = git("rev-parse", "HEAD").decode().strip()
    if args.expected_head and args.expected_head != revision:
        raise ValueError("HEAD moved. Rerun the migration comparison")
    target = git("rev-parse", "--verify", "--end-of-options", args.base_ref + "^{commit}").decode().strip()
    if git("status", "--porcelain", "--untracked-files=no"):
        raise ValueError("Commit tracked changes or use a clean checkout before renumbering")
    head = tree(revision)
    target_tree = tree(target)
    mapping = read_mapping(target_tree, head)
    if mapping:
        patch = prepare_patch(mapping, head, target_tree, revision)
        git("apply", "--index", "--check", "--whitespace=nowarn", "-", data=patch)
        if args.apply:
            if git("rev-parse", "HEAD").decode().strip() != revision:
                raise ValueError("HEAD moved. Rerun the migration comparison")
            git("apply", "--index", "--whitespace=nowarn", "-", data=patch)


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        sys.exit(f"Migration rename stopped: {error}")
