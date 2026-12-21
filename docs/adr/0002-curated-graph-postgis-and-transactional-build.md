# ADR 0002: Curated graph — PostGIS for "nearby", one transaction per build, hub exclusion

- Status: Proposed
- Date: 2026-12-20
- Spec: `docs/superpowers/specs/2026-12-20-m2-curated-graph-design.md`

## Context

M2 turns staged places into a connected graph (`curated.item` + `curated.edge`) that the API (M4) and
the discovery feed (M6) will query. Three decisions shape it and are hard to reverse once later
milestones build on them:

1. How "nearby" links between places are computed.
2. How a graph build is promoted, so a bad build never replaces a good one ("quality checks block
   promotion", from the project design).
3. Which Wikidata links become traversable edges. Some targets (a country, "Christianity", a big
   city) link to almost everything, and following them makes every discovery path look the same.

## Decision 1: PostGIS for nearby links

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | PostGIS extension, `geography(Point,4326)` column, GiST index, KNN (`<->`) + `ST_DWithin` | Correct distances on the sphere, indexed nearest-neighbour search, and the API can reuse it for "places near me" in M4. Costs one Docker image switch and one extension. |
| B | Plain SQL: haversine formula over lat/lon with a bounding-box prefilter | No new dependency, but an O(n²)-ish self-join or hand-rolled grid; nearest-K needs window functions over a prefiltered set. More code, slower, and M4 would re-implement it. |
| C | Compute in Java (load all places, k-d tree) | Moves set logic out of the database, needs a library or hand-written index, and the API cannot use it. |

PostGIS is used through plain SQL in `JdbcClient`; no Hibernate Spatial or JTS on the Java side.
The image is an alpine `postgis/postgis` tag on Postgres 17, the same major version and C library as
today's `postgres:17-alpine`, so the existing local data volume is reused without collation drift.

## Decision 2: One transaction per graph build

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | Rebuild curated rows inside one transaction, run blocking checks in the same transaction, commit only if they pass | Readers (the future API) always see the last good graph thanks to MVCC; a failed check is a plain rollback. At ~10k items and tens of thousands of edges this is a small transaction for Postgres. |
| B | Build into shadow tables, then swap with `ALTER TABLE ... RENAME` | Same guarantee, more moving parts (FKs and indexes on two sets of tables). Worth it only if the build becomes too large for one transaction. |
| C | Upsert in place, commit as you go (as M1 ingest does) | A failed check would leave a half-updated graph visible. Breaks "checks block promotion". |

This differs on purpose from M1 ingest, which commits each write so a long network-bound run keeps
its progress. The build is local, fast, and all-or-nothing by nature.

Details that make the guarantee hold:
- **`DELETE`, not `TRUNCATE`.** TRUNCATE takes an ACCESS EXCLUSIVE lock that would block readers
  until commit. DELETE plus MVCC lets them keep reading the old graph.
- **`REPEATABLE READ`.** Every statement in the build sees one snapshot of staging, even if an
  ingest commits mid-build. Under READ COMMITTED, the items and edges statements could disagree.
- **Invariants are constraints, not checks.** No orphan edges (FKs), no self-edges (CHECK), labels
  present (NOT NULL), and `geog` present exactly for places (CHECK). A violation throws and rolls
  back. Quality checks cover only what constraints can't express: the place-count drop and the share
  of unresolved link targets (blocking), plus isolated places and hub topics (warnings).
- **Check results outlive a rollback.** They're collected in memory and written in a separate
  transaction after commit or rollback. Otherwise the rows explaining a failed build would be rolled
  back with it.

## Decision 3: Traversable edges come from a property whitelist; hub properties are excluded

Only whitelisted Wikidata properties become edges, and only their targets are fetched one hop out:
P84 architect, P149 architectural style, P138 named after, P361 part of, P547 commemorates,
P921 main subject, P170 creator, P136 genre.

Excluded because their targets are hubs:
- `P31` (instance of) is kept as a type attribute, not an edge.
- `P17` (country) is dropped.
- `P131` (located in): most Puget Sound places point at Seattle, Tacoma, or a county.
- `P1435` (heritage designation): almost all point at the National Register of Historic Places.
- `P140` (religion): "Christianity" alone would link hundreds of places.

Remaining hubs are reported by a warning-level quality check (topic in-degree above a threshold), so
the whitelist can be tuned with evidence instead of guesses.

Alternative rejected: ingest all item-valued properties and down-weight hubs at query time. It
multiplies fetch volume, stores mostly useless edges, and pushes a data-quality problem into the
recommendation code.

## Consequences

- Local dev and CI must run the PostGIS image; tests use it as a compatible substitute for `postgres`.
- Graph builds are all-or-nothing; a failed check leaves curated unchanged and is visible in
  `ops.quality_check_result` and `ops.pipeline_runs`.
- The whitelist is a product decision that lives in code/config; changing it requires a rebuild,
  which is cheap.
- Revisit (new ADR) if a build outgrows one transaction (consider shadow-table swap), or if graph
  queries in M4/M6 need traversal beyond ~3 hops (see ADR 0001).
