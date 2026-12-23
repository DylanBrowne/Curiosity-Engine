# M2 — Curated Graph Implementation Plan

> **Status:** Done, merged to `main` on 2026-12-22. This is the plan as it was approved, so its steps stay unticked.
> Where it differs from the spec or the code, those are right.

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make ingest incremental, add retirement and one-hop neighbors, and build a promoted-only-if-checks-pass graph (`curated.item` + `curated.edge`) with PostGIS "nearby" edges.

**Architecture:**
- `ingest` keeps its single run row. Its flow becomes: discover (QID → revision) → fetch only changed QIDs → re-derive staging from the latest raw payload of *every* discovered QID → mark seen → neighbor step → retire.
- A new global `build-graph` job rebuilds `curated` in one REPEATABLE READ transaction, runs the quality checks inside it, commits only if the blocking checks pass, and records the check results afterwards.
- One CLI dispatcher routes both commands.

**Tech Stack:** As M1 (Java 25, Spring Boot 4.2, `JdbcClient`, Flyway, Jackson, JUnit 5, AssertJ, Testcontainers), plus the PostGIS extension through plain SQL. Transactions use Spring's `TransactionTemplate`, which `spring-boot-starter-jdbc` already provides.

**Spec:** `docs/superpowers/specs/2026-12-20-m2-curated-graph-design.md` · **ADR:** `docs/adr/0002-curated-graph-postgis-and-transactional-build.md`

Paths below abbreviate `pipeline/src/main/java/com/curiosityengine/pipeline/` as `main/…`, `pipeline/src/test/java/com/curiosityengine/pipeline/` as `test/…`, and `pipeline/src/main/resources/db/migration/` as `db/…`.

## Global Constraints

- **Dependencies:** no new Java dependencies. PostGIS is used only through SQL in `JdbcClient`: no Hibernate Spatial, no JTS.
- **Image:** `postgis/postgis:17-3.5-alpine`, or the current alpine tag on Postgres 17 after verifying it exists. It must stay alpine so the existing local volume doesn't hit collation drift.
- **Unchanged from M1:**
  - descriptive `User-Agent`;
  - a minimum delay of 1000 ms between requests by default;
  - retry on 429/503 honoring `Retry-After`, with at most 3 attempts;
  - every raw row records its source URL, fetch time, run ID, and license `CC0-1.0`.
- **Migrations:** never edit an applied migration (V1–V4). The new ones in order are V5 (PostGIS), V6 (incremental columns), V7 (place links), V8 (retirement), V9 (topics), V10 (curated), V11 (quality results).
- **Idempotency:** a re-run with unchanged upstream data makes 0 entity calls and inserts 0 raw rows. Staging row counts stay the same.
- **Shared test DB:** each ingest IT uses its own region code and its own QID range. The build-graph ITs clear `curated` and staging in `@BeforeEach`, because the build is global.
- **Commands:** run from the repo root, e.g. `./gradlew :pipeline:test --tests '*IngestRegionJobIT'`. Finish each task with `./gradlew clean build`, which must be green.
- **Commits:** one commit per task on `main`, which Dylan pre-approved. Never push without asking.

## Review Focus

1. **Empty discovery** (bad bounds, or an empty 200 response): the run fails and retires nothing. Owned by Task 5: `emptyDiscoveryFailsWithoutRetiring`.
2. **An item that links to itself** (for example P361 "part of" itself): the link is ignored, so the curated self-edge CHECK can't fail the whole build. Owned by Task 4: `ignoresSelfLinks`.
3. **Legacy raw rows without `lastrevid`** (M1 runs 1–2): they count as "unknown revision", so the item is fetched. When choosing the payload to re-derive from, rows with a revision are preferred. Owned by Task 4: `latestPayloadPrefersHighestRevision`. Task 3's `needsFetch` table covers the fetch side.
4. **Query Service lag** (the discovered revision is lower than the stored one): nothing is fetched and nothing errors. Owned by Task 3: the `needsFetch` table row `(5, 7) → false`.
5. **A link target that is a place in another region:** it is staged and curated as a topic with no geography. Owned by Task 8: `outOfRegionPlaceTargetBecomesTopic`.

---

### Task 1: PostGIS

**Files:**
- Modify: `docker-compose.yml`, `test/support/PostgresTestBase.java`, `README.md` (one line: re-run `docker compose up -d` after pulling)
- Create: `db/V5__postgis.sql`
- Test: `test/PipelineApplicationIT.java`

**Interfaces:**
- Produces: the `postgis` extension in every database, and `PostgresTestBase.POSTGRES` running the PostGIS image as a substitute for `postgres`.

- [ ] **Step 1:** Verify the alpine PostGIS tag for Postgres 17 on Docker Hub, and use the newest `17-3.x-alpine` that exists.
- [ ] **Step 2: Failing test.** `PipelineApplicationIT.postgisIsAvailable`: `select postgis_version()` returns a non-blank string.
- [ ] **Step 3: Run it.** Expected: FAIL, because the function doesn't exist.
- [ ] **Step 4: Implement.**
  - Switch the compose image.
  - In the test base: `new PostgreSQLContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres"))`.
  - Add `V5__postgis.sql` with `create extension if not exists postgis;`.
- [ ] **Step 5: Run it.** PASS, then `./gradlew clean build` is green.
- [ ] **Step 6: Commit** `feat(m2): PostGIS image and extension`.

### Task 2: CLI dispatcher

**Files:**
- Create: `main/cli/PipelineCommand.java`
- Delete: `main/ingest/IngestCommand.java`
- Test: `test/cli/PipelineCommandIT.java` (the CLI tests move here from `IngestRegionJobIT`)

**Interfaces:**
- Produces: `PipelineCommand implements ApplicationRunner, ExitCodeGenerator`, gated by `curiosity.cli.enabled`, with exit codes `OK = 0`, `RUN_FAILED = 1`, `BAD_ARGUMENTS = 2`.
  - It routes on the single non-option argument. This task handles only `ingest --region=<code>`; Task 9 adds `build-graph`.
  - Usage text: `Usage: ingest --region=<code> | build-graph [--accept-drop]`.
  - A package-private constructor takes a `PrintStream err` for tests, as `IngestCommand` does now.

- [ ] **Step 1: Move the tests.** `cliRejectsUnknownRegion` and `cliRequiresIngestCommandAndRegion` move to `PipelineCommandIT`, targeting `PipelineCommand`. Add `unknownCommandIsBadArguments` (`foo` exits 2 and prints the usage text).
- [ ] **Step 2: Run them.** Expected: FAIL to compile.
- [ ] **Step 3: Implement.** `PipelineCommand` takes over `IngestCommand`'s behavior. Delete `IngestCommand`.
- [ ] **Step 4: Run.** PASS, and the full build is green.
- [ ] **Step 5: Commit** `refactor(m2): single CLI dispatcher`.

### Task 3: Incremental fetch by revision

**Files:**
- Create: `db/V6__incremental_ingest.sql`
- Modify:
  - `main/wikidata/WikidataClient.java`
  - `main/raw/RawEntityRepository.java`
  - `main/run/RunCounts.java`, `main/run/PipelineRunRepository.java`, `main/run/PipelineRun.java` (javadoc: `regionCode` may be null)
  - `main/ingest/IngestRegionJob.java`
  - `test/resources/wikidata/sparql-tile-*.json` (add `rev` bindings)
- Test: `WikidataClientTest`, `RawEntityRepositoryIT`, `PipelineRunRepositoryIT`, `IngestRegionJobTest`, `IngestRegionJobIT`

**Interfaces:**
- Produces:
  - V6:
    - `raw.wikidata_entity.lastrevid bigint generated always as ((payload->>'lastrevid')::bigint) stored`, plus index `(qid, lastrevid)`;
    - `raw.wikidata_entity.region_code` drops `not null`;
    - `ops.pipeline_runs` gains `fetched int`, `retired int` and `topics_staged int`, and `region_code` drops `not null`.
  - `RunCounts(int discovered, int fetched, int rawInserted, int stagedUpserted, int rejected, int skipped, int retired, int topicsStaged)`, with `ZERO`. `retired` and `topicsStaged` stay 0 until Tasks 5 and 7. Update every existing constructor call.
  - `SortedMap<String, Long> WikidataClient.discover(List<BoundingBox> tiles)` replaces `discoverQids`.
    - Keys are QIDs in the existing numeric order. The value is the revision, or `null` when the Query Service gave none.
    - A QID with several rows keeps the max revision.
    - It still throws before returning if any tile fails.
  - Tile query: `SELECT DISTINCT ?item ?rev WHERE { SERVICE wikibase:box { … } OPTIONAL { ?item schema:version ?rev } }`.
  - `Map<String, Long> RawEntityRepository.latestRevisions(Collection<String> qids)`: the max non-null `lastrevid` per QID, with QIDs that have none left out. The lookup is `qid = any(:qids)`, never by region.
  - `RawEntityRepository.insertIfNew(FetchedEntity, String regionCode, long runId)`: `regionCode` may now be null.
  - `static boolean IngestRegionJob.needsFetch(Long discoveredRevision, Long storedRevision)`: true if either is null or discovered > stored.

- [ ] **Step 1: Failing tests.**
  - `IngestRegionJobTest.needsFetch`, parameterized, `(discovered, stored) → expected`:
    - `(null, 5) → true`
    - `(5, null) → true`
    - `(7, 5) → true`
    - `(5, 5) → false`
    - `(5, 7) → false` (Query Service lag)
  - `WikidataClientTest.discoverReturnsRevisions`: fixtures with `rev` give `{Q1=…, Q2=…}`.
  - `WikidataClientTest.discoverKeepsMaxRevisionForRepeatedItem`.
  - `WikidataClientTest.discoverTreatsMissingRevisionAsNull`.
  - `RawEntityRepositoryIT.latestRevisionsReturnsMaxPerQid`: two rows with lastrevid 3 and 9 give 9. A row without lastrevid is left out.
  - `IngestRegionJobIT.rerunWithUnchangedRevisionsMakesNoEntityCalls`: run 1, then run 2 with the same revisions. Run 2 makes 0 requests to `/w/api.php` and its counts have `fetched = 0`.
  - `IngestRegionJobIT.changedRevisionIsRefetched`: only the QID whose revision went up is requested in run 2.
  - The IT helpers `sparql(...)` and `place(...)` gain a revision parameter: a `rev` binding and `"lastrevid"` in the entity.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.**
  - Write the migration and update the counts mapping.
  - Implement `discover` and `latestRevisions`.
  - In the job: discover, then `latestRevisions(discovered.keySet())`, then filter with `needsFetch`, then fetch in batches of 50. Count `fetched`.
- [ ] **Step 4: Run.** PASS, and the full build is green. The existing M1 ingest tests still pass: QIDs without a revision are always fetched.
- [ ] **Step 5: Commit** `feat(m2): incremental fetch by revision`.

### Task 4: Place links and re-deriving staging from raw

**Files:**
- Create:
  - `db/V7__place_links.sql`
  - `main/staging/PlaceLink.java`
  - `main/staging/LinkProperties.java`
- Modify:
  - `main/staging/StagedPlace.java`, `main/staging/WikidataPlaceParser.java`, `main/staging/StagedPlaceRepository.java`
  - `main/raw/RawEntityRepository.java`
  - `main/region/BoundingBox.java`
  - `main/ingest/IngestRegionJob.java`
- Test: `WikidataPlaceParserTest`, `BoundingBoxTest`, `StagedPlaceRepositoryIT`, `RawEntityRepositoryIT`, `IngestRegionJobIT`

**Interfaces:**
- Produces:
  - V7: `staging.place_link(src_qid text references staging.place(qid) on delete cascade, property text not null, dst_qid text not null, primary key (src_qid, property, dst_qid))`, plus an index on `dst_qid`.
  - `record PlaceLink(String property, String targetQid)`.
  - `final class LinkProperties`: `static final Map<String, String> EDGE_TYPES`, insertion-ordered, property → edge type:
    - P84 → architect
    - P149 → architectural_style
    - P138 → named_after
    - P361 → part_of
    - P547 → commemorates
    - P921 → main_subject
    - P170 → creator
    - P136 → genre
  - `StagedPlace` gains a final component `List<PlaceLink> links`, copied defensively.
  - The parser fills `links` for `EDGE_TYPES` keys with the truthy rule: preferred-rank `value` snaks if any exist, else normal-rank. It ignores deprecated ranks, `somevalue`/`novalue`, and self-links, and dedupes.
  - `boolean StagedPlaceRepository.upsert(StagedPlace, String regionCode, long runId)` also replaces the place's links: it deletes those not in the new set and inserts the new ones with `on conflict do nothing`. It returns true if the place row **or** its links changed.
  - `boolean StagedPlaceRepository.delete(String qid)`: links go via cascade.
  - `Map<String, String> RawEntityRepository.latestPayloads(Collection<String> qids)`: QID → payload JSON of the row ordered by `lastrevid desc nulls last, fetched_at desc, id desc`.
  - `boolean BoundingBox.contains(double latitude, double longitude)`: edges included.
  - Job: after fetching, re-derive every discovered QID except this run's skipped ones, in chunks of 500 via `latestPayloads`, applying the table in the spec's "Re-derive staging every run" section. The rejection reason for a parsed place outside the region box is `outside region`.

- [ ] **Step 1: Failing tests.**
  - Parser:
    - `extractsWhitelistedLinksWithTruthyRanks`: P84 has a preferred value Q1 and a normal value Q2, so the result is `[P84→Q1]`. A deprecated P149 is ignored, and P131 (not whitelisted) is ignored.
    - `ignoresSelfLinks`.
    - `ignoresSomevalueLinks`.
    - `noLinksWhenNoWhitelistedClaims`.
  - `BoundingBoxTest.containsIsInclusiveOfEdges`.
  - Repository:
    - `upsertReplacesLinks`: links {A, B}, then {B, C}, leaves exactly {B, C} and returns true.
    - `upsertWithSameLinksIsNoOp`: returns false.
    - `deleteRemovesPlaceAndLinks`.
  - `RawEntityRepositoryIT.latestPayloadPrefersHighestRevision`: a row with lastrevid 9 beats a later-fetched row with lastrevid 3 and a row with no lastrevid.
  - Job IT:
    - `unchangedItemsAreReDerivedFromRaw`: run 1, then delete a `staging.place` row by hand. Run 2 with unchanged revisions restores the row with 0 entity calls.
    - `rejectedNewRevisionDeletesStagedPlace`: run 2 serves a newer revision with no coordinates. The row is gone and `ops.rejected_record` has `no coordinates`.
    - `outsideRegionCoordinateIsRejected`: coordinate 12.0, 12.0 in the 10–11 box gives `outside region` and no staging row.
    - `skippedItemIsRemovedFromStaging`: run 2 serves the item as `missing` with a newer revision, so the row is deleted and `skipped = 1`.
    - `linksAreStaged`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement** as in the Interfaces block.
- [ ] **Step 4: Run.** PASS, and the full build is green.
- [ ] **Step 5: Commit** `feat(m2): place links and re-derive staging from raw`.

### Task 5: Retirement

**Files:**
- Create: `db/V8__retirement.sql`
- Modify: `main/staging/StagedPlaceRepository.java`, `main/ingest/IngestRegionJob.java`
- Test: `StagedPlaceRepositoryIT`, `IngestRegionJobIT`

**Interfaces:**
- Produces:
  - V8: `staging.place` gains `last_seen_run_id bigint references ops.pipeline_runs(id)` and `retired_at timestamptz`.
  - `int StagedPlaceRepository.markSeen(Collection<String> qids, long runId)`: sets `last_seen_run_id = :runId, retired_at = null` for existing rows.
  - `int StagedPlaceRepository.retireUnseen(String regionCode, long runId)`: retires rows `where region_code = :r and last_seen_run_id is distinct from :runId and retired_at is null`, and returns the count.
  - Job:
    - If discovery is empty, throw `IllegalStateException("discovery returned no items")`, which records the run as FAILED.
    - `markSeen` runs after re-derivation. `retireUnseen` runs last, right before `succeed`, and only on the success path. Count `retired`.

- [ ] **Step 1: Failing tests.**
  - `itemMissingFromDiscoveryIsRetired`: run 1 discovers {A, B}; run 2 discovers {A}. B has `retired_at` set, and run 2 has `retired = 1`.
  - `retiredItemReturnsWhenRediscovered`: run 3 discovers {A, B}, so B's `retired_at` is null again.
  - `failedRunRetiresNothing`: run 2 discovers {A} but the entity API returns 500 for A's changed revision. The run is FAILED and B is not retired.
  - `emptyDiscoveryFailsWithoutRetiring`: the run is FAILED with the error containing `discovery returned no items`, and nothing is retired.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run.** PASS, and the full build is green.
- [ ] **Step 5: Commit** `feat(m2): retire items no longer discovered`.

### Task 6: Topic parser and topic staging

**Files:**
- Create:
  - `db/V9__topics.sql`
  - `main/staging/WikidataJson.java`
  - `main/staging/StagedTopic.java`, `main/staging/TopicParseResult.java`
  - `main/staging/WikidataTopicParser.java`, `main/staging/StagedTopicRepository.java`
- Modify: `main/staging/WikidataPlaceParser.java` (use `WikidataJson`; no behavior change)
- Test: `WikidataTopicParserTest`, `StagedTopicRepositoryIT` (the `WikidataPlaceParserTest` suite stays green unchanged and proves the refactor)

**Interfaces:**
- Produces:
  - V9: `staging.topic(qid text primary key, label text not null, label_lang text not null, description text, instance_of text[] not null, wikipedia_en_title text, source_run_id bigint not null references ops.pipeline_runs(id), updated_at timestamptz not null default now())`.
  - `final class WikidataJson`, package-private static helpers moved from the place parser: `pickByLanguage`, `bestStatement`, `itemIds`, `truthyItemIds`, `textOrNull`.
  - `record StagedTopic(String qid, String label, String labelLang, String description, List<String> instanceOf, String wikipediaEnTitle)`.
  - `sealed interface TopicParseResult { record Parsed(StagedTopic topic); record Rejected(String qid, String reason); }`.
  - `TopicParseResult WikidataTopicParser.parse(String entityJson)` uses the same label, description, P31 and enwiki rules as places. It needs no coordinates. A missing label gives the rejection `no label`.
  - `boolean StagedTopicRepository.upsert(StagedTopic, long runId)` uses the same no-op-when-unchanged rule as places. Also `boolean delete(String qid)`.

- [ ] **Step 1: Failing tests.**
  - Parser:
    - `parsesTopicWithoutCoordinates`: John Graham Jr. style fixture, with label, description and P31 = Q5.
    - `rejectsTopicWithoutLabel`.
    - `fallsBackToAnyLabel`.
    - `preservesNonAsciiLabels`.
  - Repository:
    - `upsertIsNoOpWhenUnchanged`.
    - `upsertUpdatesChangedTopic`.
    - `deleteRemovesTopic`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** Extract `WikidataJson` first, run `WikidataPlaceParserTest` and see it green, then add the topic classes.
- [ ] **Step 4: Run.** PASS, and the full build is green.
- [ ] **Step 5: Commit** `feat(m2): topic parser and staging.topic`.

### Task 7: Neighbor ingest step

**Files:**
- Create:
  - `main/ingest/RawFetcher.java` (extracted from the job)
  - `main/ingest/NeighborIngestStep.java`, `main/ingest/NeighborResult.java`
- Modify:
  - `main/wikidata/WikidataClient.java`
  - `main/staging/StagedPlaceRepository.java`
  - `main/ingest/IngestRegionJob.java`
- Test: `WikidataClientTest`, `test/ingest/NeighborIngestIT.java`, `IngestRegionJobIT` (still green)

**Interfaces:**
- Consumes: `needsFetch`, `latestRevisions`, `latestPayloads`, `insertIfNew` (Task 3–4), `WikidataTopicParser`, `StagedTopicRepository` (Task 6).
- Produces:
  - `public static final int WikidataClient.MAX_REVISION_BATCH = 200`.
  - `Map<String, Long> WikidataClient.fetchRevisions(Collection<String> qids)`: one SPARQL GET per 200 QIDs, `SELECT ?item ?rev WHERE { VALUES ?item { wd:Q1 … } ?item schema:version ?rev }`. QIDs the service doesn't return are absent from the map.
  - `record FetchOutcome(int fetched, int rawInserted, Set<String> skipped)`, and `FetchOutcome RawFetcher.fetchAndStore(List<String> qids, String regionCode, long runId)`:
    - it batches by 50;
    - `regionCode` is null for neighbors.
    - The place path in `IngestRegionJob` switches to it.
  - `SortedSet<String> StagedPlaceRepository.neighborTargets(String regionCode, long runId)`: distinct `dst_qid` of links from places in the region with `last_seen_run_id = :runId`, minus QIDs present in `staging.place` with `retired_at is null`.
  - `record NeighborResult(int fetched, int rawInserted, int topicsStaged, int rejected, int skipped)`, and `NeighborResult NeighborIngestStep.run(String regionCode, long runId)`:
    1. targets;
    2. `fetchRevisions`, then `latestRevisions`, then `needsFetch`;
    3. `fetchAndStore`;
    4. re-derive `staging.topic` for **all** targets from `latestPayloads`. A skipped or label-less target has its topic row deleted; a label-less one is also recorded in `ops.rejected_record`.
  - The job calls the step after `markSeen` and before `retireUnseen`, and adds its numbers to the counter. `fetched`, `rawInserted`, `rejected` and `skipped` are totals across places and neighbors; `topicsStaged` comes from the step.
  - Fake server: the `/sparql` handler tells the two query kinds apart by whether the query contains `VALUES`.

- [ ] **Step 1: Failing tests.**
  - `WikidataClientTest.fetchRevisionsParsesVersions`.
  - `WikidataClientTest.fetchRevisionsBatchesBy200`: 450 QIDs make 3 requests.
  - `NeighborIngestIT.architectIsFetchedAndStagedAsTopic`: a place with P84 → Q9001 gives a `staging.topic` row for Q9001 and a raw row with null region, and `topicsStaged = 1`.
  - `NeighborIngestIT.linkTargetThatIsACurrentPlaceIsNotFetchedAsTopic`: place A has P361 → place B, both discovered. B isn't requested as a neighbor and has no topic row.
  - `NeighborIngestIT.unchangedNeighborIsNotRefetched`: run 2 makes 0 entity calls in total.
  - `NeighborIngestIT.missingNeighborRemovesTopic`: the target's revision goes up and the entity is served as missing, so the topic row is deleted.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** Extract `RawFetcher` first with the existing ITs green, then add the step.
- [ ] **Step 4: Run.** PASS, and the full build is green.
- [ ] **Step 5: Commit** `feat(m2): one-hop neighbor ingest`.

### Task 8: Curated schema and graph builder

**Files:**
- Create:
  - `db/V10__curated.sql`
  - `main/graph/GraphProperties.java`, `main/graph/GraphBuilder.java`, `main/graph/GraphStats.java`
- Modify: `application.yml` (`curiosity.graph.nearby-k: 8`, `curiosity.graph.nearby-radius-m: 1500`)
- Test: `test/graph/GraphBuilderIT.java`

**Interfaces:**
- Consumes: `staging.place` (with `retired_at`), `staging.place_link`, `staging.topic`, `LinkProperties.EDGE_TYPES`.
- Produces:
  - V10: `create schema curated;`, plus `curated.item` and `curated.edge` exactly as in the spec's "Curated layer" section (constraints, GiST index on `geog`, index on `edge(dst_qid)`).
  - `@ConfigurationProperties("curiosity.graph") record GraphProperties(int nearbyK, double nearbyRadiusM)`, validated so that both are > 0.
  - `record GraphStats(int places, int topics, Map<String, Integer> edgesByType, int linksTotal, int linksUnresolved)`.
  - `GraphStats GraphBuilder.rebuild(long runId)`. It **must run inside the caller's transaction** and doesn't open one itself. Steps:
    1. delete edges, then items;
    2. insert places, then topics, then property edges, then nearby edges, all set-based `insert … select` as in the spec;
    3. return the stats.
  - `edge_type` for property edges comes from `EDGE_TYPES`, passed as two parallel arrays (`unnest(:props, :types)`) so that SQL and Java share one source.

- [ ] **Step 1: Failing tests.** All run `rebuild` inside a `TransactionTemplate`; `@BeforeEach` clears curated, `staging.place_link`, `staging.place` and `staging.topic`.
  - `buildsCurrentPlacesAndLinkedTopics`: a retired place is excluded, and a topic not linked from any current place is excluded.
  - `placeWinsOverTopicForSameQid`: a QID in both `staging.place` and `staging.topic` becomes `kind = 'place'`.
  - `outOfRegionPlaceTargetBecomesTopic`: the target exists only in `staging.topic` and gets `kind = 'topic'` with null geog.
  - `propertyEdgesMapToEdgeTypes`: P84 becomes `architect` with `property = 'P84'`.
  - `unresolvedLinksAreDroppedAndCounted`: a link to a QID with no place or topic gives no edge, and `linksUnresolved = 1`.
  - `nearbyRespectsKAndRadius`: real Seattle coordinates:
    - Space Needle 47.6205, -122.3493;
    - nine synthetic places within 300 m of it;
    - Fremont Troll 47.6510, -122.3473 (about 3.4 km away).

    The Space Needle gets exactly 8 `nearby` edges, which are its 8 closest, and none to the Troll.
  - `nearbyEdgeCarriesDistance`: Space Needle → MoPOP (47.6215, -122.3481) has `distance_m` between 100 and 200, and `property` is null.
  - `rebuildReplacesPreviousGraph`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** The nearby insert uses `LATERAL (… where ST_DWithin(b.geog, a.geog, :radius) and b.qid <> a.qid order by b.geog <-> a.geog limit :k)` and stores `ST_Distance` as `distance_m`.
- [ ] **Step 4: Run.** PASS, and the full build is green.
- [ ] **Step 5: Commit** `feat(m2): curated schema and graph builder with PostGIS nearby edges`.

### Task 9: Quality gates, the `build-graph` job, and the CLI

**Files:**
- Create:
  - `db/V11__quality_check_result.sql`
  - `main/graph/QualityCheckResult.java`, `main/graph/Severity.java`
  - `main/graph/QualityChecks.java`, `main/graph/QualityCheckRepository.java`
  - `main/graph/BuildGraphJob.java`, `main/graph/BuildResult.java`
- Modify: `main/run/PipelineRunRepository.java`, `main/cli/PipelineCommand.java`
- Test: `test/graph/QualityChecksTest.java`, `test/graph/BuildGraphJobIT.java`, `PipelineCommandIT`, `PipelineRunRepositoryIT`

**Interfaces:**
- Consumes: `GraphBuilder.rebuild` and `GraphStats` (Task 8).
- Produces:
  - V11: `ops.quality_check_result(run_id bigint references ops.pipeline_runs(id), check_name text, severity text not null check (severity in ('BLOCKING','WARNING','INFO')), passed boolean not null, detail text, primary key (run_id, check_name))`.
  - `enum Severity { BLOCKING, WARNING, INFO }` and `record QualityCheckResult(String name, Severity severity, boolean passed, String detail)`.
  - Pure functions in `QualityChecks`:
    - `static QualityCheckResult placeCountDrop(int baseline, int current, boolean acceptDrop)` passes when `baseline == 0`, or `current >= 0.8 * baseline`, or `acceptDrop`.
    - `static QualityCheckResult unresolvedLinkRatio(int unresolved, int total)` passes when `total == 0` or `unresolved <= 0.10 * total`.
  - `List<QualityCheckResult> QualityChecks.run(GraphStats stats, int baselinePlaces, boolean acceptDrop, Long latestIngestRunId)` adds:
    - `isolated_places` (WARNING);
    - `hub_topics` (WARNING): in-degree > 200, with the top offenders in the detail;
    - `summary` (INFO): always passes, and its detail carries the stats and the ingest run ID.

    It runs inside the transaction.
  - `void QualityCheckRepository.saveAll(long runId, List<QualityCheckResult>)`.
  - `PipelineRunRepository`:
    - `long start(String jobName)` (null region);
    - `void succeed(long runId)` and `void fail(long runId, String errorMessage)` (null counts);
    - `OptionalLong latestSucceededId(String jobName)`.
  - `record BuildResult(long runId, boolean promoted, List<QualityCheckResult> checks)`, and `BuildResult BuildGraphJob.run(boolean acceptDrop)`, job name `build-graph`:
    1. `TransactionTemplate` with `ISOLATION_REPEATABLE_READ`;
    2. inside it: read the baseline curated place count, then `rebuild`, then `run` checks; call `setRollbackOnly()` if any BLOCKING check failed;
    3. afterwards: `saveAll`, then `succeed`, or `fail("blocked by: <names>")`.

    An unexpected exception records FAILED, saving no results, and is rethrown.
  - CLI: `build-graph [--accept-drop]`. A promoted build exits 0, a blocked one 1, and unknown options 2.

- [ ] **Step 1: Failing tests.**
  - `QualityChecksTest`:
    - `dropPassesOnFirstBuild`;
    - `dropAtExactly80PercentPasses` (1000 → 800);
    - `dropBelow80PercentFails` (1000 → 799);
    - `acceptDropOverrides`;
    - `unresolvedRatioBoundaries` (10/100 passes, 11/100 fails, 0/0 passes).
  - `BuildGraphJobIT`, which clears staging and curated in `@BeforeEach`:
    - `firstBuildPromotesAndRecordsChecks`: curated is filled, the run is SUCCEEDED with null region, and 5 result rows exist.
    - `dropOver20PercentRollsBackAndKeepsPriorGraph`: build 1 with 10 places, then retire 3 and build 2. Curated still has 10 places, run 2 is FAILED with `place_count_drop` in the error, and run 2's result rows exist.
    - `acceptDropPromotesShrunkGraph`.
    - `unresolvedRatioOver10PercentBlocks`.
    - `warningsDoNotBlock`: one isolated place, and the build is still promoted.
  - `PipelineCommandIT`:
    - `buildGraphRejectsUnknownOption` (exit 2);
    - `blockedBuildExits1`.
  - `PipelineRunRepositoryIT.globalRunHasNullRegionAndCounts`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run.** PASS, and the full build is green.
- [ ] **Step 5: Commit** `feat(m2): build-graph job with blocking quality gates`.

### Task 10: Live verification and docs

**Files:**
- Modify:
  - `README.md` (commands, M2 description, edge counts by type from the live run);
  - `docs/superpowers/plans/2026-12-19-m1-pipeline-foundation.md` roadmap row M2 ("Items merged across sources" moves to M3);
  - ADR 0002 status set to `Accepted`.

- [ ] **Step 1:** `docker compose up -d` recreates the DB container on PostGIS, and the volume is reused: `select count(*) from staging.place` still returns 8,279 before the migrations run.
- [ ] **Step 2:** Run `ingest --region=puget-sound`. Expected: SUCCEEDED, with a one-time backfill of links and topics.
- [ ] **Step 3:** Run it again. Expected: `fetched = 0`, `raw_inserted = 0`, and run time well under M1's 3 m 29 s.
- [ ] **Step 4:** Run `build-graph`. Expected: SUCCEEDED. Then read the `summary` row in `ops.quality_check_result`.
- [ ] **Step 5: Spot checks.**
  - The Space Needle (Q5317) has `nearby` edges to Seattle Center places.
  - It has an `architect` edge to John Graham Jr., who appears as a topic.
  - Review the `hub_topics` warning and record any whitelist tuning as a follow-up for Dylan; don't change it silently.
- [ ] **Step 6:** Update the docs with the measured numbers.
- [ ] **Step 7: Commit** `docs(m2): README, roadmap, ADR 0002 accepted`.
- [ ] **Step 8:** Run code-reviewer on the M2 range, fix findings per superpowers:receiving-code-review, and ask Dylan before pushing.
