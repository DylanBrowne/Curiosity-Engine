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

