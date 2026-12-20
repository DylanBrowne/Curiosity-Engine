# ADR 0001: PostgreSQL + Java for the pipeline and serving layer

- Status: Accepted
- Date: 2026-12-19

## Context

Curiosity-Engine ingests open data (Wikidata as the backbone, enriched by Wikipedia, OpenStreetMap,
Open Library, MusicBrainz, Commons) into a graph of connected discoveries, served by a web app. The
project is built by one developer over 3-4 months and must be cheap to run and fully explainable.

## Options considered

| | Approach | Trade-off |
|---|---|---|
| **A (chosen)** | Postgres + Java: layered raw/staging/curated tables, links as an edges table, Spring Boot API | One database, one backend language, cheap hosting, every piece explainable. SQL graph traversal gets awkward past about 3 links, which is enough for now. |
| B | Postgres + Neo4j + Airflow/Dagster + S3 | More tools on a resume, but four systems and two languages to run and pay for. Hard to justify at this data size. |
| C | Lakehouse (Parquet + Spark/DuckDB) | Built for far bigger data; oversized here. |

## Decision

Option A. Pipeline jobs are Java (Spring Boot, non-web), using Spring JDBC rather than JPA because
the pipeline does set-based SQL, not object mapping. Schema changes go through Flyway.

## Consequences

- One database to back up, migrate, and host.
- Link-following uses recursive SQL; novelty scoring only needs about 3 links.
- Revisit (new ADR) if measurements show graph queries are too slow, or if pipeline scheduling
  outgrows simple scheduled jobs. Then a graph database or an orchestrator earns its place.
