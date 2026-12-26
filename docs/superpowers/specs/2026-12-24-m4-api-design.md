# M4 — The API: Design

- Status: **Approved by Dylan, 2026-12-24, with four changes,** worked in the same day and marked **(Dylan's
  change)**: no schools below college, a distance range, hooks that make people want to go, a better OpenStreetMap
  name check. The open question of section 8 was answered the same day: hooks are written, and in Claude Code, not
  through the API.
- Date: 2026-12-24
- Builds on: `docs/superpowers/specs/2026-12-19-curiosity-engine-design.md` ("Serving"), and the curated tables of M2
  to M3c
- Bound by: ADR 0002 (graph, and builds that replace it in one transaction), ADR 0003 (license per record) and ADR
  0004 (OpenStreetMap data stays in its own layer and carries its credit)
- Evidence: `docs/m4/osm-name-check.md`, the judged OpenStreetMap matches
- New ADRs, written with the plan: 0008 (a separate read-only API program that queries the curated tables live) and
  0009 (the pipeline decides what may be suggested, and which OpenStreetMap matches are trusted). Part C adds 0011
  (hooks are written in Claude Code), which replaces 0007. (Planned as 0010, which the database users took on 2026-12-26.)
- Changed on 2026-12-25 by the plan for part B, `docs/superpowers/plans/2026-12-25-m4b-api.md`, which Dylan approved.
  Each change is a note with that date at the place it changes. The text around it is the design as it was approved.

Items marked **(my call)** are the author's choices, not Dylan's. Dylan can overrule any of them.

## Context and why

The pipeline fills a graph of 8,253 places and 536 topics, but nobody can see it without SQL. M4 makes it readable for
other programs, first of all the web app of M5. The test for every part is Dylan's (2026-12-23):

> I want this app to expose people to new things or give them an idea of what surrounds them that they never knew
> existed.

So the API is not a door to the tables. It answers two questions: *surprise me with a place*, and *what is this, and
where does it lead?* Following the leads, page after page, is the discovery loop of the project design.

## Goals

1. **One request returns a place worth suggesting,** at random, and within a distance range if the user gives one.
2. **One request returns everything a page needs:** the reason to go first, then what the place is, then where it
   leads.
3. **Following links up to 3 steps with recursive SQL,** showing the few best ways and not hundreds.
4. **Every piece names its source and license,** so that a client can credit it without knowing our tables.
5. **Documentation that comes from the code** (OpenAPI), readable in a browser.
6. The API can only read.

## Non-goals

- Search, a list of "places near me", filters and paging. The random request takes a distance, and that is all the
  discovery loop needs for now.
- Accounts, collections and the personal feed (M6).
- Hosting. With it come rate limits, access from other web addresses (CORS) and a database user of its own.
  *Note, 2026-12-25:* the database user came already, see section 1.
- Outlines of places for a map. M5 decides what the map needs.
- New sources. The pipeline changes only in the three ways of section 1.

## Anti-goals

- A page where a fact has no source, or OpenStreetMap data without its credit.
- Sending someone to a door that is closed, or to a private home.
- "Surprise me" answering with a high school, a school district, or a place that no longer exists.
- A hook that nobody would leave the house for.

## What the data looks like

Measured on 2026-12-24 with read-only queries on the live database.

| | Count |
|---|---|
| Places / with a summary / picture / music moment / book | 8,253 / 3,434 / 2,716 / 58 / 58 |
| Places with none of these four | 4,120 |
| Places with a main hook / with a closing date | 58 / 7 |
| Places with a main OpenStreetMap feature / address with a street / website / opening hours | 4,254 / 1,101 / 1,038 / 494 |
| Links: `nearby` / all others | 45,004 / 1,541 |

Six facts shape the design:

1. **Half of the places have nothing to read or look at.** Parks, lakes, cemeteries, capes and mountains are the
   biggest groups among them. They can be worth a visit, but we have nothing to say about them yet.
2. **"Has something to show" is too weak a rule for suggestions.** It lets 4,133 places through, among them 166
   schools, 23 districts and 90 radio or TV stations.
3. **Three links reach too much.** From Puget Sound they reach 718 items. Without a ranking the list is noise.
4. **Following links is fast.** With all rules of section 6, half of the searches take 1 ms, 95 of 100 at most 4 ms,
   and the slowest of 920 took 17 ms.
5. **A few places carry another business's OpenStreetMap feature.** Wikidata's Raygun Lounge is "The Tilted Table"
   there. At least 7 of the 1,413 places with an address, website or wheelchair access do.
6. **The hooks we have are weak.** "Dosenöffner recorded here on 29 July 2017." is one of only 58.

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

### 1. What gets built, and in which order

| Part | What | Changes the database |
|---|---|---|
| **A. Pipeline** | It decides which places may be suggested, which OpenStreetMap matches are trusted, and which music hooks are good enough | Yes, three small migrations. They only add: a table of suggestions, how well known an artist is, and the result of the name check. |
| **B. API** | The new module, with two requests | No |
| **C. Written hooks** | Hooks written in Claude Code, once Dylan has judged 20 of them, section 8 part 2 | Yes, one more |

Each part is its own branch and pull request. B needs A.

*Note, 2026-12-25: part B does change the database.* `build-graph` stores the exceptions of section 7 in a new table,
`curated.suggestion_exception` (migration V34). No trail may lead through one (section 6), but the list is a setting of
the pipeline, and a copy of it in the API could fall behind. Allowing only suggested places on the way would need no
table, but then only 40% of the suggested places have a trail and not 60%. A second migration, V35, makes the database
user below.

**Why the pipeline decides, and not the API (my call).** The rules need data that only staging has, such as the kinds
of a place. The results are the same for every request, and `build-graph` already works this way for hooks. The API
then only reads the answer, and changing a rule needs one rebuild of the graph, not a new API.

**The API module.** A new Gradle module `api/` next to `pipeline/`, a Spring Boot web program started with `./gradlew
:api:bootRun` on port 8080. Package root: `com.curiosityengine.api`.

- **It shares no code with the pipeline.** What the two share is the database schema. The pipeline owns it and its
  migrations; the API never runs a migration.
- **It cannot write.** Its connections are opened read-only, and a test proves that a write is refused. **(my call)**
  A database user with only read rights comes with hosting.

  *Note, 2026-12-25: the user comes now,* with migration V35. `curiosity_api` can read 13 tables and nothing else. The
  pipeline's user is a superuser, and a read-only connection is only a setting that any session may switch off. So one
  hole in the API would open the whole database. Testing with the restricted user also shows every missing right at
  once.
- **It listens on this computer only** (`127.0.0.1`) until hosting is decided. **(my call)**

  *Note, 2026-12-25: so does the database.* `docker-compose.yml` opens its port on this computer only. Before, Docker
  opened it on every network the computer is in, unless a firewall blocks it, and the superuser has a default password
  that is in the public repository.
- Libraries: `spring-boot-starter-webmvc`, `spring-boot-starter-jdbc`, the PostgreSQL driver, and
  `springdoc-openapi-starter-webmvc-ui` 3.3.1, which is built with Spring Boot 4.2.0, the version we use. For tests
  only: `spring-boot-starter-webmvc-test`, Flyway and Testcontainers. SQL is written with `JdbcClient`, as in the
  pipeline.

### 2. The two requests

| Request | Answer |
|---|---|
| `GET /api/v1/items/{qid}` | The page of a place or topic |
| `GET /api/v1/suggestions/random` | A random place worth suggesting: `{ "distanceKm": …, "place": { the page } }`. Never cached. |

The documentation is at `/swagger-ui.html`, the OpenAPI file at `/v3/api-docs`.

**The distance range (Dylan's change).** The random request takes four optional values: `lat` and `lon`, the user's
position, and `minKm` and `maxKm`, the range. For example, `?lat=47.608&lon=-122.335&minKm=10&maxKm=20` asks for a
place worth a small trip from downtown Seattle; 197 places fit. Within 2 km there are 446, around Port Townsend within
5 km 11, around North Bend 6.

- Without a position the whole graph counts, and `distanceKm` is `null`. A range without a position is an error (400).
- Either end of the range may be left out. The ends belong to the range.
- The distance is a straight line, not the way by road, and the documentation says so. PostGIS measures it on the
  position we store, with the index that ADR 0002 planned for this.

  *Note, 2026-12-25: without the index.* PostGIS measures the distance to every suggested place, which took about 4 ms
  for each of six ranges. With the index it took 1.4 to 52 ms: faster for a small range far from Seattle, slowest for a
  small one in Seattle. The steady 4 ms is fast enough everywhere. ADR 0008 has the measurements, and says when to look
  again.

- If nothing lies in the range, the answer is 404 and says how far away the closest place is. It never widens the
  range silently. **(my call)**
- **A position is private.** The API uses it for the one query, and neither stores nor logs it. A test checks the log.
  With hosting, the web server's own log needs the same care, because the position stands in the address of the
  request.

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

*Notes, 2026-12-25:*

- **`nearby` changed on 2026-12-26** (ADR 0012): up to 8 places worth going to within 5 km, picked anew at each request, each with its
  hook if it has one.
- **There is no field `closed`.** The table above and the example below still show it. It would be filled for 7 places
  and wrong for 2: KEXP and the Hall of Justice studio are in use. None of the 7 is suggested, and the summaries of the
  other 5 already say "was".
- **A hook is not always one sentence.** Some music hooks have two, such as the one with an album in section 8, part 1.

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

### 4. Visit information, and the name check (Dylan's change)

`visit` holds what OpenStreetMap says about the place's main feature: the name it uses, its link, the address in
separate parts, the website, and wheelchair access. Its `source` names "© OpenStreetMap contributors", `ODbL-1.0` and
openstreetmap.org/copyright.

**The rule: a wrong address is worse than a missing one.** So `visit` is there only if the match is trusted, and in
doubt it is `null`. `enrich-osm` decides that, in this order:

1. **A person decided.** `pipeline/src/main/resources/osm/name-review.tsv` holds the decisions, `show` or `hide`,
   each with a reason. A decision counts for one place, one feature and the feature's name at that time. If
   OpenStreetMap changes the name, the decision is void and the place goes back to review.
2. **The names fit.** They are the same, or every telling word of the shorter one is in the longer one. Compared are
   our name and our Wikipedia title with the feature's current names (`name`, `alt_name`, `official_name`,
   `short_name` and the like). Generic words such as "park", "school", "hotel" and "church" are not telling, nor are
   "Seattle" and the other names of the region. Both word lists are configuration, the second one per region.
3. **Everything else goes to review and is hidden until then.** It becomes a finding of a new kind, `name_mismatch`,
   in the list of findings that `enrich-osm` writes today. The finding says whether both sources name each other, how
   far apart they are and whether an old name fits. The strongest cases come first, but no signal shows a place by
   itself.

Measured on all 1,413 places with visit information (`docs/m4/osm-name-check.md`):

| | Places |
|---|---|
| The names fit | 1,305 |
| ...of these wrong or misleading, found by reading all 318 pairs that differ, and now hidden by decision | 3 |
| To review: names do not fit, or the feature has none | 108 |
| ...judged as the same place, shown | 74 |
| ...judged as wrong, unclear or a private home, hidden | 34 |
| Trusted matches | 1,376 |
| ...of these on the list of section 7, hidden too | 4 |
| **Shown in the end** | **1,372** |

Three points the measurement settled:

- **Our Wikipedia titles help more than OpenStreetMap's other names:** 14 places against 5. They need no new data.
- **Old names are only a hint.** They fit in 4 cases, and one is wrong: Capitol Cider is now a bar called "a stir",
  which carries the old name. Fir Lodge, a right one, is shown by a decision.
- **Agreeing signals are only a hint.** Four of the seven wrong matches of the first rule are named by both sides and
  lie within 10 m.

More rules:

- **No visit information for a place on the list of section 7.** That hides it for the places somebody put on the
  list, such as private homes. A home that nobody has put on it, and whose name fits, is shown. **(my call)**

  *Note, 2026-12-24, after the final review.* What was missed: the 987 pairs with the same name had never been read,
  and the list had been made only from texts, so homes were suggested or had their address shown. The rule now: a
  house or a landing place goes on the list unless its text says that it is public today (museum, park, offices,
  hotel, public-use airport); apartment buildings stay, because they are not one person's home. That adds 40 places,
  75 in all. Expected on the live data: 1,719 suggested (left out: 6,222 nothing to show, 118 school, 131 gone, 2
  closed, 61 exception) and 1,355 places with visit information shown. The numbers above and in section 7 are the
  earlier measurements.
- **No opening hours.** A wrong one sends someone to a closed door. With this check they become possible, and that is
  a step of its own. **(my call)**
- **An address needs a street.** Without one, `address` is `null`. 93 places have only a part, such as a postcode.
  **(my call)**
- **`snapshotAt` is the date of the oldest extract in `curated.osm_extract`,** so the data is from that day or newer.
  There is one region, so today it is exact. A feature's own `extract_id` must not be used: it says when its content
  first appeared (V21). **(my call)**
- **ADR 0004 holds.** The result of the check is computed from OpenStreetMap data, so it lives in the `osm_*` tables,
  and the review file is under the ODbL. Nothing from OpenStreetMap appears outside `visit`, and nothing else inside
  it.
- The API documentation carries the OpenStreetMap notice and says how to get the whole layer (ADR 0004, rules 7 and
  8).

### 5. Connected items

The items one link away, without `nearby`. `direction` says how to read the link: `out` means this item's architect is
that one, `in` means this item is the architect of that one.

At most 20 are listed, and `connectedTotal` says how many there are. Seven items have more than 20; the busiest has
52. Two items linked in two ways, which happens once, give two entries.

Order **(my call)**: `recorded_here`, `architect`, `creator`, `named_after`, `commemorates`, `main_subject`, `genre`,
`architectural_style`, `part_of`, then by label and QID.

### 6. Trails: following links

A trail is a way of 2 or 3 links from this item to another place. Example from the live data: *Paramount Theatre →
Soundgarden → Bear Creek Studio*.

Rules for a trail:

- Links count in both directions. `nearby` is used only as stored, and **at most once per trail**, because two
  "nearby" in a row only say "a bit further".
- No item appears twice, and none is on the list of section 7.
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
| Places worth suggesting | 16% | 60% |
| All places | 9% | 42% |
| Topics | 45% | 91% |

So `trails` is often empty. The way on is then `nearby`, or another random place.

One recursive query does this. It stops at 3 links and never revisits an item, so it always ends. A statement timeout
of 2 seconds is the safety net.

### 7. Places worth suggesting

`build-graph` writes them to a new table, `curated.suggestion`. A place is in it if it passes all five rules, checked
in this order:

| Rule | Drops | Left |
|---|---|---|
| 1. It has a summary and a picture, or a music moment | 6,222 | 2,031 |
| 2. It is no school below college level **(Dylan's change)** | 118 | 1,913 |
| 3. Its summary does not say that it is gone **(my call)** | 131 | 1,782 |
| 4. It has no closing date **(my call)** | 2 | 1,780 |
| 5. It is not on the list of exceptions **(my call)** | 32 | **1,748** |

**Rule 2, schools.** Wikidata says what kind a place is. Thirteen kinds stand for schools below college, such as high
school, middle school, one-room school and school building; they are configuration. Colleges, universities, their
buildings and art colleges with degrees stay. A school stays too if anyone of any age can go to its events or classes.
That takes a person's decision, so these are listed with a reason:

| Stays | Why |
|---|---|
| Q21070919 Nihon Go Gakko, Seattle | Japanese classes for children and adults, in a community center |
| Q5350989 El Centro de la Raza | Cultural center in a former school |
| Q65120585 Vincent School | Used as a community center |
| Q5315114 Dungeness School | Run by the local museum |
| Q85812269 University Heights Center | Community center in a former school. Its summary does not mention classes, so this one rests on Claude's knowledge. |

**Rule 3, gone.** Wikipedia writes "Tin Table *was* a restaurant" about what is gone, and "*is* a former hotel" about
what still stands. So a place is dropped if the first sentence says "was a", "was an", "was the" or "was one". The
first words of all of them were read: nearly all are gone. In doubt a place is left out. Three that clearly still
stand are listed and stay: Fort Casey, St. Edward Seminary and Majestic Bay Theaters. The rule works in any region
with English summaries.

**Rule 5, the exceptions.** 35 places that the other rules do not reliably catch: disasters and deaths, private homes,
places the public cannot enter, and a few that are neither college nor open to everyone. The appendix lists them with
reasons.

*Note, 2026-12-25: the exceptions are 94 now,* after the 75 of the note in section 4. Added are 18 sites on active
military bases and one Navy ship in service, because the public cannot get in. Museums on a base stay, because they take
visitors. Expected on the live data: 1,700 suggested places. The whole list with its reasons is `never` in
`pipeline/src/main/resources/application.yml`; the appendix holds the first 35.

**What the rules do.** They cover what the app puts forward by itself: random suggestions and the ends of trails. No
trail leads through a place on the list of exceptions. Every place keeps its page and stays in `connected` and
`nearby`, which describe the surroundings as they are.

*Note, 2026-12-26 (ADR 0012):* no longer so for `nearby`. It shows only places that may be suggested. Trails do not lead
through a school, a gone or closed place or one that is no destination either. A photo is not needed any more to be
suggested, but somebody must have read the place's text and found that one may go there.

**Checks.** `build-graph` reports how many places each rule drops. If the number of suggestions falls by more than
20%, the build is blocked, like today for the number of places.

*Note, 2026-12-25: one more check.* `suggestion_exceptions_found` warns about an exception that matches no item. If
Wikidata merged a private home into another ID, it would otherwise come back without anyone knowing.

**Limits.** The lists were made for Puget Sound, and a new region needs its own look. Nobody has read all 1,748 yet;
writing the hooks (section 8) will do that, and what it finds goes on the list. The rules find what the texts say, so
a shop that closed last month can still be suggested.

### 8. Hooks that make people want to go (Dylan's change)

**What is wrong today.** 58 places have a hook. 24 of them name an artist without a Wikipedia article, or belong to a
place that is gone or a school. And all are worded like a catalog: "The Doors recorded here on 5 June 1970."

**The test for every hook:** would a curious person who reads only this sentence think about going? It must name
something to see, do or stand in front of, or a story that changes how the place looks.

**Part 1: better music hooks. In part A, free.**

- Only places from `curated.suggestion` get one, so none for the Kingdome.
- Only artists with a Wikipedia article count. Among a place's moments, the artist with articles in the most languages
  wins: at The Crocodile that is Nirvana, not Kawabata Makoto. Wikidata's answer already holds that number, and it is
  CC0.
- Events without an artist, such as "PAX Prime 2014 (2014)", are no hooks.
- New wording. If the exact day is known: "Nirvana played here on 4 October 1992." With an album of that day: "Nirvana
  played here on 31 October 1991. You can still hear that show on “Live at the Paramount”." At a recording studio or
  radio station, and without an exact day, the sentence stays as it is: "“Badmotorfinger” by Soundgarden was partly
  recorded here in 1991." It also stays for a release that was only partly recorded here, because the record does not
  say that the album is that show.
- 34 places keep a hook. The moments stay on the page either way.

**Part 2: written hooks for all other places (Dylan's decision, 2026-12-24).**

Only 34 of 1,748 suggestions would have a hook after part 1. In M3c a small model copied the best Wikipedia sentence,
and 14 of 20 were good where 16 were needed. The weak point is the copying: encyclopedia sentences are not written to
make anyone go. So hooks are now written, from facts in the same texts. That replaces an anti-goal of M3c, "a sentence
shown as history that no source ever wrote".

| Approach | Trade-off |
|---|---|
| **Claude Opus 5.6 writes them in Claude Code (Dylan's choice)** | No API cost; it uses Dylan's Claude plan. The result is a file in the repository, so every hook can be read and corrected in a pull request, and every build gives the same result. It does not run by itself: a new place has no hook until the next session. |
| A job that asks the Claude API | Runs by itself for new places. About $15 to $30 for all, and paid again for every new version of the instructions. |
| A larger model copies a sentence | Cannot invent. Keeps the weak point. |
| Music hooks only | Free. 98% of the suggestions have no hook. |

How it works:

- **The rule** is `docs/m4/hook-rule.md`: only what the summary says, something to see or do, and in doubt no hook.
- **The file** has one line per place: the hook, the exact words of the summary it rests on, the article's revision,
  and the model. A place without a hook has the reason instead, so nobody reads it twice.
- **The build checks every line,** because a language model can invent. The words it rests on must still be in the
  current summary. Every number and every name in the hook must be there too. A hook that fails is left out and
  counted. So an edit of the article removes a hook only if it touches those words.
- **The page says it:** "Written by AI from the Wikipedia article", with the link. A hook is a changed version of the
  article's text, so it is under CC BY-SA 4.0.
- **The check cannot see everything,** such as a true number in a wrong claim. That is what the gate is for.

**The gate.** Nothing is published until Dylan has read 20 hooks of random new places and at least 16 are good.
**Passed on 2026-12-24: 19 of 20** (`docs/m4/written-hooks-trial.csv`). Of the first 42 places drawn, 20 have a hook
and 22 have none. So about half of all suggestions will have one.

Random suggestions come only from places that have a hook, as long as the range holds any. **(my call)**

*Note, 2026-12-25: this comes with part C.* Today only 34 places have a hook, so "random" would always show the same
few. Until then every suggested place in the range is equally likely.

**What becomes unused:** the job `pick-stories`, its tables and the library for the Claude API. Part C proposes what
to remove.

### 9. When something is wrong

Errors use the standard problem format (RFC 9457), with a text that says what to do.

| Case | Status |
|---|---|
| Not a Wikidata ID (`Q` and digits) | 400 |
| No such item in the graph. It may have left with a newer build. | 404 |
| A position or range that makes no sense: only one of `lat` and `lon`, a range without a position, `minKm` above `maxKm`, a negative number | 400 |
| No place in the range | 404, with the distance of the closest one |
| No place can be suggested at all, for example because the graph is empty | 503 |
| The database does not answer, or a query takes too long | 503 |

An error never shows SQL, table names or a stack trace.

## Testing

- **Against a real PostGIS** (Testcontainers), with the pipeline's own migrations, so a schema change that breaks the
  API fails the build. The tests put a small invented graph into the curated tables.
- **The page:** full, empty and topic pages; a closed place with a hook; the order and limit of `connected` and
  `nearby`.
  *Note, 2026-12-25:* without the closed place, because there is no field `closed` (section 3).
- **Trails:** `nearby` at most once, no item twice, never longer than 3 links, each ranking step, no more than 2 with
  the same start, an end that must not be suggested.
- **Suggestions:** each of the five rules, both lists, the block at a 20% drop, the empty graph.
- **Distance:** both ends of the range, one end only, no position, nothing in the range, the position not in the log.
- **Name check:** the same names, telling and generic words, accents, "St." and "Saint", numbers that differ, an old
  name, a feature without a name, a decision, a decision that is void because the name changed. The judged pairs are
  test data: none that was judged wrong may be shown.
- **Hooks:** the best-known artist wins, "played" and "recorded", no hook at a place that is gone.
- **Written hooks:** words that are no longer in the summary, a number and a name that are not there, a place that
  left the suggestions.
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
  (458, now 536). The roadmap row, and ADRs 0008 and 0009. ADR 0008 also says that M4 uses the position index of ADR
  0002 for the distance range, not for a list of "places near me".
  *Note, 2026-12-25:* it says instead why the distance range does not use that index (section 2).
- CI runs the tests of both modules.
- A pipeline run of `enrich-osm` and `build-graph` that Dylan starts, with the numbers of sections 4, 7 and 8 as the
  check. Neither contacts a new service nor costs money.

## Known weak points that M4 shows but does not fix

- **Most suggested places have no hook** until part C is built, and about half never get one.
- **Books about a town are a loose match** (README, Known limitations). They come late on the page for that reason.

## Left to the builder

Class and package names below the root, how the tests get the pipeline's migrations, the exact SQL, config keys not
named here, log wording, and the texts of the documentation and errors.

## Appendix: places that are never suggested

| Why | Places |
|---|---|
| A disaster, an attack or a death, not a place | Q2616580 suicide of Kurt Cobain; Q7959702 Wah Mee massacre; Q4626722 2012 Seattle cafe shooting spree; Q7442121 Seattle Jewish Federation shooting; Q56050557 2018 Horizon Air Q400 incident; Q63358338 Seattle crane collapse; Q46014043 2017 Washington train derailment; Q13381733 I-5 Skagit River Bridge collapse; Q15978276 Oso mudslide |
| Its text says it is a private home today | Q85757593 Dr. Trueblood House; Q85759546 Erick Gustave Sanders Mansion; Q65043445 Helmer and Selma Steen House; Q65119141 Harry Vanderbilt Wurdemann House; Q6688413 Louis and Ellen Olson House; Q137604945 Luigi and Aurora Pagani House; Q6823823 Methodist Episcopal Church of Port Hadlock; Q85791726 Pacific Coast Company House No. 75; Q7376624 Rucker House; Q28457850 Sam Hill House; Q60521333 Engine House No. 8; Q7832594 Trafton School |
| A detention center | Q7060017 Northwest Detention Center; Q5440193 Federal Detention Center, SeaTac |
| The public cannot get in | Q124166450 Lake Burien, surrounded by private property; Q3568128 Wild Waves Theme Park, closed on 1 November 2026; Q5430151 Fairfax Bridge, closed in 2025 |
| Gone, but its first sentence does not say so | Q7442111 Seattle Hotel; Q28448684 Firland Sanatorium; Q5026948 Camp 6 Logging Museum; Q122943681 Statue of Christopher Columbus; Q1231675 Dix, a sunken steamer |
| Neither a college nor open to everyone | Q16254912 Ramtha's School of Enlightenment; Q14713887 School of Visual Concepts |
| Not a place to go to | Q7971552 Washington's 43rd legislative district |
| A service for people in need, not a sight | Q65085828 Aurora Commons, a drop-in center for homeless people |
