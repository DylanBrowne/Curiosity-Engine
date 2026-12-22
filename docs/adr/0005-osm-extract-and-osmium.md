# ADR 0005: Fetching OpenStreetMap data — Geofabrik extracts, filtered with osmium in Docker

- Status: Decision 1 accepted (Dylan, 2026-12-22, option B). Decisions 2 and 3 are proposed, for
  Dylan to review with the M3b plan.
- Date: 2026-12-22
- Spec: `docs/superpowers/specs/2026-12-22-m3b-osm-design.md`
- License boundary: [ADR 0004](0004-osm-odbl-boundary.md)

## Context

M3b needs tags and outlines for about 4,700 OSM features that match our places. Phase 2 will need
features that match no place yet, such as murals and viewpoints. Our earlier sources are web APIs that
answer "give me these 50 items". OSM offers bulk files instead, and its public query server is not
meant for apps.

The numbers below were measured on 2026-12-22 with the Washington extract (367,582,010 bytes, snapshot
2026-12-21T21:22:51Z), in Docker with 2 GB of memory.

## Decision 1: Where the data comes from

| | Option | Trade-off |
|---|---|---|
| A | Overpass API, asked by ID | No new tool. But its main instance discourages use in apps, we would have to assemble outlines ourselves, and phase 2 would need a different fetch. |
| **B (chosen)** | **Geofabrik's regional extract, read with osmium** | The sanctioned bulk route. Each file is dated and has a checksum, so a run can be reproduced. osmium assembles the outlines. Phase 2 only changes the filter. Costs one new tool and a 351 MB download per refresh. |
| C | Geofabrik's extract, loaded with osm2pgsql | Applies OSM's daily changes. But it owns its tables and updates rows in place, which breaks our append-only raw layer. |

We ask for the `latest` URL, follow its redirect to the dated file, and record the dated URL, the MD5
and the snapshot time. The same file is never downloaded twice.

## Decision 2: How the features are selected

| | Option | Result |
|---|---|---|
| A | `osmium getid -r` with our IDs, then export | Killed: out of memory at 2 GB |
| B | `osmium tags-filter`, then export | Works only with about 836 MB of swap |
| **C (chosen)** | **Export everything as a stream with an on-disk node index, and filter the stream with `grep`** | 71 s, 1.26 GB peak, no swap |

- `grep` only narrows 4.8 GB to 47 MB. Java parses what is left and applies the real matching rules, so
  the rules stay in tested code.
- A second pass (about 2 s) reads relations as text, because osmium does not draw stream relations.
- Cost grows with the size of the extract, not with the number of places. Bigger regions should use
  Geofabrik's sub-regions.

## Decision 3: How osmium is run

| | Option | Trade-off |
|---|---|---|
| A | Install osmium on each machine | Nothing to build. But every machine needs its own install, and versions would drift. |
| **B (chosen)** | **A small image in this repo, started by the job with `docker run`** | One pinned version everywhere, and tests build the same image. The job now needs Docker at run time. |
| C | A Java library that reads the file format | No Docker. But we would write and maintain the outline assembly, which is the hard part. |

- The base image is pinned by digest and `osmium-tool` by version.
- The full command is configuration (`curiosity.osm.filter-command`). A server with osmium installed can
  run the same script without Docker, which M7 hosting may need.
- **The time limit is enforced inside the container.** Killing the `docker run` program does not stop
  the container it started. The command therefore wraps the script in `timeout`. Measured: exit code
  124, and no container left behind.
- The container gets no network access.
- osmium is GPLv3. We run it as a separate program and do not distribute the image.

## Consequences

- `enrich-osm` needs Docker, about 1.3 GB of free temporary space, and one to three minutes.
- `ingest`, `enrich` and `build-graph` do not need the image. A missing image fails only `enrich-osm`,
  with a message that names the build command.
- When Debian replaces `osmium-tool 1.18.0-1`, a fresh image build fails until the pinned version is
  updated. That is deliberate: a new osmium version can change shapes, so it should be a reviewed change.
- CI builds the image to test the script.
- Revisit (new ADR) if a region's extract no longer fits this approach, or if daily freshness is needed.
