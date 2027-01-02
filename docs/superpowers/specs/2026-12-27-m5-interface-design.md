# M5, the interface: Design

- Status: **Approved by Dylan, 2026-12-27,** with the libraries of section 9. They chose the map as the first screen, about 8 places at a
  time, OpenFreeMap, the split between M5 and M6, opening at the location, and the choice of a directions app.
- Date: 2026-12-27
- Builds on: `docs/superpowers/specs/2026-12-19-curiosity-engine-design.md` (React + TypeScript, `web/` in this repository) and the
  API of M4 (`2026-12-24-m4-api-design.md`)
- Bound by: ADR 0003 (credit per record, text is never inserted as HTML), ADR 0004 (OpenStreetMap credit), ADR 0008 (the API only
  reads; a position is private), ADR 0011 (a written hook is marked as AI), ADR 0012 (a share of lesser-known places; the interface
  remembers what it has shown)
- New ADR, written with the plan: 0014 (the web app, its map, and how it gets places)

Items marked **(my call)** are Claude's choices, not Dylan's. Dylan can overrule any of them.

## Context and why

The graph and the API are done, but only somebody who can read JSON can use them. M5 makes them a web app. Its test is Dylan's
(2026-12-23): it should expose people to new things and show them what surrounds them that they never knew existed. Somebody opens it,
finds a reason to go somewhere within a minute, and can follow links from there.

Dylan chose a map as the first screen, because on a map the places "feel like they actually exist". The map is not the whole page: the
hook stands next to it, because points alone give no reason to go.

## Goals

1. **Explore:** a map with about 8 places, the hook of the selected one next to it, and a button for new ones.
2. **A page for every place and topic,** with its reasons to go, where it is, and links to follow.
3. **Going back always works:** the same places, the same selection, the same part of the map.
4. **Every part shows its credit,** next to what it covers.
5. **Everybody can use it:** by keyboard, with a screen reader, on a phone, in the dark, without seeing colors.
6. **Settings that work without an account,** and an About page.

## Non-goals

| Left out | Comes |
|---|---|
| Accounts and everything that needs one: sign-up, username, email, picture, password, deletion, saved places | M6 |
| Content categories and Discovery Style. Categories need a pipeline job that sorts the kinds of places | M6 |
| A language menu and translated hooks | Its own step right after M5 |
| Sending places, reports or photos | After accounts, see "What visitors send and keep" |
| Terms of service, the full privacy policy, hosting, rate limits, the license notices of what the app ships (MapLibre, React, React Router and the text of the OFL for the fonts) | Before the app goes public |
| 2FA, notifications, data collection preferences | Only if a need appears |
| Search, a filter, a list of all places | Not planned |

## Anti-goals

- A map with so many points that none stands out. Dylan rejected that.
- Anything that rewards opening places instead of going there: counters, streaks, dots to uncover.
- A picture, a hook or an address without its credit.
- A screen that needs the map to work. If the map fails, the 8 places are still there as a list.

## What the data looks like

Measured on 2026-12-27, read-only, on the live database.

| | |
|---|---|
| Suggested places / with a hook / without | 1,736 / 1,358 / 378 |
| Suggested places without a picture | 510 (29%) |
| In a section of about 20 by 20 km around downtown Seattle | 868 |
| Within 5 km of a suggested place: none / 1 to 8 / more than 8 other suggested places | 39 / 443 / 1,254 |
| Hook, longest | 159 characters |
| Wikipedia introduction: half / 95% / longest | 479 / 1,762 / 7,727 characters |
| Name of a picture's author: 95% / longest | 38 / 563 characters |
| Places whose page leads nowhere: no link and no suggested place within 5 km | 654 |

What follows: a card must look right without a picture; long texts and long credits must fold; a page must always offer a way back to
the map.

## Approaches

**The map** (Dylan chose A, 2026-12-27):

| | Approach | Trade-off |
|---|---|---|
| **A (chosen)** | [OpenFreeMap](https://openfreemap.org/), a free public service, drawn with MapLibre | No key, no sign-up, nothing to host. Light and dark styles exist, and the data holds names in many languages. Somebody else's service without a guarantee. |
| B | Our own map file from Protomaps, drawn with MapLibre | Nobody can switch it off. We would have to make, host and renew it. |
| C | OpenStreetMap's own map images with Leaflet | The simplest library. One light style, and labels that cannot be translated. |

A and B use the same library, so moving from A to B later changes the source of the map and not the screens.

**What the first screen shows** (Dylan chose, 2026-12-27): about 8 places at a time. Rejected: one place at a time, a feed of cards,
every place at once (crowded), and dots that are uncovered by opening them ("feels like something you cant undo").

**How the app gets new places without repeats (my call):**

| | Approach | Trade-off |
|---|---|---|
| **A (chosen)** | The app sends the IDs it has already shown, and the API leaves them out | The API stores nothing about anybody (ADR 0008), and how a place is picked stays in the API. The address gets longer, so the list has a limit. |
| B | The app loads all 1,736 places once and picks by itself | Fewest requests. But the rule for picking moves into every copy of the app, where it is harder to change, and it grows with each region. |
| C | The API remembers what it has shown | Shortest requests. But the API would have to store something about each reader. |

## Design

### 1. Screens and addresses

| Address | Screen |
|---|---|
| `/` | Explore |
| `/items/{qid}` | The page of a place or topic. One form of address for both, because links lead to artists and architects too |
| `/settings` | Settings |
| `/about` | About, sources and privacy |
| anything else | "There is nothing here", with a link to Explore |

A header with the name and the links Explore, Settings and About is on every screen. Accounts will get their place there in M6; until
then nothing hints at them.

### 2. Explore

```
┌────────────────────────────────────────────────────────────┐
│ Curiosity Engine              Explore   Settings   About   │
├───────────────────────────┬────────────────────────────────┤
│ [photo]                   │            •                   │
│ photo credit              │    •                 •         │
│ The Wall of Death         │                                │
│ Under the University      │          ◉                     │
│ Bridge, an artwork…       │                       ◇        │
│ hook credit               │     •          •               │
│ [Open]                    │                    ◇           │
│ ───────────────────────── │                                │
│ Also on the map           │ [Search this area] [Around you]│
│ • Freeway Park            │                                │
│ ◇ Soul Pole               │                    map credit  │
└───────────────────────────┴────────────────────────────────┘
```

- **The panel** shows the selected place: picture if there is one, name, hook, distance if the position is known, and "Open". Below it
  are the names of the other places in the set. The first place of a set is selected by itself, preferring one with a hook and a picture.
- **Selecting** works the same from the map and from the list, and the other side follows.
- **A place without a hook** shows its short description and the words "Lesser known: we have no story for this one yet". On the map it
  has another shape, not only another color.
- **A place without a picture** gets a card made of text. No gray box and no stand-in picture.
- **On a phone** the map is on top and the panel below it. The page scrolls with one finger, and the map moves with two.
  The same holds wherever the map is as high as the window or higher, as on a phone held sideways, and a wheel then needs Ctrl there.

**Which places:**

- **The app opens at the person's location if they have given it, otherwise on downtown Seattle** (Dylan, 2026-12-27), each with about 10 km
  around it. Half of all suggested places are in the section around downtown.
- **"Search this area"** fetches 8 from the visible part of the map (it was called "New places" until Dylan, 2026-12-29,
  renamed it: the name says that one can move the map anywhere and search there; without a map it is still "New places").
  Moving the map never changes the places by itself, so nobody loses the hook they are reading (my call).
- They are spread over the visible part, see section 5.
- They do not repeat until all in that part have been shown. The last set may have fewer than 8, and then the panel says "These are the
  last new ones here". The next click starts over and says so. The app remembers the last 400 places it has shown, which is 50 sets.
  Parts of the map around downtown Seattle hold more than that, even one of 10 by 10 km, and so do the places within 5 km of a place
  there. There `remaining` never reaches 0, and an early place can come back before the last one was shown.
- A part without places says so and offers "Show the whole region". That asks for 8 places from everywhere, and the map moves so that all 8
  are visible.
- What has been shown is remembered for the browser tab, not for longer (my call). Tomorrow a place may come again.

**All other places, as quiet dots** (Dylan, 2027-01-01, built after the merge of M5; plan `2027-01-01-m5d-dots-and-dark-map.md`):

- A switch, "All places", is off at first. Turned on, every suggested place that has no sign gets a small dot. It stands at the
  top right of the map, beside the zoom, where the map keeps room anyway. In the row of the other buttons it broke that row on many
  windows, and the map became up to a quarter smaller. On a phone it stands right below the map: in a corner of a phone's map it hid a
  sign in 38 of 60 sets of the live data, or made the map a quarter smaller. Who never turns it on has the map as it was.
- The 8 signs stay the main thing. A dot has no name and no number, is less than half as wide as a sign, and lies under the signs and the
  names of the map. It has to be clearly visible on both maps (Dylan's condition): at least 3:1 against land, water, parks, buildings and
  small streets, and a rim sets it apart from the lines it lies on.
- **A click on a dot shows its place beside the map, like one of the 8** (Dylan, 2027-01-01; at first it opened the page): name, hook,
  picture and "Open". The dot becomes a chosen sign with its name and without a number, as it is none of the 8. They stay, and in their
  list none is chosen. The map does not move. With another choice the sign is the same dot again. "Back" from the page returns to the same
  map with that place beside it. The nearest dot within 12 px counts, for a finger within 22 px.
- The app asks for the page of the place, which holds all that is shown. Until the answer is there, the place before stays, after 0.3
  seconds with a sign of loading. The newest choice wins, but new places that come, also those
  that were asked for before, take its place. If the answer does not come, a sentence above the name says so.
- "Search this area" takes that place away with the 8, and it counts as shown.
- **A dot does not change once it was opened.** Nothing is counted and nothing is uncovered.
- The switch stays as it is in the browser tab. "Reset all settings" turns it off. Without a map there is none.
- If the dots cannot be loaded, the switch goes back to off, and a sentence above the name of the chosen place says so.

**Your location:**

- **The first time** the app opens on downtown Seattle and offers "See what's around you", a button on the map next to "Search this
  area". A click on it makes the browser ask for permission. The app never asks without a click (my call): people refuse a question that comes before
  they know what it is for, and a browser remembers the no.
- **After a yes the app opens there from then on, if the browser allows it.** It says so once, and the setting turns it off. A yes can hold
  for one visit only ("Allow this time" in Chrome; by their documents Firefox and Safari too, unless a box is ticked). The app does not make
  the browser ask when it opens: it opens on downtown Seattle and says that the browser wants to ask again, and a click on "See what's around
  you" asks. If the location is refused, does not come within 3 seconds, or there are no places around it, the app opens on downtown Seattle
  and says why. Going back or loading the page again keeps the places that were there.
- With the location the app asks for 8 places within about 10 km around the person. After a click the map moves there and shows them as a
  new set. If there are none, the map stays, and the app says that it has nothing there yet and offers "Show the whole region".
- Only the yes is stored for longer, in the browser. The position is not. The part of the map around it is kept until the tab closes, for
  going back.
- The app computes distances itself. **The position is never sent to the API.** But the API gets the sides of that part of the map, and the
  person is in its middle. So the sides are rounded outward to 3 decimals (about 100 m), and the API treats them like a position: not
  stored, not logged, not repeated in an error.
- The map service sees which pieces of the map are loaded, so it learns roughly where the person is. The app says so next to the setting and
  in the privacy note.
- Distances are straight lines, and the app says so.

### 3. The page of a place or topic

In this order. A part without content is left out, with its heading.

**A place that may not be suggested** has a page, because links lead there, but the app does not send anybody to it (my call, from Dylan's
rules that nobody is sent to a closed door or a private home, and that in doubt it hides, ADR 0009). Among these 6,500 places are homes,
closed places and many that nobody has read about, and the app cannot tell them apart. So their page has no map, no "Directions" and no
"Show on the map". It says: "We don't suggest a visit here. It may be private or closed, or we know too little about it." It shows no address
and no website, also if the API gives them, because the place may be somebody's home (my call, 2026-12-28).

1. **Name,** short description, picture with credit.
2. **The hook** with its credit, or the "Lesser known" line for a suggested place without one, or the line above for a place that is not
   suggested. The API says which of them it is (section 5).
3. **Music that happened here,** up to 3. An artist with a page is a link.
4. **About it:** the introduction from Wikipedia, folded after about 4 lines with "Read more". The app should not make people read (Dylan,
   2026-12-23).
5. **Going there,** for a suggested place: a small map with it and the places nearby, address, website, wheelchair access, "Directions", and
   the age of the OpenStreetMap data. "Directions" is described below.
6. **Nearby:** up to 8 places with distance and hook, and a button for other ones. It is not shown if there are no others.
7. **Connected:** up to 20 links, grouped by what they say. If there are more, the page says how many.
8. **Trails:** up to 5, as a chain: *Paramount Theatre → Soundgarden → Bear Creek Studio*, each a link, with the relation between them.
9. **Books,** with the words "about the area" or "by this person". They come last because they fit only loosely.
10. **The way back to the map,** so that no page is a dead end. Both ways stand at the top of the page. A suggested place has "Show on the
    map" next to "Directions": Explore opens with a new set, this place selected and 7 others within about 10 km (all there are, if fewer),
    also ones that were shown before, as a new step in the history. A topic and a place that is not suggested have the "Map" link, as every
    page does, which shows Explore as it was.

A topic has no location, so parts 5 and 6 are missing.

**Directions** (Dylan, 2026-12-27). The first click asks which app to use: Google Maps, Apple Maps or Waze, with "Remember my choice". With a
remembered choice the next click opens that app right away, and the setting changes it. A web page cannot see which apps are installed, so
all three are always offered, also on a computer. Each opens in a new tab with the position of the place, by a plain link without a key:

| App | Link | If the app is not there |
|---|---|---|
| Google Maps | `https://www.google.com/maps/dir/?api=1&destination={lat}%2C{lon}` | opens in the browser ([documentation](https://developers.google.com/maps/documentation/urls/get-started)) |
| Apple Maps | `https://maps.apple.com/directions?destination={lat}%2C{lon}` | the address also answers a browser on Windows (tried). Apple [describes it](https://developer.apple.com/documentation/mapkit/unified-map-urls) for iOS 18.4 and macOS 15.4 or later, so older devices are not certain |
| Waze | `https://waze.com/ul?ll={lat}%2C{lon}&navigate=yes` | opens in the browser ([documentation](https://developers.google.com/waze/deeplinks)) |

Nothing goes to any of them before that click.

**What a link says.** `out` means that the item of the page states it, `in` that the other one does.

| Relation | `out` | `in` |
|---|---|---|
| `recorded_here` | Recorded here | Recorded at |
| `architect` | Designed by | Designed |
| `creator` | Made by | Made |
| `named_after` | Named after | Gave its name to |
| `commemorates` | Remembers | Remembered by |
| `main_subject` | About | Is the subject of |
| `genre` | Genre | Examples |
| `architectural_style` | Style | Built in this style |
| `part_of` | Part of | Includes |
| `nearby` (only in trails) | Close to | Close to |

A relation the app does not know is shown as "Connected with", so a new one in the API breaks nothing.

**In a trail** the words have two more forms, and `web/src/words.ts` holds them. A second step that says the first one the other way
round begins with "Also" ("Also designed"; for `genre`: "Also of the genre" and "Other examples"). A further step follows a comma in
lower case; four would not make a sentence that way and read "of the genre" (`genre` out), "for example" (`genre` in), "in the style"
(`architectural_style` out) and "the subject of" (`main_subject` in).

### 4. Going back, and what the app remembers

| What | Where | How long |
|---|---|---|
| The sets of places, with selection, the place of a dot if that is chosen, and part of the map | the tab's `sessionStorage`, up to 20 sets | until the tab closes |
| The IDs already shown | the same, up to 400 | the same |
| Pages already opened, with their places nearby | memory, up to 30 | until a reload |
| Whether "All places" is on | the tab's `sessionStorage` | until the tab closes, or "Reset" |
| The positions of all places, once the switch was on | memory | until a reload, or "Reset" |
| Settings | `localStorage` | until "Reset" |

- Each set of places is a step in the browser's history, so "back" brings the previous set. Selecting a place or moving the map is no step.
- "Back" to a page shows the same places nearby and asks the API nothing, as long as the table above says. After a reload the page is
  asked for again, and its places nearby are new ones. New places nearby replace the old ones and are no step.
- Stored data that cannot be read, for example from an older version, is thrown away without an error.

### 5. What the API gains

Two new requests and three new fields, and since 2027-01-01 a third request, for the dots. Nothing that exists changes its meaning, and the database does not change.

**`GET /api/v1/suggestions?west=&south=&east=&north=&include=&exclude=`**, places in a part of the map:

```json
{ "places": [ { "qid": "Q1", "label": "A hill", "description": "hill in Seattle", "location": { }, "hook": { }, "image": { },
                "source": { } } ],
  "total": 868, "remaining": 860 }
```

- Up to 8 places. `total` counts all suggested ones in the section, `remaining` those that are neither excluded nor in this answer.
- **How they are picked:** the section is divided into 4 by 4 fields. One place at random comes from each field in turn, 6 with a hook and 2
  lesser-known ones, by the setting `little-known-share`. If there are too few of one kind, the other fills in. This is like the rule of
  `nearby` (ADR 0012) with fields instead of kilometers, with one difference: **the order of the fields is random at each request.** There
  are more fields than places, so with a fixed order the last fields would hardly ever get a turn. It keeps the points apart and gives
  places outside the city their turn. Tried on the live data: 9 ms for the section around downtown, 7 ms for the whole region.
- `exclude` holds up to 400 IDs, separated by commas. With 400 the address has about 4.5 KB, and the limit is 8 KB with the headers.
- `include` is one ID. If that place is suggested and lies in the section, it comes first and counts as one of the 8. Otherwise it is
  ignored.
- All four sides or none. Without them the section is the smallest one that holds all suggested places. A side that is no number or out of
  range, `south` not below `north`, `west` not below `east`, a malformed ID or too many IDs give a 400. A section across the 180th meridian
  is not supported.
- No place in the section is an empty list, not an error. No suggested place at all is a 503, as for the random request.
- Never cached. The sides are private like a position, and `PositionPrivacyIT` covers them too.

**`GET /api/v1/items/{qid}/nearby?exclude=`**, other places nearby: `{ "places": [ ], "total": 63, "remaining": 47 }`, with the entries and the
rule of `nearby` on the page. An unknown item is a 404, a topic gets an empty list.

**`GET /api/v1/suggestions/positions`**, where all suggested places are, for the dots: `{ "places": [ { "qid": "Q1", "lat": 47.6, "lon": -122.3 } ] }`.
It takes no parameters, so the API does not learn which part of the map the reader looks at. The positions have 5 decimals, about a meter.
No suggested place at all is a 503.

**Three fields:** on the page `suggested` (may the app suggest this place?) and `nearbyTotal` (how many suggested places lie within 5 km), and
`location` on each place nearby, which the small map needs.

`GET /api/v1/suggestions/random` stays as it is. The app does not use it.

### 6. Credits

One component shows a `source` in two forms, long and short. It is used everywhere, so a credit looks the same everywhere.

| What is shown | Credit next to it |
|---|---|
| Written hook | "Written by AI from the Wikipedia article", link to the article, CC BY-SA 4.0. Short, in lists: "AI, from Wikipedia" with the link |
| Music hook, music moment | MusicBrainz, link |
| Picture | Author or credit line, license with link, link to its page on Commons. Also where the license does not ask for it (my call). 584 pictures name a license without a link (“Public domain”, “Attribution”): the data has no address for it, so the name stands alone |
| Introduction | Wikipedia, link to the article, CC BY-SA 4.0 |
| Address, website, wheelchair | © OpenStreetMap contributors, link to the copyright page, and the entry |
| Book | Open Library, link |
| Names, descriptions, positions, distances, links | Wikidata, once at the end of the page. Links with another source name it |
| Map | OpenFreeMap © OpenMapTiles Data from OpenStreetMap, always visible in the corner and never folded |

A long author line is cut after two lines and unfolds. All texts are inserted as text, never as HTML, because they may contain `<`
(ADR 0003). An address that is not `http` or `https` is not made a link.

### 7. Settings

| Setting | Choices | At first |
|---|---|---|
| Appearance | light, dark, like the system | like the system |
| High contrast | on, off, like the system | like the system |
| Text size | normal, large, larger | normal |
| Reduced motion | on, off, like the system | like the system |
| Distances | miles, kilometers | miles for a browser set to US or British English, otherwise kilometers |
| Location | open the app at my location, only when I click "See what's around you", never. With "never" the button is hidden | only when I click. The first yes changes it to the first choice, and the app says so |
| Directions | ask each time, Google Maps, Apple Maps, Waze | ask each time |
| Reset | puts all settings back and forgets what the tab remembers, after a question | |

**Location** comes with the last of the three parts of the app, together with its setting (Dylan, 2026-12-28): the app must
offer the way to turn it off from the moment it offers the location. **High contrast and reduced motion** are three choices
each, as in the table, and not the switch of the look page, which cannot say "like the system" (Dylan, 2026-12-28).

A change shows at once, also on the map. Keyboard, screen reader and colors are no settings, they always work:

- WCAG 2.2, level AA. With high contrast, text has at least 7:1.
- Everything but the quiet dots (see Known limits) can be reached and used by keyboard, in a sensible order, with a visible focus. The markers on the map are real buttons.
- After a change of screen the focus is on its heading. "8 new places" is announced.
- Nothing is said by color alone.

**The About page:** what the app is, its version, the sources and their licenses, how to get the OpenStreetMap layer (ADR 0004, rule 7),
that hooks are written by AI, a contact through the project's GitHub page, and the privacy note: the app stores settings only in the
browser, has no accounts and counts nobody; pictures come from Wikimedia and the map from OpenFreeMap, so both see the reader's IP address
and what is loaded: the pictures, and the part of the map, which after "See what's around you" is where the reader is.

### 8. When something goes wrong

| Case | What people see |
|---|---|
| Loading | The frame of the page at once, and a sign of loading after 300 ms |
| The API does not answer, or 503 | What failed in a sentence, and "Try again". The places that are there stay |
| Unknown item (404) | "We have no page for this", with a link to Explore |
| No WebGL2, or the map does not load | The panel and the list take the whole width, with one line that the map is missing. The button for new places, here called "New places" and not "Search this area" (Dylan, 2026-12-29: there is no area to see), then uses the last part of the map, or the opening one |
| A picture does not load | The card without a picture |
| Location denied or not found | A sentence, and everything else works |

A request is given up after 10 seconds. One that is no longer needed is canceled, so an old answer never replaces a newer one.

### 9. How it is built

These are my calls, unless they say otherwise. Dylan's pasted plan (2026-12-27) already asked for strict TypeScript, React Router, `fetch`
without a library, one API client, design tokens and an own component for credits.

- **`web/`** next to `api/` and `pipeline/`, built with Vite and npm. Gradle does not know it, so the Java build needs no Node. Only whoever
  changes the API's answers needs it, to generate the types anew.
- **One API client.** Only it calls `fetch`. It has one function per request, and turns every failure into one of a few known errors.
- **The types come from the API.** A test of the API compares its description with the file `web/src/api/openapi.json` and fails if they
  differ. The TypeScript types are generated from that file. So a renamed field stops the build and not the reader.
- **The map is one component** and the only place that knows MapLibre. It gets places, a selection and a theme, and reports clicks and the
  visible part. It is loaded after the panel, because it is large: 271 KB and 144 KB for its worker, compressed.
- **Styles** are plain CSS files per component. Colors, sizes and distances are variables in one file, and the themes change only those.
- **All words of the interface are in one file,** so that a language can be added without touching the screens. No library for it yet.
- **The browser's own translation must work.** Such tools replace pieces of text in the page, and React can crash on that. A test does the
  same and then uses the page.
- **While developing,** Vite passes `/api` on to `127.0.0.1:8080`, so the API needs no allowed origins. Both answer this computer only.
  How they are served in public is decided with the hosting, and the same address for both is the plan.
- **No font, script or counter from another server.** The only other servers are `tiles.openfreemap.org`, `upload.wikimedia.org` and
  `thumb.wikimedia.org`.

**New libraries.** Approving this design approves them. Checked on 2026-12-27.

| Library | Why |
|---|---|
| react, react-dom 19.3 | Dylan's choice of 2026-12-19 |
| react-router 8.5 | Addresses, history and loading a page's data. In Dylan's pasted plan |
| maplibre-gl 6.23 | Draws the map. Used directly: a wrapper for React would be one more library for one component |
| vite 8.4, @vitejs/plugin-react, typescript 7.1, the type packages of React and Node | Build and type check, as in Vite's own template |
| oxlint | Finds common mistakes, also in accessibility. In Vite's template. ESLint's TypeScript support ends before TypeScript 7 |
| vitest, jsdom, @testing-library/react, /dom and /user-event | Tests of components and logic |
| @playwright/test, @axe-core/playwright | Tests in a real browser: the map, going back, the keyboard, contrast |
| openapi-typescript 7.13 | Generates the types. It does not support TypeScript 7 as an installed neighbor, so it is run by itself with a fixed version (tried) |

All are under MIT, BSD, Apache 2.0 or MPL 2.0.

### 10. The look

The look is Dylan's to decide, and a text cannot show it. So the first step of the build is a throwaway page: Explore and one place page
with real places, in two or three directions, light and dark, wide and narrow. Dylan picks one or mixes them. Only then the real screens are
built. The map style (Positron, Bright, Liberty, Dark or Fiord) is picked there too.

**Picked by Dylan on 2026-12-28,** after six rounds. The page is `.superpowers/m5-look/relief.html` (not in Git). It has to feel natural
and not generated, so it is made of real material:

| | |
|---|---|
| Idea | A map cut out of layers of paper. The layers are height lines of a real shore, the Olympic side of Hood Canal |
| Paper | A scan, calm and without grain. Buttons are pieces of the same paper; what is chosen is pressed into it. No gradients, no shine, few boxes |
| Colors, dark | Page `#0c2536`, text `#e9eae4`, main button `#efc9b3`. Layers from navy over green to `#d9b8a2` |
| Colors, light | Page `#e4e6e0`, text `#14272f`, main button `#1d4a5e` |
| Map | The style Bright in our own colors (land `#f4f5ec`, water `#9fcbdc`, roads `#dcb878`). **Dylan wants it to stay exactly so** |
| Map, dark | The same shapes in the colors of the evening (land `#1f4152`, water `#071c29`, roads `#94734a`), with cream signs, as navy ones would sink into the land. Dylan picked it on 2027-01-01 out of three and asked for more contrast between the colors of the land. It follows the theme at once, without a setting of its own |
| Type | Mona Sans, large: text 18 px, the hook on Explore 23 px, the name 46 px. National Park for the names on the map. Both are under the OFL |
| Settings | Two columns over the whole width, each setting with one line that explains it |

What differs from the sections above. Dylan saw it in the page and liked the whole, but was not asked about each point, so the plan for the
app lists them again:

- On Explore the name, the hook and "Open" come first and the photo below them. The 8 places are a numbered list under the map, with the
  same numbers on the map.
- The credits of a part stand together in one line. "Connected" and the trails are one part of the page.
- A music moment that the hook already tells is not repeated.
- "Directions" and "Show on the map" are at the top of a place's page. On a phone the menu is at the bottom.

The shore needs a credit on the About page (Terrain Tiles on AWS: USGS and others). The paper is ambientCG's Paper001, CC0.

## What visitors send and keep

Dylan asked for these on 2026-12-26 and again on 2026-12-28, so that they are not forgotten. They are not part of M5. No button for them
appears before it works, but the pages leave room for them.

| Feature | Its place on the pages | What it needs first |
|---|---|---|
| Save a place (a star) and a list of saved places | Next to "Open" and "Directions"; the list in the menu | An account (M6). Keeping it only in the browser was offered, and Dylan chose to wait (2026-12-28) |
| Share a place | Next to the star | The app at a public address |
| Report a place: closed, no way in, wrong position, out of place | At the end of a place's page | Storage, protection from spam, somebody who reads the reports |
| Suggest a new place, with a description and photos | On Explore and on the About page | The same, a rule for places that Wikidata does not have, and a check whether the place is there already (see below) |
| Add a photo | Where a place has none | A free license and the photographer's credit (Dylan, 2026-12-26). Wikimedia Commons first, an own upload later |
| "Could you get in?" or ratings | A place's page | Open. Dylan asked whether ratings should exist |

**Is the place there already?** (Dylan asked on 2027-01-01.) The dots help whoever looks at the map, but they show suggested places only: 1,736 of
the 8,253 places in the data on that day. The other 6,517 have a page and are not suggested. So the form itself has to look, by name and by
distance, among all places, and say what it found before anything is sent. For a place that is not suggested it says so without showing where
it is, because it may be somebody's home.

Everything that is sent has to be written somewhere, and the API only reads (ADR 0008). So the first step is a decision of its own about
writing.

## Order of work

| Part | What | Visible result |
|---|---|---|
| 1. Look | The throwaway page of section 10 | Dylan picks |
| 2. API | The two requests and three fields, the description file, ADR 0014 | The new requests in `/swagger-ui.html` |
| 3. Explore | `web/`, its checks on GitHub, header, addresses, then the panel with the list, then the map | The app opens and shows places |
| 4. Pages | Place and topic pages, credits, links, trails, other places nearby | The whole loop works |
| 5. Finish | Your location, settings, About, accessibility, translation test, README, roadmap | Ready for Dylan's last look |

Part 2 is a pull request of its own, and so are 3, 4 and 5. Your location is in part 5 and not in part 3, because it comes
with its setting (section 7).

## Testing

- **API,** as so far, on a real PostGIS: the section and its edges, the turns of the fields, both kinds and the filling in, a random order
  of the fields, `include`, `exclude` and its limits, `total` and `remaining`, an empty section, an empty graph, every 400, privacy of the
  sides, credits of each part.
- **Components and logic:** each kind of card (with and without hook, picture, position), each relation in both directions, every form of
  credit, long texts, text with `<`, settings and broken stored data, distances in both units.
- **In a real browser,** with a stand-in for the API and the map service, so no test needs the network: open, select on the map and in the
  list, new places, back and forward, the last set and starting over, opening with and without a location, a location that is late or has
  no places around, directions with and without a remembered app, a page and its links, a page of a place that is not suggested, a failing
  API, a missing map, keyboard only, a narrow screen, the replaced texts of a translation tool. An automatic accessibility check runs on
  every screen, light, dark and with high contrast.
- **On GitHub:** a second job next to the one for Java: types up to date, type check, lint, tests, build.
- **By hand, by Dylan:** the real app with the live data, the translation of Chrome, the three links for directions, and whether it makes
  them want to go.

## Definition of done

Ticked where a test shows it. The tests use a stand-in for the API and the map service; paths are below `web/`.

- [x] Somebody can open the app, see places on the map and read why to go there.
  `e2e/explore.spec.ts`: "opening shows eight places and asks the API once", "afterATranslation: another place shows its own name and hook".
- [x] Every item of the graph has a page that opens, also one with nothing but a name.
  Shown by a run by hand over the live data on 2027-01-01, not by a test that repeats itself: all 8,789 items were asked from the API
  (each answer 200) and drawn with the app's own code in jsdom, without the map (6,517 places that are not suggested, 1,736 suggested
  places, 536 topics), with no error, no missing word, no broken sentence and no source without a link. With the stand-in, a page with
  nothing but a name opens (`e2e/access.spec.ts`: "axe finds nothing on a page with nothing but a name").
- [x] Links, trails and places nearby lead on, and every page leads back to the map.
  `e2e/item.spec.ts`: "Explore, a page, a link, a topic and back again, each as it was and without a request";
  `src/item/Connected.test.tsx`: "a link leads to the page of the item", "trailsContinueALink: the second step stands below its link,
  with \"Also\" if it is the first turned around"; `src/item/Nearby.test.tsx`: "nearby: a link is a new step, and going back shows the
  same places without a request"; `src/item/ItemPage.test.tsx`: "the way back is there at once, the sign of loading after 300 ms".
- [x] Back and forward show what was there before, without a new request (within the limits of section 4).
  `e2e/explore.spec.ts`: "back and forward bring the sets without a request"; `e2e/item.spec.ts`: "Explore, a page, a link, a topic and
  back again, each as it was and without a request".
- [x] No page of a place that is not suggested offers a map or directions.
  `e2e/item.spec.ts`: "a page that is not suggested sends nobody there".
- [x] Opening Explore sends exactly one request to the API, and a second one only if there are no places around the person.
  `e2e/explore.spec.ts`: "opening shows eight places and asks the API once"; `e2e/location.spec.ts`: "nothingAround at opening: a second
  request for downtown, and why".
- [x] Without a yes to the location the app opens on downtown Seattle, with a yes at the person's location.
  `e2e/location.spec.ts`: "neverAsksWithoutAClick: \"always\" without a permission opens downtown", "aYesOpensThereFromThenOn: one click,
  one yes, and the next tab opens there", "opensAtTheLocation: with the browser’s own location, one request and no way from downtown",
  "a yes for one visit only: the next visit opens downtown without asking, and says why".
- [x] Loading, empty, failed and "no map" all have their screen.
  `e2e/access.spec.ts`: "axe finds nothing on Explore while loading", "... with a failure", "... without places", "... without a map".
- [x] Every picture, hook, text, address, book and the map show their credit.
  `src/explore/Explore.test.tsx`: "credits", "credits of a music hook and a credit line"; the picture and the hook on a page:
  `src/item/ItemPage.test.tsx`: "threeKindsOfPlace: with a hook"; `src/item/About.test.tsx`: "the text of
  Wikipedia keeps its paragraphs, is never read as HTML and has its credit"; `src/item/GoingThere.test.tsx`: "goingThere: address,
  website, wheelchair access, the age of the data and the credit"; `src/item/Books.test.tsx`: "books: Open Library is credited, with a
  link"; `src/item/Music.test.tsx`: "each entry has its link in the one line of credit, a session by its artist";
  `src/item/Nearby.test.tsx`: "nearby: one line of credits with every article and every music hook"; the map:
  `src/explore/Explore.map.test.tsx`: "Search this area comes before the credit for the keyboard", `src/map/SmallMap.test.tsx`: "it moves
  with Ctrl or two fingers, has zoom buttons and its credit, and fits all places".
- [x] It works at 360 and at 1,440 pixels, by keyboard, and passes the automatic accessibility check on every screen.
  `e2e/access.spec.ts`: "axe finds nothing on ..." (each at 1,440, also with high contrast, and at 360 with the largest text), "nothing is
  sideways, cut off or out of reach: ..." (at 360 and at 200% zoom), "by keyboard alone, from the opening of the app to Settings and back".
  The check does not measure contrast on the paper: see Known limits.
- [x] The app without the map library is at most 150 KB of script, compressed.
  `scripts/size.mjs` (`npm run size`), which GitHub runs.
- [x] All tests, the type check and the production build pass on GitHub.
  Both jobs, "web" and "build", succeeded on the last pull request of M5 (#17, 2027-01-01).

## Known limits

- **OpenFreeMap promises nothing.** If it is away, the list remains. If it goes for good, approach B is the way out. Its terms ask whoever
  builds with it to be at least 18; Dylan was told so before choosing it.
- **No test on a real phone and with no real screen reader yet,** because the API answers this computer only. Narrow screens are tested in
  the browser of the computer, and what a screen reader would hear only by the names and roles in the page.
- **Pages in English only,** until the step after M5. The browser's translation is a stopgap.
- **Two places can lie on the same point** (11 points in the data). Then one marker hides the other, and the list shows both. Of two dots
  on the same point only one can be clicked.
- **The dots cannot be reached by keyboard or with a screen reader.** Several hundred stops for the Tab key would bury everything else. The
  same places can be reached by moving the map with the arrow keys and using "Search this area".
- **Downtown the dots lie close together** at the zoom the app opens with, and some cover each other. Zooming in separates them. A double click
  zooms too, but its first click also chooses the dot under it, if there is one.
- **The sign of a clicked dot can cover a sign beside it,** as the chosen one of two places that lie close together always does. The list
  below the map has all 8.
- **The name over the chosen sign can lie partly under the switch "All places",** if that sign is right below it (at 1,180 px in 3 of 24
  sets of the live data, at 1,440 px in none). The name also stands beside the map.
- **Many harmless places have no map on their page,** because nobody has read about them yet and the app cannot tell them from a private home.
- **A place that closed last month can still be suggested** (ADR 0009). Sending a report comes after accounts.
- **A map whose script did not load is tried again on the next screen with a map,** as Chromium allows it. Only Chromium was
  tried: a browser that remembers a failed script keeps the map away until the page is loaded again.
- **A browser can leave a search for the location without any answer,** and nothing tells the app. It gives up after 5 minutes;
  after 10 seconds another click on "See what's around you" begins the search anew.
- **Only Chromium is tried.** No test in Firefox or Safari.
- **No test with a browser's real question for the location.** The tests script the answer, or grant the permission before. Dylan tried it
  by hand in their own browser on 2027-01-01 and it worked. A yes for one visit only was not tried in Firefox or Safari.
- **A position is not looked for again by itself.** Who travels with an open tab reads distances from the old spot until the next click on
  "See what's around you".
- **A message on the map lifts the buttons** while it is there, as after a failed "Search this area". Then they can cover 1 or 2 signs.
- **Some colors of the picked look are too faint by calculation, in the normal look** (`web/src/styles/contrast.test.ts`, "known to be
  too faint"). High contrast repairs them: no paper, darker names on the water, and a border around each sign of a list and around what
  is pressed in or chosen. On the
  light map, names on the water have 3.62:1 against the lightest point of the paper and 4.27:1 against the darkest (4.5:1 asked; 5.11:1
  without paper). Against 3:1 for a mark: the sign of the list on the page in the dark theme (1.54), the chosen sign on the page and on
  its row in the light theme (1.23 and 1.02), and what is pressed in, as the chosen menu entry, against the page (1.08 dark, 1.20
  light). The number in the sign and the color of the words still differ. The shape that says "lesser known" is the sign itself, so in
  the dark theme it is as faint as the sign (1.54). Not decided yet.
- **On the small map of a page at phone width, places that lie close together can cover each other's numbers** (live data at 390 px:
  1 to 3 of 8 on three of the closest pages). The list below the map has them all with their distance, and the map can be zoomed.

## Left to the builder

Names and structure of files and components below `web/src`, the exact SQL, wording that is not given here, sizes and breakpoints between
the two named widths, the form of the loading sign, and the versions of libraries within the named ones.
