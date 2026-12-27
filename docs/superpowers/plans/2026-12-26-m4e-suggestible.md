# M4, part E: every place sorted by Dylan's definition

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** the app suggests a place if there is a reasonable, lawful way for an ordinary person to experience the thing that makes it interesting,
and it can say "unknown" and "closed for now".

**Architecture:** the file of written hooks gets two more answers in `suggest` and a date. The pipeline's rules read them. No migration, and no
change to the API. All 2,822 places that have a text or a music moment, and that no other rule leaves out, are read again or for the first time.

**Spec:** [ADR 0012](../../adr/0012-nearby-and-little-known-places.md), "What 'may be suggested' means", and
[`docs/m4/hook-rule.md`](../../m4/hook-rule.md), "Which places may be suggested?".

**Dylan asked for the sorting on 2026-12-26.** Branch `m4-suggestible`, on top of `m4-nearby`. Nothing is pushed and the live database is not
changed without Dylan.

## Global constraints

- `suggest` is `yes`, `unknown`, `closed for now` or `no`. `look_again` is a date (`2027-06-30`), there exactly if the place is closed for now.
- A place with a hook is `yes` or `closed for now`.
- Trails go around `closed for now`, but not around `unknown` or `no`.
- A closed place whose date has come is a WARNING of the build. It is never suggested again by itself.
- No network for the readers. Only for places that would be `closed for now` does the controller look on the web.

## Review focus

1. A line with a date but another answer, or closed without a date: the program stops and names the line.
2. A date in the past: the build warns and still promotes.
3. A place with a music moment and the answer `unknown`: not suggested, no hook.
4. A hook of a place that is closed for now: not published, and not reported as missing.
5. A place that lost its hook in this sorting: no longer in `curated.place_hook`.

## Tasks

### Task 1: The two new answers

**Files:** `WrittenHook`, `WrittenHookFile`, `SuggestionRules`, `SuggestionBuilder`, `SuggestionStats`, `QualityChecks` in `pipeline/.../graph/`, their
tests, `no-hooks.tsv`, `some-hooks.tsv`, `written-hooks.tsv` (column `look_again`, empty).

- [x] **Step 1: Failing tests:** `suggestHasFourAnswers`, `aClosedPlaceNeedsADate`, `aClosedPlaceMayHaveAHook`, `whatSomebodyFoundOutDecides`
  (each answer and its rule), `placesNobodyShouldBeSentToBlockTrails` with the new answers, `closedPlacesWarnWhenTheirDateHasCome`.
- [x] **Step 2: Implement:** `WrittenHook(qid, text, basedOn, Review review, LocalDate lookAgain)`, `DroppedBy.UNKNOWN` and `CLOSED_FOR_NOW`,
  `SuggestionStats.closedForNow` (QID to date), check `closed_places_due`.
- [x] **Step 3: All tests,** commit.

### Task 2: Reading

- [x] **Step 1:** a trial batch of each kind, read closely. Then the others: 10 batches of new places, 10 of known ones.
- [x] **Step 2:** a second reader for every new hook and every new `yes`, and for every changed answer.
- [x] **Step 3:** build the file. The program's own checks accept every line.

### Task 3: Rehearsal, review, documents

- [x] **Step 1:** rehearsal on a copy of the live database: numbers, every page, random answers, `nearby`.
- [x] **Step 2:** final review by a fresh reviewer, fixes with a failing test first.
- [x] **Step 3:** README, ADR 0012, commit.

### Task 4: Dylan

- [x] **Step 1:** Dylan reads 10 random places. More than 2 bad: not published. (9 of 10 good)
- [x] **Step 2:** Dylan runs `build-graph` (run 79, 2026-12-27).
- [ ] **Step 3:** Dylan starts the API, and the check asks it for every page.
