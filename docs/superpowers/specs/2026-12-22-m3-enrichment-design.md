# M3 — Enrichment: Wikipedia Summaries and Commons Images: Design

- Status: Accepted — built and merged to `main` (2026-12-22, merge 9d9ae5c); live runs done, numbers in the README. After the first live run Dylan also admitted the Free Art License and Commons "Attribution" (not GFDL); see ADR 0003, Decision 3. Approved by Dylan, 2026-12-22, with the drop-guard requirements in section 5 ("Drop-guard requirements"). The builder check is done and its findings are folded in.
- Date: 2026-12-22
- Builds on: `docs/superpowers/specs/2026-12-20-m2-curated-graph-design.md` (M2 curated graph)
- Decisions to record in: `docs/adr/0003-enrichment-sources-and-licensing.md` (written with the plan)

## Context

M2 produced a graph of 8,253 Puget Sound places and 458 topics. Each node has a label, a short
Wikidata description, and links, but nothing a person would read or look at. The API (M4) and the
discovery UI (M5) need item pages, and an item page without a summary or a picture is a bare list
of links. That's the anti-goal "a collection of interesting links".

The roadmap's M3 row listed five sources plus cross-source merging. Recon on the stored Wikidata
payloads (2026-12-22) showed that this was really three projects:

| Source | Places (8,253) | Topics (458) | What it takes |
|---|---|---|---|
| English Wikipedia sitelink | 3,577 (43%) | 365 | ID lookup, attach to the existing node |
| Commons image (P18) | 2,740 (33%); 2,670 distinct files | 254 | ID lookup, attach to the existing node |
| OSM ID (P402 / P10689 / P11693) | ~4,180 (~51%) | 26 | Real entity matching for the rest; ODbL share-alike decision |
| Open Library (P648) | 1 | 64 | New content type: books are not in the graph |
| MusicBrainz | 61 | 22 | New content type: music is not in the graph |

**Dylan's decision (2026-12-22):** M3 = Wikipedia summaries + Commons images. OSM matching becomes
M3b. Books and music become M3c. The roadmap is updated.

## Why

Item pages need human-readable content, with licensing handled correctly from day one, before M4
builds an API on top of the graph. This milestone also adds a second and a third source to the
pipeline. That proves the raw → staging → curated pattern generalizes beyond Wikidata: per-source
raw tables, incremental fetches, and license provenance on every record.

## Goals

1. A new `enrich` job fetches the English Wikipedia intro for every current place and topic that has
   an `enwiki` sitelink, and Commons file metadata (thumbnail, license, author) for every one with a
   P18 image.
2. **Incremental, by revision** (Dylan picked approach A, below). An `enrich` re-run with no
   upstream changes fetches zero Wikipedia extracts and inserts zero Wikipedia raw rows. Commons
   inserts a row only when the metadata we'd display actually changed (section 2).
3. Every summary and image carries its license, its source URL, and the attribution needed to
   display it legally.
4. Images whose license is not on an allow-list are rejected with a reason, never shown.
5. The curated graph exposes the summary and image per item, and `build-graph` gains checks that
   guard the license guarantee.
6. Enrichment never blocks the core graph: a failed or never-run `enrich` leaves items without
   summaries, not missing.

## Non-goals

- OSM, Open Library, MusicBrainz (M3b, M3c).
- Full article text, sections, or history. Only the lead section (intro) is stored.
- Languages other than English Wikipedia.
- Downloading or hosting image files. We store Commons URLs; the browser loads from Wikimedia.
- Multiple images per item. One image per item, the best P18 statement.
- Rendering. M5 builds the attribution component; M3 only stores what it needs.

## Anti-goals

- An image or excerpt appears without its license and attribution.
- A transient Wikipedia or Commons outage blocks a graph build, or wipes summaries that were fine.
- A summary from the wrong article is attached to an item. A stale or hijacked sitelink would make
  the page lie about the place.

## Approaches considered

**Keeping enrichment fresh** (the main choice; Dylan picked A):

| | Approach | Trade-off |
|---|---|---|
| **A (chosen)** | **Revision check**, like M2 ingest. Ask Wikipedia for each page's latest revision ID in cheap batches. Fetch only pages whose revision is newer than the one in raw. | Exact. An unchanged re-run fetches nothing. It reuses a pattern Dylan already defends from M2. Costs one extra lightweight request per 50 titles. |
| B | Refresh by age: re-fetch anything older than N days | Simpler, but up to N days stale, and most re-fetches return identical content. |
| C | Fetch once, never refresh | Simplest, but summaries never update. That cuts against M2's freshness work. |

An earlier sketch keyed freshness on the *Wikidata* revision. That was wrong: articles and files
change without their Wikidata item changing.

**Where enrichment runs** (my call):

| | Approach | Trade-off |
|---|---|---|
| **Separate `enrich` job (chosen)** | `ingest` → `enrich` → `build-graph`, each its own command and run | Failure isolation: a Wikipedia outage doesn't fail the Wikidata ingest. Each job can be re-run on its own. Same reasoning as keeping `build-graph` separate in M2. One more command to run. |
| A stage inside `ingest` | One command | Couples two upstreams' failures into one run. A slow Wikipedia makes every ingest slow. |
| Fetch live from the API at request time (M4) | No pipeline work | Contradicts ADR 0001's ingest-open-data strategy. No license validation before display, and no history. |

## Design

### 1. Source facts (checked against the live APIs on 2026-12-22)

- **Wikipedia** (`https://en.wikipedia.org/w/api.php`, MediaWiki Action API, `formatversion=2`):
  - `prop=info` returns `lastrevid` for up to **50 titles** per request. With `redirects=1`, the
    response maps redirected titles to their targets. `prop=pageprops&ppprop=wikibase_item`
    returns the page's own Wikidata QID.
  - `prop=extracts&exintro=1&explaintext=1` (TextExtracts) returns the plain-text lead section for
    at most **20 titles** per request (`exlimit` max = 20).
- **Commons** (`https://commons.wikimedia.org/w/api.php`):
  - `prop=imageinfo&iiprop=url|extmetadata&iiurlwidth=<w>` returns, for up to 50 files per request:
    - the original and thumbnail URLs;
    - the description page URL;
    - `extmetadata`, which holds `License` (a machine code such as `cc-by-sa-4.0` or `pd`),
      `LicenseShortName`, `LicenseUrl`, `Artist` (HTML), `Credit` (HTML), `AttributionRequired`,
      `UsageTerms`.
  - `prop=info` in the same request adds the file page's `lastrevid`.
- **A sample of 50 random Puget Sound P18 files:**
  - Licenses: 16 `cc-by-sa-3.0`, 14 `cc-by-sa-4.0`, 12 `pd`, 4 `cc-by-2.0`, 2 `cc-by-sa-2.0`,
    1 `cc-by-3.0`. The 50th lookup failed only because the sampling script left a stray line
    ending on the title, so all 50 sampled files exist.
  - Real file names contain non-ASCII punctuation, for example `Children’s Museum (2891578446).jpg`
    and `Tacoma, WA — St. Luke's …`. Titles must be percent-encoded as UTF-8: the probe mangled
    exactly these two by encoding them wrongly.
  - All 37 files with `AttributionRequired=true` had an `Artist`.
  - Public-domain files may have no artist, and none is required.

### 2. Freshness rules per source

- **Wikipedia, revision check (approach A).**
  1. For each title, a `prop=info` request (50 titles, `redirects=1`) gives its current
     `lastrevid`.
  2. Fetch a title's extract only if it has no raw row, or if its upstream revision is greater than
     the highest stored `lastrevid` for that title. This is the same `needsFetch` rule as M2.
  3. Fetch: `prop=extracts|info|pageprops`, 20 titles per request.
  - First run: about 3,942 titles → about 79 check requests + 198 fetch requests.
  - Unchanged re-run: about 79 check requests, 0 fetches.
- **Commons: always fetch, and dedupe in raw.** A Commons metadata request carries 50 files, the
  same batch size as a revision check would. A separate check would double the request count on
  the first run and save nothing on re-runs (about 54 requests either way). So `enrich` always
  fetches `prop=imageinfo|info`, and raw's `unique (file_name, payload_sha256)` drops unchanged
  payloads. The payload includes the file page's `lastrevid` and a fixed `extmetadata` key filter.
  Usually it changes only when the file page does. But Commons builds `extmetadata` partly from
  templates and translations, so a template edit can change it with no new file revision. Such a
  payload is stored as a new raw row. That is accurate history, not a bug: what we would show
  changed. The zero-insert goal is therefore strict for Wikipedia and "near zero" for Commons. The
  dedupe hash is computed over the payload with the volatile `touched` field removed; the payload
  itself is stored as received. *(Deviation from a literal reading of A; flagged for
  Dylan below.)*

### 3. Raw layer

One append-only table per source, mirroring `raw.wikidata_entity`. Each stores **one row per page
or file**: the element of the batch response's `pages` array, exactly as received.

```
raw.wikipedia_page
  id bigserial pk, title text not null        -- the title as requested (from the Wikidata sitelink)
  payload jsonb not null, payload_sha256 text not null
  lastrevid bigint generated always as ((payload->>'lastrevid')::bigint) stored
  source_url text not null, license text not null default 'CC-BY-SA-4.0'
  fetched_at timestamptz not null, run_id bigint not null references ops.pipeline_runs
  unique (title, payload_sha256); index (title, lastrevid)

raw.commons_file
  id bigserial pk, file_name text not null    -- P18 value, without the "File:" prefix
  payload jsonb not null, payload_sha256 text not null
  lastrevid bigint generated always as ((payload->>'lastrevid')::bigint) stored
  source_url text not null
  license text                                -- extmetadata License code as reported; null if absent
  fetched_at, run_id                          -- as above
  unique (file_name, payload_sha256); index (file_name)
```

Two notes on raw:
- **Keyed by title and file name, not by QID.** Two items can share a file. And if a sitelink
  changes to a different article, that is a different upstream record.
- **Redirects.** The API normalizes and redirects titles. The client maps each response page back
  to the title we requested, using the response's `normalized` and `redirects` lists, so raw is
  keyed by what we asked for.

### 4. Staging layer

**Parser changes.** `WikidataPlaceParser` and `WikidataTopicParser` add `image_file`: the P18 value
of the best statement, using the existing preferred-else-normal rule. New column on `staging.place`
and `staging.topic`. Like M2, staging is re-derived from raw on every ingest, so existing rows fill
in on the first M3 ingest without refetching anything.

**New tables.** One row per item (QID), re-derived from raw on **every** `enrich` run. That's M2's
rule B-1: only the network fetch is incremental.

```
staging.wikipedia_summary
  qid text pk, title text not null            -- the resolved article title (after redirects)
  page_id bigint not null, revision_id bigint not null
  extract text not null
  source_url text not null                    -- https://en.wikipedia.org/wiki/<title>
  license text not null                       -- 'CC-BY-SA-4.0'
  source_run_id bigint not null, updated_at timestamptz not null default now()

staging.item_image
  qid text pk, file_name text not null
  thumb_url text not null, original_url text not null, description_url text not null
  license_code text not null, license_name text not null, license_url text
  attribution_required boolean not null
  artist text, credit text                    -- plain text, see "Attribution text"
  source_run_id bigint not null, updated_at timestamptz not null default now()
```

**Targets.** The items `build-graph` would curate, using the same rule as
`GraphBuilder.insertTopics`:
- every current place (`retired_at is null`);
- every staged topic that is linked from a current place and is not itself a current place.

Of those, only items with a non-null `wikipedia_en_title` / `image_file` are targets. A QID appears
once per source. `staging.topic` is never pruned, so "every staged topic" would also enrich orphaned
topics, and the delete below would almost never fire for topics. The counts under this rule are
unchanged: 365 and 254 topics, checked 2026-12-22. Rows for QIDs that are no longer targets are
deleted on each successful run. *(Builder-check finding; my call.)*

**Pure parsers** (no I/O, fully unit-tested): `WikipediaSummaryParser`, `CommonsImageParser`. Each
returns `Parsed` or `Rejected(reason)`, like M1's parser.

| Rule | Reason recorded |
|---|---|
| Page is `missing` or `invalid` | `wikipedia: page missing` |
| Page's `wikibase_item` ≠ the item's QID (a stale or wrong sitelink; guards the "wrong article" anti-goal) | `wikipedia: sitelink mismatch` |
| Extract empty or blank after trim | `wikipedia: empty extract` |
| File `missing`, or no `imageinfo` | `commons: file missing` |
| `License` code not on the allow-list | `commons: license not allowed (<code>)` |
| `AttributionRequired=true` and both `Artist` and `Credit` blank | `commons: attribution missing` |

A rejected item's staging row is deleted, and the rejection is recorded (B-5 from M2).

**License allow-list** (config `curiosity.enrich.allowed-image-licenses`, matched against the
lower-cased `License` code): `pd`, `cc0`, and the `cc-by-<version>` and `cc-by-sa-<version>`
families. These cover every license in the sample. Anything else is rejected: GFDL-only,
non-commercial, custom, or missing. Wikipedia text is always CC BY-SA 4.0.

**Attribution text.** `Artist` and `Credit` arrive as HTML snippets, for example
`<a href="//commons…/User:X">X</a>`. Staging stores plain text: tags stripped, HTML entities
decoded, whitespace collapsed. Raw keeps the original HTML, so a richer rendering (keeping the
author link) can be re-derived later without refetching. Plain text is done with a small, tested
helper, not a new HTML library. (Decision for Dylan, below.)

**Rejections table.** `ops.rejected_record` is keyed `(run_id, qid)`. In one `enrich` run, a QID can
be rejected by both sources, so a `source` column is added (`wikidata` default for existing rows,
`wikipedia`, `commons`), and the primary key becomes `(run_id, source, qid)`.
- **The migration and `StagedPlaceRepository.recordRejection` must change in the same commit.** Its
  `on conflict (run_id, qid) do nothing` names the old key. Once the key changes, Postgres rejects
  that clause, and every ingest rejection would fail.
- Ingest passes `source = 'wikidata'` explicitly.
- Targets are deduplicated per source, so a QID is rejected at most once per source per run.

### 5. `enrich` job

`enrich [--accept-drop]` is global: topics are shared, the same as `build-graph`. It is
logged in `ops.pipeline_runs` as job `enrich`, with `region_code = null`.

1. Start the run.
2. Load targets from staging (above).
3. **Wikipedia:**
   - revision check (50 per request);
   - fetch the changed pages (20 per request);
   - insert into raw if new.
4. **Commons:** fetch all target files (50 per request), insert into raw if new.
5. **Parse** every target's latest raw row in memory: the highest `lastrevid`, then the newest
   fetch, as in M2's `latestPayloads`. Nothing is written yet. That's about 7k small rows.
6. **Drop guard** (Dylan picked option A, 2026-12-22). This is a per-source check: the number of
   rows that would be staged must be at least 80% of the rows staged now.
   - Checks: `summary_count_drop` and `image_count_drop`.
   - The check passes when the current count is 0 (the first run), or with `--accept-drop`.
   - If either check fails, the run is marked FAILED, naming the failed check, and **staging is not
     touched**.
   - The results are written to `ops.quality_check_result` under the enrich run's ID, the same
     table `build-graph` uses.
7. **Write staging:**
   - upsert the parsed rows;
   - delete the rejected ones and record each rejection;
   - delete rows whose QID is no longer a target.
8. Finish the run as SUCCEEDED with counts.

**Failure.** No job-wide transaction, as in ingest. Each write commits on its own, and a failure
marks the run FAILED with counts so far. Staging is written only in step 7, after the guard passes.
So a run that dies while fetching, or that the guard stops, leaves staging exactly as the last good
run left it, with only raw gaining rows. A crash during step 7 itself leaves some rows re-derived;
the next run repairs that, because staging is always re-derived from raw. Re-running is always
safe.

**Drop-guard requirements (Dylan, at approval):**
1. **Parse and validate before any staging write.** Steps 5–6 make no write to `staging.*`. Parsing
   and the rejection rules all run in memory first.
2. **Keep existing staging when validation fails.** When the guard stops a run, every row of
   `staging.wikipedia_summary` and `staging.item_image` is unchanged: its content, `source_run_id`
   and `updated_at`. That includes rows that would have been deleted.
3. **Keep the override explicit and documented.** `--accept-drop` is the only way past the guard.
   - There is no config default that disables it.
   - The run log records that the override was used: the check's `detail` says
     `overridden by --accept-drop`.
   - The README documents when to use it.
4. **Test the boundaries.** A unit test of the guard rule, plus integration tests for:
   - below 80% → fails;
   - exactly 80% → passes, because the rule is ≥;
   - above 80% → passes;
   - first run (current count 0) → passes;
   - below 80% with `--accept-drop` → passes and writes.
5. **Record a failed run accurately.** A guard failure leaves:
   - `ops.pipeline_runs` status FAILED, with the fetch and raw counts so far, `enriched = 0`, and
     an `error_message` naming the failed checks with their numbers (for example,
     `summary_count_drop: 1,200 of 3,900 (30%) < 80%`);
   - both checks' results in `ops.quality_check_result`;
   - the would-be rejections in `ops.rejected_record`, so the cause of the drop can be diagnosed.
     These are `ops` rows, not staging. *(My call.)*

   The CLI exits 1 and prints the failed checks. Raw keeps the rows it fetched: raw is history, and
   the next run won't re-fetch them.

**Why the guard sits here, not in `build-graph`:** if a source suddenly returns bad data (blank
extracts, a changed format), or a parser bug rejects most rows, the damage is stopped before it
reaches staging. `build-graph` is never held up by an enrichment problem (Goal 6). Its only
override, `--accept-drop`, keeps meaning "the place count really shrank".

**Counts.** `RunCounts` and `ops.pipeline_runs` gain `enriched` (staging rows upserted) and reuse
`fetched`, `raw_inserted`, `rejected` and `skipped`. Per-source numbers go in the log line. (My
call. Alternative: a per-source counts table. Not worth it for two sources.)

**HTTP.** Reuses `HttpFetcher`: the same User-Agent, politeness delay, and retries for 429/503 and
I/O errors. Endpoint URLs are configuration (`curiosity.wikipedia.api-url`,
`curiosity.commons.api-url`), overridden in tests to point at a fake server. The thumbnail width is
configuration (`curiosity.enrich.thumb-width`, default 800). MediaWiki can report errors in a 200
response (`{"error": …}`). The clients treat that as an `UpstreamException`.

**Ordering.** Run `ingest`, then `enrich`, then `build-graph`. Nothing enforces this. Running
`enrich` before any ingest finds no targets, and `build-graph` without `enrich` builds items without
summaries. The README documents the order.

### 6. Curated layer

Two new tables, rebuilt inside `build-graph`'s existing single transaction, after items. Readers see
the old graph until commit, as in M2.

```
curated.item_summary   (qid pk references curated.item, extract, title, source_url, revision_id, license)
curated.item_image     (qid pk references curated.item, thumb_url, original_url, description_url,
                        license_code, license_name, license_url, attribution_required, artist, credit)
```

They are populated with `insert … select` from staging, for QIDs that are curated items.

**Why separate tables, not new columns on `curated.item`:** `curated.item.license` means the license
of the Wikidata facts (CC0). Summaries and images each carry a different license. Keeping one
license per row lets M5's attribution component render each block from its own row, and an item
without enrichment has no row rather than five nulls.

### 7. Quality checks (added to `build-graph`)

| Check | Severity | Rule |
|---|---|---|
| `image_license_allowed` | blocking | every `curated.item_image` row has an allow-listed `license_code`, and has a non-blank `artist` or `credit` when `attribution_required`. Staging already enforces this; the check guards the anti-goal against a future bug in that path. |
| `enrichment_coverage` | info | share of places and of topics with a summary, and with an image |

The drop checks live in `enrich` (section 5, step 6), not here. `image_license_allowed` is the one
place enrichment can block a build. It is an invariant that never fails while the staging rules
work: a licensing violation must never be promoted, even if that holds back a build.

### 8. CLI

`PipelineCommand` gains `enrich [--accept-drop]`. Any other option → exit 2. Usage becomes
`ingest --region=<code> | enrich [--accept-drop] | build-graph [--accept-drop]`. Exit codes as
before: a run stopped by the drop guard exits 1 and names the failed check.

## Testing

**Unit tests:**
- `WikipediaSummaryParser`: normal page; missing; sitelink mismatch; blank extract.
- `CommonsImageParser`: each allow-list family; a disallowed code; a missing code; attribution
  required but missing; public domain with no artist (accepted).
- The HTML-to-text helper: links, entities, nested tags, whitespace.
- Redirect and normalization mapping back to the requested title.
- A title with non-ASCII punctuation (’, —) round-trips: it is encoded as UTF-8 and mapped back to the
  requested title.
- MediaWiki error-in-200 handling.
- The parsers' new `image_file`.
- The new checks in `QualityChecks`.

**Integration tests** (Testcontainers PostGIS plus a fake MediaWiki server alongside
`FakeWikidataServer`):
- first `enrich` stores and stages summaries and images;
- an unchanged re-run makes 0 extract requests and 0 raw inserts (the fake returns identical payloads);
- a bumped revision re-fetches only that page;
- a sitelink mismatch and a disallowed license are rejected, recorded with their source, and absent
  from staging;
- an upstream 503 storm fails the run and leaves the previous staging intact;
- an item whose sitelink is removed loses its summary on the next successful run;
- `build-graph` populates the curated tables;
- `image_license_allowed` blocks a build when a bad row is planted directly in staging;
- the drop guard, per "Drop-guard requirements" in section 5:
  - below, exactly at and above 80%;
  - the first run;
  - `--accept-drop`.

  A failing case asserts all of the following:
  - every staging row is identical before and after, including `source_run_id` and `updated_at`;
  - the run is FAILED with the expected `error_message` and counts;
  - the check results and rejections are recorded.

**Verification (live, after the build):**
- `ingest`, then `enrich` twice, then `build-graph`.
- Record in the README:
  - first-run and re-run durations and request counts;
  - rejected counts by reason;
  - coverage.
- Spot check the Space Needle (Q5317): its summary begins with the article's first sentence, and
  its image has a license and an attribution.

## Decisions for Dylan (recommendations applied above; change any)

1. **Commons always fetches and dedupes in raw**, instead of a separate revision check. That's
   section 2: the same request count, a simpler flow, the same "nothing changed, nothing stored"
   result.
2. **Image licenses use an allow-list**, rejecting everything else, versus a deny-list. A deny-list
   would let an unfamiliar license through. The allow-list cost nothing in the sample.
3. **Sitelink mismatch is a rejection**, not a warning. The guard is that the article's own Wikidata
   ID must match ours. A wrong summary is worse than none.
4. **Plain-text attribution via a small in-house helper**, versus adding jsoup (a new dependency).
   Raw keeps the HTML, so this is reversible.
5. **Decided by Dylan (option A):** the drop guard runs inside `enrich`, before staging is written,
   with its own `enrich --accept-drop`. The alternatives were blocking checks in `build-graph`
   with a separate flag (B), which holds back new places over an enrichment problem, and warnings
   only (C), which promotes a wipe silently.

## Left to the builder

- Class and package names (suggested: `enrich/` for the job and step classes, `mediawiki/` for the
  Wikipedia and Commons clients).
- Whether the Wikipedia and Commons clients share a small MediaWiki base class. Both speak the same
  Action API.
- `HttpFetcher` lives in the `wikidata` package but is source-agnostic. Moving it is optional and
  belongs in its own refactor commit if done.
- Migration numbering (V12 onward) and how migrations are split.
