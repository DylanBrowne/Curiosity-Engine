# M4 Part D — Nearby and Little-Known Places: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A page's `nearby` list shows places worth going to, up to 5 km away, and lesser-known places get a fair share of it and of the random suggestions. Nothing the app puts forward leads to a school, a closed venue or a place one may not go to.

**Architecture:** The pipeline decides which places the app may put forward, as before (ADR 0009): a new column in `written-hooks.tsv` says for each place that was read whether to suggest it. The API picks the `nearby` list from `curated.suggestion` at each request, instead of reading stored links. No migration, no new table.

**Tech Stack:** as before, nothing added.

**Spec:** `docs/superpowers/specs/2026-12-24-m4-api-design.md`, sections 3, 6 and 7. This plan changes them; each change becomes a dated note there. The decisions go into ADR 0012 (Task 1).

**Status:** Dylan approved tasks 1 to 5 on 2026-12-26, with reading 2 below, and without the places that have no photo (Task 5, step 2): those come later. Built, checked by Dylan and live since 2026-12-26 (run 78).

## Why

Dylan tried random suggestions on 2026-12-26 and got Wedgwood Rock. Its `nearby` list was a private house, a middle school, a playfield, a library branch, a plain neighborhood, a closed restaurant, a piano school and a church. Measured on the 695 pages with a hook: 17% of the entries have a hook, 41% are a name without any text.

## Decisions

| Question | Dylan's decision, 2026-12-26 | Not chosen |
|---|---|---|
| How far? | Up to 5 km, closer places first, at random within each kilometer | 1.5 km: 169 of 695 pages would be empty |
| Only places with a hook? | No. Places without one stay, because they may be lesser-known gems | Only hooks: the Blue Moon Tavern would never come up |
| What never? | Schools below college, private property nobody may enter, closed restaurants | Everything as it is on the map |
| Hidden and abandoned places? | "Can you legally go there or see it?" decides. Ruins on public land, tours and a view from the street count, trespassing does not | Only what is formally open to the public |
| Places without a photo? | They come in, and visitors may add one later (see "Later") | Leaving them out |

**My calls,** to be corrected if wrong:

- **6 with a hook, 2 little-known.** One setting, `curiosity.api.little-known-share: 0.25`, for `nearby` and for random suggestions. If one group runs short, the other fills in.
- **In doubt about the interest, a place stays.** That is where gems are. About the access Dylan decided later on 2026-12-26: likely open is enough, only what is surely not available goes.
- **A place nobody has read yet is not suggested.** Today it is, without a hook. Without reading, nobody can say that one may go there.
- **A new pick at each request.** Whoever opens a page again sees other neighbors. The page a client has loaded does not change.
- **Each neighbor carries its hook,** so that the list gives reasons and not only names. Without one, a client can say that little is known about the place.
- **`connected` stays complete.** An architect's page still lists the school they built: that is a fact about the architect, not a suggestion.
- **Trails** no longer pass through a school, a closed or gone place, or one that is no destination. 73 of 2,955 trails do today, and at least 1,009 of 1,020 pages keep one.
  *Changed while building:* a place that is no destination may still be a link on the way, only never the end. That estimate had left
  those places out: of the 1,065 suggested places, 448 would have kept a trail instead of 561.

### What does "closer first, but random" mean?

Both readings, tried on the live data:

| | Wedgwood Rock | Space Needle |
|---|---|---|
| **1. Fill up:** everything within 1 km first, then 2 km, … | The same 8 places every time, all within 2 km | Changes, but never anything beyond 1 km |
| **2. One of each step:** one at random from the first km, one from the second, … up to 5 km, then again from the first | Cowen Park Bridge 1.6 km, University Heights Center 2.1, Yesler Creek 2.7, Meany Hall 3.0, Taproot Theatre 4.6 … and others the next time | Bell Street Park 0.7 km, Kinnear Park 1.4, Pioneer Square Habitat Beach 2.3, Wing Luke Museum 3.2, Jack Block Park 4.5 … |

**Dylan chose 2:** not everyone should have the same experience from the same place, and more places are no help if all of them are close by and none is of interest. At 802 of the 1,698 suggested places, 8 or more others lie within 1 km, so with reading 1 the 5 km would never be used there. The cost: right next to a place there is less to choose from than there could be. The tasks below describe reading 2; reading 1 changes one line.

### Read the places without a photo now, or later?

1,169 places have a text but no photo and pass all other rules. Somebody has to read them first, half as much text as last time: about 12 subagents that write and 12 that read again, on Dylan's Claude plan. Among them are Blakely Harbor with its mill ruins, 44 lakes, 39 restaurants, 36 parks, 30 mountains, 17 islands and 17 sculptures. But also about 220 settlements, 36 radio stations and 24 voting districts, most of which will be sorted out.

**Dylan chose later.** Until then these places are "not read yet" and do not come up, as today.

## Global Constraints

- **Only what the summary says** decides about a place, as in the hook rule. Exception: a place somebody knows to be closed or off limits may be left out, with the reason in the file. *Changed while building:* what the reader knows counts for the access (hook rule).
- **No password, contact or key** in code, tests or documents.
- **The live database is only read** until Dylan runs `build-graph` (Task 6).
- **Nothing from an `osm_*` table** decides what is suggested (ADR 0004).
- **How something is picked** is not promised in the public documentation (ADR 0008).
- **Every hook keeps its source and license,** also in the `nearby` list.
- **Speed:** 95 of 100 pages within 50 ms, as before. The new query took 4 to 7 ms on the live data.
- **Commits:** one per task on `m4-nearby`, each with the `Co-Authored-By` line. No push without asking Dylan.
- **Tests:** never weaken one. The three tests that pin the old list (`nearbyIsClosestFirst`, the limit of 8, `nearbyIsReadFromThePlacesOwnSide`) are replaced, because the behavior changes on purpose.

## The file

`written-hooks.tsv` gets an eighth column, `suggest`, between `no_hook_because` and `written_by`:

| `suggest` | Meaning | Example |
|---|---|---|
| `yes` with a hook | A reason to go | Cowen Park Bridge |
| `yes` without a hook | Little known: one can go there, but the text says little | Blue Moon Tavern |
| `no` | No destination, or one may not go there. `no_hook_because` says why | Ravenna, a hospital, a private club |

A value other than `yes` or `no`, and a hook with `no`, stop the program and name the line.

## Review Focus

1. **A page far from everything** (45 suggested places have no other within 5 km): the list is empty, not an error (Task 3: `nothingWithinFiveKilometersIsAnEmptyList`).
2. **Only one of the two groups is there:** the list still fills up to 8 (Task 3: `oneGroupFillsInForTheOther`).
3. **A school's own page** still answers and lists neighbors, but no page lists the school (Task 3: `aPlaceThatIsNotSuggestedIsNoNeighborButHasSome`).
4. **The share set to 0 or 1** must work and still answer if the wanted group is empty (Task 4: `withoutTheWantedGroupTheOtherAnswers`).
5. **The file loses lines by mistake:** many places would vanish quietly. `suggestion_count_drop` blocks the build at more than 20% (exists; Task 2: `unreadPlacesCountForTheDropGuard`).

---

### Task 1: The decision

**Files:** Create `docs/adr/0012-nearby-and-little-known-places.md`; notes in ADR 0009 and 0011 and in the spec; the rule in `docs/m4/hook-rule.md`.

- [x] **Step 1:** ADR 0012, status "Proposed": the decisions above with their options, and what each costs.
- [x] **Step 2:** `hook-rule.md` gets a section "Places without a hook: which stay?": the legal question, both "in doubt" rules, and examples of each kind.
- [x] **Step 3: Commit** `docs(m4): ADR for nearby and little-known places`.

### Task 2: The pipeline knows which places are little known

**Files:**
- Modify: `WrittenHook`, `WrittenHookFile`, `SuggestionRules`, `SuggestionBuilder`, `SuggestionStats`, `HookBuilder`, `WrittenHookStats`, `QualityChecks`, `written-hooks.tsv` (every line gets `yes` for now, and `no` for the 92 places of `.superpowers/never-candidates.md`)
- Test: `WrittenHookFileTest`, `SuggestionRulesTest`, `SuggestionBuilderIT`, `WrittenHooksIT`, `QualityChecksTest`, `BuildGraphJobIT`

**Interfaces:**
- `record WrittenHook(String qid, String text, String basedOn, boolean suggest)`.
- `SuggestionRules.Candidate` gets `Review review`, with `enum Review { NOT_READ, SUGGEST, DO_NOT_SUGGEST }`. `hasImage` goes.
- `DroppedBy { NOTHING_TO_SHOW, SCHOOL, GONE, CLOSED, EXCEPTION, NO_DESTINATION, NOT_READ }`, checked in this order. `NOTHING_TO_SHOW` now means neither a summary nor a music moment. A place with a music moment needs no line.
- `curated.suggestion_exception` holds every place that `SCHOOL`, `GONE`, `CLOSED`, `EXCEPTION` drops (*changed while building:* not `NO_DESTINATION`, see "My calls"). The API's trails already avoid that table, so they need no change.
- `written_hooks` still names up to 10 places nobody has read; the list now comes from `NOT_READ`.

- [x] **Step 1: Failing tests:** each mistake in the new column; `aPhotoIsNotNeeded`, `aPlaceNobodyHasReadIsNotSuggested`, `aPlaceThatIsNoDestinationIsNotSuggested`, `aMusicMomentNeedsNoLine`, `schoolsAndGonePlacesBlockTrails`, `unreadPlacesCountForTheDropGuard`.
- [x] **Step 2: Implement** until they pass.
- [x] **Step 3: All tests,** then commit `feat(m4): the pipeline knows which places are little known`.

### Task 3: The new nearby list

**Files:**
- Create: `api/…/page/NearbyRepository.java`, `api/…/DiscoveryProperties.java`
- Modify: `EdgeRepository` (loses `nearby`), `Neighbor`, `ContentRepository`, `PageService`, `ItemController`, `application.yml`
- Test: `NearbyIT` (new), `EdgesIT`, `ItemPageIT`, `OpenApiIT`

**Interfaces:**
- `record DiscoveryProperties(double littleKnownShare)`, prefix `curiosity.api`, default 0.25; outside 0 to 1 the program does not start.
- `NearbyRepository.nearby(String qid)` returns `List<Neighbor>`: at most 8 suggested places within 5 km, shown closest first. Of these `round(8 * share)` without a hook.
- The pick: inside each group, a random order within each kilometer; then the first of each kilometer from 1 to 5, then the second of each, and so on.
- `record Neighbor(SmallItem item, int distanceMeters, @Nullable Hook hook)`.
- `ContentRepository.hooks(Collection<String> qids)` returns `Map<String, Hook>`, one query for all.
- The page is sent with `Cache-Control: no-store`, like the random answer, because it differs each time.

- [x] **Step 1: Failing tests:** `sixWithAHookAndTwoWithout`, `oneOfEachKilometerFirst`, `differsBetweenRequests`, `isShownClosestFirst`, `nothingWithinFiveKilometersIsAnEmptyList`, `oneGroupFillsInForTheOther`, `aPlaceThatIsNotSuggestedIsNoNeighborButHasSome`, `aTopicHasNone`, `neighborsCarryTheirHookWithItsSource`, `takesTheSameNumberOfQueriesHoweverManyNeighbors`.
- [x] **Step 2: Implement** until they pass.
- [x] **Step 3: All tests,** then commit `feat(m4): nearby shows places worth going to, up to 5 km`.

### Task 4: Random suggestions give little-known places a share

**Files:** `SuggestionRepository`, `SuggestionService`, `RandomSuggestionIT`, notes in ADR 0008 and 0011, README.

**Interfaces:** `SuggestionRepository.random(Range range, boolean littleKnown)`; `PICK_ONE = " order by (has_hook <> :littleKnown) desc, random() limit 1"`. `SuggestionService` draws `littleKnown` with the share.

- [x] **Step 1: Failing tests:** `theWantedGroupComesFirst`, `withoutTheWantedGroupTheOtherAnswers`, `aboutTheSetShareIsLittleKnown` (bounds wide enough to fail by chance less than once in a million runs).
- [x] **Step 2: Implement** until they pass.
- [x] **Step 3: All tests,** then commit `feat(m4): a share of the random suggestions is little known`.

### Task 5: Reading

- [x] **Step 1: Sort the 1,002 places without a hook** into `yes` and `no` by the rule of Task 1, each with its text. A second reader checks every one. About 4 and 4 subagents.
- [ ] **Step 2, later: the 1,169 places without a photo:** hook or reason, and `yes` or `no`. About 12 and 12 subagents, one batch as a trial first. Put off by Dylan on 2026-12-26 until Dylan asks for it. It uses Dylan's definition in ADR 0012, and so do the places already read.
- [x] **Step 3: Build the file.** The program's own checks accept every line.
- [x] **Step 4: Rehearsal** on a copy of the live database: `build-graph`, the number of suggestions, every page, 450 random answers, the `nearby` lists of all suggested places (no school, nothing off limits, how many are empty). If the number of suggestions falls by more than 20%, Dylan hears of it before the run.
- [x] **Step 5: Commit** `feat(m4): which places without a hook are worth a visit`.
- [x] **Step 6: Final review** of the whole branch by a fresh reviewer; fixes with a failing test first.

### Task 6: Dylan's check and the live run

- [x] **Step 1: Dylan reads 10 random little-known places:** may one surely go there, and is it a fair surprise? More than 2 bad: nothing is published.
- [x] **Step 2: Dylan runs `build-graph` and starts the API,** and tries about ten places again. Claude checks both.
- [ ] **Step 3: Numbers** into the README and ADR 0012 (done), the pull request text (done), and the push after a yes (open).

After the merge: the pull request that removes `pick-stories`. Then M4 is finished.

## What stays imperfect

- **5 km is a straight line.** A place across Lake Washington or Puget Sound can look close. The app knows no bus or ferry lines.
- **A closed venue can still slip through** if its Wikipedia text has not noticed. The rules know only what the texts say.
- **Around 4,100 places have neither a text nor a picture** and stay out, because nothing says whether one can go there. Other sources may change that.

## Later, not in this plan

- **Photos by visitors** (Dylan, 2026-12-26): "nobody has photographed this place yet, be the first". Free of royalties under the same licenses as Wikimedia Commons, and the photographer is always credited. The first way is Commons itself, from where `enrich` already reads; an upload of our own needs accounts and hosting (M6, M7).
- **Other sources** for places we know too little about, such as Wikivoyage and the National Park Service.
