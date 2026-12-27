# Hooks from full Wikipedia articles: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every place without a hook is read with its full Wikipedia article, gets a hook where the article gives an honest one, and the build still checks every hook.

**Architecture:** `enrich` stores the full article of the places that need one, in `raw` and `staging`, next to the introductions. `build-graph` looks for a hook's quoted passages in both texts. Then readers go through the stored articles and correct `written-hooks.tsv`.

**Tech Stack:** as before, nothing added.

**Spec:** `docs/superpowers/specs/2026-12-27-full-articles-design.md`, approved by Dylan on 2026-12-27. The rule for the readers: `docs/m4/hook-rule.md`.

## Global Constraints

- **One article per request:** `prop=extracts|info|pageprops`, `explaintext=1`, `exlimit=1`, `ppprop=wikibase_item`, `redirects=1`, no `exintro`.
- **Everything goes through `HttpFetcher`** (one request a second, contact in the User-Agent). No second HTTP client.
- **The API gets no right** to the new tables, and `curated` does not change its shape.
- **The introduction stays what it is:** the page and the rule for places that are gone read only it.
- **Numbers and names of a hook** must be in the place's name, the introduction or the quoted passages. The rest of the article does not count.
- **No new column** in `written-hooks.tsv`.
- **V38 must be final before Dylan runs `enrich`,** because an applied migration is not edited. It runs as `curiosity_pipeline`.
- **The live database is only read** by Claude. Claude never sends Dylan's contact, so Dylan runs `enrich`.
- **Commits:** one per task on `full-articles`, with the attribution lines. No push without a new yes from Dylan.
- **Tests:** never weaken one. Where a third source changes an expected count or list, only that number or entry changes.

## Review Focus

1. **An edit moves a hook's sentence out of the introduction.** The hook must survive the next `enrich` and `build-graph` (Task 3: `articleIsFetchedWhenTheSentenceLeavesTheIntroduction`).
2. **The run breaks off in the middle of 1,525 requests.** The next run fetches only the rest (Task 3: `aRunThatBrokeOffGoesOn`).
3. **The article belongs to another item** (a redirect to a list, for example). It is rejected, and the introduction stays (Task 3: `articleOfAnotherItemIsRejectedAlone`).
4. **A number that is somewhere in a long article, but not in the quoted words,** must not pass (Task 2: `theRestOfTheArticleProvesNothing`).
5. **Somebody answers `no` for a place.** Its article leaves `staging`, and no check complains (Task 3: `articleNobodyNeedsLeavesStaging`).

---

### Task 1: Fetching and storing a full article

**Files:**
- Create: `pipeline/src/main/resources/db/migration/V38__wikipedia_articles.sql`
- Modify: `mediawiki/MediaWikiClient.java`, `raw/RawWikipediaRepository.java`, `enrich/StagedEnrichmentRepository.java`, `staging/RejectionSource.java`, and `enrich/EnrichJob.java` only for the changed calls
- Test: `MediaWikiClientTest`, `RawWikipediaRepositoryIT`, `StagedEnrichmentRepositoryIT`, `EnrichJobTest` (mock calls only), `graph/StagingFixtures.java`

**Interfaces, produced:**
- `raw.wikipedia_article`: the same columns, constraint and index as `raw.wikipedia_page` in V14
- `staging.wikipedia_article (qid text primary key, revision_id bigint not null, full_text text not null, source_run_id bigint not null references ops.pipeline_runs (id), updated_at timestamptz not null default now())`
- `MediaWikiClient.wikipediaArticle(String title)` returns `Optional<FetchedPage>`, empty if the page is missing
- `RawWikipediaRepository.Text { INTRODUCTION, ARTICLE }`, as the first argument of `insertIfNew`, `latestRevisions` and `latestPayloads`. It follows `RawJsonStore.Table`: one rule for two tables, and no copy of the class
- `StagedEnrichmentRepository.upsertArticle(String qid, WikipediaSummary article, long runId)` returns boolean, with the no-op rule of `upsertSummary`; `deleteArticlesNotIn(Collection<String> qids)` returns int
- `RejectionSource.WIKIPEDIA_ARTICLE = "wikipedia-article"`
- `StagingFixtures.article(String qid, String fullText, long runId)`; `clearAll()` empties the new table too

- [ ] **Step 1: Failing tests**
  - `MediaWikiClientTest.articleIsAskedForWithoutExintro`: the query has the values of the first global constraint and no key `exintro`; the page keeps the requested title.
  - `MediaWikiClientTest.missingArticleIsEmpty`.
  - `RawWikipediaRepositoryIT.introductionAndArticleOfATitleAreKeptApart`: the introduction in revision 5 and the article in revision 6 of one title; `latestRevisions` gives 5 for `INTRODUCTION` and 6 for `ARTICLE`.
  - `StagedEnrichmentRepositoryIT.unchangedArticleIsNotWrittenAgain`: the second `upsertArticle` returns false and `source_run_id` stays; `deleteArticlesNotIn(List.of())` empties the table.
- [ ] **Step 2: See them fail:** `./gradlew :pipeline:test --tests "*MediaWikiClientTest" --tests "*RawWikipediaRepositoryIT" --tests "*StagedEnrichmentRepositoryIT"`
- [ ] **Step 3: Implement.** The article payload has the shape of the introduction, so `WikipediaSummaryParser` reads both, and `WikipediaSummary.extract` holds the full text.
- [ ] **Step 4: The same tests pass,** and so do `EnrichJobTest`, `EnrichJobIT`, `DatabaseUserIT` and the API's `DatabaseRightsIT`. The last one lists what the API may read, so it proves that the new tables are not among them.
- [ ] **Step 5: Commit** `feat: store full Wikipedia articles next to the introductions`

### Task 2: The build looks in the article too

**Files:**
- Modify: `graph/WrittenHookCheck.java`, `graph/HookBuilder.java`, and the wording in `WrittenHook`, `WrittenHookStats`, `WrittenHookFile` and `QualityChecks` where it says "summary" for both texts
- Test: `WrittenHookCheckTest`, `WrittenHooksIT`, new lines in `src/test/resources/hooks/some-hooks.tsv`

**Interfaces, produced:**
- `WrittenHookCheck.problem(WrittenHook hook, String label, String introduction, String article)` returns `Optional<Problem>`; `article` is null if none is stored
- `WrittenHookCheck.restsOn(String basedOn, String text)` returns boolean: every passage is in the text, by the same comparison

- [ ] **Step 1: Failing tests in `WrittenHookCheckTest`**
  - `passageMayBeInTheArticle`: a passage only in the article passes; one passage from each text, joined with ` [...] `, passes; without an article the same hook gives `QUOTE`.
  - `theRestOfTheArticleProvesNothing`: the article says "It has 40 rooms. The Red Door is in the cellar. A whale hangs over the stairs." and the hook quotes only the whale. "A whale and 40 rooms." gives `NUMBER`, "See the whale by the Red Door." gives `NAME`.
  - `quotedWordsProveNumbersAndNames`: the same two hooks pass when `based_on` quotes those sentences.
  - `aPassageMayRunOverALineBreakOfTheArticle`.
- [ ] **Step 2: Failing tests in `WrittenHooksIT`,** with the new line `Q9` in `some-hooks.tsv`: hook "A brass bell from 1911 rings at noon.", based on "A brass bell from 1911 rings at noon".
  - `hookFromTheBodyOfTheArticleIsPublished`: the introduction lacks the bell, the staged article has it; the hook has the source URL and license of the summary.
  - `hookIsLeftOutWithoutItsArticle`: no staged article; `leftOut` names Q9 under `QUOTE`.
- [ ] **Step 3: See them fail:** `./gradlew :pipeline:test --tests "*WrittenHook*"`
- [ ] **Step 4: Implement.** What proves numbers and names is label + introduction + `based_on`. `HookBuilder` joins `staging.wikipedia_article` with a left join.
- [ ] **Step 5: The tests pass,** and every older test of these classes passes with its expectations unchanged.
- [ ] **Step 6: Commit** `feat: a hook may rest on the full article, and the build checks it`

### Task 3: `enrich` fetches the articles that are needed

**Files:**
- Create: `graph/ArticleNeeds.java`, `enrich/PlaceArticle.java`
- Modify: `enrich/EnrichJob.java`, `enrich/EnrichmentTargets.java`, `graph/DropGuard.java`, `run/RunCounts.java` (Javadoc), `enrich/FakeMediaWiki.java`
- Test: create `graph/ArticleNeedsTest.java`, `enrich/EnrichArticlesIT.java`, `src/test/resources/hooks/article-hooks.tsv`; modify `EnrichJobTest`, `EnrichJobIT`, `EnrichJobDropGuardIT`, `EnrichmentTargetsIT`

**Interfaces:**
- Consumes: everything Task 1 produced, and `WrittenHookCheck.restsOn`
- Produces:
  - `public class ArticleNeeds` with `public boolean needsArticle(String qid, List<String> types, String introduction)`
  - `record PlaceArticle(String qid, String title, List<String> types)` and `EnrichmentTargets.placeArticles()`: current places with an English title, ordered by QID, no topics
  - `DropGuard.ARTICLE_COUNT_DROP = "article_count_drop"`

**`needsArticle` is true if both hold:**
1. `SuggestionRules.droppedBy`, asked with `hasMoment = false` and `hasEnd = false`, is empty, `UNKNOWN`, `CLOSED_FOR_NOW` or `NOT_READ`.
2. The file has no line for the place, or a line without a hook, or `restsOn(basedOn, introduction)` is false.

**Order in `EnrichJob.run`:** introductions, images, parse both, **articles of the needed places whose introduction was accepted**, parse them, drop guard, write. The revisions come from the check at the start, so `fetchWikipedia` returns them with the missing titles. `IngestRegionJob.needsFetch` decides about each title, against `latestRevisions(ARTICLE, ...)`. Log progress every 100 articles.

**Counts:** `discovered` adds the needed articles, `fetched` the articles asked for, `rawInserted`, `rejected` and `enriched` as for the other two sources.

**Drop guard:** `new DropCheck(ARTICLE_COUNT_DROP, needed, parsed)`, the third in the list.

- [ ] **Step 1: Failing unit tests, `ArticleNeedsTest`:** true for no line, `yes` without a hook, `unknown`, `closed for now`, and a hook with one of two passages outside the introduction; false for `no`, a hook in the introduction, a school, a place on `never`, and "X was a restaurant".
- [ ] **Step 2: Teach `FakeMediaWiki` full articles:** a map `bodies` (title to the text after the introduction), a map `articleItems` (title to a QID that only the article answer carries), and `failAfterArticles(int n)`, after which article requests answer 503. A request without `exintro` and with more than one title gets a 400, which ends the run, because the real API would answer only the first title. `reset()` clears all of it.
- [ ] **Step 3: Failing tests, `EnrichArticlesIT`,** with `article-hooks.tsv`:
  - `fullArticleIsStagedForAPlaceThatNeedsIt` (introduction and body in `full_text`, the summary unchanged), `topicsAndPlacesWithAHookGetNone`
  - `unchangedArticleIsNotFetchedAgainAndAnEditedOneIs`
  - `aRunThatBrokeOffGoesOn`: 3 places, 503 after the first; the run is FAILED and `staging` is unchanged; the second run asks for 2 articles
  - `articleOfAnotherItemIsRejectedAlone`: the rejection has the source `wikipedia-article`, and the summary is staged (`articleItems`)
  - `tooFewArticlesStopTheRun`: 7 of 10 needed ones usable; FAILED with `article_count_drop: 7 of 10 (70%) < 80%`, summaries and images in `staging` unchanged; `--accept-drop` writes them
  - `articleNobodyNeedsLeavesStaging`
  - `articleIsFetchedWhenTheSentenceLeavesTheIntroduction`: after `enrich` and `build-graph` the place still has its written hook. This is also the full run from the fake Wikipedia to a published hook
- [ ] **Step 4: See them fail:** `./gradlew :pipeline:test --tests "*ArticleNeedsTest" --tests "*EnrichArticlesIT"`
- [ ] **Step 5: Implement.** In `EnrichJobIT` and `EnrichJobDropGuardIT` only counts and the lists of checks change, each by its articles.
- [ ] **Step 6: The whole suite passes:** `alltests.sh`, with its folder `S` set to this session's scratchpad.
- [ ] **Step 7: Commit** `feat: enrich fetches the full articles of places that need them`

### Task 4: Documents, rehearsal, review

- [ ] **Step 1: ADR 0013** (`docs/adr/0013-full-articles.md`, status "Proposed"): decision, the three approaches, which articles are needed, the rule for numbers and names, the drop guard against the needed ones. A note in ADR 0011 and ADR 0012 points to it.
- [ ] **Step 2: README:** "Enrich and the drop guard" (third source, third check, how long the first run takes), "Written hooks" (`based_on` may be in the article; run `enrich` before writing for a new place), "How the pipeline works", and a query for staged articles.
- [ ] **Step 3: `docs/m4/hook-rule.md`:** the four changes of the spec, section 4.
- [ ] **Step 4: Rehearsal on a copy** (`rehearse-db.sh`, `rehearse-run.sh`): V38 applies as `curiosity_pipeline`; `build-graph` publishes 908 written hooks and leaves out none; `sums.sh` before and after differs only in `curated.edge`. `enrich` is not rehearsed, because it would need Dylan's contact; the tests cover it.
- [ ] **Step 5: Review of the branch** by a fresh reviewer. Fixes with a failing test first. Whole suite again.
- [ ] **Step 6: Commit** `docs: full articles in the README, the hook rule and ADR 0013`

### Task 5: Dylan runs `enrich`

- [ ] **Step 1:** `full-articles` is checked out in the main folder, clean, tests green. Say so to Dylan, with the commands.
- [ ] **Step 2: Dylan runs `enrich`,** at least 25 minutes. If it breaks off, the same command goes on.
- [ ] **Step 3: Check, read-only:** the run SUCCEEDED, about 1,525 rows in `staging.wikipedia_article`, `article_count_drop` passed, rejections by reason, and three articles compared with Wikipedia by eye.

Until the branch is merged, the pipeline runs only from this branch. `main` does **not** refuse to start on a database with V38: Flyway only warns
about newer migrations (tried on a copy, 2026-12-27). Its `build-graph` would publish the old hooks again. So look at the branch before each run, and merge soon after going live.

### Task 6: The reading

Working folder `.superpowers/sdd/2026-12-27-full-articles/`, ignored by git. The scripts of `2026-12-26-m4e-suggestible` are the starting point.

- [ ] **Step 1: Export and split.** Drop these sections with their subsections: References, Notes, Citations, Sources, Footnotes, External links, See also, Bibliography, Further reading, Gallery, Pictures, Demographics, Racial and ethnic composition, and "2020 census" and the like. **A place with no text left after its introduction is not read,** and its line stays. (On the sample that was exactly 9 of 24.) The others go into batches of about 120,000 characters, `yes` and `unknown` apart.
- [ ] **Step 2: `check.py`** applies the build's rule to a batch: passages in the introduction or the stored article, numbers and names in label + introduction + passages, at most 160 characters, a hook only with `yes` or `closed for now`, a date only with `closed for now`. Prove it first: all 918 hooks pass, and three broken ones fail.
- [ ] **Step 3: Instructions** for first and second readers, from `reader-old.md` and `second.md`, with the four new points of the rule and one on the 14 places with a music hook: write one only if the music is no reason to go there today.
- [ ] **Step 4: Two trial batches,** one of each kind, read closely by the controller. Correct the instructions before going on.
- [ ] **Step 5: The other batches,** a fresh reader each, at most eight at once. Each reports only the check's last line and up to five doubtful places.
- [ ] **Step 6: Second readers** for every new hook and every changed answer, each with its article.
- [ ] **Step 7: The controller** reads every drop and every correction, looks up on the web each place that would be `closed for now`, and adds places that are private, off limits or closed for good to `never`.
- [ ] **Step 8: Old hooks.** `enrich` also refreshed the introductions. Run the check over all hooks and repair those whose words were edited. Also quote the missing words in the 25 hooks that have a name or number only in an unquoted part of the introduction (the review's Minor 4).
- [ ] **Step 9: Write `written-hooks.tsv`,** with the revision of the stored article. Numbers for the log: hooks new, dropped, corrected; answers by kind, before and after.
- [ ] **Step 10: Rehearsal** on a copy of the live database with the new file: 0 left out, 0 unread, every page answers, 450 random answers.
- [ ] **Step 11: Commit** `feat: hooks from full articles`

### Task 7: Dylan decides, and it goes live

- [ ] **Step 1: The gate.** Draw once, seed 20261227: 5 new hooks of places that were suggested before, and 5 places that were `unknown` and are `yes` now. Dylan reads them. More than 2 bad: nothing is published, and we talk about why.
- [ ] **Step 2: The 25% share.** Show Dylan the real numbers in the form of the spec's table, with the shares that would keep today's 0.47 and make both equal. A change is one line in the API's `application.yml`, and only with their decision.
- [ ] **Step 3: Dylan runs `build-graph`** and starts the API. Claude checks: same numbers as in the rehearsal, every page, random answers.
- [ ] **Step 4: Results** into ADR 0013 (accepted by Dylan or not), the README and the project memory. Commit. The text of the pull request; then ask for the push.
