# Curiosity-Engine — Product & Architecture Design

- Status: Accepted, 2026-12-19. This is the starting design for the whole project. Where a later spec or ADR is more
  specific, that one applies.
- Progress: the roadmap in `docs/superpowers/plans/2026-12-19-m1-pipeline-foundation.md`

## Context

The repo is empty apart from the guideline files. This design defines what Curiosity-Engine is and how version 1 will be built, so we can write a step-by-step implementation plan from it next.

**Why it exists:** The project is a resume centerpiece for data engineering and SWE internships and entry-level roles. That makes quality, long-term stability, and data engineering depth the priorities. Dylan makes every architecture decision and must be able to defend every trade-off under questioning. This is their first agentic-coding project, and learning is an explicit goal.

**What it is:** An app that widens people's interests by showing them unfamiliar places, culture, and knowledge as a web of connected discoveries, not a list of links. Three core ideas:
1. **Serendipity:** it shows you things you didn't know to look for.
2. **Connection:** every discovery leads to related places, subjects, books, films, and music.
3. **Personal exploration:** you build a collection, and the app learns your curiosity without trapping you in a "mirror room."

**Long-term vision (not in v1):** Get people out into the real world and around each other, as a response to the loneliness epidemic. This covers the Experiences category and social features.

## Goals / Non-goals / Anti-goals

- **Goals (v1, polished within 3-4 months):** a live web app; a real ingestion pipeline built on open data; the discovery loop; personal collections; novelty-aware recommendations.
- **Non-goals (v1):** the Experiences category (workshops, events); social features; worldwide coverage; mobile apps.
- **Anti-goals (a failure even if it works):**
  - The app optimizes for engagement or time-in-app.
  - Recommendations collapse into the user's existing interests.
  - The project uses infrastructure Dylan can't justify.
  - It ends up as a "collection of interesting links."

## Approaches considered (Dylan picked A)

| | Approach | Trade-off |
|---|---|---|
| **A ✅** | Postgres + Java: layered raw/staging/curated tables, links stored as an edges table, Spring Boot API | One database and one backend language, cheap to host, every piece explainable. SQL graph traversal gets awkward past about 3 links, which is enough for now. |
| B | Postgres + Neo4j + Airflow/Dagster + S3 | More tools on a resume, but four systems and two languages to run and pay for. Hard to justify at this data size. |
| C | Lakehouse (Parquet + Spark/DuckDB) | Built for far bigger data; oversized here. |

Content strategy (Dylan picked): **ingest open data** with batch pipelines, rather than calling APIs live or hand-curating.
Frontend (Dylan picked): **React + TypeScript** single-page app.

## Decided design

**Content scope v1:** Places + Knowledge, with Culture as a lighter layer (music, traditions, food from Wikidata and MusicBrainz).
**Seed regions:** Puget Sound, WA (local, so Dylan can check data quality and "nearby" results directly), plus 2-3 culturally distinct regions with dense Wikidata coverage, e.g. Japan, Portugal, US Southwest. Final picks are confirmed by checking actual coverage.

**Data sources:**
- **Wikidata** is the backbone. It is already a graph, and it stores the IDs other sources use for the same thing (OSM, Open Library, MusicBrainz). Matching items across sources is therefore an ID lookup first and a fuzzy match only as a fallback.
- **Enrichment:**
  - Wikipedia: summaries and history.
  - OpenStreetMap: outlines and visit info. Locations and nearby links stay with Wikidata (ADR 0004).
  - Open Library: books.
  - MusicBrainz: music.
  - Wikimedia Commons: images.

**Pipeline (Java batch jobs):**
- **raw:** source payloads stored exactly as received, plus fetch metadata.
- **staging:** cleaned and typed records.
- **curated:** merged items plus a typed `edges` table (e.g. located-in, main-subject, genre, from-culture, nearby).
- Every job is idempotent and safe to re-run.
- A `pipeline_runs` table logs each run.
- Data-quality checks run between the layers (required fields, orphaned links, duplicates). A failed check blocks promotion to the next layer.
- After the first load, updates are incremental.

**Serving:**
- A Spring Boot REST API, documented with OpenAPI.
- Link-following uses recursive SQL queries (up to 3 links).
- PostgreSQL holds both pipeline data and app data (users, collections, interactions).

**Personalization (novelty by distance in the graph):**
- **familiar:** 1 link from a saved or liked item.
- **stretch:** 2-3 links away.
- **wildcard:** unconnected.
- Each feed deliberately mixes about 50/35/15. The stretch share grows as a user's interests settle.
- Success metric: saves of new things, never time-in-app.

**Discovery loop (user-facing):** Open the app → get a surprising discovery → its page shows the history and connected items (a documentary, a book, music, nearby places) → follow any link to keep going → save to a collection.

## Constraints

- **Licenses and attribution:**
  - Wikidata: CC0.
  - Wikipedia: CC BY-SA. Show excerpts with attribution and a link.
  - OpenStreetMap: ODbL. Attribution required, and share-alike applies to derived databases.
  - Commons images: licensed per file.
  - The UI needs an attribution component, and the pipeline must store license and source for each record.
- **Source limits:** Wikidata's public SPARQL endpoint has a timeout of about 60s and rate limits, so queries are paginated and scoped by region. Other sources need polite request rates and a User-Agent header.
- **Project rules:** No new dependency without a stated reason. Tests are required. Nothing is committed without Dylan's OK.

## Left to the builder (my calls, flagged for Dylan to check)

- Java 25 (LTS, already installed), Gradle 9.x via the committed wrapper (Kotlin DSL), Spring Boot 4.2, Testcontainers for Postgres integration tests, Flyway for schema migrations. (Updated from Java 21 / Boot 3.x after checking current Spring Boot system requirements.)
- Authentication: email and password with Spring Security sessions (collections need an account). OAuth can come later.
- Hosting: decided before the deploy milestone. Aim for low cost: one app host plus managed Postgres and a static frontend host.
- Repo layout: one repo (a monorepo) with `pipeline/`, `api/`, `web/`, and shared `docs/`, including ADRs that record why each decision was made.

## Next steps after approval

1. Write this design to `docs/superpowers/specs/2026-12-19-curiosity-engine-design.md`. Commit it only with Dylan's explicit OK.
2. Invoke `superpowers:writing-plans` to turn it into milestones, roughly:
   - repo skeleton and CI;
   - the Wikidata ingestion vertical slice for Puget Sound;
   - quality checks and the curated graph;
   - the API;
   - the discovery UI;
   - collections and novelty scoring;
   - more sources and regions;
   - deploy and polish.

## Verification

This is a design, so there is no code to run yet. Verification means Dylan reads the spec and can explain each decision and its trade-off in their own words. Each later milestone in the plan will define its own automated tests (unit tests plus Testcontainers integration tests) and a build check.
