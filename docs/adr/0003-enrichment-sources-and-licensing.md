# ADR 0003: Enrichment — per-source raw, revision check vs. always-fetch, license allow-list, drop guard in `enrich`

- Status: Accepted
- Date: 2026-12-22
- Spec: `docs/superpowers/specs/2026-12-22-m3-enrichment-design.md`

## Context

M3 adds English Wikipedia intros and Commons image metadata to the curated graph. It is the second
and third upstream source after Wikidata, so these decisions set the pattern for M3b (OSM) and M3c
(Open Library, MusicBrainz), and for the attribution component in M5:

1. Where raw data from each source is stored.
2. How each source is kept fresh without refetching everything.
3. Which images are allowed to be shown.
4. Where enrichment runs, and where its safety check lives.

## Decision 1: One append-only raw table per source, keyed by what we asked for

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | `raw.wikipedia_page` and `raw.commons_file`, one row per page or file as received, keyed by requested title / file name | Mirrors `raw.wikidata_entity`. Two items that share a file share one raw row. A changed sitelink is simply a different title. Each source has its own columns (`lastrevid`, license). |
| B | One generic `raw.source_payload (source, key, payload)` table | One table to maintain, but loses typed per-source columns and indexes, and every query filters on `source`. |
| C | Key raw by QID | Duplicates a shared Commons file per item, and ties raw history to a Wikidata link that can change. |

Redirects and normalization are resolved in the client: each response page is mapped back to the title
we requested, using the response's `normalized` and `redirects` lists.

## Decision 2: Wikipedia by revision check; Commons by always-fetch and dedupe

| | Option | Trade-off |
|---|---|---|
| **A (chosen for Wikipedia)** | Ask for each page's `lastrevid` (50 titles per request), fetch extracts (20 per request) only for pages with no raw row or a newer revision | Exact: an unchanged re-run fetches zero extracts and inserts zero raw rows. Same `needsFetch` rule as M2. |
| B | Refresh by age | Simpler, but stale for up to N days, and most re-fetches return identical content. |
| C | Fetch once | Summaries never update. |
| **D (chosen for Commons)** | Always fetch metadata (50 files per request) and let `unique (file_name, payload_sha256)` drop duplicates | A separate check would carry the same 50 files per request, so it would double the first-run requests and save nothing on re-runs. |

Two details on Commons dedupe:
- **The hash excludes the volatile `touched` field.** MediaWiki bumps `touched` for reasons that
  change nothing we display. Hashing it would store a new raw row on every run. The **stored payload is
  the one received**, including `touched`. The cost: a stored row's `touched` can be older than
  upstream's.
- **Metadata can still change without a new file revision**, because Commons builds `extmetadata` partly
  from templates. Such a payload is stored as a new row. That is accurate history. So the zero-insert
  goal is strict for Wikipedia and "near zero" for Commons.

A file that is missing upstream in this run (flagged `missing`, no `imageinfo`, or absent from the
response) is rejected as `commons: file missing` without parsing any older raw row. Raw stays the
derivation source for files that exist.

## Decision 3: Image license allow-list; sitelink mismatch is a rejection

Commons images are accepted only if the lower-cased `License` code matches the configured
allow-list (`curiosity.enrich.allowed-image-licenses`). The default is `pd`, `cc0`, and the `cc-by-<version>`
and `cc-by-sa-<version>` families, with an optional port suffix such as `-de`. Wikipedia text is always
`CC-BY-SA-4.0`.

Amendment (Dylan, 2026-12-22, after the first live run): 20 images had no `License` code at all, only
a `LicenseShortName`. Dylan admitted the Free Art License (`FAL`) and Commons' `{{Attribution}}`
license, and kept GFDL out (it requires the full license text to travel with the image). The
mechanism is an explicit map, `curiosity.enrich.license-codes-by-short-name` (default `FAL=fal`,
`Attribution=attribution`), consulted only when the code is absent; the mapped code must still pass
the allow-list, which gains `^fal$` and `^attribution$`. Images licensed this way always require
attribution: `{{Attribution}}` files arrive without the `AttributionRequired` flag, though credit is
that license's one condition. A rule that derives codes from any name was rejected: it would turn
"CC BY-SA 3.0 IGO" into `cc-by-sa-3.0-igo`, which the CC BY-SA pattern would silently admit.
Dylan then decided CC BY-SA 3.0 IGO stays excluded too, so it is deliberately absent from the map.

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | Allow-list; everything else rejected with `commons: license not allowed (<code>)` | An unfamiliar license is never shown by accident. Costs nothing on the 50-file sample, which was all allowed. |
| B | Deny-list of known-bad licenses | An unfamiliar or new license passes. |
| C | Accept anything, display the license | Violates "never show an image without a usable license". |

Related rules, all rejections recorded in `ops.rejected_record` with a `source` column (the primary
key became `(run_id, source, qid)`):
- `wikipedia: sitelink mismatch` when the article's own Wikidata ID differs from ours. A wrong summary
  is worse than none.
- `commons: attribution missing` when attribution is required and both `Artist` and `Credit` are blank.
- **URL scheme rule.** Image URLs must be `http(s)://` or protocol-relative (`//`). A bad
  thumbnail, original or description URL rejects the image as `commons: bad url`. A bad license URL is
  dropped (stored null), since the license code and name still identify the license.
- Attribution `Artist` and `Credit` arrive as HTML. Staging stores plain text from a small tested
  helper (no jsoup, no new dependency). Raw keeps the HTML, so this is reversible.

The `image_license_allowed` blocking check in `build-graph` re-verifies the allow-list and the
attribution rule on every curated image. Staging already enforces both, so the check only guards
against a future bug in that path.

**M5 escaping requirement.** `attribution` (`artist`, `credit`) and `extract` are plain text, but may
contain literal `<` and `&` characters from the source. The M5 frontend must escape them when
rendering and must never insert them as HTML.

## Decision 4: A separate `enrich` job, with the drop guard inside it

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | `ingest` → `enrich` → `build-graph`, each its own run and command | A Wikipedia outage does not fail the Wikidata ingest. Each can be re-run alone. One more command. |
| B | A stage inside `ingest` | Couples two upstreams' failures. A slow Wikipedia slows every ingest. |
| C | Fetch live at request time | Contradicts ADR 0001 and gives no license validation before display. |

The **drop guard** compares the number of rows that would be staged with the number staged now, per
source (`summary_count_drop`, `image_count_drop`). It requires at least 80% (`next >= ceil(0.8 × current)`).
It passes when the current count is 0, or with `enrich --accept-drop`.

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | Guard inside `enrich`: parse in memory, check, then write staging | A source returning bad data or a parser bug stops before staging is touched. `build-graph` is never held up by an enrichment problem. Existing summaries survive. |
| B | Blocking checks in `build-graph` with a separate flag | Holds back new places over an enrichment problem, and staging is already wiped by then. |
| C | Warnings only | Promotes a wipe silently. |

No `staging.*` write happens before the guard passes. A guard failure leaves staging unchanged
(content, `source_run_id`, `updated_at`), marks the run FAILED with an `error_message` naming the
checks and numbers, and still records the check results and would-be rejections in `ops`.
`--accept-drop` skips only this guard. Parsing, the license allow-list and `image_license_allowed`
still apply. The override is recorded in the check's `detail`.

## Consequences

- Wikipedia freshness costs one `prop=info` request per 50 titles on every run.
- Commons costs one request per 50 files on every run.
- Enrichment rows carry their own license per row, in `curated.item_summary` and `curated.item_image`,
  separate from `curated.item.license` (CC0 Wikidata facts).
- Raw gains rows even when the drop guard stops a run, and the next run does not refetch them.

## Known limitations

- **A transient blank extract is sticky.** If Wikipedia briefly returns a blank extract for a page,
  it is stored as that revision's raw row, and the title is not refetched until the article's next
  edit. Remedy: delete that title's latest `raw.wikipedia_page` row and re-run `enrich`.
- **Redirect retargeting is not detected.** If a redirect is changed to point at another article
  without a revision change on the requested title, we keep the stored summary.
- **The Commons query does not use `redirects=1`.** A renamed file is rejected as
  `commons: file missing` until Wikidata's P18 value is updated.
- **A→B→A same-revision staleness.** If a file's metadata changes with no new file revision (for
  example a template edit) and then changes back, the second payload's hash is already in raw, so
  nothing is inserted. The latest row (highest `lastrevid`, then newest fetch) is still B, so staging
  keeps showing B until the file next changes. Rare, and self-correcting on the next real change.
