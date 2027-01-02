# M1 — Pipeline Foundation Implementation Plan

> **Status:** Done (2026-12-19). This is the plan as it was approved, so its steps stay unticked. Where it differs from
> the code or a later spec, those are right. Only the roadmap below is kept up to date.

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a re-runnable pipeline that pulls every Wikidata item with coordinates in the Puget Sound region. It stores the item data exactly as received (raw layer), then turns it into cleaned, typed place records (staging layer). Every run is logged.

**Architecture:**
- A Gradle multi-project repo. M1 contains only the `pipeline` module: a non-web Spring Boot app run from the command line.
- Data flow: Wikidata Query Service (WDQS) finds item IDs tile by tile across a bounding box; the Wikidata entity API fetches each item's full data; Postgres `raw` schema stores it unchanged; a pure-Java parser converts it into `staging` rows.
- Each run is logged in `ops.pipeline_runs`.

**Tech Stack:**
- Java 25, Gradle 9.x wrapper (Kotlin DSL), Spring Boot 4.2.
- Database access: Spring JDBC (`JdbcClient`). No JPA, because the pipeline does set-based SQL, not object mapping.
- Flyway, PostgreSQL 17, Jackson.
- JDK `HttpClient` for calling Wikidata.
- Tests: JUnit 5, AssertJ, Testcontainers. JDK `com.sun.net.httpserver.HttpServer` serves as the fake Wikidata server, so there's no extra mocking dependency.

**Spec:** `docs/superpowers/specs/2026-12-19-curiosity-engine-design.md`

## Roadmap (one plan per milestone; this document is M1 only)

| # | Milestone | Status | Outcome |
|---|---|---|---|
| **M1** | Pipeline foundation (this plan) | Done, 2026-12-19 | Puget Sound places land in raw and staging, every run logged, safe to re-run |
| M2 | Curated graph + quality checks | Done, 2026-12-22 | Typed `edges` table with PostGIS nearby links, checks that block promotion to the next layer, incremental updates and retirement (cross-source merging moved to M3) |
| M3 | Wikipedia summaries + Commons images | Done, 2026-12-22 | English Wikipedia intros and Commons image metadata for curated places and topics, license and attribution stored per record, allow-listed image licenses only |
| M3b phase 1 | OpenStreetMap by ID | Done, 2026-12-23 | Places linked to OpenStreetMap by ID in both directions, with outlines, visit info and cross-checks, in ODbL tables of their own (ADR 0004, 0005) |
| M3b phase 2 | OpenStreetMap-only places | Later | Places that Wikidata does not have, matched by name and distance so that none is added twice |
| M3c | Reasons to go: music and books | Done, 2026-12-23 | Music moments from MusicBrainz and books from Open Library, as short true reasons to visit (ADR 0006). History sentences picked by a language model missed the check twice and were never published (ADR 0007); M4 removed them |
| M4 | API | Done, 2026-12-27: the pipeline, the API, the written hooks, the database users, nearby and lesser-known places, every place sorted by whether one can experience it, and the unused `pick-stories` job removed | The pipeline decides what is suggested and shown (ADR 0009). A read-only Spring Boot REST API with OpenAPI docs answers with item pages and random places worth suggesting, link-following via recursive SQL (ADR 0008). Each program has a database user of its own (ADR 0010). Hooks are written by AI in advance, and every build checks them (ADR 0011). Nearby and random suggestions lead only to places one can likely go to, and lesser-known ones get a share (ADR 0012) |
| After M4 | Hooks from full articles | Done, 2026-12-27 | Full Wikipedia articles stored for places whose introduction says too little, read again for a hook and for whether one can visit (ADR 0013) |
| M5 | Discovery UI | Done, 2027-01-01 (pull requests #14 to #17): Explore (the map, 8 places, their hooks, new places, going back), a page for every place and topic (credits, directions, places nearby, connections, books, "Show on the map"), your location, settings, About, and the accessibility check. Open: some colors are too faint by calculation (M5 design, "Known limits") | React + TS single-page app: discovery → item page → follow links, plus an attribution component |
| After M5 | The other places as quiet dots, and a dark map | Built, not merged, 2027-01-01 (plan `2027-01-01-m5d-dots-and-dark-map.md`) | A switch on the map of Explore, off at first, shows all other suggested places as small dots behind the 8 signs, and a click on a dot shows its place beside the map like one of the 8. Dylan chose this over signs for all places and over the number alone. In the dark theme the map is dark too. The API answers one more request, with the positions of all suggested places |
| M6 | Accounts, collections, novelty | Planned | Login, collections, familiar/stretch/wildcard feed mix |
| After M6 | What visitors send | Planned, its place in the order is open | Report a place, suggest a new place, add a photo, share. Listed in the M5 design under "What visitors send and keep". Needs a decision about writing (ADR 0008 covers reading only) |
| M7 | More regions + deploy + polish | Planned | Japan / Portugal / US Southwest added; hosted live |

## Global Constraints

- Java 25 toolchain. Spring Boot 4.2.x. Gradle 9.x through the committed wrapper. Never require a globally installed Gradle.
- No dependency beyond those listed under Tech Stack without stating why and getting Dylan's approval.
- Every outbound HTTP request sends a descriptive `User-Agent`, set by the `curiosity.http.user-agent` property. Never hard-code a personal email address. Dylan supplies the contact in local config.
- Be polite to Wikidata: a configurable minimum delay between requests (default 1000 ms). Retry on 429/503, honoring `Retry-After`, with at most 3 attempts.
- Every raw row records its source URL, fetch time, run id, and license (`CC0-1.0` for Wikidata).
- Jobs are idempotent: a re-run with unchanged upstream data inserts zero new raw rows and leaves staging row counts unchanged.
- **Commits:** Each task ends with a commit step. Run it only if Dylan has pre-approved per-task commits; otherwise stop and ask.
- **Prerequisite (Dylan):** Docker Desktop installed and running. Testcontainers needs it.

## Review Focus

1. **Item on a tile boundary:** the same item appears in two tiles and must be fetched and stored once. Owned by Task 4, test `discoverDeduplicatesAcrossTiles`.
2. **Upstream failure mid-run (429 that never clears, or a timeout):** the run is marked `FAILED` with the error message, raw rows already written are kept, and a re-run completes without duplicates. Owned by Task 6, test `failedRunIsRecordedAndRerunRecovers`.
3. **Deleted or redirected item:** the entity API answers with `missing` or a redirect, which is skipped and counted, not a crash. Owned by Task 4, test `fetchSkipsMissingEntities`.
4. **Item with no English label, or several coordinates:** use any available label as a fallback, otherwise reject with a reason. For coordinates, prefer the claim ranked `preferred`, otherwise the first `normal` one. Owned by Task 5, tests `fallsBackToAnyLabel` and `prefersPreferredRankCoordinate`.
5. **Non-ASCII text** (Lushootseed place names now, Japanese later): it must round-trip through raw JSONB and staging intact. Owned by Task 5, test `preservesNonAsciiLabels`.

---

### Task 1: Repo skeleton, local Postgres, and a booting pipeline app

**Files:**
- Create:
  - `settings.gradle.kts`, `build.gradle.kts` (root)
  - `gradle/` wrapper files, `gradlew`, `gradlew.bat`
  - `.gitignore`, `.gitattributes` (force LF for `gradlew`)
  - `docker-compose.yml` (Postgres 17, db `curiosity`, port 5432, credentials from `.env`)
  - `.env.example`
  - `pipeline/build.gradle.kts`
  - `pipeline/src/main/java/com/curiosityengine/pipeline/PipelineApplication.java`
  - `pipeline/src/main/resources/application.yml`
  - `README.md` (prerequisites, `docker compose up -d`, `./gradlew build`)
  - `docs/adr/0001-postgres-and-java-pipeline.md` (approach A, with trade-offs copied from the spec)
- Test:
  - `pipeline/src/test/java/com/curiosityengine/pipeline/PipelineApplicationIT.java`
  - `pipeline/src/test/java/com/curiosityengine/pipeline/support/PostgresTestBase.java`

**Interfaces:**
- Produces:
  - Package root `com.curiosityengine.pipeline`.
  - `PostgresTestBase`: an abstract class that starts one shared `postgres:17` Testcontainer, registered with `@ServiceConnection`. All integration tests extend it.
  - Property `curiosity.cli.enabled` (default `true`; tests set it to `false`).

- [ ] **Step 1: Generate the Gradle wrapper.** Download the latest Gradle 9.x distribution into `$CLAUDE_JOB_DIR/tmp`, not the repo, and run `gradle wrapper --gradle-version <that version>` from the repo root. Commit only the wrapper files.
- [ ] **Step 2: Write the build files.**
  - Root: Java 25 toolchain for all subprojects.
  - `pipeline`: Spring Boot 4.2 plugin. Dependencies: JDBC starter, Flyway starter + `flyway-database-postgresql`, PostgreSQL driver, Jackson.
  - Test dependencies: Spring Boot test, Boot Testcontainers support, Testcontainers PostgreSQL.
  - Confirm the exact Boot 4.2 artifact names with Context7 before writing them, because Boot 4 split its starters into modules.
- [ ] **Step 3: Write the failing test.** `PipelineApplicationIT.contextLoadsAndFlywayRuns`: the context starts against the container, and `select count(*) from flyway_schema_history` succeeds.
- [ ] **Step 4: Run it.** `./gradlew :pipeline:test --tests '*PipelineApplicationIT'`. Expected: FAIL, because there's no application class or migration yet.
- [ ] **Step 5: Implement.**
  - Add `PipelineApplication`, plus `application.yml` that reads datasource settings from env vars with local defaults.
  - Add `pipeline/src/main/resources/db/migration/V1__create_schemas.sql` that runs `create schema raw; create schema staging; create schema ops;`.
- [ ] **Step 6: Run the test again.** Same command. Expected: PASS.
- [ ] **Step 7: Commit.** Commit `feat: repo skeleton with booting pipeline module`.

### Task 2: Run log (`ops.pipeline_runs`)

**Files:**
- Create:
  - `pipeline/src/main/resources/db/migration/V2__pipeline_runs.sql`
  - `.../pipeline/run/PipelineRun.java` (record)
  - `.../pipeline/run/RunStatus.java` (enum `RUNNING, SUCCEEDED, FAILED`)
  - `.../pipeline/run/PipelineRunRepository.java`
- Test: `.../pipeline/run/PipelineRunRepositoryIT.java`

**Interfaces:**
- Produces:
  - Table `ops.pipeline_runs(id bigserial pk, job_name text not null, region_code text not null, status text not null, started_at timestamptz not null, finished_at timestamptz, raw_inserted int, staged_upserted int, rejected int, skipped int, error_message text)`.
  - `RunCounts(int rawInserted, int stagedUpserted, int rejected, int skipped)` record.
  - `long PipelineRunRepository.start(String jobName, String regionCode)` returns the run id.
  - `void succeed(long runId, RunCounts counts)`.
  - `void fail(long runId, RunCounts countsSoFar, String errorMessage)` truncates the message to 2000 characters.
  - `Optional<PipelineRun> find(long runId)`.

- [ ] **Step 1: Write the failing tests.**
  - `startCreatesRunningRun`: status is `RUNNING` and `finished_at` is null.
  - `succeedRecordsCountsAndFinishTime`
  - `failRecordsTruncatedError`: a 5000-character message is stored as 2000 characters, with status `FAILED`.
- [ ] **Step 2: Run them.** `./gradlew :pipeline:test --tests '*PipelineRunRepositoryIT'`. Expected: FAIL.
- [ ] **Step 3: Implement** the migration and the repository using `JdbcClient`.
- [ ] **Step 4: Run them again.** Expected: PASS.
- [ ] **Step 5: Commit.** Commit `feat: pipeline run log`.

### Task 3: Region config and tiling

**Files:**
- Create:
  - `.../pipeline/region/Region.java`
  - `.../pipeline/region/BoundingBox.java`
  - `.../pipeline/region/RegionProperties.java` (`@ConfigurationProperties("curiosity")`)
  - `.../pipeline/region/RegionCatalog.java`
- Modify: `application.yml` (add the `puget-sound` region)
- Test: `.../pipeline/region/BoundingBoxTest.java`, `RegionCatalogTest.java`

**Interfaces:**
- Produces:
  - `record BoundingBox(double south, double west, double north, double east)`. The constructor validates `-90 ≤ south < north ≤ 90` and `-180 ≤ west < east ≤ 180`, otherwise it throws `IllegalArgumentException`.
  - `List<BoundingBox> BoundingBox.tiles(double tileDegrees)` covers the box completely, with edge tiles clipped to the box.
  - `record Region(String code, String displayName, BoundingBox bounds, double tileDegrees)`.
  - `Region RegionCatalog.get(String code)` throws `IllegalArgumentException` listing the known codes when `code` is unknown.
- Config values:
  - `curiosity.regions.puget-sound`: displayName `Puget Sound, WA`; bounds south 46.90, west -123.30, north 48.45, east -121.80; tileDegrees 0.25.
  - Tile size is tunable. If WDQS times out, shrink it.

- [ ] **Step 1: Write the failing tests.**
  - `tilesCoverBoxExactly`: a 1.0°×0.5° box at 0.25 produces 8 tiles, whose union equals the box and which don't overlap.
  - `tilesClipAtEdges`: a 0.3° box produces 2 tiles per axis, the last one 0.05° wide.
  - `rejectsInvertedBox`
  - `unknownRegionListsKnownCodes`
- [ ] **Step 2: Run them.** `./gradlew :pipeline:test --tests '*region*'`. Expected: FAIL.
- [ ] **Step 3: Implement.** Generate tiles with integer step counts, not by accumulating floating-point additions, to avoid floating-point drift.
- [ ] **Step 4: Run them again.** Expected: PASS.
- [ ] **Step 5: Commit.** Commit `feat: region config and tiling`.

### Task 4: Wikidata client (finding item IDs, fetching item data, politeness)

**Files:**
- Create:
  - `.../pipeline/wikidata/WikidataClient.java`
  - `.../pipeline/wikidata/HttpFetcher.java` (shared delay, retry, User-Agent)
  - `.../pipeline/wikidata/WikidataProperties.java`
  - `.../pipeline/wikidata/FetchedEntity.java`
  - `.../pipeline/wikidata/FetchResult.java`
  - `.../pipeline/wikidata/UpstreamException.java`
- Test:
  - `.../pipeline/wikidata/WikidataClientTest.java`
  - `.../pipeline/wikidata/HttpFetcherTest.java`
  - `.../pipeline/wikidata/FakeWikidataServer.java` (JDK `HttpServer` test helper)
  - `src/test/resources/wikidata/*.json` fixtures

**Interfaces:**
- Consumes: `BoundingBox` (Task 3).
- Produces:
  - `record FetchedEntity(String qid, String sourceUrl, String json, Instant fetchedAt)`. `json` holds the single entity's JSON object, unmodified.
  - `Set<String> WikidataClient.discoverQids(List<BoundingBox> tiles)` returns QIDs across all tiles, deduplicated and in sorted order.
  - `FetchResult WikidataClient.fetchBatch(List<String> qids)` makes exactly one `wbgetentities` call. It accepts 1-50 QIDs and throws `IllegalArgumentException` outside that range. `record FetchResult(List<FetchedEntity> entities, List<String> skippedQids)`.
  - `int WikidataClient.MAX_BATCH = 50`. Splitting the QIDs into batches is the job's responsibility (Task 6), so each batch is saved before the next is fetched.
  - `String HttpFetcher.get(URI uri)` throws `UpstreamException` (unchecked) after retries are exhausted or on any other non-2xx response.
- Config:
  - `curiosity.wikidata.sparql-url` (default `https://query.wikidata.org/sparql`)
  - `curiosity.wikidata.api-url` (default `https://www.wikidata.org/w/api.php`)
  - `curiosity.http.min-delay-ms` (default 1000, tests 0)
  - `curiosity.http.max-attempts` (3)
  - `curiosity.http.user-agent`
- SPARQL per tile, requesting JSON results:
  ```sparql
  SELECT DISTINCT ?item WHERE {
    SERVICE wikibase:box {
      ?item wdt:P625 ?coord .
      bd:serviceParam wikibase:cornerSouthWest "Point(<west> <south>)"^^geo:wktLiteral .
      bd:serviceParam wikibase:cornerNorthEast "Point(<east> <north>)"^^geo:wktLiteral .
    }
  }
  ```

- [ ] **Step 1: Write the failing tests.**
  - `HttpFetcherTest`:
    - `sendsUserAgent`
    - `retriesOn429HonoringRetryAfter`: the fake returns 429 with `Retry-After: 0`, then 200. Exactly 2 requests are made.
    - `throwsAfterMaxAttempts`: 3 times 503 throws `UpstreamException`.
    - `throwsImmediatelyOn404`: exactly 1 request is made.
  - `WikidataClientTest`:
    - `discoverDeduplicatesAcrossTiles`: two tiles both return Q1; the result is `[Q1, Q2]`.
    - `fetchBatchRejectsOver50`: 51 QIDs throw `IllegalArgumentException` and make no request.
    - `fetchSkipsMissingEntities`: a fixture where Q999 has `"missing": ""` and Q5 redirects to Q6. Only real entities are returned, and the skipped list contains Q999 and Q5.
- [ ] **Step 2: Run them.** `./gradlew :pipeline:test --tests '*wikidata*'`. Expected: FAIL.
- [ ] **Step 3: Implement.**
  - Use JDK `HttpClient` with a 60 s request timeout.
  - The delay is enforced in `HttpFetcher` by tracking the last request time.
  - A redirect shows up when the returned entity's `id` doesn't match the requested QID.
- [ ] **Step 4: Run them again.** Expected: PASS.
- [ ] **Step 5: Commit.** Commit `feat: polite wikidata client`.

### Task 5: Raw store and staging parser

**Files:**
- Create:
  - `pipeline/src/main/resources/db/migration/V3__raw_and_staging.sql`
  - `.../pipeline/raw/RawEntityRepository.java`
  - `.../pipeline/staging/StagedPlace.java`
  - `.../pipeline/staging/ParseResult.java` (sealed: `Parsed(StagedPlace)` | `Rejected(String qid, String reason)`)
  - `.../pipeline/staging/WikidataPlaceParser.java`
  - `.../pipeline/staging/StagedPlaceRepository.java`
- Test:
  - `WikidataPlaceParserTest.java` (pure unit test with JSON fixtures)
  - `RawEntityRepositoryIT.java`
  - `StagedPlaceRepositoryIT.java`

**Interfaces:**
- Consumes: `FetchedEntity` (Task 4), run id (Task 2).
- Tables:
  - `raw.wikidata_entity(id bigserial pk, qid text not null, region_code text not null, payload jsonb not null, payload_sha256 text not null, source_url text not null, license text not null default 'CC0-1.0', fetched_at timestamptz not null, run_id bigint not null references ops.pipeline_runs, unique(qid, payload_sha256))`. Append-only: a changed upstream item adds a new row, and history is kept.
  - `staging.place(qid text pk, region_code text not null, label text not null, label_lang text not null, description text, latitude double precision not null, longitude double precision not null, instance_of text[] not null, wikipedia_en_title text, osm_relation_id text, source_run_id bigint not null, updated_at timestamptz not null)`.
  - `ops.rejected_record(run_id bigint references ops.pipeline_runs, qid text, reason text, primary key(run_id, qid))`.
- Produces:
  - `boolean RawEntityRepository.insertIfNew(FetchedEntity e, String regionCode, long runId)` uses `on conflict do nothing` and returns true if a row was inserted.
  - `ParseResult WikidataPlaceParser.parse(String entityJson)`.
  - `record StagedPlace(String qid, String label, String labelLang, String description, double latitude, double longitude, List<String> instanceOf, String wikipediaEnTitle, String osmRelationId)`. The nullable fields are `description`, `wikipediaEnTitle`, `osmRelationId`.
  - `boolean StagedPlaceRepository.upsert(StagedPlace p, String regionCode, long runId)` returns true only when the row is new or changed. Compare all columns except `source_run_id` and `updated_at`, using `on conflict (qid) do update ... where (columns) is distinct from (excluded columns)`.
  - `void StagedPlaceRepository.recordRejection(long runId, String qid, String reason)`.
- Parser rules:
  - Label: `en`, otherwise `mul`, otherwise the first available language. None at all → `Rejected("no label")`.
  - Coordinates: P625 claims. Use `preferred` rank, otherwise the first `normal` one, and ignore `deprecated`. None → `Rejected("no coordinates")`.
  - `instanceOf`: P31 target QIDs.
  - Wikipedia title: `sitelinks.enwiki.title`.
  - OSM relation: P402.

- [ ] **Step 1: Write the failing tests.**
  - Parser:
    - `parsesCompletePlace`: a real-shaped Space Needle fixture (Q215380), checking label, coordinates rounded to 4 decimals, enwiki title, and that P31 is non-empty.
    - `fallsBackToAnyLabel`
    - `rejectsWithoutLabel`
    - `rejectsWithoutCoordinates`
    - `prefersPreferredRankCoordinate`
    - `ignoresDeprecatedCoordinate`
    - `preservesNonAsciiLabels`: the label `dᶻidᶻəlal̓ič` round-trips unchanged.
  - Repositories:
    - `insertIfNewIsIdempotent`: the same payload twice gives `true` then `false`, and 1 row.
    - `changedPayloadAddsRow`: 2 rows.
    - `nonAsciiSurvivesJsonb`
    - `upsertReportsOnlyRealChanges`: insert gives true, identical data gives false, a changed label gives true.
- [ ] **Step 2: Run them.** `./gradlew :pipeline:test --tests '*raw*' --tests '*staging*'`. Expected: FAIL.
- [ ] **Step 3: Implement** the migration, the parser (Jackson `JsonNode`), and the repositories. Compute the sha256 over the exact `json` string.
- [ ] **Step 4: Run them again.** Expected: PASS.
- [ ] **Step 5: Commit.** Commit `feat: raw store and staging parser`.

### Task 6: Ingest job, CLI entry point, and the end-to-end idempotency proof

**Files:**
- Create:
  - `.../pipeline/ingest/IngestRegionJob.java`
  - `.../pipeline/ingest/IngestCommand.java` (`ApplicationRunner`, `@ConditionalOnProperty(curiosity.cli.enabled)`)
- Modify: `README.md` (how to run an ingest, with a sample query of the results)
- Test: `.../pipeline/ingest/IngestRegionJobIT.java` (Testcontainers + `FakeWikidataServer` serving fixtures)

**Interfaces:**
- Consumes: everything above.
- Produces:
  - `RunCounts IngestRegionJob.run(String regionCode)` returns the final counts and rethrows after recording a failure.
  - CLI: `./gradlew :pipeline:bootRun --args="ingest --region=puget-sound"`. Exit code 0 on success, 1 on failure, 2 on bad arguments.

Flow:
1. `start`
2. Tiles → `discoverQids`
3. Split the QIDs into batches of `MAX_BATCH`. For each batch, run `fetchBatch`, then for each entity `insertIfNew`, then `parse`, then `upsert` or `recordRejection`
4. `succeed`

Any exception calls `fail` with the counts so far. Each raw insert commits on its own, so a failure keeps earlier work.

- [ ] **Step 1: Write the failing tests.**
  - `processesInBatchesOf50`: the fake serves 120 QIDs and receives exactly 3 entity requests.
  - `firstRunLoadsRawAndStaging`: the fake serves 3 places, 1 with no coordinates, and 1 missing QID. Expected: raw 3, staged 2, rejected 1, skipped 1, run `SUCCEEDED`.
  - `secondRunIsIdempotent`: run twice. The second run reports `rawInserted = 0` and `stagedUpserted = 0`, and the table row counts are unchanged.
  - `failedRunIsRecordedAndRerunRecovers`: the fake returns 503 forever for the second entity batch. The run is `FAILED` with an error message and the first batch's raw rows are kept. After fixing the fake, a re-run succeeds and there are no duplicate raw rows.
  - `cliRejectsUnknownRegion`: exit code 2, with a message listing the known regions.
- [ ] **Step 2: Run them.** `./gradlew :pipeline:test --tests '*IngestRegionJobIT'`. Expected: FAIL.
- [ ] **Step 3: Implement** the job and the command.
- [ ] **Step 4: Run them again,** then the full build: `./gradlew build`. Expected: PASS, with no test skipped.
- [ ] **Step 5: Live smoke run (manual, Dylan present).**
  - Set `curiosity.http.user-agent` locally, then run the CLI against real Wikidata for `puget-sound`.
  - Expected: run `SUCCEEDED`. Staging holds several thousand places. Spot-check that the Space Needle, Snoqualmie Falls and Pike Place Market are present.
  - Record the counts and duration in the README.
- [ ] **Step 6: Commit.** Commit `feat: region ingest job with idempotent re-runs`.
