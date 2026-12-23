# M3b — OpenStreetMap: Outlines, Visit Info and Cross-Checks (Phase 1): Design

- Status: Accepted — built and merged to `main` (2026-12-23, merge ca4ca8f); live runs done, numbers in the README.
  Approved by Dylan, 2026-12-22, including hiding doubtful links (section 6) and
  outline-first for the main feature (section 7). The builder check is done and its findings are folded in.
  The order in section 7 was changed after the first live run. Approved by Dylan, 2026-12-23.
- Date: 2026-12-22
- Builds on: `docs/superpowers/specs/2026-12-22-m3-enrichment-design.md` (M3 enrichment)
- Licensing decided in: `docs/adr/0004-osm-odbl-boundary.md` (accepted). Its rules 1–8 bind this design.
- How OSM data is fetched: `docs/adr/0005-osm-extract-and-osmium.md` (accepted)

Items marked **(my call)** are the author's choices, not Dylan's. Dylan can overrule any of them.

## Context and why

Each curated place is a Wikidata item with a point, a label, links, and sometimes a summary and an
image. Wikidata does not say what shape a place has, when it is open, or whether a wheelchair user
can get in. OpenStreetMap (OSM) often does. The long-term vision is to get people out into the real
world, and that needs this kind of information.

Dylan's direction (2026-12-22): get the best of both sources. The Wikidata QID stays the one identity
for a place. OSM adds to that identity and never competes with it. Quality and long-term stability
come before speed.

## Goals

1. Link OSM features to existing places **by ID only**, in both directions: Wikidata's OSM-ID claims
   (P402, P10689, P11693) and the `wikidata=` tag on OSM features.
2. Take the outline and the visit info: opening hours, address, website, wheelchair access.
3. Cross-check the two sources and report what disagrees, so a person can fix it upstream.
4. Keep everything from OSM, or computed with it, in `osm_*` tables under ODbL (ADR 0004).
5. Make each run reproducible: record exactly which OSM snapshot it used.
6. An OSM failure never blocks or damages the core graph.

## Non-goals

- Matching by name and distance, for any place. Phase 2.
- OSM-only places such as murals and viewpoints. Phase 2.
- OSM data for topics. Only 26 of 458 have an OSM ID.
- Parsing `opening_hours` into a schedule. The raw string is stored.
- Map tiles and rendering (M5), and API responses (M4).
- Applying OSM's daily change files. Each refresh reads a full snapshot.

## Anti-goals

- An item page shows hours or an address that belong to a different place.
- An OSM value ends up in a Wikidata-sourced curated column, or is used as a fallback for one.
- OSM data is shown or offered without its attribution and license.

## What the data looks like

Measured on 2026-12-22 against the Geofabrik Washington extract (snapshot 2026-12-21T21:22:51Z) and
the live database of 8,253 places, by applying the rules below in a throwaway script.

| | Places | Share |
|---|---|---|
| Linked to at least one OSM feature | 4,270 | 52% |
| ...found from both sides / Wikidata claim only / OSM tag only | 3,955 / 191 / 124 | |
| With at least one link shown, after holding back doubtful ones (section 6) | 4,254 | 52% |
| Main feature has an area outline | 2,520 | 31% |
| Main feature is a point / a line / has no geometry | 1,210 / 111 / 413 | |
| Main feature has any visit info | 1,505 | 18% |
| ...address / website / opening hours / wheelchair | 1,193 / 1,040 / 495 / 190 | |

These are the numbers the design was based on, and "today" in the tables below means that day. The built job
gives slightly different ones, which are in the README. One reason is that a website field with two addresses
does not count. Another is that the order in section 7 changed on 2026-12-23, which gives visit info to one
more place.

**Visit info is thinner than the link count suggests.** Fewer than one place in five gets any, and
about one in seventeen gets opening hours. That is what OSM holds for these places, not a matching problem.

The 413 without geometry are mostly streams. OSM maps a stream as a `waterway` relation, a list of
line segments, which osmium does not turn into a shape.

Four facts shape the design:

1. **A feature's `version` does not cover its shape.** Moving one corner of a building changes that
   corner's node, not the building's version. A version check alone would miss moved outlines.
2. **Selecting features by ID runs out of memory.** `osmium getid -r` was killed in Docker's 2 GB on
   the development machine. Exporting the whole state as a stream with an on-disk index, and filtering
   the stream, took 70 s with a 1.2 GB peak and no swap. About 800 MB of that peak is the index file.
3. **The export repeats closed ways.** A building can appear as both a line and an area (3,053 of
   11,569 features).
4. **A few links are clearly wrong.** One school is linked to a feature 155 km away.

## Approaches considered

**Fetching OSM data** (Dylan picked B):

| | Approach | Trade-off |
|---|---|---|
| A | Overpass API, by ID | No new tool. But the public server discourages app use, we would assemble outlines ourselves, and phase 2 would need a different fetch. |
| **B (chosen)** | **Geofabrik extract + osmium, run in Docker** | The sanctioned bulk route. Reproducible snapshots. osmium builds the outlines. Phase 2 only changes the filter. Costs one new tool and a 351 MB download per refresh. |
| C | Geofabrik extract + osm2pgsql | True incremental updates. But it owns its tables and updates rows in place, which breaks the append-only raw layer. |

**Matching scope** (Dylan picked ID-only): name-and-distance matching waits for phase 2. The roughly
3,900 pairs where both sources agree become the test set for judging it.

**Selecting the features we need** (my call, from fact 2):

| | Approach | Trade-off |
|---|---|---|
| `osmium getid` / `tags-filter`, then export | Reads less data | Out of memory at 2 GB, or needs swap |
| **Export everything, filter the stream (chosen)** | One pass, fits in 2 GB | Reads the whole state each time: about 70 s |

## Design

### 1. New command

```
ingest --region=X  →  enrich  →  enrich-osm --region=X [--accept-drop]  →  build-graph
```

`enrich-osm` is its own job with its own run log, for the reason `enrich` is separate: an OSM or
Geofabrik outage cannot fail another source. It takes a region because each region has its own
extract. As today, nothing enforces the order, and the README documents it.

Steps:

1. Start the run. Load the region's current places and their OSM-ID claims from staging.
2. **Download** the extract, unless the same snapshot is already cached.
3. **Export and filter** with osmium into a small file.
4. **Store** each feature that links to one of our places in raw.
5. **Link, measure, cross-check, choose the main feature.** No staging write happens yet. PostGIS computes
   the distances from a temporary table, because ADR 0002 keeps geometry libraries out of the Java side.
6. **Drop guard.** If it fails, stop here and leave staging untouched.
7. **Write staging** in one transaction, including which snapshot it came from.
8. Finish the run with counts.

A failure in steps 1–6 leaves staging exactly as it was. Re-running is always safe.

### 2. Download

- The region's config gains `osm-extract-url`
  (`https://download.geofabrik.de/north-america/us/washington-latest.osm.pbf`). A region without one
  is rejected as bad arguments.
- The `latest` URL redirects to a dated file such as `washington-261221.osm.pbf`. The dated URL is
  what gets recorded, and its `.md5` file verifies the download. A mismatch fails the run.
- Files go to a git-ignored cache directory (`curiosity.osm.cache-dir`). A cached file with the right
  name and checksum is reused. After a successful run, the job deletes the older extracts it
  downloaded for the same area, and nothing else in the directory. It knows them by the `.md5` file it
  writes beside each download.
- The download streams to disk, so it needs a new method beside `HttpFetcher.get`, which returns a
  string. User-Agent and retry rules stay the same.

### 3. Export and filter

- **Image.** A small Dockerfile in the repo: Debian slim plus Debian's `osmium-tool` package, with
  both versions pinned. `docker compose build osmium` builds it. We run osmium (GPLv3) as a separate
  program and do not distribute it.
- **Run.** Java starts `docker run` with the cache directory mounted and waits, with a timeout. The
  command is configuration, so a host with osmium installed can run it without Docker (needed for M7
  hosting).
- **Script.** One script in the image does two passes and fails if any stage of a pipe fails:
  1. `osmium export` of everything as GeoJSON lines, with `type`, `id`, `version` and `timestamp`
     attributes and an on-disk node index. A fixed-string `grep` keeps lines that carry a
     `"wikidata"` tag or one of our claimed IDs.
  2. `osmium cat -t relation` in osmium's text format, filtered the same way. This finds the
     relations pass 1 cannot draw, such as streams. It takes about 2 s.
- The script also writes the snapshot time from the file header.
- Zero matching features is a failure, not an empty success.
- A missing image fails the run with a message that names the build command.

`grep` only narrows the stream. Java parses each kept line and applies the real rules.

### 4. Raw layer

```
raw.osm_extract                             -- one row per snapshot used
  id pk, region_code, source_url (dated), md5, snapshot_at
  license 'ODbL-1.0', fetched_at, run_id
  unique (region_code, source_url, md5)     -- two regions may share an extract

raw.osm_feature                             -- append-only
  id pk, feature_id text                    -- 'n123', 'w123', 'r123'
  payload jsonb                             -- GeoJSON feature: tags, version, geometry (or null)
  payload_sha256, lastrevid (from the payload's version)
  extract_id → raw.osm_extract
  source_url, license 'ODbL-1.0', fetched_at, run_id
```

- **A new row is added only when the content differs from the feature's latest row.** The hash covers
  tags and geometry, because of fact 1. There is no unique constraint on the hash, so a feature that
  changes and changes back gets a third row. That avoids the A→B→A staleness that M3's Commons rows have.
- `lastrevid` holds the OSM version, so the shared `LatestPayloads` rule works unchanged.
- The payload is osmium's rendering of the feature, not the original bytes. The dated URL and
  checksum in `raw.osm_extract` identify the original.
- A tag that is named like one of osmium's own fields, such as `@id`, is dropped.
- When a feature is exported twice, the area is kept and the line dropped. The exception is a feature
  tagged as linear (`highway`, `railway`, `waterway`, `barrier`) without `area=yes`, such as a loop
  trail, which keeps its line. **(my call)**

### 5. Staging

**Wikidata side (CC0).** A child table replaces the single `staging.place.osm_relation_id` column:

```
staging.place_osm_claim (qid → staging.place on delete cascade, feature_id, primary key (qid, feature_id))
```

It holds P402, P10689 and P11693 values: the preferred-rank ones if there are any, else the normal
ones. A value must be all digits, since it goes into the filter file; anything else is ignored and
logged. The next `ingest` fills it from raw without refetching. Dropping the old column loses nothing,
because staging is derived from raw and nothing reads that column.

**OSM side (ODbL):**

```
staging.osm_feature
  feature_id pk, osm_type, osm_id, version, name
  geom geometry(Geometry, 4326) null
  opening_hours, website, wheelchair
  addr_housenumber, addr_street, addr_unit, addr_city, addr_state, addr_postcode
  extract_id                                -- the snapshot in which this content first appeared
  license 'ODbL-1.0', source_run_id, updated_at

staging.osm_extract                         -- the snapshot staging was last written from
  region_code pk, extract_id, license 'ODbL-1.0', source_run_id

staging.osm_link
  qid → staging.place on delete cascade, feature_id → staging.osm_feature
  found_by text[]                           -- 'wikidata_claim', 'osm_tag'; phase 2 adds a value
  is_main boolean                           -- at most one per qid
  distance_m null, held_back_reason null
  license 'ODbL-1.0', source_run_id, updated_at
  primary key (qid, feature_id)
```

**Field rules:**
- `website`: the `website` tag, else `contact:website`. Only `http` and `https` URLs are accepted, and a
  value with two addresses is not.
- `wheelchair`: only `yes`, `no`, `limited` or `designated`. Anything else becomes null.
- `geom`: an outline PostGIS reports as invalid is stored as null and logged. There are none today. Its distance
  is still measured, on a repaired copy, so that the 10 km rule covers it.
- Every other field is the tag's text, trimmed, with blank stored as null.
- A `wikidata` tag may list several QIDs separated by `;`. Each one counts.

**Only places in this region that are current get links.** Links and features that no longer apply are
deleted on a successful run. An unchanged row keeps its `source_run_id` and `updated_at`, as in M2 and
M3, even when a newer snapshot was read. If two regions share a feature, the last run to write it wins.

### 6. Holding back doubtful links

A link is kept in staging but **not shown** (not copied to curated) in two cases:

| Case | Links today |
|---|---|
| **IDs disagree:** the feature Wikidata names carries a `wikidata` tag naming a different item | 11 |
| **Too far:** a point or area feature is more than 10 km from the Wikidata point | 18, on 14 places |

**(Dylan approved, 2026-12-22)** Dylan first agreed that cross-checks are warnings that never block. This
keeps that: neither case fails a run or blocks a build. But showing the school's page with hours from a
building 155 km away would break the first anti-goal. M3 set the precedent by rejecting a Wikipedia
article whose item does not match. After this rule, 16 places are left with no shown link.

Lines are exempt from the distance rule: Wikidata marks a river at its mouth, so a far-away segment is
normal. The 10 km limit is configuration.

### 7. Choosing the main feature

A place's outline and visit info all come from one main feature. Held-back links are excluded first.
Then the order is:

1. a feature with an area outline;
2. a feature both sides name, then one only OSM tags, then one only Wikidata names;
3. a feature within 250 m of the Wikidata point, or one whose distance cannot be measured;
4. relation, then way, then node;
5. lowest ID, so the result is stable.

**(Dylan approved, 2026-12-22)** The first version Dylan saw put "Wikidata names it" first. Putting the outline
first gives 30 more places an outline: there, Wikidata names a point but OSM tags an area with the
same QID. No place loses its opening hours. Nine lose a smaller field, usually wheelchair access at a
light-rail station, and nine gain one.

**(Dylan approved, 2026-12-23)** Steps 2 and 3 were changed after the first live run. Until then step 2 was "a
feature Wikidata names", and distance did not count. That broke the first anti-goal:

- *OSM's tag now beats Wikidata's claim.* Tahoma Senior High School showed the hours of Maple View Middle
  School, because Wikidata names that building. A tag is on the feature it describes. A claimed ID is a
  number kept in another database, and it can point to a neighbour.
- *Distance now breaks a tie.* South Puget Sound Community College showed its Lacey campus, 7.9 km away,
  because that is a relation and the main campus is a way.

Step 3 is a yes or no, with the same 250 m setting as `point_outside_outline`. The closest feature does not
win: between a building and its grounds, a few metres say nothing. On the snapshot of 2026-12-22 the new order
changes 11 places, and none of them gains or loses an outline. Three gain a website and an address. Two lose
visit info: Tahoma loses the middle school's, and Denny Substation loses its address.

The order only chooses between linked features. It cannot help where the only link is wrong, for example
where a new business still carries the QID of the one it replaced. Nor does it help where a wrong area beats
the right feature because that has no outline: Tarboo Creek still shows Tarboo Wildlife Area. Both need a
rule of their own before any page shows opening hours.

The other shown links are kept in curated with `is_main = false`, so a later milestone can still use
them. Filling a gap in the main feature from them is not part of this phase: it would help 65 places,
but would mix two features on one page without saying so.

### 8. Cross-check findings

```
ops.osm_finding
  run_id, qid, feature_id, kind, detail, license 'ODbL-1.0'
  primary key (run_id, qid, feature_id, kind)
```

| Kind | Meaning | Links today |
|---|---|---|
| `id_disagreement` | The claimed feature names another item. Held back. | 11 |
| `too_far` | A point or area more than 10 km away. Held back. | 18 |
| `point_outside_outline` | The point is over 250 m outside the outline. Still shown, unless it is held back for another reason. | 66, including the too-far areas |
| `different_feature` | Wikidata and OSM name different features for the place, with none in common. Recorded against each claimed feature. | 11 places |
| `claim_not_found` | The claimed ID is not in the extract, or has no tags. | 35 |

- Every link is checked, not only the main feature's, and one link can have several findings.
- Distance runs from the Wikidata point to the nearest part of the feature, and is 0 inside an outline.
- Findings are recorded even when the drop guard stops the run.
- They have their own table because they are computed using OSM, and `ops.rejected_record` is not part
  of the OSM layer (ADR rule 2). `ops.quality_check_result` and `ops.pipeline_runs` only ever get
  totals from this job, never feature data. **(my call)** I read ADR rule 2 as covering data about
  individual features, not totals such as "4,254 places linked". A failed run's error message names the step and
  the kind of error, and leaves out text that could quote a feature.
- The README gets a query that lists them with Wikidata and OSM links. It also says that a fix in
  Wikidata must rest on evidence other than OSM (ADR rule 6).
- 250 m is configuration. At that distance the list is short enough to review by hand.

### 9. Drop guard and counts

- The number of places with a shown link must be at least 80% of the number now, per region
  (`osm_link_count_drop`). It uses the same rule, override and messages as `enrich`.
- `RunCounts` is reused: `discovered` = current places in the region, `fetched` = features matched,
  `rawInserted` = new raw rows, `enriched` = staging rows changed, `rejected` = links held back,
  `skipped` = claimed IDs not found.

### 10. Curated layer

`build-graph` rebuilds three more tables in its existing transaction, for curated items only:

```
curated.osm_feature   -- shown features: the data fields of staging, plus osm_url
curated.osm_link      -- shown links: qid → curated.item, feature_id → curated.osm_feature, is_main
curated.osm_extract   -- region, extract_id, snapshot_at, source_url, license; one row per region
```

- `curated.item` and every other existing table stay untouched, as ADR 0004 requires.
- `nearby` edges keep using the Wikidata point. Measuring from OSM outlines would make those edges
  OSM-derived.
- One new check, `osm_coverage` (INFO), reports the share of places with a link, an outline and visit
  info. There is no new blocking check. The curated OSM tables have the same `not null` and `check`
  constraints as the staging ones, so bad OSM data fails `enrich-osm` and never reaches the build.

### 11. Attribution and offering the data

- Every row in every `osm_*` table carries its license, and the snapshot is recorded, so M4 and M5 can
  credit OSM per field.
- The README gains the "© OpenStreetMap contributors, ODbL" notice and the command that exports the
  `osm_*` tables on request (ADR rules 7 and 8).

## Testing

- **Unit tests:**
  - line parsing in both formats, including escapes;
  - field rules;
  - duplicate shapes;
  - matching in both directions, and multi-value tags;
  - main-feature order;
  - each finding's rule, given a distance.
- **Script test:** the real image runs on a tiny hand-written OSM XML file with an area relation, a
  closed way, a stream relation and an untagged node. A corrupt file must fail.
- **Job tests** (real Postgres, fake download server):
  - first run;
  - unchanged re-run: no download, 0 raw rows, 0 staging changes;
  - a moved outline with an unchanged version;
  - change and change back;
  - a feature deleted upstream;
  - bad checksum;
  - osmium failure;
  - distances just under and over 250 m and 10 km, computed by PostGIS;
  - the drop guard at its boundaries.
- **License boundary test:** build the graph with and without OSM staging rows, and assert that every
  non-`osm_*` curated table is identical.
- **Live run by Dylan:** results should be close to the table above.

## Risks and limits

- **Docker becomes a runtime need of this job**, not only of tests and the local database.
- **Disk and time:** about 1.3 GB of temporary space, and one to three minutes per run.
- **Bigger regions cost more.** The export reads the whole extract, so time and disk grow with its
  size. For Japan, use Geofabrik's sub-regions. Decide in M7.
- **Features cut by the extract's border** may have no outline.

## Left to the builder

- Class and package layout, and where the shared drop guard moves.
- Exact SQL, batch sizes, timeouts and log wording.
- How the text format for relations is parsed.
- Fixture contents.
