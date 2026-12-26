# ADR 0009: The pipeline decides what is suggested and whose visit info is shown

- Status: Accepted by Dylan, 2026-12-25
- Date: 2026-12-24
- Spec: `docs/superpowers/specs/2026-12-24-m4-api-design.md`, sections 4, 7 and 8 (part 1)
- Evidence: [the name check, measured](../m4/osm-name-check.md)

ADR 0008 is reserved for the API and comes with the next part.

*Note, 2026-12-25.* The API exists now and is described in [ADR 0008](0008-separate-read-only-api.md). `build-graph`
stores the exceptions in `curated.suggestion_exception` (migration V34), because no trail of the API may lead through
one. The list itself is still configuration, and every build fills the table anew.

*Note, 2026-12-26.* A picture is no longer needed to be suggested, but somebody must have read the place's summary, and
`curated.suggestion_exception` also holds the schools and the places that are gone, closed or no destination. See
[ADR 0012](0012-nearby-and-little-known-places.md).

## Decision

`build-graph` and `enrich-osm` decide which places are suggested and whose visit info (address, website, wheelchair
access) may be shown, and they store the answer. The API, which is not built yet, will only read it.

| Answer | Decided by | Stored in |
|---|---|---|
| May this place be suggested? | `build-graph`, five rules | `curated.suggestion` |
| Do the names of place and feature fit, or did a person decide? | `enrich-osm` | `staging.osm_link.visit_check` |
| May the visit info be shown? | `build-graph`, from the check and the exception list | `curated.osm_link.show_visit` |

**In doubt it hides.** Dylan's rule is that a wrong address is worse than a missing one: a missing address costs the
reader a search, a wrong one sends someone to another business or to a private home. The same goes for suggestions:
a place left out will still have its page, a private home put forward by the app cannot be taken back.

## Context

A feature linked to a place by ID is not always the place. A new business can sit at the same spot and keep the old ID.
And much of what has a page is not somewhere to go: a disaster, a school, a restaurant that is gone, a private home.

Measured on the live database on 2026-12-24, before the first live run of this code:

- 1,413 places have visit info from OpenStreetMap. The names fit for 1,305. The other 108 go to review.
- **Neither agreement of both sides nor a small distance is proof.** A first rule ("the names share a word") found
  seven wrong matches. Four of them are named by both Wikidata and OpenStreetMap and lie within 10 m.
- **An old name is no proof.** `old_name` alone fits in 4 cases. Three are the same building. The fourth is Capitol
  Cider, where a new bar carries the old name and the old Wikidata ID.
- 987 of the 1,305 have the same name on both sides. All 318 others were read: one is a wrong match, and two are right
  buildings under the name of a tenant.
- The suggestion rules leave 1,719 of 8,253 places (1,748 before the final review put 40 more places on the list).

## Options

### Where the rules run

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | In the pipeline, which stores the answer | The rules need data the API should not read: the kinds of a place are in `staging`, and a feature's full tags are only in `raw`. The answer is the same for every request, so it is computed once. It can be counted and checked before readers see it. A changed rule needs a new run. |
| B | In the API, on each request | A changed rule takes effect with a restart. But the API would need staging or new columns, repeat the work on every request, and no build could be blocked when a rule goes wrong. |

### How a match is trusted

| | Option | Trade-off |
|---|---|---|
| A | The names alone | Free and automatic. But it hides right places: of the 39 the first rule hid, 28 were right. |
| B | Combined signals: both sides name it, it is close, an old name fits | Shows more without a person. The measurements above show that each signal also holds for wrong matches. |
| **C (chosen)** | Names that fit are trusted, a person decides the rest, and nothing else shows visit info | Two names fit if they are the same, or if every telling word of the shorter one is in the longer one. The signals only go into the finding, to help the reviewer. It costs review work, and a place stays hidden until someone does it. |

### Where the exceptions and decisions live

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | Configuration (`application.yml`) for the suggestion lists, a file (`name-review.tsv`) for the match decisions, both in the repository | Every entry has a reason, is reviewed in a pull request and gives the same result in every build. A change needs a commit and a run. |
| B | A database table | Editable while the system runs. But it has no history unless we build one, a new database starts without the decisions, and somebody has to write the tool that edits it. |
| C | A language model judges each place | Would cover a new region by itself. It can be wrong without a trace, costs money or needs a local model, and can answer differently the next time. In M3c a model's picks missed the check twice (ADR 0007). |

The suggestion lists are configuration and the match decisions are a file of their own because the decisions hold
OpenStreetMap names, so that file is under the ODbL (ADR 0004).

## Rules worth defending

- **A decision counts for one place, one feature and the name the feature had.** If OpenStreetMap renames the
  feature, it may now be another business. The decision is void, the visit info is hidden and the place goes back to
  review, even if the new names fit.
- **A `hide` is not lost when the place gets another feature.** If there is no decision for this place and feature, but
  there is a `hide` for the place and another feature, the link goes to review, even if the names fit. A `show` for
  another feature changes nothing. `enrich-osm` warns how many decisions match no main link.
- **A number alone can still make two names fit,** such as "Fire Station No. 8" and "Pier 8", because the other words
  are not telling. On the 1,413 live pairs only two matches rest on that (Engine House No. 11 / Fire Station No. 11, and
  The 5 Point Cafe / The 5 Point), and both are right. So the measured rule was
  kept: a change nobody has measured could be worse than the known gap.
- **A place on the `never` list shows no visit info,** whatever the check says. The check asks whether place and
  feature are the same, never whether someone lives there. So the list hides the visit info of the places somebody put
  on it, and a home that nobody has put on it, and whose name fits, is shown. A house or a landing place goes on the
  list unless its text says that it is public today (museum, park, offices, hotel, public-use airport). Apartment
  buildings stay: they are not one person's home.
- **A link without a check is hidden.** That is every link from before this change, until `enrich-osm` runs again.

## Consequences

- **A new region needs its own lists:** the common words of its names (`common-name-words`), its own review of the
  matches and its own exceptions. The lists here were made for Puget Sound.
- **A changed rule does nothing until the job that applies it has run.** For the name check and its word lists and
  decisions that is `enrich-osm`, then `build-graph`. For the suggestion rules, their lists and the hooks it is
  `build-graph`.
- **A second guard on the build:** `suggestion_count_drop` blocks a build that would suggest less than 80% as many
  places as now. It catches what the place count does not, such as lost images or a wrong setting. `--accept-drop`
  overrides it.
- **ADR 0004 holds.** The check result and `show_visit` live in `osm_*` tables. `curated.suggestion` and
  `curated.place_hook` read no `osm_*` table.
- **The rules find what the texts and names say.** A shop that closed last month can still be suggested.
- **The `never` list is kept by hand.** After every run that adds places or gives them a summary or picture, someone
  must look for new houses and landing places. The README has a query for it.
- **The first entries are Claude's judgment.** Claude decided the first 111 matches in `name-review.tsv` and made the
  `never` list, from the data and texts at hand and without visiting a place. Dylan can overrule any line.
