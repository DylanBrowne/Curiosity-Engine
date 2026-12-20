# Curiosity-Engine

A discovery app that widens people's interests by showing unfamiliar places, culture, and knowledge
as a web of connected discoveries, built on an open-data ingestion pipeline.

- Design: [`docs/superpowers/specs/2026-12-19-curiosity-engine-design.md`](docs/superpowers/specs/2026-12-19-curiosity-engine-design.md)
- Architecture decisions: [`docs/adr/`](docs/adr/)

## Prerequisites

- Java 25 (the Gradle wrapper downloads Gradle itself; no global install needed)
- Docker Desktop, running (local database and integration tests)

## Getting started

```bash
cp .env.example .env        # optional; defaults match the app's local defaults
docker compose up -d        # local Postgres on port 5432
./gradlew build             # compiles and runs all tests (tests start their own Postgres)
```

## Modules

| Module | What it does |
|---|---|
| `pipeline/` | Batch ingestion: Wikidata → `raw` → `staging` in Postgres, with a run log in `ops` |

## Running an ingest

Wikimedia asks automated clients to identify themselves. Set your own User-Agent with contact info
(a project URL or email), in your environment, not in committed files:

```bash
# Spring maps curiosity.http.user-agent to this variable (dashes dropped)
export CURIOSITY_HTTP_USERAGENT="CuriosityEngine/0.1 (https://github.com/<you>/curiosity-engine; <contact>)"
docker compose up -d
./gradlew :pipeline:bootRun --args="ingest --region=puget-sound"
```

Exit codes: `0` success, `1` the run failed (see `ops.pipeline_runs`), `2` bad arguments.
Re-running is always safe: unchanged items are not stored again.

First live run (2026-12-19, Puget Sound, 42 tiles): 8,279 items stored in raw and staged, 0 rejected,
0 skipped, 3 min 28 s. An immediate re-run stored 0 new raw rows and changed 0 staged rows; it took
just as long because M1 re-fetches every item (incremental updates come later).

Inspect the results:

```sql
-- latest runs
select id, region_code, status, raw_inserted, staged_upserted, rejected, skipped,
       finished_at - started_at as duration, error_message
from ops.pipeline_runs order by id desc limit 5;

-- a sample of staged places
select qid, label, description, latitude, longitude from staging.place
where region_code = 'puget-sound' order by label limit 20;

-- why items were rejected
select reason, count(*) from ops.rejected_record group by reason;
```

## How the pipeline works

1. **Discover**: the region's bounding box is split into tiles; one SPARQL query per tile asks
   the Wikidata Query Service for items with coordinates there.
2. **Fetch**: full item data comes from the Wikidata entity API, 50 items per request, with a
   politeness delay between requests and retries on rate limits.
3. **Raw**: each item is stored exactly as received, with source URL, fetch time, license, and run id.
   Identical payloads are never stored twice; changed ones add a new row, keeping history.
4. **Staging**: a pure parser turns raw JSON into typed place rows (label, coordinates, types,
   Wikipedia title). Items that break the rules are recorded in `ops.rejected_record` with a reason.
