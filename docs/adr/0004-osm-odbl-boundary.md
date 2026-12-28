# ADR 0004: OpenStreetMap data and the ODbL share-alike boundary

- Status: Accepted (Dylan, 2026-12-22): option A and its rules
- Date: 2026-12-22
- Spec: `docs/superpowers/specs/2026-12-22-m3b-osm-design.md`

## Context

M3b attaches OpenStreetMap (OSM) data to the places we already have. It uses outlines, opening
hours, address, website and accessibility, and cross-checks Wikidata points against OSM outlines.
OSM is licensed under the Open Database License (ODbL 1.0). Our other sources are Wikidata (CC0),
Wikipedia (CC BY-SA 4.0) and Commons (per file). The repo is public. A public REST API (M4) and a
web app (M5) will serve item pages, and the app may be hosted publicly.

The question is which parts of our database ODbL share-alike will cover, and what we must
publish because of it.

Sources were read 2026-12-22. Labels:
- **[ODbL]**: the license text, https://opendatacommons.org/licenses/odbl/1-0/
- **[OSMF]**: OSM Foundation community guidelines. These are the Foundation's own interpretation,
  not binding ("A court would make a final decision").
- **[Inference]**: our reading.

This is not legal advice.

### What the sources say

1. **Share-alike is triggered by public use, not by distributing a file.**
   - [ODbL] 4.4 applies when a Derivative Database is Publicly Used.
   - [ODbL] 4.4(c): publicly using a Produced Work made from a Derivative Database counts as using
     the Derivative Database.
   - [OSMF Produced Work guideline] says a result built for extracting the data "is a database and
     not a Produced Work".
   - [Inference] A JSON API that returns hours, addresses and outlines is a database. Calling the API
     or the web page a Produced Work would not avoid share-alike anyway.
   - So what decides our obligations is whether a Derivative Database exists, and how far it reaches.
2. **Our extract is "Substantial".**
   - [OSMF Substantial guideline] Fewer than 100 features is insubstantial, but only for a one-off
     extract: "we regard repeated small extractions as one big extraction".
   - We extract about 4,000–8,000 features systematically and refresh them. So ODbL applies in full.
3. **Data kept separate is a Collective Database.**
   - [ODbL] 4.5(a): a Collective Database need not be ODbL as a whole, but the OSM part still is.
   - [OSMF Collective Database guideline] Datasets stay independent if each data type is "either all
     OSM or all non-OSM".
   - The same guideline: references may be "by a database key", and joins done for performance "are
     equivalent to a reference".
   - Its example: your own phone numbers linked to OSM restaurants "are not subject to share-alike".
4. **Data made by comparing against OSM is derived from OSM.**
   - [OSMF Horizontal Map Layers guideline] gives two examples that must be shared: data added "based
     on comparison with OpenStreetMap data", and a layer of features "not found in the OpenStreetMap
     data".
   - Mixing sources within one feature type triggers share-alike "regardless of" layering.
5. **What a Derivative Database owes.** [ODbL] 4.6: offer every recipient, in machine-readable form,
   either the entire Derivative Database or the alterations and "the method of making the
   alterations ... including any additional Contents". [OSMF FAQ] This is offered on request.
   Unmodified OSM data can be pointed to at openstreetmap.org.
6. **Attribution.**
   - [ODbL] 4.3 requires a notice.
   - [OSMF Attribution Guidelines] The credit must name OpenStreetMap ("© OpenStreetMap contributors"
     is fine) and make the ODbL clear, for example by linking openstreetmap.org/copyright.
   - On maps the credit goes in a corner and must stay findable.
   - If OSM covers only some features, attribute those features.
7. **Do not copy OSM data into Wikidata.** [OSM wiki] Importing QIDs as links is fine.
8. **No published OSMF statement says CC BY-SA content may be added to a Derivative Database.**
   [ODbL] 4.4 forbids adding incompatible content.

## Options

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | **Separate OSM layer.** `raw.osm_*`, `staging.osm_*` and `curated.osm_*` tables hold everything from OSM or computed with it. They are linked to curated items by QID and joined only when read. Curated Wikidata-sourced columns never take an OSM value. | Fits the Collective Database guideline. Share-alike covers the OSM layer only. Wikidata data, Wikipedia text and our graph keep their own licenses. Costs one join when reading, and a rule every later change must respect. |
| B | **Merge OSM fields into `curated.item`**, for example `opening_hours` and `outline` columns on the place row. | Simplest to query. But a single per-row fallback ("OSM hours, else Wikidata hours") or one coordinate corrected from OSM makes `curated.item` a Derivative Database. Then it must be ODbL, offered whole to every user, and can't hold CC BY-SA Wikipedia text (point 8). Too easy to break by accident. |
| C | **Use OSM data without storing it**: fetch it live when serving. | No stored derivative, but the same obligations apply to what is served. It adds a live upstream dependency at request time, and Overpass's main instance discourages app use. It also gives up the raw → staging → curated pattern. Rejected. |

## Decision: A, with these rules

1. **Everything from OSM lives in `*.osm_*` tables** under license `ODbL-1.0`, with its source and
   fetch time recorded, like every other raw row. That covers tags, geometry, the extract's version,
   and links that come from an OSM feature's `wikidata=` tag.
2. **Everything computed using OSM also lives there.** That includes the point-outside-outline flag
   and the ID-disagreement flag (point 4). They are ODbL data, so their table is offered with the rest
   of the OSM layer.
3. **One property, one source.** A property is all OSM or all non-OSM (point 3).
   - The item's location stays the Wikidata point; the OSM outline is a separate property.
   - Opening hours come only from OSM, never as a fallback to Wikidata.
   - A cross-check flag never changes a Wikidata-sourced value in curated. A human fixes it upstream,
     in Wikidata, from Wikidata-side evidence.
4. **Links from Wikidata's own OSM-ID claims (P402, P10689, P11693) are CC0 data** and may live in
   Wikidata staging. A link found only through an OSM `wikidata=` tag is OSM data (rule 1).
5. **Wikipedia text never goes into an `osm_*` table.** Combining the two only happens when serving.
6. **Never push OSM-derived data to Wikidata or into anything we publish as CC0.**
7. **Meet 4.6 by publishing the method and offering the layer.**
   - The pipeline code is public, which covers the method.
   - The README and API docs say how to get the OSM layer (an export of the `osm_*` tables) on
     request, plus the extract version it was built from.
8. **Attribution.**
   - API responses that carry OSM fields include a per-field source and license marker, or an
     `attribution` object.
   - Item pages credit OSM next to OSM-sourced fields; maps carry a corner credit.
   - The README and API docs carry the notice.
   - This joins the M5 attribution component.

## Open questions (sources are ambiguous)

1. **"Unmodified form."** The ODbL defines a Collective Database as containing the OSM data in
   unmodified form. It is unclear whether parsing `opening_hours` or reprojecting geometry counts as a
   modification. The Trivial Transformations guideline would say no, but its status is inconsistent
   (listed as endorsed, but its own page says "proposal stage"). Rules 1 and 2 keep us safe either
   way, since a modified layer is still bounded to `osm_*`.
2. **How fine-grained "data type" is.** We treat "location point" (Wikidata) and "outline" (OSM) as
   different properties. The Regional Cuts guideline was not read.
3. **Map tiles** (M5) fall under the separate OSMF Tile Usage Policy. Decide this in M5.
   *Note, 2026-12-27:* answered in [ADR 0014](0014-web-app-and-its-map.md). The map comes from OpenFreeMap and not from
   OpenStreetMap's own servers, so that policy does not apply. The corner credit of rule 8 stays.
4. **Commercial hosting** would warrant a real legal review.

## Related decision, not made here

How OSM data is fetched was decided later, in [ADR 0005](0005-osm-extract-and-osmium.md): the Geofabrik extract. These
were the options when this ADR was written:
- **Overpass API:** the main instance is "for use by the OSM community", and usage in apps is
  discouraged.
- **Geofabrik Washington extract:** `washington-latest.osm.pbf`, 351 MB, with near-daily
  snapshots and change files. Using it needs a PBF reader, which would be a new dependency.

## Consequences

- Every M3b and later change that touches OSM data has to pass rules 1–6. Code review checks them,
  and a test asserts that no curated Wikidata-sourced column is written from an `osm_*` table.
- The API and web app join the OSM layer when they read; there is no denormalized OSM column on
  `curated.item`.
- Phase 2 (OSM-only places) produces OSM-derived records under rule 2. They stay in the OSM layer
  even when the app shows them as discoveries.
