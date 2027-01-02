# M5d, quiet dots and a dark map: Plan

- Status: **Approved by Dylan, 2027-01-01.** They picked map 1, "Evening", with a little more contrast between the colors of the land.
- Date: 2027-01-01
- Branch: `m5-dots-and-dark-map`, from `main` at 99d3816
- Builds on: `docs/superpowers/specs/2026-12-27-m5-interface-design.md`, ADR 0008, ADR 0014
- Preview: `.superpowers/m5-look/dark-map.html` (not in Git)

Items marked **(my call)** are Claude's choices. Dylan can overrule any of them.

## Goal

1. A switch on the Explore map, off at first, shows the other suggested places as small dots behind the 8 signs. A click on a dot opens its
   place. A dot never changes after it was opened.
2. A dark map in the dark theme, without a setting of its own. In the light theme the map stays exactly as it is.
3. Dylan's condition: the dots are clearly visible on both maps, and smaller than the signs.

Also: the leftover sentence, the focus hook, and the documents (below). Not part of this: names or a count on the dots, a list of all places, dots
on the small map of a page.

## Decided by Dylan

- **The dark map is map 1, "Evening":** land and water in the navy of the page. Parks, buildings and streets stand out from the land more than in the first
  preview, and the water is darker.
- **Claude builds it in one session,** and one independent reviewer reads the whole at the end.

| Land | Water | Green | Buildings | Small streets | Main roads | Edge of roads | Paths | Ferries |
|---|---|---|---|---|---|---|---|---|
| `#1f4152` | `#071c29` | `#2f5b41` | `#325868` | `#436c7c` | `#94734a` | `#142d38` | `#7d6a50` | `#41697b` |

Names `#c9d3d2`, cities `#f1ece0`, on the water `#8fb9ca`. Signs `#fbf8ef` with the number `#14222b` and the edge `#0b1f2b`. Dots `#b9d0d6` with the rim `#0b1f2b`;
on the light map `#16425a` with the rim `#fbf8ef`.

## How it works

**What people see**

- The switch is called "All places" **(my call)** and stands at the top right of the map, beside the zoom. On a phone it stands right below the
  map. Without a map there is no switch. *(Changed while building, both times because the switch made the map smaller, also while it was off.
  The plan had it beside "Search this area": it broke that row on many windows, and the map had 76 to 92% of its scale there. On a phone
  the plan had the top left corner: in 38 of 60 sets of the live data a sign lay there, and keeping it clear cost a quarter of the map.)*
- It stays on in this tab, also after opening a place and going back. A new tab starts with it off, and so does "Reset all settings" **(my call)**.
- A click shows the place beside the map, like one of the 8, and "Open" leads to its page. The dot nearest to the click wins, within about 12 px. A tap with
  a finger gets more room. *(At first a click opened the page. Dylan tried it and asked for the preview; see step 7.)*
- The 8 places of the set have no dot under their sign.
- On the dark map the signs are cream and not navy, because navy sinks into it. The chosen one stays peach. The signs of the list below the map do not change; number
  and shape tie them together.
- If the dots cannot be loaded, the switch goes back to off and a sentence above the name of the chosen place says so. Another click tries again.

**By keyboard** the dots themselves cannot be reached: about 900 stops for the Tab key would bury everything else. The same places can be reached by moving the map
with the arrow keys and using "Search this area". This goes into "Known limits" **(my call)**.

**How the dots get to the app**

| | Way | Trade-off |
|---|---|---|
| **A (my call)** | One request for the positions of all suggested places, sent when the switch is first turned on and kept until the tab is loaded again | 1,736 places are 87 KB, or 18 KB compressed (measured on the finished request). Moving the map asks nothing more, and the API does not learn where the reader looks. Grows with each region: with about ten times as many places, B becomes the better way |
| B | One request for each part of the map, at each move | Always small. But many requests, old answers to throw away, and each one tells roughly where the reader is (ADR 0008) |

ADR 0014 rejected loading all places for picking the 8, because the rule for picking would then live in the app. That does not apply here: the dots pick nothing.

The request is `GET /api/v1/suggestions/positions`, and it answers `{ "places": [ { "qid": "Q1", "lat": 47.6, "lon": -122.3 } ] }`. It takes no parameters, and the
database does not change.

**The dark map** is a second set of colors in `web/src/map/style.ts`. The map follows the theme at once, also if the device changes it in the evening while
the app is open, and keeps its view, signs and dots. The small map on a page follows too.

## Tasks

One commit each, test first. Nothing is pushed without Dylan's yes.

- [x] **1. The leftover sentence.** "Your browser wants to ask again ..." goes as soon as the reader has answered, with Allow or Block. If they close the question without
  an answer it stays, because it is still true. Tests: Allow, Block, closed, and going back to the set afterwards.
  Files: `web/src/explore/Explore.tsx`, `Explore.location.test.tsx`
- [x] **2. The focus hook.** What `Explore.tsx` does to keep the focus moves into `web/src/explore/useKeptFocus.ts`. Nothing changes for the reader: the existing tests must
  pass without being touched.
- [x] **3. The request.** Controller, service and repository in `api/.../suggestion`; `web/src/api/openapi.json` and the types made anew; a function in `client.ts`.
  Tests on a real PostGIS: every suggested place once and no other one, an empty graph is a 503 as for the other requests. Measured on a copy of the live data: at most 50 ms
  for 95 of 100 answers.
- [x] **4. The dark map.** Colors by theme in `style.ts`, the change of theme in `create.ts`, and what lies on the map (signs, rings, credit, paper) in `map.css` and `Shore.css`.
  Tests: the light style is the same as before, value by value; names have 4.5:1 and with high contrast 7:1 on both maps; a change of theme keeps view and signs.
- [x] **5. The dots and the switch.** A layer that only `create.ts` knows, below the names and the signs; the switch in `Explore.tsx`; the words in `words.ts`.
  Tests: off at first and then no request; one request for the whole tab; none of the 8 has a dot; a click opens the page and back keeps the switch and the view; an opened dot looks like
  the others; a failure; no map.
  **The condition as a test:** on both maps a dot has at least 3:1 against land, water, green, buildings and small streets. Against main roads, paths and ferry lines
  its rim does it, with at least 3:1 against the dot. At every zoom a dot with its rim is less than half as wide as a sign.
- [x] **6. In the browser, and the documents.** Playwright: dots and dark map at 1,440 and 360 px, with the accessibility check. Then the documents below, and a look at the
  app with the live data.
- [x] **7. A click on a dot shows its place beside the map** (asked for and approved by Dylan after step 6). The app asks for the page of the place, as it holds all
  that the panel shows, so the API does not change. `usePreview.ts` asks for it, the set keeps it (`beside` in `sets.ts`), and the map gives it a sign without a
  number.

## Documents

- Roadmap (`2026-12-19-m1-pipeline-foundation.md`, row M5): merged, pull requests #14 to #17, and a line for this step.
- M5 design: tick "All tests, the type check and the production build pass on GitHub" (pull request #17, both jobs green). Dots and dark map move from "Non-goals" into
  the design, and section 10 no longer says that the map is the same in dark and light. "Known limits" gets the keyboard.
- ADR 0014: "The map has one look, by day and by night" is no longer true; the new request and why it loads everything.
- README: the switch and the dark map in "what the app does".

## Risks

- **Many dots on a slow phone:** MapLibre draws them as part of the map and not as 1,736 elements of the page, so this should hold. Not tried on a real phone.
- **Downtown the dots lie close together** at the opening zoom, and some cover each other. Zooming in separates them.
- **The focus hook** moves code with many special cases. That is why it is a commit of its own, before the dots.
