# M4 Part C — Written Hooks: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** About half of the suggested places get a hook that makes someone want to go, written by AI from the place's Wikipedia summary, and random suggestions show these places first.

**Architecture:** The hooks are a file in the repository, one line for each suggested place. `build-graph` reads it, checks every hook against the current summary and publishes those that pass as the place's main hook. The API reads them like the music hooks. Nothing asks a language model while a program runs.

**Tech Stack:** as before, nothing added.

**Spec:** `docs/superpowers/specs/2026-12-24-m4-api-design.md`, section 8 part 2. The rule: `docs/m4/hook-rule.md`. The decisions: ADR 0011 (Task 1).

Dylan approved the three choices below and tasks 1 to 4 on 2026-12-26, with subagents for the writing.

*Result, 2026-12-26.* 661 written hooks are live, 39% of the suggested places instead of the half this plan expected: in doubt
there is none. Dylan found 10 of 10 random ones good. Changed on the way: the check `written_hooks` names the places that
nobody has read yet instead of only counting them. The final review found that a change of white space alone removed a hook,
and that the documents claimed more for the check than it does. Both are fixed.

| Question | Chosen | Not chosen |
|---|---|---|
| Who writes? | Subagents with Claude Opus 5.6, about 100 places each; another one compares every hook with its source | The main session alone: nobody would check it, and its context fills up on the way |
| What does "random" show? | Places with a hook first, others only if the range has none | A mix: some answers without a reason to go |
| What happens to `pick-stories`? | It is removed in a pull request of its own, after this one, with its tables and the Claude API library | It stays, switched off |

**Measured on the live database on 2026-12-26:** 1,698 suggested places. 34 have a music hook, 1,663 of the others have a summary, 1.1 million characters in all. Dylan's trial covers 39 of them, so 1,624 are left. The check below accepts all 20 trial hooks.

## Global Constraints

- **Only what the summary says** (hook rule). No knowledge from elsewhere, also not if it is true.
- **Music hooks win.** A place with a music hook gets no written one.
- **CC BY-SA 4.0** for every written hook, because it is a changed version of the article's text. The article is linked, and the API says that AI wrote it.
- **Nothing from an `osm_*` table** goes into a hook (ADR 0004).
- **How a place is picked** stays one line in the API, and what it needs comes from the pipeline as a column of `curated.suggestion` (ADR 0008, 0009). The public documentation promises nothing about it.
- **Applied migrations are not edited.** V36 must run as `curiosity_pipeline`.
- **The live database is only read** until Dylan runs `build-graph` (Task 5).
- **Commits:** one per task on `m4-written-hooks`, each ending with the `Co-Authored-By` line. No push without asking Dylan.
- **Tests:** never weaken one. Tests do not depend on the content of the real file, except the one that checks its form.

## The file

`pipeline/src/main/resources/hooks/written-hooks.tsv`: UTF-8, tabs, sorted by the number in the QID, one line per place.

| Column | Content |
|---|---|
| `qid` | The place |
| `place` | Its name, for whoever reads the file |
| `revision_id` | The revision of the article that was read. `https://en.wikipedia.org/w/index.php?oldid=<revision_id>` shows it |
| `hook` | The hook, at most 160 characters. Empty if there is none |
| `based_on` | The exact words of the summary it rests on, several passages joined with ` [...] `. Empty without a hook |
| `no_hook_because` | The reason, if there is no hook |
| `written_by` | `claude-opus-5-6`, or whoever corrected it |

**A mistake in the form stops the program,** as in `name-review.tsv`: a wrong header or number of columns, no QID, a place twice, a hook and a reason or neither, a hook without `based_on` or longer than 160 characters.

**A hook that no longer fits its summary is left out and counted.** In this order:

| Problem | When |
|---|---|
| `quote` | A passage of `based_on` is not in the summary, word for word |
| `number` | A number in the hook is not in the summary or the place's name |
| `name` | A word in the hook that starts with a capital letter, and is not the first of a sentence, is not in the summary or the place's name. A final `'s` does not count |

Curly and straight quotation marks and apostrophes are the same, long and short dashes too, and a no-break space is a space.

## Review Focus

1. **An invented name at the start of a sentence** passes the check, because any first word has a capital letter. The second reader has to catch it (Task 4).
2. **A summary changes** after the hook was written. Only a change of the words it rests on may remove it (Task 2: `staysWhenOtherWordsChange`, `isLeftOutWhenItsWordsChange`).
3. **A place in the file that is not in the graph or not suggested** any more must neither fail the build nor get a hook (Task 2: `placeThatIsNotSuggestedGetsNone`).
4. **A range with only a few places** must still answer if none of them has a hook (Task 3: `withoutAHookInTheRangeAnyPlaceComes`).
5. **A new place** after a later `ingest` has no line. The build names it (Task 2: `namesPlacesWithoutALine`).

---

### Task 1: The decision

**Files:** Create `docs/adr/0011-written-hooks.md`.

- [ ] **Step 1:** ADR 0011, status "Proposed": the three choices with their options, how a hook is checked, what the check cannot see, licenses, and that ADR 0007's picker is replaced.
- [ ] **Step 2: Commit** with this plan: `docs(m4): plan and ADR for the written hooks`.

### Task 2: The build reads, checks and publishes

**Files:**
- Create: `V36__written_hooks.sql`; in `pipeline/…/graph`: `WrittenHook.java`, `WrittenHookFile.java`, `WrittenHookCheck.java`, `WrittenHookStats.java`; `pipeline/src/main/resources/hooks/written-hooks.tsv` with the 39 trial places that are suggested
- Modify: `HookBuilder`, `GraphBuilder`, `GraphProperties`, `ReasonStats`, `QualityChecks`, `application.yml`, `PostgresTestBase`
- Test: `WrittenHookCheckTest`, `WrittenHookFileTest`, `WrittenHooksIT`

**Interfaces:**
- V36: `curated.place_hook.kind` may be `written`, with the license `CC-BY-SA-4.0`. `curated.suggestion` gets `has_hook boolean not null default false`.
- `record WrittenHook(String qid, String text, String basedOn)`; `text` is empty for a place without a hook.
- `WrittenHookFile`, a component: `Optional<WrittenHook> line(String qid)`. Read once at the start from `curiosity.graph.written-hooks`.
- `WrittenHookCheck.problem(WrittenHook hook, String label, String summary)` returns `Optional<Problem>`, with `enum Problem { QUOTE, NUMBER, NAME }`.
- `record WrittenHookStats(int published, SortedMap<Problem, List<String>> leftOut, List<String> withoutLine)`, part of `GraphStats`. `withoutLine` has the suggested places that have a summary, no other hook and no line in the file.
- `HookBuilder.rebuild()` publishes the written hooks after the music hooks and fills `has_hook` last.
- The quality check `written_hooks`: a warning that names the hooks left out and the places without a line, 10 at most for each case. It never blocks.
- `PostgresTestBase` points `curiosity.graph.written-hooks` to an empty test file, so that no test depends on real hooks.

- [ ] **Step 1: Failing tests** for the check (each problem, curly quotes, `'s`, first words, 1906 is not 190), the file (each mistake in the form, and the real file loads), and the build: `writtenHookIsPublished`, `musicHookWins`, `placeThatIsNotSuggestedGetsNone`, `isLeftOutWhenItsWordsChange`, `staysWhenOtherWordsChange`, `namesPlacesWithoutALine`, `suggestionKnowsWhetherItHasAHook`.
- [ ] **Step 2: Implement** until they pass.
- [ ] **Step 3: All tests,** then commit `feat(m4): build-graph checks and publishes written hooks`.

### Task 3: The API shows them, and "random" prefers them

**Files:** `SuggestionRepository`, `Hook`, `Sources`, `GraphFixture`, `RandomSuggestionIT`, `ItemPageIT`, `OpenApiIT`; notes in ADR 0008; README.

- [ ] **Step 1: Failing tests:** `placesWithAHookComeFirstAndAreEquallyLikely`, `withoutAHookInTheRangeAnyPlaceComes`; a page with a `written` hook names Wikipedia, the article and CC BY-SA 4.0; the documentation of `kind` tells a client to say that AI wrote it.
- [ ] **Step 2: Implement:** `PICK_ONE = " order by has_hook desc, random() limit 1"`.
- [ ] **Step 3: All tests,** then commit `feat(m4): the API shows written hooks and suggests places with one first`.

### Task 4: Writing

- [ ] **Step 1: One batch as a trial,** read by the controller; correct the instructions if needed.
- [ ] **Step 2: The other batches.** Every writer checks its own file with the rules of the build.
- [ ] **Step 3: Second readers.** For every hook, with only the place's text and the hook: does the text say that, about this place, today? Does it follow the rule? Whatever fails is corrected or dropped.
- [ ] **Step 4: Build the file.** Every place of the export has one line. The trial places keep Dylan's judgment.
- [ ] **Step 5: Places the writers would not send anyone to** are listed for Dylan. Nothing changes without a yes.
- [ ] **Step 6: Rehearsal** on a copy of the live database: V36, `build-graph`, no hook left out, no place without a line.
- [ ] **Step 7: Commit** `feat(m4): written hooks for the suggested places`.

### Task 5: Dylan's check and the live run

- [ ] **Step 1: Dylan reads 10 random new hooks.** More than 2 bad: nothing is published.
- [ ] **Step 2: Dylan runs `build-graph` and starts the API.** Claude checks both: every page, and that random answers have a hook.
- [ ] **Step 3: Numbers** into the README and ADR 0011, the pull request text, and the push after a yes.

After the merge: the pull request that removes `pick-stories`. Then M4 is finished.
