# Curiosity-Engine

[![build](https://github.com/DylanBrowne/Curiosity-Engine/actions/workflows/build.yml/badge.svg)](https://github.com/DylanBrowne/Curiosity-Engine/actions/workflows/build.yml)

A discovery app that widens people's interests by showing unfamiliar places, culture, and knowledge
as a web of connected discoveries, built on an open-data ingestion pipeline.

**What's here today:** a Java 25 / Spring Boot batch pipeline that ingests Wikidata into PostgreSQL
through layered `raw` → `staging` → `curated` storage.
- Ingest is incremental by Wikidata revision ID, so an unchanged re-run makes no entity calls for places. Neighbor
  targets that were deleted or redirected upstream are re-checked each run.
- Items that disappear upstream are retired.
- Ingest also pulls in the people, styles and subjects that places link to.
- A `build-graph` job turns staging into a graph of places and topics. Edges are typed links plus
  PostGIS "nearby" links.
- The graph is promoted in one transaction, and only if its quality gates pass. A bad build never
  replaces a good one.
- Every run is logged, raw history is append-only, and bad records are rejected with a reason
  instead of failing the run.
- It is tested against real PostGIS with Testcontainers and a fake Wikidata server.

The first live run loaded 8,279 Puget Sound places.

- Design: [`docs/superpowers/specs/2026-12-19-curiosity-engine-design.md`](docs/superpowers/specs/2026-12-19-curiosity-engine-design.md)
- M2 (curated graph) design: [`docs/superpowers/specs/2026-12-20-m2-curated-graph-design.md`](docs/superpowers/specs/2026-12-20-m2-curated-graph-design.md)
- Architecture decisions: [`docs/adr/`](docs/adr/)

## Prerequisites

- Java 25 (the Gradle wrapper downloads Gradle itself; no global install needed)
- Docker Desktop, running (local database and integration tests)

## Getting started

```bash
cp .env.example .env        # optional; defaults match the app's local defaults
docker compose up -d        # local Postgres+PostGIS on port 5432 (re-run after pulling: the image changed in M2)
./gradlew build             # compiles and runs all tests (tests start their own Postgres)
```

## Modules

| Module | What it does |
|---|---|
| `pipeline/` | Batch jobs: `ingest` (Wikidata → `raw` → `staging`) and `build-graph` (`staging` → `curated`), with a run log and quality-check results in `ops` |

## Running an ingest

Wikimedia asks automated clients to identify themselves. Set your own User-Agent with contact info
(a project URL or email), in your environment, not in committed files:

```bash
# Spring maps curiosity.http.user-agent to this variable (dashes dropped)
export CURIOSITY_HTTP_USERAGENT="CuriosityEngine/0.1 (https://github.com/<you>/curiosity-engine; <contact>)"
docker compose up -d
./gradlew :pipeline:bootRun --args="ingest --region=puget-sound"
./gradlew :pipeline:bootRun --args="build-graph"            # add --accept-drop to promote an intended shrink
```

Exit codes: `0` success, `1` the run failed or the build was blocked by a quality gate (see
`ops.pipeline_runs` and `ops.quality_check_result`), `2` bad arguments.
Re-running is always safe. Unchanged items are not fetched again, and staging is re-derived from raw.

First live run (2026-12-19, Puget Sound, 42 tiles): 8,279 items stored in raw and staged, 0 rejected,
0 skipped, 3 min 28 s. An immediate re-run stored 0 new raw rows and changed 0 staged rows; it took
just as long because M1 re-fetched every item (M1 history; M2 ingest is incremental).

M2 live runs (2026-12-22, Puget Sound):

| Run | Result |
|---|---|
| First M2 ingest | 1 min 11 s. Places stored by M1 were not re-fetched, because their revisions were unchanged. 488 neighbor items were fetched and 458 topics staged. 26 places were rejected as `outside region`. |
| Unchanged re-run | 57 s, with 0 entity fetches and 0 new raw rows. Most of that time is the 42 polite SPARQL tile queries. |
| `build-graph` | 2.2 s. Both blocking checks passed. |

The graph from that build:
- **Items:** 8,253 places and 458 topics.
- **Nearby edges:** 45,004.
- **Property edges** (1,444 links, 0 unresolved):

  | Edge type | Count |
  |---|---|
  | `part_of` | 534 |
  | `architect` | 271 |
  | `architectural_style` | 267 |
  | `named_after` | 265 |
  | `creator` | 50 |
  | `genre` | 43 |
  | `commemorates` | 7 |
  | `main_subject` | 7 |

- **Warnings:** 528 places (6.4%) have no edges, a warning only. No topic exceeds the hub threshold of 200 links.
- **Spot check, the Space Needle (Q5317):**
  - 8 `nearby` edges, from SkyCity at 23 m to MoPOP at 128 m;
  - `architect` → John Graham & Company;
  - `architectural_style` → Googie;
  - `part_of` → Seattle Center.

Inspect the results:

```sql
-- latest runs
select id, region_code, status, discovered, fetched, raw_inserted, staged_upserted, rejected, skipped,
       retired, topics_staged,
       finished_at - started_at as duration, error_message
from ops.pipeline_runs order by id desc limit 5;

-- a sample of staged places
select qid, label, description, latitude, longitude from staging.place
where region_code = 'puget-sound' order by label limit 20;

-- why items were rejected
select reason, count(*) from ops.rejected_record group by reason;

-- the latest graph build's checks (summary holds item and edge counts)
select check_name, severity, passed, detail from ops.quality_check_result
where run_id = (select max(id) from ops.pipeline_runs where job_name = 'build-graph');

-- what links to the Space Needle, and what is near it
select e.edge_type, i.label, e.distance_m from curated.edge e join curated.item i on i.qid = e.dst_qid
where e.src_qid = 'Q5317' order by e.edge_type, e.distance_m;
```

## How the pipeline works

1. **Discover**: the region's bounding box is split into tiles; one SPARQL query per tile asks
   the Wikidata Query Service for items with coordinates there.
2. **Fetch**: full item data comes from the Wikidata entity API, 50 items per request, with a
   politeness delay between requests and retries on rate limits.
3. **Raw**: each item is stored as fetched (including its Wikidata revision id), with source URL,
   fetch time, license, and run id. Identical payloads are never stored twice; every new revision,
   even a revert to older content, adds a new row, keeping history.
4. **Staging**: every run re-derives staging from the latest raw copy of every discovered item,
   whether or not it was fetched this run. A pure parser turns the JSON into typed place rows and
   their whitelisted links (architect, style, named after, part of, commemorates, main subject,
   creator, genre). Some items break the rules: no label, invalid coordinates, or coordinates
   outside the region. Those are removed from staging and recorded in `ops.rejected_record` with a
   reason. Items no longer discovered are retired, but only after a fully successful run.
5. **Neighbors**: the items those links point to are fetched (again only when their revision
   changed) and staged as topics.
6. **Graph** (`build-graph`): rebuilds `curated.item` and `curated.edge` in one REPEATABLE READ
   transaction.
   - Each place gets up to 8 `nearby` edges to places within 1.5 km, found with a PostGIS KNN query.
   - Two blocking checks: the place count may not drop more than 20%, and at most 10% of links
     from current places may point at a target that is not a curated item (rejected, missing or
     redirected upstream, or not yet staged).
   - Two warnings: isolated places, and hub topics.
   - If a blocking check fails, the build rolls back and the last good graph stays. The check
     results are recorded either way.
   See [ADR 0002](docs/adr/0002-curated-graph-postgis-and-transactional-build.md).

## Known limitations

- **Items Wikidata reports as missing or redirected are re-requested every run.** This covers
  discovered places and neighbor link targets that were deleted or redirected upstream. They never
  get a raw row, so there is no stored revision to compare against: each run fetches them, counts
  them as skipped, and removes any topic for them. Such links count as unresolved in the build's
  `unresolved_link_ratio` gate.
- **`rejected` counts re-recorded rejections.** Staging is re-derived every run, so an item that is
  still invalid from an earlier run is recorded as rejected again; the count is "rejections recorded
  in this run", not "newly rejected".
- **Regions must not overlap.** The last run to see a place owns it for retirement.
- **A run killed mid-way stays `RUNNING`** in `ops.pipeline_runs`; nothing closes it yet.
- **A Wikidata query timeout fails the run** (HTTP 500 is not retried). Use a smaller `tile-degrees`.
- **Skipped items are counted, not listed.** Only rejections get a row with a reason.
