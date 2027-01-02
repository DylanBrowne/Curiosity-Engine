# ADR 0014: The web app uses a free map service, and tells the API what it has shown

- Status: Accepted, 2027-01-01. Dylan chose the map and approved the design with the rest. Built: the requests of the API, and
  the app with its map, its pages, your location, settings and the About page. Since 2027-01-01 also the dark map and the dots.
- Date: 2026-12-27
- Builds on [ADR 0008](0008-separate-read-only-api.md) (the API only reads, and a position is private) and
  [ADR 0012](0012-nearby-and-little-known-places.md) (which places the app leads to, and in which mix)
- Answers open question 3 of [ADR 0004](0004-osm-odbl-boundary.md): the map does not come from OpenStreetMap's own servers
- Spec: `docs/superpowers/specs/2026-12-27-m5-interface-design.md`
- Plans: `docs/superpowers/plans/2026-12-27-m5a-look-and-api.md`, `docs/superpowers/plans/2026-12-28-m5b-web-app.md`,
  `docs/superpowers/plans/2027-01-01-m5d-dots-and-dark-map.md`

## Decision

| Question | Answer |
|---|---|
| Where does the map come from? | From [OpenFreeMap](https://openfreemap.org/), a free public service. The app draws it with MapLibre. |
| How do new places come without repeats? | The app sends the IDs of the places it has shown, and the API leaves them out. |
| How do the app's types stay right? | They are generated from a file with the description of the API, `web/src/api/openapi.json`. A test of the API fails if the file and the code differ. |

The look of the app is not decided here.

## What was built differently from this text

- **The colors of the map are our own.** Option A counts light and dark styles of OpenFreeMap among its merits. The app takes the
  shapes of the style Bright and colors them itself (`web/src/map/style.ts`): one set of colors for the light theme, and since
  2027-01-01 a second one for the dark theme. So both maps show the same things. They also show fewer names than the style does: no
  road names and no places of business.
- **A page that is not suggested leaves out more than the map and directions:** also the address and the website.
- **The app's own pictures of paper and shore** lie under and over the map. The shore is cut from public-domain terrain data, and
  the About page names it.
- **The tab also remembers opened pages,** not only the places that were shown.

## Context

- The graph and the API are done, but only somebody who can read JSON can use them. M5 makes them a web app, written in
  TypeScript, in `web/` next to `api/` and `pipeline/`.
- Dylan chose a map as the first screen, because on a map the places "feel like they actually exist". It shows about 8 places
  at a time, with the hook of the selected one next to it, and a button for new ones.
- The API had no request for that. It gave one random place or the page of one item, and it does not remember what it has
  shown. ADR 0012 left the remembering to the interface.
- Half of the suggested places, 868 of 1,736, lie in a section of about 20 by 20 km around downtown Seattle. So a pick by
  chance alone would crowd the points together there.

## Options

### The map (Dylan's choice)

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | OpenFreeMap, drawn with MapLibre | No key, no sign-up, nothing to host. Light and dark styles exist, and the data holds names in many languages. But it is somebody else's service, without a guarantee |
| B | Our own map file from Protomaps, drawn with MapLibre | Nobody can switch it off. But we would have to make, host and renew it |
| C | OpenStreetMap's own map images, drawn with Leaflet | The simplest library. But there is one light style, and the labels cannot be translated |

A and B use the same library. So moving from A to B later changes the source of the map and not the screens.

### How new places come without repeats

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | The app sends the IDs it has shown, and the API leaves them out | The API stores nothing about anybody, and how a place is picked stays in the API. But the address gets longer, so the list has a limit |
| B | The app loads all 1,736 places once and picks by itself | The fewest requests. But the rule for picking moves into every copy of the app, where it is harder to change, and the list grows with each region |
| C | The API remembers what it has shown | The shortest requests. But the API would have to store something about each reader |

**Later, for the dots (2027-01-01):** a switch on the map shows all other suggested places as small dots. For them the app does
load all positions at once, `GET /api/v1/suggestions/positions`, when the switch is first on. That is not option B: the dots
pick nothing, so no rule moves into the app, and the 8 places still come as in option A. The other way was to ask for the dots of
each part of the map at each move. Those answers would always be small. But there would be many requests, and each would tell
the API roughly where the reader looks.

### How the types stay right

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | Generated from a file that a test of the API holds against the code | A renamed field stops the build and not the reader. But whoever changes an answer of the API has to renew the file and the types |
| B | Written by hand in the app | No file and nothing to generate. But the build does not notice when the API renames a field, and the reader does |

## How places in a part of the map are picked

`GET /api/v1/suggestions` follows the rule of ADR 0012, with fields in place of kilometers. The part of the map is divided
into 4 by 4 fields. One place at random comes from each field in turn, 6 with a hook and 2 lesser-known ones, each kind for
itself. If there are too few of one kind, the other fills in. So the points lie apart, and a place outside the city gets its
turn.

One thing is different: **the order of the fields is random at each request.** There are 16 fields and 8 places. With a fixed
order the last fields would hardly ever get a turn.

## Rules worth defending

- **A place that is not suggested gets no map and no directions.** It has a page, because links lead there. But there are
  about 6,500 such places, among them homes, closed places and many that nobody has read about, and the app cannot tell them
  apart. So the page only says that we do not suggest a visit. The app knows it from the field `suggested`. The API sends the
  `location` all the same, so leaving out the map is up to the app.
- **The position stays in the browser, but the section around it does not.** The app computes distances itself and never
  sends the position. But it asks the API for places in the part of the map around the person, and the person is in its
  middle. So the app rounds the sides outward to 3 decimals, about 100 m, and the API treats them like a position: not
  stored, not logged, not repeated in an error (`PositionPrivacyIT`). The map service sees which pieces of the map are
  loaded, so it also learns roughly where the person is. The app has to say so, next to the setting and in the privacy note.
- **The map never swaps the places by itself.** Moving it brings no new places, only the button does. Otherwise people would
  lose the hook they are reading.
- **What was shown is remembered in the browser tab, and not for longer.** Tomorrow a place may come again.
- **A place that somebody asks for comes first, also if it was shown before.** "Show on the map" sends its ID as `include`,
  which wins over `exclude`. It counts as one of the 8 and as one of its kind, so the mix stays the same.

## Consequences

- **The app remembers the last 400 places,** which is 50 sets of 8, and the API takes no more. Parts of the map around
  downtown Seattle hold more than that, even one of 10 by 10 km. So do the places within 5 km of a place there: 653 around the
  Paramount Theatre. There `remaining` never reaches 0, and an early place can come back before the last one was shown. A full
  list fits into the 8 KB that the address and the headers share (`RequestLimitsIT`).
- **The new requests are fast enough.** Measured on 2026-12-27 on a copy of the live data, 200 requests each. The plan
  allowed 50 ms.

  | Request | 95 of 100 answered within |
  |---|---|
  | Downtown Seattle | 10 ms |
  | The whole region | 13 ms |
  | The whole region, 400 places left out | 21 ms |
  | Other places nearby | 10 ms |
  | Other places nearby, 400 places left out | 15 ms |
  | The positions of all suggested places (2027-01-01, 1,000 requests) | 15 ms |

  A request for a part of the map looks at every suggested place, as the random one does. So with many more of them both are
  worth another look (ADR 0008).
- **The positions grow with each region.** For 1,736 places the answer has 87 KB, or 18 KB compressed, which the API does not do
  yet. With about ten times as many places, a request for each part of the map becomes the better way.
- **OpenFreeMap promises nothing.** If it is away, the 8 places are still there as a list, so no screen may need the map to
  work. If it goes for good, option B is the way out. Its terms ask whoever builds with it to be at least 18.
- **The map carries its credit in the corner, always visible,** as rule 8 of ADR 0004 asks: "OpenFreeMap © OpenMapTiles Data
  from OpenStreetMap".
- **Many harmless places have no map on their page,** because nobody has read about them yet.
- **Whoever changes the description of the API has to renew the file,** also for a changed word, and generate the types anew.
  That needs Node. The Java build does not.
- **The types do not say that the four sides belong together.** In the description each one may be left out. The API answers
  400 if only some are there.
- **A part of the map across the 180th meridian is not supported.**
