# The OpenStreetMap name check, measured

Date: 2026-12-24. Judged by Claude, from the data of both sides; Dylan can overrule any line. Names and IDs of features:
© OpenStreetMap contributors, [ODbL](https://www.openstreetmap.org/copyright). The decisions are in
`pipeline/src/main/resources/osm/name-review.tsv`, which holds OpenStreetMap names and so is under the ODbL too.

**The question:** a place shows an address, website and wheelchair access from OpenStreetMap. When does the feature belong to
something else? 1,413 places have such visit information.

## The first rule: "the names share a word"

It would have hidden 39 places. All 39 were judged, and 50 random ones of those it showed.

| | Right place | Wrong place | Unclear |
|---|---|---|---|
| 39 hidden | 28 | 7 | 4 |
| 50 shown, at random | 50 | 0 | 0 |

So about three of four hidden places were right. And 0 wrong in 50 still allows a true rate of up to about 6%.

## The better rule

Two names fit if they are the same, or if every telling word of the shorter one is in the longer one. Words such as "park",
"school", "hotel", "Seattle" are not telling. What each step settles:

| Names compared | Places settled |
|---|---|
| Our name with the feature's name | 1,286 |
| + our Wikipedia title | 14 |
| + the feature's other current names (`alt_name`, `official_name`, `short_name`, ...) | 5 |
| **Fits, shown without review** | **1,305** |
| Goes to review | 108 |

987 of the 1,305 have the same name on both sides. The other 318 pairs were all read: one is a wrong match (Tarboo Creek, a
wildlife area), and two are right buildings under the name of a tenant.

**An old name is no proof.** `old_name` alone fits in 4 cases. Three are the same building. The fourth is Capitol Cider,
where a new bar carries the old name and the old Wikidata ID. So an old name only sends a place to review.

**Signals that agree are no proof either.** Of the seven wrong matches of the first rule, four are named by both sides and lie
within 10 m: a new business sits at the same spot and keeps the old ID.

## After the final review: homes

*Note, 2026-12-24.* What was missed: the 987 pairs with the same name had never been read, and the `never` list had been
made only from texts. The check asks whether place and feature are the same, never whether someone lives there.

The rule now: a house or a landing place goes on the `never` list unless its text says that it is public today (museum,
park, offices, hotel, public-use airport). Apartment buildings stay: they are not one person's home. That adds 40 places,
75 in all.

| Expected on the live data | Before | Now |
|---|---|---|
| Places suggested | 1,748 | 1,719 |
| Left out as `exception` | 32 | 61 |
| Places with visit info shown | 1,372 | 1,355 |

The checks stay at 1,302 names fit, 74 confirmed and 37 rejected, and the music hooks at 34.

## The live run

*2026-12-25.* `enrich-osm`, then `build-graph`, on the live database. The numbers above were calculated with the extract of
2026-12-22; this run downloaded the one of 2026-12-25.

| | Calculated | Live |
|---|---|---|
| Names fit | 1,302 | 1,305 |
| Confirmed by a decision | 74 | 74 |
| Rejected by a decision | 37 | 37 |
| Waiting for a review | 0 | 0 |
| Places with visit info shown | 1,355 | 1,358 |
| Places suggested | 1,719 | 1,719 |
| Music hooks | 34 | 34, with the same texts |

**The three more** are works of public art that had no visit info in the older extract: Olympic Iliad, Eye Benches I, II and
III, and Love & Loss. Their names are the same on both sides, apart from a comma. No place lost its visit info.

- **Hidden as intended:** no place on the `never` list is suggested or shows visit info. Capitol Cider and Raygun Lounge,
  both rejected by a decision, show none either.
- **All 111 decisions still apply.** Cascadia College is now linked to another feature, because the old one is gone from the
  extract. The new one has the same name and address.
- **Homes:** the query in the README returns the same 67 places as before the run, so there is no new one to judge.

## Where the rule lives

All in `pipeline/src/main/java/com/curiosityengine/pipeline/`:

| What | Where |
|---|---|
| Whether two names fit | `osm/NameCheck` |
| Which of the feature's tags are current and old names | `osm/OsmTagFields` |
| The order: a person's decision, then the names, else review | `osm/VisitChecker`, run by `enrich-osm` |
| Reading the decisions | `osm/NameReview` |
| Whether the visit info may be shown (`curated.osm_link.show_visit`) | `graph/OsmLayerBuilder`, run by `build-graph` |

A review is a line in `name-review.tsv`, then `enrich-osm` and `build-graph`. The steps and the query are in the
README, under [the name check](../../README.md#the-name-check-whose-visit-info-may-be-shown). Why it works this way:
[ADR 0009](../adr/0009-pipeline-decides-what-is-shown.md).
