# M3 — Enrichment (Wikipedia Summaries + Commons Images) Implementation Plan

> **Status:** Done, merged to `main` on 2026-12-22. This is the plan as it was approved, so its steps stay unticked.
> Where it differs from the spec or the code, those are right.

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a global `enrich` job that stores English Wikipedia intros and Commons image metadata for curated places and topics, incrementally and with license provenance. Expose the results in two curated tables that `build-graph` rebuilds.

**Architecture:** `ingest` → `enrich` → `build-graph`, each its own run.
- **Fetch.** `enrich` checks Wikipedia revisions and fetches only the extracts that changed. It always fetches Commons metadata, and raw drops the duplicates.
- **Parse before writing.** It parses every target's latest raw row in memory, then runs a per-source drop guard. It writes staging only if the guard passes.
- **Build.** `build-graph` copies the enrichment staging into `curated.item_summary` and `curated.item_image` inside its existing transaction, with one new blocking license invariant.

**Tech Stack:** As M2: Java 25, Spring Boot 4.2, `JdbcClient`, Flyway, Jackson 3 (`tools.jackson`), JUnit 5, AssertJ, Testcontainers PostGIS, and the JDK `HttpServer` fake.

**Spec:** `docs/superpowers/specs/2026-12-22-m3-enrichment-design.md`. Read it with this plan. Section numbers below (§N) refer to it.

Paths below abbreviate:
- `pipeline/src/main/java/com/curiosityengine/pipeline/` as `main/…`;
- `pipeline/src/test/java/com/curiosityengine/pipeline/` as `test/…`;
- `pipeline/src/main/resources/db/migration/` as `db/…`.

## Global Constraints

- **Dependencies:** no new dependencies. HTML-to-text is an in-house helper, not jsoup (spec decision 4).
- **HTTP:** every request goes through the existing `HttpFetcher`, with its User-Agent, 1,000 ms politeness gap and retries.
- **Titles:** percent-encode them as UTF-8. Use the existing `form(...)` style with `URLEncoder.encode(…, UTF_8)`.
- **Endpoints and config:**
  - `curiosity.wikipedia.api-url`, default `https://en.wikipedia.org/w/api.php`;
  - `curiosity.commons.api-url`, default `https://commons.wikimedia.org/w/api.php`;
  - `curiosity.enrich.thumb-width`, default `800`;
  - `curiosity.enrich.allowed-image-licenses`, a list of regexes matched against the lower-cased `License` code.
- **Batch limits:**
  - Wikipedia revision check: 50 titles per request;
  - Wikipedia extracts: 20 titles per request (`exlimit` max);
  - Commons: 50 files per request.
- **Licenses:**
  - Wikipedia text is always `CC-BY-SA-4.0`.
  - Commons images are accepted only if their license is on the allow-list. The default allow-list is `^pd$`, `^cc0$`, `^cc-by-\d+(\.\d+)?(-[a-z]{2,})?$` and `^cc-by-sa-\d+(\.\d+)?(-[a-z]{2,})?$`. The optional suffix admits ported licenses such as `cc-by-sa-3.0-de`.
- **`extmetadata` keys:** request exactly `License|LicenseShortName|LicenseUrl|Artist|Credit|AttributionRequired|UsageTerms`.
- **Rejection reasons:** use the exact strings from spec §4:
  - `wikipedia: page missing`
  - `wikipedia: sitelink mismatch`
  - `wikipedia: empty extract`
  - `commons: file missing`
  - `commons: license not allowed (<code>)`
  - `commons: attribution missing`
- **Drop guard:** use exactly these rules:
  - the check names are `summary_count_drop` and `image_count_drop`;
  - the rule is `next >= ceil(0.8 × current)` in integer arithmetic, `(current * 4 + 4) / 5`, the same as `QualityChecks.placeCountDrop`;
  - the check passes when `current == 0`;
  - `--accept-drop` makes it pass, with `detail` containing `overridden by --accept-drop`.
- **Failure message:** a run stopped by the guard ends with this `error_message` shape: `summary_count_drop: 1200 of 3900 (30%) < 80%`. Checks are joined by `; `.
- **Staging:** no `staging.*` write happens before the guard passes (spec §5, "Drop-guard requirements" 1–2).
- **Commits:** one commit per task on branch `m3-enrichment`, each ending with the `Co-Authored-By` line. Never push without asking Dylan.
- **Build:** `./gradlew build` must be green at the end of every task. Docker must be running for the ITs.

## Review Focus

1. **A redirected or normalized title must map back to the title we requested.** A Wikipedia sitelink can be a redirect, and Commons normalizes file titles. Otherwise the item silently gets no summary or image. Owned by Task 3: `redirectedTitleMapsBackToRequestedTitle` and `normalizedFileTitleMapsBack`.
2. **A batch where some titles are missing and some are present.** The present ones are stored and the missing ones rejected, and the run still succeeds. Owned by Task 7: `partialBatchStoresPresentAndRejectsMissing`.
3. **One Commons file used by two items.** It is stored once in raw, and both items get an image row. Owned by Task 7: `sharedFileStagesBothItems`.
4. **License codes with odd case or a ported suffix** (`CC-BY-SA-3.0-de`) are accepted. `cc-by-nc-2.0` and `gfdl` are rejected. Owned by Task 5: `licensePolicyTable`.
5. **TextExtracts can return part of a batch with a `continue` token.** Following it is required, or some items silently lose their summary. Owned by Task 3: `followsExtractsContinuation`.

---

### Task 1: Rejections keyed by source

**Files:**
- Create: `db/V12__rejection_source.sql`
- Modify:
  - `main/staging/StagedPlaceRepository.java` (`recordRejection`);
  - every caller of `recordRejection` (`IngestRegionJob`, `NeighborIngestStep`).
- Test: `test/staging/StagedPlaceRepositoryIT.java`

**Interfaces:**
- Produces:
  - `ops.rejected_record.source text not null default 'wikidata'`, with primary key `(run_id, source, qid)`.
  - `void StagedPlaceRepository.recordRejection(long runId, String source, String qid, String reason)`, using `on conflict (run_id, source, qid) do nothing`.
  - Constants `RejectionSource.WIKIDATA = "wikidata"`, `WIKIPEDIA = "wikipedia"`, `COMMONS = "commons"` in `main/staging/RejectionSource.java`.

- [ ] **Step 1: Failing test.** `sameQidRejectedBySeveralSourcesInOneRun`: record `(run, "wikipedia", "Q1", …)` and `(run, "commons", "Q1", …)`. Two rows exist. Recording the wikipedia one again doesn't throw and leaves two rows.
- [ ] **Step 2: Run it.** Expected: FAIL to compile (new signature).
- [ ] **Step 3: Implement** the migration (drop the old primary key, add the column, add the new primary key) and the new signature. Ingest callers pass `RejectionSource.WIKIDATA`. Migration and method go in the same commit (spec §4).
- [ ] **Step 4: Run** the test, then `./gradlew build`. All existing ingest ITs pass unchanged.
- [ ] **Step 5: Commit** `feat(m3): rejections keyed by source`.

### Task 2: Staged image file from P18

**Files:**
- Create: `db/V13__image_file.sql`
- Modify:
  - `main/staging/WikidataPlaceParser.java`, `WikidataTopicParser.java`;
  - `StagedPlace.java`, `StagedTopic.java`;
  - `StagedPlaceRepository.java`, `StagedTopicRepository.java`.
- Test: `WikidataPlaceParserTest`, `WikidataTopicParserTest`, `StagedPlaceRepositoryIT`, `StagedTopicRepositoryIT`

**Interfaces:**
- Produces:
  - nullable `image_file text` on `staging.place` and `staging.topic`;
  - `String imageFile` as the last component of both `StagedPlace` and `StagedTopic`.
  - The value is the string P18 value of the best statement (`WikidataJson.bestStatement(claims.P18, hasStringValue)`), without a `File:` prefix.
  - Both upserts include `image_file` in the `is distinct from` change check.

- [ ] **Step 1: Failing tests.**
  - Parser:
    - `imageFileFromPreferredP18` (a preferred statement beats a normal one);
    - `imageFileNullWhenAbsentOrDeprecated`;
    - the Space Needle fixture yields the file in its P18.
  - Repository:
    - `upsertDetectsImageFileChange` (only `image_file` changes → returns true);
    - unchanged → false.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** Update every constructor call of `StagedPlace` and `StagedTopic` (tests and `StagingFixtures` included).
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m3): stage P18 image file for places and topics`.

### Task 3: MediaWiki client (Wikipedia + Commons)

**Files:**
- Create:
  - `main/mediawiki/MediaWikiClient.java`;
  - `main/mediawiki/FetchedPage.java`;
  - `main/mediawiki/WikipediaProperties.java`, `CommonsProperties.java`;
  - `main/enrich/EnrichProperties.java`.
- Test: `test/mediawiki/MediaWikiClientTest.java`, plus fixtures under `test/resources/mediawiki/` copied from real responses (Space Needle article; `File:Space Needle 2011-07-04.jpg`).

**Interfaces:**
- Consumes: `HttpFetcher.get(URI)`, `UpstreamException`.
- Produces:
  - `record FetchedPage(String requestedTitle, String sourceUrl, String json, Instant fetchedAt)`. `json` is the single element of `query.pages` for that title, re-serialized.
  - `@ConfigurationProperties("curiosity.wikipedia") record WikipediaProperties(@DefaultValue("https://en.wikipedia.org/w/api.php") String apiUrl)`.
  - `@ConfigurationProperties("curiosity.commons") record CommonsProperties(@DefaultValue("https://commons.wikimedia.org/w/api.php") String apiUrl)`.
  - `@ConfigurationProperties("curiosity.enrich") record EnrichProperties(@DefaultValue("800") int thumbWidth, @DefaultValue({…the four regexes…}) List<String> allowedImageLicenses)`. Validate `thumbWidth > 0` and a non-empty list.
  - `MediaWikiClient` constants: `REVISION_BATCH = 50`, `EXTRACT_BATCH = 20`, `FILE_BATCH = 50`.
  - Methods:
    - `Map<String, Long> wikipediaRevisions(List<String> titles)`: requested title → `lastrevid`. Uses `action=query&prop=info&redirects=1&formatversion=2&format=json`. Missing or invalid titles are **absent** from the map.
    - `List<FetchedPage> wikipediaExtracts(List<String> titles)`: uses `prop=extracts|info|pageprops&exintro=1&explaintext=1&exlimit=20&ppprop=wikibase_item&redirects=1`. It follows `continue` until the response has none, merging each page's fields. It returns one page per requested title that exists.
    - `List<FetchedPage> commonsFiles(List<String> fileNames)`: titles are `File:` + name. Uses `prop=imageinfo|info&iiprop=url|extmetadata&iiurlwidth=<thumbWidth>&iiextmetadatafilter=<keys>`. It returns one page per requested name, **including** missing ones (their JSON carries `"missing": true`).
  - Every method maps response titles back to requested titles through `query.normalized` and `query.redirects`. Batch size outside `1..limit` → `IllegalArgumentException`. A 200 response with `error`, or without `query.pages` → `UpstreamException` (as `WikidataClient.fetchBatch` does).

- [ ] **Step 1: Failing tests**, using `FakeWikidataServer` with the paths `/wikipedia/api.php` and `/commons/api.php`:
  - `revisionsMapByRequestedTitle`;
  - `missingTitleAbsentFromRevisions`;
  - `redirectedTitleMapsBackToRequestedTitle`;
  - `normalizedFileTitleMapsBack`;
  - `nonAsciiTitleIsUtf8Encoded`: the request query contains `Children%E2%80%99s`, and the result is keyed by `Children’s Museum (2891578446).jpg`;
  - `followsExtractsContinuation`: the first response has `continue.excontinue=1` and a page without `extract`, the second has the extract; the result has the extract and 2 requests were sent;
  - `missingFileReturnedWithMissingFlag`;
  - `errorIn200IsUpstreamException`;
  - `batchSizeIsEnforced` (21 extracts → IAE);
  - `sendsConfiguredThumbWidthAndMetadataFilter`.
- [ ] **Step 2: Run them.** Expected: FAIL to compile.
- [ ] **Step 3: Implement** `MediaWikiClient`. Share one private `query(String apiUrl, Map<String,String> params)` and one title-mapping helper across the three methods.
- [ ] **Step 4: Run them.** Expected: PASS.
- [ ] **Step 5: Commit** `feat(m3): MediaWiki client for Wikipedia extracts and Commons file metadata`.

### Task 4: Raw stores for Wikipedia pages and Commons files

**Files:**
- Create: `db/V14__raw_enrichment.sql`, `main/raw/RawWikipediaRepository.java`, `main/raw/RawCommonsRepository.java`
- Test: `test/raw/RawWikipediaRepositoryIT.java`, `test/raw/RawCommonsRepositoryIT.java`

**Interfaces:**
- Consumes: `FetchedPage`; the `sha256(String)` helper from `RawEntityRepository` (make it public static, or move it to `main/raw/Hashing.java`).
- Produces:
  - The tables `raw.wikipedia_page` and `raw.commons_file`, exactly as spec §3.
  - `RawWikipediaRepository`:
    - `boolean insertIfNew(FetchedPage page, long runId)`;
    - `Map<String, Long> latestRevisions(Collection<String> titles)`;
    - `Map<String, String> latestPayloads(Collection<String> titles)`: highest `lastrevid`, then newest fetch, then highest id.
  - `RawCommonsRepository`:
    - `boolean insertIfNew(FetchedPage page, long runId)`. `license` is taken from `extmetadata.License.value`, or null.
    - `Map<String, String> latestPayloads(Collection<String> fileNames)`.

- [ ] **Step 1: Failing tests.**
  - `identicalPayloadNotStoredTwice` (both repositories);
  - `newRevisionAddsRow`;
  - `latestPayloadPrefersHighestRevision`;
  - `latestRevisionsOmitsUnknownTitles`;
  - `commonsLicenseColumnFromExtmetadata`;
  - `missingFileStoredWithNullLicense`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement** the migration and the two repositories. Mirror `RawEntityRepository`.
- [ ] **Step 4: Run them.** Expected: PASS, and the build is green.
- [ ] **Step 5: Commit** `feat(m3): append-only raw stores for Wikipedia and Commons`.

### Task 5: Pure parsers, license policy, attribution text

**Files:**
- Create:
  - `main/enrich/WikipediaSummary.java`, `ItemImage.java`, `EnrichParse.java`;
  - `main/enrich/WikipediaSummaryParser.java`, `CommonsImageParser.java`;
  - `main/enrich/LicensePolicy.java`, `AttributionText.java`.
- Test: `WikipediaSummaryParserTest`, `CommonsImageParserTest`, `LicensePolicyTest`, `AttributionTextTest`

**Interfaces:**
- Produces:
  - `record WikipediaSummary(String title, long pageId, long revisionId, String extract, String sourceUrl, String license)`.
    - `sourceUrl` is `https://en.wikipedia.org/wiki/` + the title with spaces replaced by `_`, percent-encoded as UTF-8 per path segment.
    - `license` is `"CC-BY-SA-4.0"`.
  - `record ItemImage(String fileName, String thumbUrl, String originalUrl, String descriptionUrl, String licenseCode, String licenseName, String licenseUrl, boolean attributionRequired, String artist, String credit)`.
  - `sealed interface EnrichParse<T>`, with `record Parsed<T>(T value)` and `record Rejected<T>(String reason)`.
  - `EnrichParse<WikipediaSummary> WikipediaSummaryParser.parse(String pageJson, String expectedQid)`.
  - `EnrichParse<ItemImage> CommonsImageParser.parse(String fileName, String fileJson)`. Its constructor takes `LicensePolicy`.
  - `LicensePolicy(EnrichProperties)` with `boolean allows(String licenseCode)`: lower-cases the code, then requires a full regex match. Null or blank → false.
  - `static String AttributionText.toPlainText(String html)`: strips tags, decodes named (`&amp; &lt; &gt; &quot; &#39; &nbsp;`) and numeric entities, collapses whitespace and trims. Null → null.
- The rules and their order follow the spec §4 table. `artist` and `credit` are stored as `AttributionText.toPlainText` output, and blank becomes null.

- [ ] **Step 1: Failing tests.**
  - `WikipediaSummaryParserTest`:
    - `parsesSpaceNeedle` (fixture from Task 3; title, pageId, revisionId, extract starts with "The Space Needle", license);
    - `missingPageRejected`;
    - `sitelinkMismatchRejected` (`wikibase_item` Q1 vs expected Q5317);
    - `blankExtractRejected`;
    - `sourceUrlEncodesTitle` ("Children’s Museum" → `Children%E2%80%99s_Museum`).
  - `CommonsImageParserTest`:
    - `parsesPublicDomainWithoutArtist`;
    - `parsesCcBySaWithArtistAsPlainText` (`<a href="…">Jordon Kalilich</a>` → `Jordon Kalilich`);
    - `missingFileRejected`;
    - `disallowedLicenseRejected` (reason exactly `commons: license not allowed (cc-by-nc-2.0)`);
    - `absentLicenseRejected` (reason `commons: license not allowed (none)`);
    - `attributionRequiredButMissingRejected`;
    - `creditAloneSatisfiesAttribution`.
  - `LicensePolicyTest.licensePolicyTable`:
    - allowed: `pd`, `cc0`, `cc-by-2.0`, `cc-by-sa-4.0`, `CC-BY-SA-3.0`, `cc-by-sa-3.0-de`;
    - denied: `cc-by-nc-2.0`, `cc-by-nd-4.0`, `gfdl`, `""`, `null`.
  - `AttributionTextTest`: a nested tag, `&amp;`, `&#8217;`, multiple spaces and newlines, null.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** Write `AttributionText` with a small state machine or a regex for tags. No HTML library.
- [ ] **Step 4: Run them.** Expected: PASS.
- [ ] **Step 5: Commit** `feat(m3): enrichment parsers, license allow-list, attribution text`.

### Task 6: Enrichment staging and targets

**Files:**
- Create:
  - `db/V15__staging_enrichment.sql`;
  - `main/enrich/EnrichmentTargets.java`, `Target.java`;
  - `main/enrich/StagedEnrichmentRepository.java`.
- Test: `test/enrich/EnrichmentTargetsIT.java`, `test/enrich/StagedEnrichmentRepositoryIT.java`

**Interfaces:**
- Consumes: `StagedPlace.imageFile`, `StagedTopic.imageFile` (Task 2); `WikipediaSummary`, `ItemImage` (Task 5).
- Produces:
  - The tables `staging.wikipedia_summary` and `staging.item_image`, exactly as spec §4.
  - `record Target(String qid, String key)`. The key is the Wikipedia title or the file name.
  - `EnrichmentTargets`:
    - `List<Target> wikipedia()`;
    - `List<Target> images()`.
    - Both use the curated rule (spec §4 Targets): current places, plus topics linked from a current place that are not themselves current places. They return distinct QIDs, ordered by QID.
  - `StagedEnrichmentRepository`:
    - `int summaryCount()`, `int imageCount()`;
    - `boolean upsertSummary(String qid, WikipediaSummary s, long runId)`, `boolean upsertImage(String qid, ItemImage i, long runId)`. Same no-op `is distinct from` rule as `StagedPlaceRepository.upsert`: unchanged rows keep `source_run_id` and `updated_at`.
    - `int deleteSummaries(Collection<String> qids)`, `int deleteImages(Collection<String> qids)`;
    - `int deleteSummariesNotIn(Collection<String> qids)`, `int deleteImagesNotIn(Collection<String> qids)`.

- [ ] **Step 1: Failing tests.**
  - `EnrichmentTargetsIT`:
    - `includesCurrentPlacesWithTitle`;
    - `excludesRetiredPlaces`;
    - `includesLinkedTopicsOnly` (an orphan topic is excluded);
    - `topicThatIsCurrentPlaceListedOnce`;
    - `imagesUseImageFile`.
  - `StagedEnrichmentRepositoryIT`:
    - `unchangedUpsertKeepsRunIdAndUpdatedAt`;
    - `changedUpsertReturnsTrue`;
    - `deleteNotInKeepsListed`;
    - `countsReflectRows`.
  - Clear the new tables in `@BeforeEach`. Add them to `StagingFixtures.clearAll` (summary and image before place and topic).
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement** the migration, `EnrichmentTargets` and `StagedEnrichmentRepository`.
- [ ] **Step 4: Run them.** Expected: PASS, and the build is green.
- [ ] **Step 5: Commit** `feat(m3): enrichment staging tables and target selection`.

### Task 7: `enrich` job (without the drop guard)

**Files:**
- Create:
  - `db/V16__run_enriched_count.sql`;
  - `main/enrich/EnrichJob.java`, `EnrichResult.java`.
- Modify:
  - `main/run/RunCounts.java` and `PipelineRunRepository.java`: add `enriched`;
  - every `RunCounts` constructor call.
- Test: `test/enrich/EnrichJobIT.java`

**Interfaces:**
- Consumes: Tasks 1 and 3–6; `RejectionSource`; `PipelineRunRepository`; `IngestRegionJob.needsFetch(Long, Long)`. Make it `public static`. It is package-private today, and the rule must stay shared, not copied.
- Produces:
  - `ops.pipeline_runs.enriched int`.
  - `RunCounts` gains `int enriched` as its last component, and `ZERO` is updated.
  - `EnrichJob.JOB_NAME = "enrich"`.
  - `EnrichResult EnrichJob.run(boolean acceptDrop)`. `acceptDrop` is unused until Task 8.
  - `record EnrichResult(long runId, boolean written, List<QualityCheckResult> checks, RunCounts counts)`.
  - Counts for an enrich run:
    - `discovered` = Wikipedia targets + image targets;
    - `fetched` = titles sent for extracts + files sent;
    - `rawInserted` = new raw rows;
    - `enriched` = staging rows inserted or changed;
    - `rejected` = rejections recorded;
    - `skipped` = Wikipedia titles absent from the revision check.
- **Flow (spec §5, steps 1–5, 7, 8):**
  1. `runs.start(JOB_NAME)`.
  2. Load the targets.
  3. Wikipedia: run the revision check in batches of 50. Fetch the titles where `needsFetch(upstream, stored)` is true in batches of 20, and insert them into raw. Titles missing from the revision check are not fetched; they become `wikipedia: page missing` rejections.
  4. Commons: fetch every distinct target file in batches of 50, and insert into raw.
  5. Parse every target from `latestPayloads` **into memory**, into one parsed and one rejected collection per source. Nothing is written yet.
  6. Write: upsert the parsed rows; for each rejected QID, delete it and record the rejection; then `deleteSummariesNotIn` and `deleteImagesNotIn` with all target QIDs.
  7. `runs.succeed(runId, counts)`.
  - On an exception, `runs.fail(runId, countsSoFar, e.toString())` and rethrow, as `IngestRegionJob` does.
- Test wiring: `@DynamicPropertySource` points `curiosity.wikipedia.api-url` and `curiosity.commons.api-url` at one `FakeWikidataServer`, and sets `curiosity.http.min-delay-ms=0`. `@BeforeEach` runs `StagingFixtures.clearAll` and stages places and topics directly.

- [ ] **Step 1: Failing tests** in `EnrichJobIT`:
  - `firstRunStoresAndStagesSummaryAndImage`;
  - `unchangedRerunFetchesNoExtractsAndInsertsNothing`: the second run sends 0 requests containing `prop=extracts…`, and `rawInserted == 0`;
  - `bumpedRevisionRefetchesOnlyThatPage`;
  - `sitelinkMismatchAndDisallowedLicenseRejectedWithSource`: the rows in `ops.rejected_record` have source `wikipedia` and `commons`, and there is no staging row;
  - `partialBatchStoresPresentAndRejectsMissing`;
  - `sharedFileStagesBothItems`;
  - `removedSitelinkDropsSummaryOnNextRun`;
  - `upstream503FailsRunAndKeepsPreviousStaging`: the run is FAILED, and staging rows are identical, including `source_run_id` and `updated_at`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement** the migration, the `RunCounts` change and `EnrichJob`. Keep the parse and write phases as separate private methods. Task 8 inserts the guard between them.
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m3): enrich job with incremental Wikipedia fetch and Commons dedupe`.

### Task 8: Drop guard and accurate failure recording

**Files:**
- Create: `main/enrich/DropGuard.java`
- Modify: `main/enrich/EnrichJob.java`
- Test: `test/enrich/DropGuardTest.java`, `test/enrich/EnrichJobDropGuardIT.java`

**Interfaces:**
- Consumes: `QualityCheckResult`, `Severity`, `QualityCheckRepository.saveAll`.
- Produces:
  - `record DropCheck(String name, int current, int next)`, nested in `DropGuard`.
  - `static QualityCheckResult DropGuard.check(DropCheck c, boolean acceptDrop)`.
    - Severity BLOCKING.
    - `detail` = `current=%d next=%d min=%d`, plus `; overridden by --accept-drop` when the override changed the outcome.
  - `static String DropGuard.failureMessage(List<DropCheck> failed)`, in the Global Constraints shape.
    - The percentage is `Math.round(100.0 * next / current)`.
    - Numbers are plain, with no thousands separator: `summary_count_drop: 1200 of 3900 (30%) < 80%`.
  - `EnrichJob.run(acceptDrop)` inserts the guard between the parse and write phases.
    - `current` = `summaryCount()` / `imageCount()`; `next` = the parsed counts.
    - Results are saved with `saveAll` on **every** run, passed or not.
    - If any check fails:
      - record the would-be rejections in `ops.rejected_record`;
      - `runs.fail(runId, counts with enriched = 0, failureMessage)`;
      - return `EnrichResult(written = false)`;
      - make no `staging.*` write.

- [ ] **Step 1: Failing unit tests**, `DropGuardTest` (table):

  | current | next | acceptDrop | passed |
  |---|---|---|---|
  | 10 | 7 | false | false (below 80%) |
  | 10 | 8 | false | true (exactly 80%) |
  | 10 | 9 | false | true (above) |
  | 0 | 0 | false | true (first run) |
  | 0 | 5 | false | true (first run) |
  | 10 | 7 | true | true, detail contains `overridden by --accept-drop` |
  | 3 | 2 | false | false (ceil(2.4) = 3) |

  Plus `failureMessageShape`: `summary_count_drop: 1200 of 3900 (30%) < 80%`.
- [ ] **Step 2: Failing integration tests**, `EnrichJobDropGuardIT`. Each one seeds 10 staged summaries from a previous successful run, then serves a fake where N of them return a blank extract:
  - `below80PercentFailsAndPreservesStaging` (7 valid):
    - `written == false`;
    - the run is FAILED with `error_message` starting `summary_count_drop: 7 of 10 (70%) < 80%`;
    - `enriched == 0`;
    - `ops.quality_check_result` has both checks;
    - the 3 rejections are recorded;
    - every staging row is identical in content, `source_run_id` and `updated_at`.
  - `exactly80PercentPasses` (8 valid): written, and the 2 rejected rows are removed.
  - `above80PercentPasses` (9 valid).
  - `firstRunPassesWithEmptyStaging`.
  - `acceptDropWritesSmallerSet` (7 valid, `run(true)`): SUCCEEDED, 7 rows, and the check detail contains `overridden by --accept-drop`.
- [ ] **Step 3: Run them.** Expected: FAIL.
- [ ] **Step 4: Implement** `DropGuard` and wire it into `EnrichJob`.
- [ ] **Step 5: Run** `./gradlew build`. Expected: green.
- [ ] **Step 6: Commit** `feat(m3): enrichment drop guard with explicit --accept-drop`.

### Task 9: CLI `enrich [--accept-drop]`

**Files:**
- Modify: `main/cli/PipelineCommand.java`
- Test: `test/cli/PipelineCommandIT.java`

**Interfaces:**
- Consumes: `EnrichJob.run(boolean)`, `EnrichResult`.
- Produces:
  - Usage text: `Usage: ingest --region=<code> | enrich [--accept-drop] | build-graph [--accept-drop]`.
  - `enrich` with any option other than a valueless `--accept-drop` → exit 2.
  - `written == false` → exit 1, and print `Enrichment not written; blocked by: <name (detail); …>`.
  - An exception → exit 1, and print `Enrich failed: <e>`.

- [ ] **Step 1: Failing tests:**
  - `enrichWithUnknownOptionIsBadArguments`;
  - `enrichAcceptDropWithValueIsBadArguments`;
  - `enrichBlockedExitsOne` (a stubbed `EnrichJob` returns `written = false`);
  - `usageListsEnrich`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** Mirror `buildGraph(...)`, and share the accept-drop option check.
- [ ] **Step 4: Run them.** Expected: PASS.
- [ ] **Step 5: Commit** `feat(m3): enrich command`.

### Task 10: Curated summaries and images, plus build checks

**Files:**
- Create: `db/V17__curated_enrichment.sql`
- Modify:
  - `main/graph/GraphBuilder.java`, `GraphStats.java`, `QualityChecks.java`;
  - `test/graph/StagingFixtures.java`.
- Test: `GraphBuilderIT`, `QualityChecksTest`, `BuildGraphJobIT`

**Interfaces:**
- Consumes: the staging enrichment tables; `LicensePolicy` (Task 5).
- Produces:
  - `curated.item_summary` and `curated.item_image`, exactly as spec §6, each with `qid` primary key referencing `curated.item`.
  - `GraphBuilder.rebuild` deletes both new tables before `curated.item`. After the items, it inserts both from staging, restricted to QIDs in `curated.item`.
  - `GraphStats` gains `int summaries` and `int images`, plus `placesWithSummary`, `placesWithImage`, `topicsWithSummary` and `topicsWithImage`.
  - New `QualityChecks` rows, appended in this order:
    - `image_license_allowed`: BLOCKING. Every `curated.item_image` row has `LicensePolicy.allows(license_code)`, and, when `attribution_required`, a non-blank artist or credit. `detail` lists up to 10 offending QIDs.
    - `enrichment_coverage`: INFO, always passes. `detail` = counts and shares for places and topics.
  - `QualityChecks` takes `LicensePolicy` in its constructor.

- [ ] **Step 1: Failing tests:**
  - `buildCopiesSummariesAndImagesForCuratedItems`;
  - `enrichmentForNonCuratedQidIsNotCopied`;
  - `rebuildReplacesEnrichment`;
  - `QualityChecksTest`: `imageLicenseAllowed` passes and fails;
  - `BuildGraphJobIT.disallowedImagePlantedInStagingBlocksBuild`: a bad row is inserted directly into `staging.item_image`; the build is not promoted, and the previous curated tables are kept;
  - `coverageReportedInChecks`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement** the migration, the builder inserts, the stats and the checks. Update `StagingFixtures.clearAll` to delete the curated enrichment tables first.
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m3): curated summaries and images with license invariant`.

### Task 11: Docs, live run, review

**Files:**
- Create: `docs/adr/0003-enrichment-sources-and-licensing.md`. It records:
  - the per-source raw tables;
  - the revision check for Wikipedia and the always-fetch with dedupe for Commons;
  - the license allow-list;
  - the drop guard in `enrich`, not in `build-graph`;
  - the separate `enrich` job.
  Each decision gets its alternatives, from spec "Approaches considered" and "Decisions".
- Modify:
  - `README.md`: the order `ingest` → `enrich` → `build-graph`; when and why to use `enrich --accept-drop` and what it skips; exit codes; inspect-SQL for summaries, images and rejections by source; live numbers.
  - `docs/superpowers/plans/2026-12-19-m1-pipeline-foundation.md` roadmap: the M3 row becomes "Wikipedia summaries + Commons images, license per record". Add an M3b row (OSM + cross-source matching) and an M3c row (Open Library, MusicBrainz).
  - The spec's Status line.

- [ ] **Step 1:** `docker compose up -d`, then `ingest --region=puget-sound`. Expected: SUCCEEDED. `image_file` is backfilled with 0 entity fetches if nothing changed upstream.
- [ ] **Step 2:** `enrich`. Expected: SUCCEEDED. Record the duration, request counts, `enriched`, and `select source, reason, count(*) from ops.rejected_record where run_id = … group by 1, 2`.
- [ ] **Step 3:** `enrich` again. Expected: 0 extract fetches and 0 Wikipedia raw inserts. Commons raw inserts at or near 0. Record them.
- [ ] **Step 4:** `build-graph`. Expected: SUCCEEDED and `image_license_allowed` passed. Record `enrichment_coverage`.
- [ ] **Step 5: Spot check.**
  - The Space Needle (Q5317): its summary starts with the article's first sentence.
  - Its image has a license and an attribution where required.
  - Report any `commons: license not allowed (…)` codes to Dylan; don't widen the allow-list silently.
- [ ] **Step 6:** Write the docs with the measured numbers.
- [ ] **Step 7: Commit** `docs(m3): README, ADR 0003, roadmap split`.
- [ ] **Step 8:**
  - Run the code-reviewer agent over the M3 range.
  - Fix the findings per superpowers:receiving-code-review, one commit per fix group.
  - Ask Dylan before merging to `main` and before pushing.
