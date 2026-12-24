# ADR 0006: Music and books — MusicBrainz and Open Library, their licenses, and links that do not come from Wikidata

- Status: Accepted by Dylan, 2026-12-23
- Date: 2026-12-23
- Spec: `docs/superpowers/specs/2026-12-23-m3c-reasons-to-go-design.md`
- Extends: ADR 0002 (typed edges) and ADR 0003 (raw storage and licensing per source)

## Context

M3c adds music and books. ADR 0003 set the pattern for new sources, but three questions are new:

1. Neither source has a revision number to check cheaply.
2. Open Library names no license for its data.
3. The useful music links come from MusicBrainz. ADR 0002 allows traversable edges only from listed Wikidata
   properties.

## Decision 1: Always fetch, and store only what changed

Both sources are fetched in full on every run. A raw row is added only when the content differs from that key's latest
row. MusicBrainz returns the same record with its fields in a different order each time, so the hash is taken after
sorting the fields. Without that, every run would store every venue again.

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | Fetch everything, compare content | About 130 MusicBrainz and 140 Open Library requests per run, a few minutes each, or half an hour and more for MusicBrainz when it is busy. Simple. |
| B | Full database dumps | No request limits, but gigabytes to load for a few hundred records. Worth it at many regions. |
| C | Skip records fetched recently | Fewer requests, but adds an age rule that decides what is stale. |

## Decision 2: Licenses

| Source | What we store | License field |
|---|---|---|
| MusicBrainz places, recordings, releases, events, artists, relationships | Names, titles, dates, IDs | `CC0-1.0`: its database page lists all of them as core data |
| MusicBrainz tags, ratings, annotations | Nothing | CC BY-NC-SA, so they are never requested |
| Open Library titles, authors, years, edition counts | These facts only | `none-named` |

**`none-named` (Dylan approved, 2026-12-23).** Open Library says the Internet Archive "does not assert any new
copyright or other proprietary rights" in the data, and warns that some contributions may carry rights of their own.
That is not a license.

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | Record `none-named`, store facts only, link back | True, and a query can find every such row if the position changes |
| B | Record `CC0-1.0` | Claims something the source does not say |
| C | Leave it empty | Breaks the rule that every record says where it stands |
| D | Leave books out | Safest, but loses them over facts such as titles and years |

Descriptions and cover images are not stored. They are more than facts, and nobody has cleared them.

## Decision 3: An edge from a source other than Wikidata

`recorded_here` links a place to an artist, from MusicBrainz. It is allowed because both ends are still identified by
Wikidata: the place by its MusicBrainz place ID (P1004), the artist by its MusicBrainz artist ID (P434). An artist
that matches no item, or more than one, gets no node and no edge. The Wikidata ID stays the only identity.

The edge type is fixed in code, and its `property` column is empty, as it is for `nearby`. At most three artists per
place are linked, so no artist becomes a hub of the kind ADR 0002 guards against.

**Alternative:** use only music links that Wikidata holds. It has 22 "recorded at" links for our places, against about
5,800 in MusicBrainz.

## Consequences

- Two places that share an artist are connected. Later quests can follow that link.
- The rule "a topic is curated only while a current place links to it" now has two kinds of link behind it. It moves
  to one database view, so that the build and the enrichment job cannot disagree.
- A new region needs an Open Library place suffix in its config, for example `(wash.)`.
- Many regions would make Decision 1 too slow and too heavy on both services. The answer then is option B.
