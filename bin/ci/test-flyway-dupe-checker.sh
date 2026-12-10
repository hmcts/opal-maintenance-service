#!/usr/bin/env bash
set -euo pipefail

SCRIPT_UNDER_TEST="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/flyway-dupe-checker.sh"
TMP_ROOT="$(mktemp -d)"
MIGRATIONS=src/main/resources/db/migration
OUTPUT="$TMP_ROOT/checker-output.txt"
SUMMARY="$TMP_ROOT/rename-summary.md"

cleanup() {
  rm -rf "$TMP_ROOT"
}
trap cleanup EXIT

fail() {
  echo "FAIL: $1" >&2
  exit 1
}

assert_file_exists() {
  local path="$1"
  [[ -f "$path" ]] || fail "Expected file to exist: $path"
}

assert_file_missing() {
  local path="$1"
  [[ ! -e "$path" ]] || fail "Expected file to be missing: $path"
}

assert_contains() {
  local file="$1"
  local expected="$2"
  if ! grep -Fq -- "$expected" "$file"; then
    cat "$file" >&2
    fail "Expected '$file' to contain: $expected"
  fi
}

assert_no_diff() {
  local repo="$1"
  git -C "$repo" diff --quiet || fail "Expected no working tree diff in fixture repo: $repo"
  git -C "$repo" diff --cached --quiet || fail "Expected no staged diff in fixture repo: $repo"
}

assert_staged_migration_renames() {
  local repo="$1"
  git -C "$repo" diff --quiet -- src/main/resources/db/migration \
    || fail "Expected no unstaged migration diff in fixture repo: $repo"
  if git -C "$repo" diff --cached --quiet -- src/main/resources/db/migration; then
    fail "Expected staged migration rename changes in fixture repo: $repo"
  fi
}

init_repo() {
  local name="$1"
  local repo="$TMP_ROOT/$name"
  rm -f "$OUTPUT" "$SUMMARY"
  mkdir -p "$repo/src/main/resources/db/migration/ddl"
  git -C "$repo" init --initial-branch=master >/dev/null
  git -C "$repo" config user.email "test@example.com"
  git -C "$repo" config user.name "Test User"
  printf "master 1\n" > "$repo/src/main/resources/db/migration/ddl/V1_1__create_interface_files_and_enums.sql"
  printf "master 2\n" > "$repo/src/main/resources/db/migration/ddl/V1_2__create_business_unit_bank_account_table.sql"
  git -C "$repo" add .
  git -C "$repo" commit -m "base migrations" >/dev/null
  git -C "$repo" switch -q -c feature
  git -C "$repo" update-ref refs/remotes/origin/master refs/heads/master
  echo "$repo"
}

commit_pr_changes() {
  local repo="$1"
  git -C "$repo" add .
  git -C "$repo" commit -m "pr migrations" >/dev/null
}

run_script() {
  local repo="$1"
  shift
  (
    cd "$repo"
    "$SCRIPT_UNDER_TEST" "$@"
  )
}

test_disable_migration_update_check_only_still_fails_on_duplicates() {
  local repo
  repo="$(init_repo disable-migration-update-check-only-duplicates)"
  printf "pr duplicate\n" > "$repo/src/main/resources/db/migration/ddl/V1_1__new_pr_migration.sql"
  commit_pr_changes "$repo"

  if run_script "$repo" --mode=check-only >"$OUTPUT" 2>&1; then
    fail "Expected check-only mode to fail on duplicates"
  fi

  assert_contains "$OUTPUT" "V1_1__new_pr_migration.sql"
  assert_contains "$OUTPUT" "V1_3__new_pr_migration.sql"
  assert_file_exists "$repo/src/main/resources/db/migration/ddl/V1_1__new_pr_migration.sql"
  assert_file_missing "$repo/src/main/resources/db/migration/ddl/V1_3__new_pr_migration.sql"
  assert_no_diff "$repo"
}

test_failed_report_leaves_batch_unstaged() {
  local repo
  repo="$(init_repo missing-report-directory)"
  printf "pr duplicate\n" > "$repo/src/main/resources/db/migration/ddl/V1_1__new_pr_migration.sql"
  commit_pr_changes "$repo"
  if run_script "$repo" --mode=auto-update --summary-file "$repo/missing/report.md" >"$OUTPUT" 2>&1; then
    fail "Expected writing a report to a missing directory to fail"
  fi
  assert_no_diff "$repo"
}

test_check_only_passes_on_unique_versions() {
  local repo
  repo="$(init_repo check-only-unique)"
  printf "pr unique\n" > "$repo/src/main/resources/db/migration/ddl/V1_3__new_pr_migration.sql"
  commit_pr_changes "$repo"

  run_script "$repo" --mode=check-only
  assert_no_diff "$repo"
}

test_summary_cannot_overwrite_committed_migration() {
  local repo mode
  repo="$(init_repo protected-summary)"
  local migration="$repo/$MIGRATIONS/ddl/V1_2__create_business_unit_bank_account_table.sql"
  for mode in check-only auto-update; do
    if run_script "$repo" --mode="$mode" --summary-file "$migration" >"$OUTPUT" 2>&1; then
      fail "Expected $mode to reject a committed migration as its report destination"
    fi
    assert_no_diff "$repo"
  done
}

test_check_only_fails_on_numeric_equivalent_duplicate_versions() {
  local repo
  repo="$(init_repo check-only-numeric-duplicate-versions)"
  printf "pr padded duplicate\n" > "$repo/src/main/resources/db/migration/ddl/V1_03__new_pr_migration.sql"
  printf "pr unpadded duplicate\n" > "$repo/src/main/resources/db/migration/ddl/V1_3__another_pr_migration.sql"
  commit_pr_changes "$repo"

  if run_script "$repo" --mode=check-only >"$OUTPUT" 2>&1; then
    fail "Expected check-only mode to fail on numeric-equivalent duplicate versions"
  fi

  assert_contains "$OUTPUT" "V1_03__new_pr_migration.sql"
  assert_contains "$OUTPUT" "V1_3__another_pr_migration.sql"
  assert_no_diff "$repo"
}

test_check_only_fails_on_unsupported_filename() {
  local repo
  repo="$(init_repo check-only-unsupported-filename)"
  printf "pr invalid\n" > "$repo/src/main/resources/db/migration/ddl/V1_0_invalid.sql"
  printf "pr valid\n" > "$repo/src/main/resources/db/migration/ddl/V1_3__new_pr_migration.sql"
  commit_pr_changes "$repo"

  if run_script "$repo" --mode=check-only >"$OUTPUT" 2>&1; then
    fail "Expected check-only mode to fail on unsupported migration filename"
  fi

  assert_contains "$OUTPUT" "Unsupported Flyway migration filename"
  assert_no_diff "$repo"
}

test_auto_update_renames_added_duplicates_after_master() {
  local repo summary
  repo="$(init_repo auto-update-duplicates)"
  summary="$SUMMARY"
  printf "pr 1\n" > "$repo/src/main/resources/db/migration/ddl/V1_1__name2.sql"
  printf "pr 2\n" > "$repo/src/main/resources/db/migration/ddl/V1_2__name2.sql"
  printf "pr 3\n" > "$repo/src/main/resources/db/migration/ddl/V1_3__name2.sql"
  commit_pr_changes "$repo"

  run_script "$repo" --mode=auto-update --summary-file "$summary"

  assert_file_missing "$repo/src/main/resources/db/migration/ddl/V1_1__name2.sql"
  assert_file_missing "$repo/src/main/resources/db/migration/ddl/V1_2__name2.sql"
  assert_file_exists "$repo/src/main/resources/db/migration/ddl/V1_3__name2.sql"
  assert_file_exists "$repo/src/main/resources/db/migration/ddl/V1_4__name2.sql"
  assert_file_exists "$repo/src/main/resources/db/migration/ddl/V1_5__name2.sql"
  assert_contains "$summary" "V1_1__name2.sql"
  assert_contains "$summary" "V1_5__name2.sql"
}

test_auto_update_leaves_staged_rename_changes_detectable() {
  local repo summary
  repo="$(init_repo auto-update-staged-renames)"
  summary="$SUMMARY"
  printf "pr duplicate\n" > "$repo/src/main/resources/db/migration/ddl/V1_1__new_pr_migration.sql"
  commit_pr_changes "$repo"

  run_script "$repo" --mode=auto-update --summary-file "$summary"

  assert_staged_migration_renames "$repo"
}

test_auto_update_refuses_ambiguous_order() {
  local repo summary
  repo="$(init_repo auto-update-numeric-equivalent-added-versions)"
  summary="$SUMMARY"
  printf "pr padded version\n" > "$repo/src/main/resources/db/migration/ddl/V1_03__padded.sql"
  printf "pr unpadded version\n" > "$repo/src/main/resources/db/migration/ddl/V1_3__unpadded.sql"
  commit_pr_changes "$repo"

  if run_script "$repo" --mode=auto-update --summary-file "$summary" >"$OUTPUT" 2>&1; then
    fail "Expected author input when two PR additions have the same numeric version"
  fi
  assert_contains "$OUTPUT" "V1_03__padded.sql"
  assert_contains "$OUTPUT" "V1_3__unpadded.sql"
  assert_no_diff "$repo"
}

test_auto_update_sorts_added_files_by_numeric_version() {
  local repo summary
  repo="$(init_repo auto-update-numeric-ordering)"
  summary="$SUMMARY"
  printf "minor 10\n" > "$repo/src/main/resources/db/migration/ddl/V1_10__later.sql"
  printf "minor 2\n" > "$repo/src/main/resources/db/migration/ddl/V1_2__earlier.sql"
  commit_pr_changes "$repo"

  run_script "$repo" --mode=auto-update --summary-file "$summary"

  assert_file_exists "$repo/src/main/resources/db/migration/ddl/V1_3__earlier.sql"
  assert_file_exists "$repo/src/main/resources/db/migration/ddl/V1_04__later.sql"
  assert_contains "$repo/src/main/resources/db/migration/ddl/V1_3__earlier.sql" "minor 2"
  assert_contains "$repo/src/main/resources/db/migration/ddl/V1_04__later.sql" "minor 10"
}

test_auto_update_leaves_already_valid_added_files() {
  local repo summary
  repo="$(init_repo auto-update-valid)"
  summary="$SUMMARY"
  printf "pr 3\n" > "$repo/src/main/resources/db/migration/ddl/V1_3__new_pr_migration.sql"
  printf "pr 4\n" > "$repo/src/main/resources/db/migration/ddl/V1_4__second_pr_migration.sql"
  commit_pr_changes "$repo"

  run_script "$repo" --mode=auto-update --summary-file "$summary"

  assert_file_exists "$repo/src/main/resources/db/migration/ddl/V1_3__new_pr_migration.sql"
  assert_file_exists "$repo/src/main/resources/db/migration/ddl/V1_4__second_pr_migration.sql"
  [[ ! -s "$summary" ]] || fail "Expected empty summary when no files are renamed"
}

test_auto_update_with_no_added_migrations_leaves_no_diff() {
  local repo summary
  repo="$(init_repo auto-update-no-added-migrations)"
  summary="$SUMMARY"

  run_script "$repo" --mode=auto-update --summary-file "$summary"

  [[ -f "$summary" && ! -s "$summary" ]] || fail "Expected an empty summary when no migrations are added"
  assert_no_diff "$repo"
}

test_modified_target_migration_blocks_both_modes() {
  local repo summary
  repo="$(init_repo auto-update-master-unchanged)"
  summary="$SUMMARY"
  printf "updated master file\n" > "$repo/src/main/resources/db/migration/ddl/V1_2__create_business_unit_bank_account_table.sql"
  printf "pr duplicate\n" > "$repo/src/main/resources/db/migration/ddl/V1_1__new_pr_migration.sql"
  commit_pr_changes "$repo"

  local mode
  for mode in check-only auto-update; do
    if run_script "$repo" --mode="$mode" --summary-file "$summary" >"$OUTPUT" 2>&1; then
      fail "Expected $mode to refuse a change to protected history"
    fi
    assert_contains "$OUTPUT" "V1_2__create_business_unit_bank_account_table.sql"
    assert_no_diff "$repo"
  done
}

test_auto_update_fails_when_target_exists_unexpectedly() {
  local repo summary
  repo="$(init_repo auto-update-target-exists)"
  summary="$SUMMARY"
  printf "pr duplicate\n" > "$repo/src/main/resources/db/migration/ddl/V1_1__new_pr_migration.sql"
  commit_pr_changes "$repo"
  printf "untracked target\n" > "$repo/src/main/resources/db/migration/ddl/V1_3__new_pr_migration.sql"

  if run_script "$repo" --mode=auto-update --summary-file "$summary" >"$OUTPUT" 2>&1; then
    fail "Expected auto-update mode to fail when target exists unexpectedly"
  fi

  assert_contains "$OUTPUT" "V1_3__new_pr_migration.sql"
  assert_contains "$repo/src/main/resources/db/migration/ddl/V1_3__new_pr_migration.sql" "untracked target"
  assert_no_diff "$repo"
  assert_file_exists "$repo/src/main/resources/db/migration/ddl/V1_1__new_pr_migration.sql"
}

test_auto_update_handles_targets_that_are_also_added_sources() {
  local repo summary
  repo="$(init_repo auto-update-target-is-added-source)"
  summary="$SUMMARY"
  printf "first\n" > "$repo/src/main/resources/db/migration/ddl/V1_1__first.sql"
  printf "second\n" > "$repo/src/main/resources/db/migration/ddl/V1_2__second.sql"
  printf "third\n" > "$repo/src/main/resources/db/migration/ddl/V1_3__third.sql"
  commit_pr_changes "$repo"

  run_script "$repo" --mode=auto-update --summary-file "$summary"

  assert_file_exists "$repo/src/main/resources/db/migration/ddl/V1_3__first.sql"
  assert_file_exists "$repo/src/main/resources/db/migration/ddl/V1_4__second.sql"
  assert_file_exists "$repo/src/main/resources/db/migration/ddl/V1_5__third.sql"
  assert_contains "$repo/src/main/resources/db/migration/ddl/V1_3__first.sql" "first"
  assert_contains "$repo/src/main/resources/db/migration/ddl/V1_4__second.sql" "second"
  assert_contains "$repo/src/main/resources/db/migration/ddl/V1_5__third.sql" "third"
}

test_auto_update_validates_malformed_filenames_before_renaming() {
  local repo summary
  repo="$(init_repo auto-update-malformed-filename)"
  summary="$SUMMARY"
  printf "malformed\n" > "$repo/src/main/resources/db/migration/ddl/V1_0_malformed.sql"
  printf "pr duplicate\n" > "$repo/src/main/resources/db/migration/ddl/V1_1__new_pr_migration.sql"
  commit_pr_changes "$repo"

  if run_script "$repo" --mode=auto-update --summary-file "$summary" >"$OUTPUT" 2>&1; then
    fail "Expected auto-update mode to fail on malformed migration filename"
  fi

  assert_contains "$OUTPUT" "Unsupported Flyway migration filename"
  assert_file_exists "$repo/src/main/resources/db/migration/ddl/V1_0_malformed.sql"
  assert_file_exists "$repo/src/main/resources/db/migration/ddl/V1_1__new_pr_migration.sql"
  assert_file_missing "$summary"
  assert_no_diff "$repo"
}

# Advance the target on a separate branch so the PR worktree cannot see its new file.
advance_target() {
  local repo="$1" target="$2" migration="$3"
  git -C "$repo" switch -q "$target"
  mkdir -p "$repo/$MIGRATIONS/$(dirname "$migration")"
  printf 'target migration\n' > "$repo/$MIGRATIONS/$migration"
  git -C "$repo" add "$MIGRATIONS/$migration"
  git -C "$repo" commit -qm "Advance the PR target"
  git -C "$repo" update-ref "refs/remotes/origin/$target" HEAD
  git -C "$repo" switch -q feature
}

test_stale_target_reports_conflict_then_renumbers_once() {
  local repo
  repo="$(init_repo stale-target)"
  printf 'PR migration\n' > "$repo/$MIGRATIONS/ddl/V1_3__candidate.sql"
  commit_pr_changes "$repo"
  advance_target "$repo" master ddl/V1_3__merged_first.sql

  if run_script "$repo" --mode=check-only >"$OUTPUT" 2>&1; then
    fail "A stale PR must see the version taken on the current target"
  fi
  assert_contains "$OUTPUT" "V1_3__merged_first.sql"
  assert_contains "$OUTPUT" "V1_3__candidate.sql"
  assert_contains "$OUTPUT" "V1_4__candidate.sql"
  assert_no_diff "$repo"

  run_script "$repo" --mode=auto-update
  assert_file_exists "$repo/$MIGRATIONS/ddl/V1_4__candidate.sql"
  git -C "$repo" commit -qm "Apply proposed rename"
  run_script "$repo" --mode=auto-update --summary-file "$SUMMARY"
  run_script "$repo" --mode=check-only
  [[ ! -s "$SUMMARY" ]] || fail "Retry against the same target must have an empty mapping"
  assert_no_diff "$repo"

  advance_target "$repo" master ddl/V1_4__merged_next.sql
  if run_script "$repo" --mode=check-only >"$OUTPUT" 2>&1; then
    fail "Advancing the target again must invalidate the prior check"
  fi
  assert_contains "$OUTPUT" "V1_5__candidate.sql"
  assert_no_diff "$repo"
}

test_stacked_target_checks_unused_number_below_its_maximum() {
  local repo
  repo="$(init_repo stacked-target)"
  git -C "$repo" branch parent master
  printf 'PR migration\n' > "$repo/$MIGRATIONS/ddl/V1_4__candidate.sql"
  commit_pr_changes "$repo"
  advance_target "$repo" parent dataload/test/V1_7__parent_data.sql

  run_script "$repo" --base-ref origin/master --mode=check-only
  if run_script "$repo" --base-ref origin/parent --mode=check-only >"$OUTPUT" 2>&1; then
    fail "PR version 4 must follow parent version 7 even though 4 is unused"
  fi
  assert_contains "$OUTPUT" "V1_4__candidate.sql"
  assert_contains "$OUTPUT" "V1_8__candidate.sql"
  assert_no_diff "$repo"
}

test_missing_target_cannot_pass_check_only() {
  local repo
  repo="$(init_repo missing-target)"
  if run_script "$repo" --base-ref origin/missing --mode=check-only >"$OUTPUT" 2>&1; then
    fail "Missing comparison target must fail even when the checkout contains no duplicates"
  fi
  assert_no_diff "$repo"
}

test_same_path_independently_added_on_target_is_protected() {
  local repo mode
  repo="$(init_repo independently-added-path)"
  printf 'different PR contents\n' > "$repo/$MIGRATIONS/ddl/V1_3__same.sql"
  commit_pr_changes "$repo"
  advance_target "$repo" master ddl/V1_3__same.sql

  for mode in check-only auto-update; do
    if run_script "$repo" --mode="$mode" >"$OUTPUT" 2>&1; then
      fail "An independently added target path must be protected in $mode"
    fi
    assert_contains "$OUTPUT" "V1_3__same.sql"
    assert_no_diff "$repo"
  done
}

test_updates_sql_header_and_cross_suite_upgrade_references() {
  local repo
  repo="$(init_repo upgrade-references)"
  local first=V1_2__candidate.sql renamed_first=V1_3__candidate.sql
  local second=V1_3__routine.sql renamed_second=V1_4__routine.sql
  mkdir -p "$repo/src/dbUnitTest"
  printf '/*\n * MODULE      : %s\n */\nSELECT 1;\n' "$first" > "$repo/$MIGRATIONS/ddl/$first"
  printf '/*\n * MODULE      : p_example\n */\nSELECT 2;\n' > "$repo/$MIGRATIONS/ddl/$second"
  printf '%s\n' "-- OPAL-DB-UPGRADE {\"id\":\"first\",\"candidate\":\"ddl/$first\",\"scope\":\"both\",\"data\":\"migration-created-only\"}" \
    > "$repo/src/dbUnitTest/first_pgtap_tests.sql"
  printf '%s\n' "-- OPAL-DB-UPGRADE {\"id\":\"second\",\"candidate\":\"ddl/$second\",\"inputs\":[\"$MIGRATIONS/ddl/$first\"],\"scope\":\"both\",\"data\":\"migration-created-only\"}" \
    > "$repo/src/dbUnitTest/second_pgtap_tests.sql"
  printf '%s\n' "\ir /tmp/opal-db-migrations/ddl/$first" >> "$repo/src/dbUnitTest/second_pgtap_tests.sql"
  commit_pr_changes "$repo"

  run_script "$repo" --mode=auto-update
  assert_file_missing "$repo/$MIGRATIONS/ddl/$first"
  assert_contains "$repo/$MIGRATIONS/ddl/$renamed_first" "MODULE      : $renamed_first"
  assert_contains "$repo/$MIGRATIONS/ddl/$renamed_second" "MODULE      : p_example"
  assert_contains "$repo/src/dbUnitTest/first_pgtap_tests.sql" "ddl/$renamed_first"
  assert_contains "$repo/src/dbUnitTest/second_pgtap_tests.sql" "ddl/$renamed_second"
  assert_contains "$repo/src/dbUnitTest/second_pgtap_tests.sql" "$MIGRATIONS/ddl/$renamed_first"
  assert_contains "$repo/src/dbUnitTest/second_pgtap_tests.sql" "\ir /tmp/opal-db-migrations/ddl/$renamed_first"
  git -C "$repo" diff --quiet || fail "All references and renames must be staged together"
  if git -C "$repo" diff --cached --quiet -- src/dbUnitTest; then
    fail "Expected staged upgrade reference changes"
  fi
}

test_stale_upgrade_declaration_fails_before_any_write() {
  local repo
  repo="$(init_repo stale-registration)"
  printf 'SELECT 1;\n' > "$repo/$MIGRATIONS/ddl/V1_1__candidate.sql"
  mkdir -p "$repo/src/dbUnitTest"
  printf '%s\n' '-- OPAL-DB-UPGRADE {"id":"candidate","candidate":"ddl/V1_1__obsolete_name.sql","scope":"both","data":"migration-created-only"}' \
    > "$repo/src/dbUnitTest/candidate_pgtap_tests.sql"
  commit_pr_changes "$repo"

  if run_script "$repo" --mode=auto-update >"$OUTPUT" 2>&1; then
    fail "An unknown candidate filename must prevent the rename"
  fi
  assert_contains "$OUTPUT" "V1_1__obsolete_name.sql"
  assert_no_diff "$repo"
}

test_unmapped_sql_reference_fails_before_any_write() {
  local repo
  repo="$(init_repo unsafe-reference)"
  printf 'SELECT 1;\n' > "$repo/$MIGRATIONS/ddl/V1_1__first.sql"
  printf "SELECT 'V1_1__first.sql';\n" > "$repo/$MIGRATIONS/ddl/V1_2__other.sql"
  commit_pr_changes "$repo"

  if run_script "$repo" --mode=auto-update >"$OUTPUT" 2>&1; then
    fail "Executable SQL mentioning a renamed filename needs manual review"
  fi
  assert_contains "$OUTPUT" "V1_2__other.sql"
  assert_no_diff "$repo"
  assert_file_missing "$repo/$MIGRATIONS/ddl/V1_3__first.sql"
}

test_disable_migration_update_check_only_still_fails_on_duplicates
test_check_only_passes_on_unique_versions
test_failed_report_leaves_batch_unstaged
test_summary_cannot_overwrite_committed_migration
test_check_only_fails_on_numeric_equivalent_duplicate_versions
test_check_only_fails_on_unsupported_filename
test_auto_update_renames_added_duplicates_after_master
test_auto_update_leaves_staged_rename_changes_detectable
test_auto_update_refuses_ambiguous_order
test_auto_update_sorts_added_files_by_numeric_version
test_auto_update_leaves_already_valid_added_files
test_auto_update_with_no_added_migrations_leaves_no_diff
test_modified_target_migration_blocks_both_modes
test_auto_update_fails_when_target_exists_unexpectedly
test_auto_update_handles_targets_that_are_also_added_sources
test_auto_update_validates_malformed_filenames_before_renaming

test_stale_target_reports_conflict_then_renumbers_once
test_stacked_target_checks_unused_number_below_its_maximum
test_missing_target_cannot_pass_check_only
test_same_path_independently_added_on_target_is_protected
test_updates_sql_header_and_cross_suite_upgrade_references
test_stale_upgrade_declaration_fails_before_any_write
test_unmapped_sql_reference_fails_before_any_write

echo "All flyway-dupe-checker tests passed"
