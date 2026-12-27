# M4, part F: remove `pick-stories`

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** the job `pick-stories`, its three tables and the Claude API library are gone, and everything the app shows stays as it is.

**Why:** its history sentences were never published, because 14 of 20 were good where 16 are needed
([ADR 0007](../../adr/0007-story-picker-model.md)). The written hooks replaced them ([ADR 0011](../../adr/0011-written-hooks.md)).

**Dylan chose on 2026-12-27:** save the stored answers to a backup file, then drop all three tables, also `raw.story_answer`. Dylan approved this plan the
same day. Branch `m4-remove-pick-stories`. Nothing is pushed, and the live tables are not dropped, without Dylan.

## Global constraints

- An applied migration is never edited: V29, V30 and V36 stay. V37 does the removal.
- The places, hooks and pages after the change equal those before it.
- A test goes only if the code it tests goes.
- History stays: ADR 0007, the labels in `docs/m3c/`, the old plans and specs, and the runs in `ops.pipeline_runs`.

## Review focus

1. Something still reads a dropped table or the setting `curiosity.stories`.
2. V37 on a database whose story tables have rows, run by the pipeline's own user.
3. A test that covered more than stories and is lost with them.
4. A document that still tells someone to run `pick-stories`.
5. The order: V37 runs by itself at the first start of any job, so the backup comes before the push.

## Tasks

### Task 1: Backup

- [x] **Step 1:** `pg_dump -Fc -t raw.story_answer -t staging.story_hook -t curated.story_hook` into
  `curiosity-backups/curiosity-2026-12-27-story-tables.dump`, outside the repository. It only reads.
- [x] **Step 2:** load it into a throwaway database and compare all rows by checksum. Result: equal, 3,284 / 639 / 0 rows.

### Task 2: Remove it

- [x] **Step 1: Failing tests:** `pick-stories` is an unknown command and not in the usage; no table named `story…` is left; `curated.place_hook`
  refuses the kind `history`; the API's documentation does not name it; `reasons_coverage` reports only music and written hooks.
- [x] **Step 2: Remove** the package `story/`, `StoryLayerBuilder`, `RawStoryRepository`, `story/prompt-v1.txt`, `curiosity.stories`,
  `com.anthropic:anthropic-java`, and what `PipelineCommand`, `GraphBuilder`, `HookBuilder`, `ReasonStats`, `QualityChecks`, `DropGuard` and `RejectionSource`
  have for them, and the comments that name the job.
- [x] **Step 3: V37** drops the three tables and allows only `music` and `written`.
- [x] **Step 4:** all tests pass: 1,196 with `HashingTest` (184 of the API, 1,012 of the pipeline). Before it were 1,322; the others tested the removed code.

### Task 3: Documents

- [x] README, ADR 0007 (superseded), ADR 0011.
- [x] The roadmap, after the live run.

### Task 4: Check and finish

- [x] **Step 1: Rehearsal** on a copy of the live database: V37 runs, `build-graph` promotes, and suggestions, hooks and pages are the same.
  Result: 13 of the 14 tables in `curated` are equal to the live ones. In `curated.edge`, 25 of 46,545 rows name another place at the very same
  spot as the 8th neighbor: `insertNearbyEdges` orders by distance only, and did so before. All 8,789 pages answer.
- [x] **Step 2:** a fresh reviewer reads the branch; one fix pass. Result: nothing serious. Fixed: no test pinned the hash function any more
  (`HashingTest`), and two leftovers, in `.gitattributes` and `Hashing`.
- [x] **Step 3: Dylan** runs `build-graph` from the branch, which drops the live tables. Before the push and not after the merge as first planned, so
  that this pull request can hold the result. Run 80, 2026-12-27: V37 applied, promoted, no story table left, 1,584 suggestions, 18 music
  and 908 written hooks as before.
- [x] **Step 4: Live check.** 13 of 14 tables in `curated` are equal to those before the run, and `curated.edge` but for ties. All 8,789 pages answer on
  a copy of the live database, because the live API was not running.
- [ ] **Step 5: Dylan** allows the push and merges.
