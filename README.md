# Curiosity-Engine

[![build](https://github.com/DylanBrowne/Curiosity-Engine/actions/workflows/build.yml/badge.svg)](https://github.com/DylanBrowne/Curiosity-Engine/actions/workflows/build.yml)

A discovery app that widens people's interests by showing unfamiliar places, culture, and knowledge
as a web of connected discoveries, built on an open-data ingestion pipeline.

**What's here today:** a Java 25 / Spring Boot batch pipeline that ingests Wikidata into PostgreSQL
through layered `raw` → `staging` storage. Jobs are idempotent and safe to re-run, every run is
logged, raw history is append-only and revision-aware, and bad records are rejected with a reason
instead of failing the run. It is tested against real Postgres with Testcontainers and a fake
Wikidata server. Its first live run loaded 8,279 Puget Sound places. Next up: a curated knowledge
graph with PostGIS "nearby" links and quality gates that block bad data from being promoted.

- Design: [`docs/superpowers/specs/2026-12-19-curiosity-engine-design.md`](docs/superpowers/specs/2026-12-19-curiosity-engine-design.md)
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
select id, region_code, status, discovered, raw_inserted, staged_upserted, rejected, skipped,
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
3. **Raw**: each item is stored as fetched (including its Wikidata revision id), with source URL,
   fetch time, license, and run id. Identical payloads are never stored twice; every new revision,
   even a revert to older content, adds a new row, keeping history.
4. **Staging**: a pure parser turns raw JSON into typed place rows (label, coordinates, types,
   Wikipedia title). Items that break the rules (no label, no coordinates, coordinates that are
   invalid or not on Earth) are recorded in `ops.rejected_record` with a reason.

## Known limitations (M1)

- **Staging never removes items.** An item deleted, merged, moved out of the region, or stripped of
  its coordinates on Wikidata keeps its old staging row. Planned for M2 (track the last run that saw
  each item and retire the rest).
- **Every run re-fetches every item.** Skipping unchanged items by revision id comes with M2.
- **A run killed mid-way stays `RUNNING`** in `ops.pipeline_runs`; nothing closes it yet.
- **A Wikidata query timeout fails the run** (HTTP 500 is not retried). Use a smaller `tile-degrees`.
- **Skipped items are counted, not listed.** Only rejections get a row with a reason.
