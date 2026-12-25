# M4 — The API: Design

- Status: **Draft, waiting for Dylan's approval**
- Date: 2026-12-24
- Builds on: `docs/superpowers/specs/2026-12-19-curiosity-engine-design.md` ("Serving"), and the curated tables of M2
  to M3c
- Bound by: ADR 0002 (graph, and builds that replace it in one transaction), ADR 0003 (license per record) and ADR
  0004 (OpenStreetMap data stays in its own layer and carries its credit)
- New ADR, written with the plan: 0008 (a separate read-only API program that queries the curated tables live)

Items marked **(my call)** are the author's choices, not Dylan's. Dylan can overrule any of them.

## Context and why

The pipeline fills a graph of 8,253 places and 536 topics, but nobody can see it without SQL. M4 makes it readable for
other programs, first of all the web app of M5. The test for every part is Dylan's (2026-12-23):

> I want this app to expose people to new things or give them an idea of what surrounds them that they never knew
> existed.

So the API is not a door to the tables. It answers two questions: *surprise me with a place*, and *what is this, and
where does it lead?* Following the leads, page after page, is the discovery loop of the project design.

## Goals

1. **One request returns a place worth suggesting,** at random.
2. **One request returns everything a page needs:** the reason to go first, then what the place is, then where it
   leads.
3. **Following links up to 3 steps with recursive SQL,** showing the few best ways and not hundreds.
4. **Every piece names its source and license,** so that a client can credit it without knowing our tables.
5. **Documentation that comes from the code** (OpenAPI), readable in a browser.
6. The API can only read.

## Non-goals

- Search, "places near me", filters and paging. The discovery loop needs none of them yet.
- Accounts, collections and the personal feed (M6).
- Hosting. With it come rate limits, access from other web addresses (CORS) and a database user of its own.
- Outlines of places for a map. M5 decides what the map needs.
- New data, migrations or changes in the pipeline.

## Anti-goals

- A page where a fact has no source, or OpenStreetMap data without its credit.
- Sending someone to a door that is closed, or to a private home.
- "Surprise me" answering with a school district.

## What the data looks like

Measured on 2026-12-24 with read-only queries on the live database.

| | Count |
|---|---|
| Places / with a summary / picture / music moment / book | 8,253 / 3,434 / 2,716 / 58 / 58 |
| Places with none of these four | 4,120 |
| Places with a main hook / with a closing date | 58 / 7 |
| Places with a main OpenStreetMap feature / address with a street / website / opening hours | 4,254 / 1,101 / 1,038 / 494 |
| Links: `nearby` / all others | 45,004 / 1,541 |

Five facts shape the design:

1. **Half of the places have nothing to read or look at.** Parks, lakes, cemeteries, capes and mountains are the
   biggest groups among them. They can be worth a visit, but we have nothing to say about them yet.
2. **"Has something to show" is too weak a rule for suggestions.** It lets 4,133 places through, among them 166
   schools, 23 districts and 90 radio or TV stations.
3. **Three links reach too much.** From Puget Sound they reach 718 items. Without a ranking the list is noise.
4. **Following links is fast.** With all rules of section 6, half of the searches take 2 ms, 95 of 100 at most 4 ms,
   and the slowest of 920 took 15 ms.
5. **A few places carry another business's OpenStreetMap feature.** Wikidata's Raygun Lounge is "The Tilted Table"
   there. Of 1,413 places with an address, website or wheelchair access, 39 share no word with the feature's name.

## Approaches considered

**How the API gets its data** (Dylan picked A, 2026-12-24):

| | Approach | Trade-off |
|---|---|---|
| **A (chosen)** | **A separate read-only program queries the curated tables for each request** | Simple and always current. The link-following SQL is part of the API. Costs several small queries per page. |
| B | `build-graph` also stores a finished page per item | Least work per request, but data is stored twice and every change to a page needs a rebuild. Solves a speed problem we do not have. |

**How the documentation is made** (Dylan approved `springdoc-openapi`, 2026-12-24): springdoc reads the controllers,
so the documentation cannot fall behind the code. Writing the OpenAPI file by hand first suits teams that must agree
on it before building. Here one person builds both sides.

## Design

### 1. The module

A new Gradle module `api/` next to `pipeline/`, a Spring Boot web program started with `./gradlew :api:bootRun` on
port 8080. Package root: `com.curiosityengine.api`.

- **It shares no code with the pipeline.** What the two share is the database schema. The pipeline owns it and its
  migrations; the API never runs a migration.
- **It cannot write.** Its connections are opened read-only, and a test proves that a write is refused. **(my call)**
  A database user with only read rights comes with hosting.
- **It listens on this computer only** (`127.0.0.1`) until hosting is decided. **(my call)**
- Libraries: `spring-boot-starter-webmvc`, `spring-boot-starter-jdbc`, the PostgreSQL driver, and
  `springdoc-openapi-starter-webmvc-ui` 3.3.1, which is built with Spring Boot 4.2.0, the version we use. For tests
  only: `spring-boot-starter-webmvc-test`, Flyway and Testcontainers. SQL is written with `JdbcClient`, as in the
  pipeline.

### 2. The two requests

| Request | Answer |
|---|---|
| `GET /api/v1/items/{qid}` | The page of a place or topic |
| `GET /api/v1/suggestions/random` | The page of a random place worth suggesting, in the same form. Never cached. |

The documentation is at `/swagger-ui.html`, the OpenAPI file at `/v3/api-docs`.

**One request, one graph.** `build-graph` may replace the graph while a page is being read. All queries of a request
run in one read-only `REPEATABLE READ` transaction, so a page never mixes two builds. This works because the build
deletes and inserts rows; it does not truncate tables.

### 3. The page

Fields come in the order a page should show them. All fields are always there: a part we do not have is `null`, a list
is `[]`. Every item has a page, also one with nothing to read: its name, position and neighbors can still lead
somewhere. **(my call, shown to Dylan)**

| Field | Content | From |
|---|---|---|
| `qid`, `kind`, `label`, `description` | `kind` is `place` or `topic` | Wikidata |
| `hook` | The one sentence that is the reason to go, and its kind | `place_hook` |
| `closed` | When the place closed, as text: a year, a month or a day (`1968`, `1968-08`, `1968-08-31`). A client must show it next to the hook. | `venue_end` |
| `summary` | The Wikipedia intro, plain text | `item_summary` |
| `image` | Thumbnail, original, description page, artist and credit | `item_image` |
| `music` | Up to 3 moments, best first. One of them may be the hook. | `music_moment` |
| `books` | Up to 5, and whether each is about the place or written by the person | `book`, `book_link` |
| `location` | Latitude and longitude, `null` for a topic | Wikidata |
| `visit` | Section 4 | `osm_*` |
| `connected`, `connectedTotal` | Section 5 | `edge` |
| `nearby` | Up to 8 places within 1.5 km, closest first, with the distance in meters | `edge` |
| `trails` | Section 6 | `edge` |

**Sources.** `hook`, `closed`, `summary`, `image`, `visit` and each entry of `music` and `books` have a `source`:

```json
"source": { "name": "Wikipedia", "url": "https://en.wikipedia.org/wiki/Kingdome",
            "license": "CC-BY-SA-4.0", "licenseUrl": "https://creativecommons.org/licenses/by-sa/4.0/" }
```

The page has one more `source` for what comes from Wikidata itself: names, descriptions, positions, and the distances
in `nearby`, which are computed from the positions. Every link in `connected` and every step of a trail has a `source`
of its own, because links to artists come from MusicBrainz and the others from Wikidata; both are CC0. A Wikidata link
points to the item that states it, a MusicBrainz link to the page of the music moment behind it. All 97 have one.
Books keep the license `none-named`, with no license address (approved in M3c). An image uses the license name and
address of its own record.

**Small items.** `connected`, `nearby` and `trails` name other items in a short form: `qid`, `kind`, `label`,
`description`, and `hasContent`, which says whether its page has a summary, picture, music or book. They carry no
picture, because a picture must come with its credit. **(my call)**

An example, shortened:

```json
{
  "qid": "Q990430", "kind": "place", "label": "Kingdome",
  "description": "former stadium in Seattle, Washington",
  "hook": { "kind": "music", "text": "The Rolling Stones recorded here on 28 November 1997.", "source": { } },
  "closed": { "on": "2000-01-09", "source": { } },
  "connected": [
      { "relation": "architect", "direction": "out", "item": { "label": "NBBJ" }, "source": { } } ],
  "connectedTotal": 4,
  "trails": [ { "steps": [
      { "relation": "recorded_here", "direction": "out", "item": { "label": "NOFX" }, "source": { } },
      { "relation": "recorded_here", "direction": "in",  "item": { "label": "America's Car Museum" }, "source": { } }
  ] } ]
}
```

### 4. Visit information

`visit` holds what OpenStreetMap says about the place's main feature: the name it uses, its link, the address in
separate parts, the website, and wheelchair access. Its `source` names "© OpenStreetMap contributors", `ODbL-1.0` and
openstreetmap.org/copyright.

- **Only when the names fit.** `visit` is `null` if the feature has a name and that name shares no word with ours.
  Words under three letters and a short list, such as "the" and "Seattle", do not count. This keeps the anti-goal of
  M3b: no address of a different place. It hides 39 of 1,413 places, among them The Tilted Table, and also a few right
  ones that were renamed, such as Fir Lodge. Two different places that share a word still get through, so the name is
  shown too. **(my call)**
- **No opening hours.** A wrong one sends someone to a closed door, and nobody has checked yet whether the name rule
  is good enough for that. The documentation says that they are left out. **(my call)**
- **An address needs a street.** Without one, `address` is `null`. 93 places have only a part, such as a postcode.
  **(my call)**
- **`snapshotAt` is the date of the oldest extract in `curated.osm_extract`,** so the data is from that day or newer.
  There is one region, so today it is exact. A feature's own `extract_id` must not be used: it says when its content
  first appeared (V21). **(my call)**
- **Nothing from OpenStreetMap appears outside `visit`,** and nothing else appears inside it (ADR 0004, rule 3).
- The API documentation carries the OpenStreetMap notice and says how to get the whole layer (ADR 0004, rules 7 and
  8).

### 5. Connected items

The items one link away, without `nearby`. `direction` says how to read the link: `out` means this item's architect is
that one, `in` means this item is the architect of that one.

At most 20 are listed, and `connectedTotal` says how many there are. Seven items have more than 20; the busiest has 52.
Two items linked in two ways, which happens once, give two entries.

Order **(my call)**: `recorded_here`, `architect`, `creator`, `named_after`, `commemorates`, `main_subject`, `genre`,
`architectural_style`, `part_of`, then by label and QID.

### 6. Trails: following links

A trail is a way of 2 or 3 links from this item to another place. Example from the live data: *Paramount Theatre →
Soundgarden → Bear Creek Studio*.

Rules for a trail:

- Links count in both directions. `nearby` is used only as stored, and **at most once per trail**, because two
  "nearby" in a row only say "a bit further".
- No item appears twice, and none is on the list of exceptions (section 7).
- It ends at a place that can be suggested (section 7) and is not already one link away. Without the second half,
  Smith Tower's trails ended at buildings that its `nearby` list shows anyway.

Ranking **(my call, tried on live data)**:

1. trails without `nearby` first;
2. then the more special way: compare the item on the way with the most links (without `nearby`), fewer is better. An
   architect of 5 buildings says more than "Neoclassical architecture" with 30;
3. then the shorter one, then the QIDs along the way, so that the order is always the same.

Only the best trail to each end is kept, at most 2 trails start with the same item, and a page shows 5.

Not every page has a trail. Share of items with one, in random samples of 300 each:

| | Without `nearby` | Any |
|---|---|---|
| Places worth suggesting | 14% | 58% |
| All places | 9% | 42% |
| Topics | 45% | 91% |

So `trails` is often empty. The way on is then `nearby`, or another random place.

One recursive query does this. It stops at 3 links and never revisits an item, so it always ends. A statement timeout
of 2 seconds is the safety net.

### 7. Places worth suggesting

A place can be suggested if it has **a summary and a picture, or a music moment**, and is not on the list of
exceptions. 2,031 places pass the rule and 23 of them are exceptions, which leaves **2,008**.

| Rule | Places | Schools | Districts | Radio, TV |
|---|---|---|---|---|
| Anything to show at all | 4,133 | 166 | 23 | 90 |
| **Summary and picture, or music (chosen, my call)**, before exceptions | **2,031** | **69** | **1** | **11** |

This is stricter than the 4,133 Dylan was first told, because of the schools and districts. It needs no new data.
Books alone do not count. That costs little: only 3 of the 58 places with books lack a summary or a picture.

**The exceptions (my call).** A keyword search over names, descriptions and summaries, and a reading of its hits,
found 23 places that pass the rule and must not be suggested. The appendix lists them. They are kept in
`curiosity.suggestions.never`, by QID, each with its reason. The keywords alone are no rule: they also hit the Skagit
Valley Tulip Festival and an artwork called "The Wall of Death".

**What the list does.** It covers what the app puts forward by itself: no random suggestion and no trail leads to such
a place or through it. The place keeps its page, and it stays in `connected` and `nearby`, which describe the
surroundings as they are. `connectedTotal` counts it.

**Limits.** The list was made for Puget Sound, and a new region needs the same search. Nobody has read all 2,031, so
it catches only what a text says. 69 places are described as former, closed or demolished, and may still be suggested;
the description shows it, but only 7 of all places have a closing date. A better rule would use the kind of place, as
`pick-stories` does. The curated tables do not hold it, so that would need a migration and is a step for later.

### 8. When something is wrong

Errors use the standard problem format (RFC 9457), with a text that says what to do.

| Case | Status |
|---|---|
| Not a Wikidata ID (`Q` and digits) | 400 |
| No such item in the graph. It may have left with a newer build. | 404 |
| No place can be suggested, for example because the graph is empty | 503 |
| The database does not answer, or a query takes too long | 503 |

An error never shows SQL, table names or a stack trace.

## Testing

- **Against a real PostGIS** (Testcontainers), with the pipeline's own migrations, so a schema change that breaks the
  API fails the build. The tests put a small invented graph into the curated tables.
- **The page:** full, empty and topic pages; a closed place with a hook; the order and limit of `connected` and
  `nearby`.
- **Trails:** `nearby` at most once, no item twice, never longer than 3 links, each ranking step, no more than 2 with
  the same start, an end that must not be suggested.
- **Suggestions:** each part of the rule, the exceptions, the empty graph. **Visit:** names that fit and names that do
  not, a feature without a name, an address without a street.
- **Licenses:** a test walks through a full page and fails if a part has no `source`, or if a value from an `osm_*`
  table shows up outside `visit`.
- **Consistency:** a page read while a build replaces the graph shows only one of the two.
- **Read-only:** a write through the API's connection is refused.
- **Documentation:** the OpenAPI file builds, holds both requests and describes every field.
- **Live:** Claude can run the API against the live database, because it only reads, contacts nobody and costs
  nothing. Every one of the 8,789 pages must answer without an error, 95 of 100 within 50 ms.

## What the milestone should deliver

- `./gradlew :api:bootRun`, then a browser at `/swagger-ui.html` where "random" answers with a place and its trails.
- README: how to run it, the two requests, the OpenStreetMap notice, and the number of topics, which is out of date
  (458, now 536). The roadmap row, and ADR 0008, which also says that "places near me" is not in M4 although ADR 0002
  expected it.
- CI runs the tests of both modules.
- No change to the pipeline and no migration.

## Known weak points that M4 shows but does not fix

- **"Recorded here" can mean a concert.** The Kingdome's hook is a live recording by the Rolling Stones. The sentence
  is true, but it sounds like a studio. The wording belongs to `build-graph`.
- **Books about a town are a loose match** (README, Known limitations). They come late on the page for that reason.

## Left to the builder

Class and package names below the root, how the tests get the pipeline's migrations, the exact SQL, config keys not
named here, log wording, and the texts of the documentation and errors.

## Appendix: places that are never suggested

| Why | Places |
|---|---|
| A death, an attack or an accident, not a place | Q2616580 suicide of Kurt Cobain; Q7959702 Wah Mee massacre; Q4626722 2012 Seattle cafe shooting spree; Q7442121 Seattle Jewish Federation shooting; Q56050557 2018 Horizon Air Q400 incident; Q63358338 Seattle crane collapse |
| Its text says it is a private home today | Q85757593 Dr. Trueblood House; Q85759546 Erick Gustave Sanders Mansion; Q65043445 Helmer and Selma Steen House; Q65119141 Harry Vanderbilt Wurdemann House; Q6688413 Louis and Ellen Olson House; Q137604945 Luigi and Aurora Pagani House; Q6823823 Methodist Episcopal Church of Port Hadlock; Q85791726 Pacific Coast Company House No. 75; Q7376624 Rucker House; Q28457850 Sam Hill House; Q60521333 Engine House No. 8; Q7832594 Trafton School |
| A detention center | Q7060017 Northwest Detention Center; Q5440193 Federal Detention Center, SeaTac |
| The public cannot get in | Q124166450 Lake Burien, surrounded by private property; Q3568128 Wild Waves Theme Park, closed on 1 November 2026 |
| Not a place to go to | Q7971552 Washington's 43rd legislative district |
