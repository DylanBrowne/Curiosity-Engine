# M2 — Curated Graph with Quality Gates: Design

- Status: Accepted — built and merged to `main` (2026-12-22); live runs done, numbers in the README. The built image tag is `postgis/postgis:17-3.7-alpine`: 3.5 was superseded by the newest existing tag, as the plan allowed.
- Date: 2026-12-20
- Builds on: `docs/superpowers/specs/2026-12-19-curiosity-engine-design.md`, M1 (raw → staging ingest)
- Decisions recorded in: `docs/adr/0002-curated-graph-postgis-and-transactional-build.md`
- Reviewed by: architect agent, 2026-12-20. Its findings are folded in; see "Changes after architect review".

## Context

M1 loads every Wikidata item with coordinates in a region into `raw.wikidata_entity` (append-only)
and `staging.place` (one cleaned row per place). For Puget Sound: 8,279 places. Every run re-fetches
every item, which takes about 3.5 minutes, and items deleted upstream are never retired (review
finding I3).

M2 turns staged places into a **connected graph**, `curated.item` + `curated.edge`, that the API
(M4) and discovery feed (M6) will query. A build is promoted only if its quality checks pass.
Ingest becomes **incremental** and **retires** items that disappeared.

## Goals

1. Incremental ingest: a re-run with no upstream changes makes zero entity-fetch calls for places.
   Neighbor targets that were deleted or redirected upstream have no stored revision, so they are
   re-checked (fetched, counted skipped) on every run.
2. Retirement: items no longer discovered stop being current. Items that get rejected or deleted
   upstream are removed from staging.
3. One-hop neighbors: the people, styles, and subjects that places link to (whitelisted properties)
   are fetched and staged as topics.
4. A curated graph of places and topics, with typed property edges plus PostGIS "nearby" edges.
5. A `build-graph` job that promotes a new graph atomically, and only if its blocking checks pass.

## Non-goals (M2)

- Merging items across sources. That moves to M3, where the second source arrives; there's nothing
  to merge yet. The roadmap row is updated. (Later, at M3 design, it moved again to M3b with OSM.)
- Multi-hop expansion, scoring, or ranking. The graph stores facts; M6 decides what to show.
- Overlapping regions. Regions must not overlap (see "Retirement"); none do today.

## Changes after architect review

| # | Finding | Change to the approved design |
|---|---|---|
| B-1 | Staging stores no claims, so the build has no source for property edges. Incremental fetch would also stop re-parsing staging. | New `staging.place_link`. **Every run re-derives staging from the latest raw payload of every discovered QID.** Only the network fetch is incremental. |
| B-2 | Quality results written inside the build transaction vanish on rollback | Checks run in the transaction; results are collected in memory and written after commit or rollback. |
| B-3 | The "geog inside region box" build check would block live builds: the parser may pick a different coordinate than the one that matched discovery | Moved to ingest: reject with reason `outside region`. |
| B-4 | Curated has no region, but topics are shared across regions | `build-graph` is **global**. `ops.pipeline_runs.region_code` becomes nullable. |
| B-5 | M1 bug: when a place's new revision is rejected, its old staging row stays current | Rejected or skipped QIDs are **deleted** from staging. `retired_at` means only "not discovered". |
| B-6 | `lastrevid` is buried in jsonb, and the raw region provenance is unreliable | Stored generated column `raw.wikidata_entity.lastrevid`. Revisions are looked up by QID set. `region_code` becomes nullable (provenance only). The planned `role` column is dropped. |
| B-7 | Neighbors aren't discovered by SPARQL, so they have no cheap revision | SPARQL `VALUES` query for `schema:version`, 200 QIDs per request. |
| B-8 | A second `ApplicationRunner` would clash with `IngestCommand`'s argument checks and exit code | One dispatcher, `PipelineCommand`, routes `ingest` and `build-graph`. |
| S-1 | FKs and NOT NULL make most planned "blocking checks" impossible to fail | Invariants become constraints. Quality checks cover what constraints can't express. |
| S-2 | P131, P1435 and P140 would be hubs, the same reason P17 was excluded | Removed from the whitelist. |
| S-3 to S-9 | Place/topic precedence, directed nearby edges, REPEATABLE READ with DELETE (not TRUNCATE), run-log fit, retirement mechanics, drop-check baseline, test isolation | Specified below. |

## Design

### 1. PostGIS

- Image `postgis/postgis:17-3.5-alpine` (verify the tag on Docker Hub at implementation time).
  Stay on **alpine**: the existing local volume was created by `postgres:17-alpine`, and a glibc
  image could mismatch text collations.
- Testcontainers: `DockerImageName.parse(<image>).asCompatibleSubstituteFor("postgres")`.
- `V5__postgis.sql`: `create extension if not exists postgis;`. This needs superuser, which the
  container user is. Worth noting for managed hosting in M7.
- Dylan's local DB: `docker compose up -d` recreates the container and reuses the volume.

### 2. Incremental ingest by revision

- **Discovery** returns `qid → revision`. The tile query adds `?item schema:version ?rev`
  *outside* the `wikibase:box` service, and keeps `DISTINCT` because items with several coordinates
  return several rows. Discovery stays all-or-nothing: it collects every tile before returning, so a
  failing tile throws before anything is written.
- **Stored revision:** `raw.wikidata_entity.lastrevid bigint generated always as
  ((payload->>'lastrevid')::bigint) stored`, indexed `(qid, lastrevid)`.
  `RawEntityRepository.latestRevisions(qids)` returns the max per QID, looked up by QID and never
  by region.
- **Fetch rule:** fetch a QID if its discovered revision is unknown, its stored revision is unknown,
  or discovered > stored. Both values are MediaWiki revision IDs. Query Service lag only delays
  noticing a change by a run.
- Run log gains `fetched` (QIDs sent to `wbgetentities`).

### 3. Re-derive staging every run

The fetch is incremental, but parsing is not. After fetching, the job reads the **latest raw
payload** (highest `lastrevid`, then newest `fetched_at`) for every discovered QID, in batches, and
re-derives staging from it. It skips QIDs the fetch reported as missing or redirected. This:

- backfills new parser output (links) for the ~8.3k places already stored,
- keeps the V3 promise that staging can be rebuilt from raw,
- is local work: about 8k jsonb reads, which should take seconds.

Per QID:

| Parse outcome | Staging effect |
|---|---|
| Parsed, coordinate inside region box | Upsert `staging.place` (no-op when unchanged), then replace the place's links |
| Parsed, coordinate outside region box | Delete place and links; record rejection `outside region` |
| Rejected (no label, no or invalid coordinates) | Delete place and links; record rejection |
| Fetch reported missing/redirected | Delete place and links; count as skipped |

**Links.** `staging.place_link(src_qid, property, dst_qid)`, PK on all three, FK `src_qid →
staging.place on delete cascade`. The parser extracts item-valued statements for whitelisted
properties with **truthy** semantics: preferred-rank values if any exist, otherwise normal-rank. This
is the rule behind SPARQL's `wdt:`, and it drops historical values. A link from an item to itself
is ignored; otherwise the curated `src <> dst` constraint would fail the whole build. Replacing links deletes those
not in the new set and inserts the new ones (`on conflict do nothing`).

**Whitelist (traversable properties):**

| Property | Edge type |
|---|---|
| P84 architect | `architect` |
| P149 architectural style | `architectural_style` |
| P138 named after | `named_after` |
| P361 part of | `part_of` |
| P547 commemorates | `commemorates` |
| P921 main subject | `main_subject` |
| P170 creator | `creator` |
| P136 genre | `genre` |

Excluded as hubs: P31 (kept as `instance_of` types), P17 country, P131 located in, P1435 heritage
designation, P140 religion. The warning-level hub check gives evidence to tune this list.

### 4. Retirement

- `staging.place` gains `last_seen_run_id bigint` and `retired_at timestamptz`.
- After re-derivation, one bulk update marks every currently staged, discovered QID as seen:
  `last_seen_run_id = :run, retired_at = null`. This un-retires reappearing items.
- **Only after the whole run succeeds**, places and neighbors included, the job retires the region's
  rows not seen in this run: `where region_code = :r and last_seen_run_id is distinct from :run and
  retired_at is null`. A failed run never retires anything.
- **Empty-discovery guard:** if discovery returns zero items, the run fails before re-derivation
  ("discovery returned no items"). An empty "successful" upstream response, or bad bounds, must not
  retire the whole region. Staging is reversible anyway, and the build's drop check is a second
  guard, but failing loudly is the clearer signal.
- Run log gains `retired`.
- Retired rows stay in staging (latest valid data, just out of scope) and are excluded from curated.
  Rejected ones are deleted because their latest revision is invalid.
- Regions must not overlap: the last run to see a place owns its `region_code`.

### 5. Neighbor ingest (same `ingest` run, separate class)

Order inside `ingest`: discover → fetch changed places → re-derive places → mark seen →
**neighbors** → retire → succeed.

`NeighborIngestStep`:

1. Targets = distinct `dst_qid` of links from current (non-retired) places in the region, minus QIDs
   that are current places anywhere.
2. Revisions: `WikidataClient.fetchRevisions(targets)`, a SPARQL `VALUES` query that returns
   `schema:version`, 200 QIDs per GET request.
3. Fetch the changed targets with `fetchBatch` (same rule as places). Store them in raw with
   `region_code = null`.
4. Re-derive `staging.topic` for **all** targets from their latest raw payload, using
   `WikidataTopicParser`. A target the fetch reports missing gets its topic row deleted. A target
   with no label is rejected (`ops.rejected_record`) and its topic row deleted.

`staging.topic(qid pk, label, label_lang, description, instance_of text[], wikipedia_en_title,
source_run_id, updated_at)`, upserted with the same no-op-when-unchanged rule as places. Topics
aren't retired: curated includes a topic only if a current place links to it. Label, description
and statement-picking rules are shared with the place parser through a small `WikidataJson` utility.

Run log gains `topics_staged` (topic rows inserted or changed).

Estimated volume for Puget Sound: about 2–3k distinct non-place targets, so 40–60 entity calls on the
first run (about a minute) and about 15 SPARQL calls per later run. Estimate, to be measured live.

### 6. Curated layer (`V10`)

```
curated.item
  qid                text primary key
  kind               text not null check (kind in ('place','topic'))
  label              text not null
  description        text
  geog               geography(Point,4326)        -- not null iff kind = 'place'
  wikipedia_en_title text
  license            text not null                -- 'CC0-1.0'
  source_run_id      bigint not null references ops.pipeline_runs(id)   -- the build run
  check ((kind = 'place') = (geog is not null))
  GiST index on geog

curated.edge
  src_qid      text not null references curated.item(qid)
  dst_qid      text not null references curated.item(qid)
  edge_type    text not null
  property     text                 -- Wikidata property; null for 'nearby'
  distance_m   double precision     -- set only for 'nearby'
  primary key (src_qid, dst_qid, edge_type)
  check (src_qid <> dst_qid)
  index on (dst_qid)                -- reverse traversal: "what did this architect design"
```

Build rules, all set-based `insert … select` from staging:

- **Places:** current (non-retired) `staging.place` rows → `kind = 'place'`.
- **Topics:** `staging.topic` rows that are link targets of current places and are not themselves
  current places → `kind = 'topic'`. Places outside every ingested region become topics, and turn
  into places automatically if their region is ingested later.
- **Property edges:** `staging.place_link` from current places, mapped to the edge type above.
  Links whose target is neither a curated place nor topic are **dropped** and counted as
  "unresolved".
- **Nearby edges:** directed. For each place, up to K = 8 nearest other places within 1,500 m:
  `LATERAL (… where ST_DWithin(b.geog, a.geog, 1500) and b.qid <> a.qid order by b.geog <-> a.geog
  limit 8)`. B being in A's nearest 8 doesn't imply the reverse, so mutual pairs get two rows. That
  keeps the K bound per node and lets readers query one column.

K and the radius are configuration (`curiosity.graph.nearby-k`, `curiosity.graph.nearby-radius-m`).

### 7. `build-graph` job and quality gates

`build-graph [--accept-drop]` is global (no region) and logged in `ops.pipeline_runs` as job
`build-graph` with `region_code = null`.

One transaction, `REPEATABLE READ` (a single snapshot of staging even if an ingest runs
concurrently), via Spring's `TransactionTemplate`:

1. Read the baseline: the current count of curated places.
2. `DELETE` all curated edges, then items. Not `TRUNCATE`, whose ACCESS EXCLUSIVE lock would
   block API readers. Under MVCC, readers keep seeing the old graph until commit.
3. Insert items, property edges, and nearby edges. A constraint violation throws, rolls back, and
   marks the run FAILED.
4. Run the checks against the new rows.
5. Commit if every blocking check passed. Otherwise roll back, so curated keeps the last good graph.

Then, in its own short transaction, write the results to
`ops.quality_check_result(run_id, check_name, severity, passed, detail, pk (run_id, check_name))`
and finish the run: SUCCEEDED, or FAILED with the names of the failed checks.

| Check | Severity | Rule |
|---|---|---|
| `place_count_drop` | blocking | new place count ≥ 80% of baseline. Passes when the baseline is 0 (first build) or `--accept-drop` is given. Counts places only, because topic counts move when the whitelist changes. |
| `unresolved_link_ratio` | blocking | dropped links / all links from current places ≤ 10%. Catches a failed or skipped neighbor ingest. |
| `isolated_places` | warning | count and share of places with zero edges |
| `hub_topics` | warning | topics with in-degree > 200, listed for whitelist tuning |
| `summary` | info | item counts by kind, edge counts by type (always passes; it's the build's report) |

Build-graph has no hard dependency on ingest state: staging rows are individually consistent,
retirement only happens on successful ingests, and the snapshot is consistent. The `summary`
detail records the latest successful ingest run ID.

### 8. CLI

`PipelineCommand` replaces `IngestCommand` as the only `ApplicationRunner`:

- `ingest --region=<code>`
- `build-graph [--accept-drop]`

Exit codes as before: 0 ok, 1 run failed (including a blocked build), 2 bad arguments.

### 9. Run log

`ops.pipeline_runs` gains `fetched`, `retired` and `topics_staged`, and `region_code` drops
`not null`. `RunCounts` gains the matching fields. Build-graph finishes with null counts, which
`mapRow` already supports. Its numbers live in the `summary` check's detail.

## Testing

- Unit tests: the parsers (links and truthy rule; the topic parser), the SPARQL response parsing
  for revisions, and the fetch rule.
- Integration tests (Testcontainers PostGIS + `FakeWikidataServer`):
  - unchanged revisions → 0 entity calls;
  - changed revision → re-fetched and re-staged;
  - an item missing from discovery is retired, and returns when re-discovered;
  - a failed run retires nothing;
  - a rejected new revision deletes the staged row;
  - an out-of-box coordinate is rejected;
  - neighbor (architect) fetched and staged as a topic;
  - a target that is a current place isn't fetched as a topic;
  - nearby respects K and the radius using real Seattle coordinates;
  - a >20% drop rolls back and keeps prior curated contents, and still records the check results;
  - `--accept-drop` promotes.
- The build-graph IT clears staging and curated in `@BeforeEach`, because the build is global and
  the test DB is shared.

## Decisions for Dylan (recommendations applied above; change any)

1. **Global `build-graph`** (applied) vs region-scoped. Region scope needs reference counting for
   shared topics, which isn't worth it at this size.
2. **Drop P131, P1435 and P140** (applied) vs keep them as "context-only" edges with a traversable
   flag. Dropping is simpler and consistent with the P17 reasoning. "Located in" can come back as an
   item attribute for M4 pages.
3. **Neighbor freshness by SPARQL revision check** (applied) vs fetch-if-absent plus a time-based
   refresh. The revision check reuses the place logic and is exact.
4. **`--accept-drop` now** (applied): five lines, and without it an intentional shrink can never
   be promoted.

## Verification (live, after the build)

- `ingest --region=puget-sound` twice. The second run: place fetches = 0; `fetched` equals the number
  of missing or redirected neighbor targets that were re-checked.
- `build-graph` succeeds. Its `summary` lists edge counts by type, which are recorded in the README.
- SQL spot checks: the Space Needle has `nearby` edges to Seattle Center places, and an `architect`
  edge to John Graham Jr. as a topic.
