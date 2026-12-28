# M5 Part A, the Look and the API: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Dylan has picked the look of the app, and the API can answer everything the app will ask: about 8 places in a part of the map without repeats, other places nearby, and which places may be suggested.

**Architecture:** The look is a throwaway page outside the repository's history. The API gets two requests next to the existing ones, built the same way: a value that checks itself, a repository that picks with one SQL statement, a service with one read-only transaction. It stores nothing about the reader; the app sends the IDs it has shown. A file with the API's description in `web/` is held against the code by a test, so that the app's types cannot fall behind.

**Tech Stack:** Java 25, Spring Boot 4.2, PostGIS, as before. Nothing is added to the API. The look uses MapLibre 6.23.1 and OpenFreeMap.

**Spec:** `docs/superpowers/specs/2026-12-27-m5-interface-design.md`, sections 2 to 6, 9 and 10. This plan is parts 1 and 2 of its order of work. Parts 3 to 5 (the app itself) get a plan of their own once the look is picked, because the look decides the form of every component.

**Status:** Approved by Dylan on 2026-12-27, to be built with subagents.

## Global Constraints

- The API only reads. No migration, no new table, no new library in `api/`.
- A side of the map section is private like a position: not stored, not logged, not repeated in an answer. No error text holds a value that was sent.
- `total`, `remaining`, `suggested`, `nearbyTotal` and `location` are the names of the new fields. `west`, `south`, `east`, `north`, `include` and `exclude` are the names of the parameters.
- Up to 8 places in an answer. The share without a hook is `curiosity.api.little-known-share` (0.2, so 2 of 8). If one kind runs short, the other fills in.
- `exclude` holds at most 400 IDs. An ID is `Q[1-9][0-9]*`.
- Every answer is sent with `Cache-Control: no-store`.
- Every field is described and marked as required, a missing part is `null`, a list is empty (`OpenApiIT` checks it).
- Nothing from an `osm_*` table outside `visit` (ADR 0004).
- Tests never contact another server. The live database is only read, and only with `default_transaction_read_only=on`.
- One commit for each task on the branch `m5-interface`. No push without Dylan's yes.

## Review Focus

1. **"Show on the map" for a place that was already shown:** its ID is in `include` and in `exclude`. It must come first all the same. Task 3, `includeWinsOverExclude`.
2. **Only one suggested place, or several at one point, and no sides given:** the section has no width. The answer holds them, without a division by zero. Task 2, `placesAtOnePointNeedNoWidth`.
3. **A long evening:** 400 shown places, with the commas encoded as `%2C` as browsers may do, next to the headers of a real browser. The request fits into the 8 KB. Task 3, `fullListOfShownPlacesFits`.
4. **IDs that mean nothing here:** `exclude` names places outside the section, or places that a newer build no longer has. `remaining` must not count them. Task 3, `foreignIdsDoNotCount`.
5. **A page of a place that is not suggested** still has places nearby, and says `suggested: false`. Task 4, `pageSaysWhetherThePlaceIsSuggested`.

---

### Task 1: The look, a throwaway page

**Files:** all in `.superpowers/m5-look/`, which git ignores. Afterwards one change in `docs/superpowers/specs/2026-12-27-m5-interface-design.md`, section 10.

**Interfaces:**
- Consumes: nothing.
- Produces: Dylan's pick, written into section 10 of the spec: direction, map style for light and dark, colors, typefaces. The plan for the app starts from it.

Use the skill `frontend-design:frontend-design` for the design itself. Three directions, as starting points to push further:

| Direction | Idea | Map to start from |
|---|---|---|
| **Trailhead** | The sign at the start of a trail: short, sturdy, made to be read standing up. The hook is the largest text | Bright, Dark |
| **Chart** | A nautical chart of the Sound: thin lines, small precise labels, water as the main surface | Positron, Fiord |
| **Poster** | The photo and one bold sentence, almost nothing else | Liberty, Dark |

- [ ] **Step 1: Export the content,** read-only from the live database, to `data.json`: 8 suggested places from the section -122.47, 47.518, -122.20, 47.698 with label, description, position, hook, picture and all credits. Six with a hook, one of them without a picture, and two without a hook. For the place page: the Paramount Theatre (Q3363536) with summary, music, connected links and trails.
- [ ] **Step 2: Build one HTML page for each direction** with a switch for light and dark, showing Explore (panel, list, map with 8 markers, "New places", "My location", the first-time offer "See what's around you") and the place page below it. Selecting works on the map and in the list. The other buttons do nothing and say so in the corner: "Throwaway, for the look only".
  - MapLibre comes from the npm package, copied into the folder. No font, script or style from another server.
  - Lesser-known places have another marker shape. Credits are really there, because they take space.
- [ ] **Step 3: Check it in a browser** at 1,440 and 360 pixels, light and dark, on `http://127.0.0.1:5174`: no error in the console, no sideways scrolling, every text at least 4.5:1 against what is behind it.
- [ ] **Step 4: Show Dylan** the three pages, side by side as pictures and as addresses to click through. Ask which one makes them want to go outside, or what to mix. **Stop here until Dylan has picked.** Tasks 2 to 6 do not depend on the pick and may go on.
- [ ] **Step 5: Write the pick into section 10 of the spec.** If it needs a typeface that comes as a package, name the package and ask for a yes.
- [ ] **Step 6: Commit** the spec: `docs(m5): the look Dylan picked`.

---

### Task 2: Places in a part of the map

**Files:**
- Create: `api/src/main/java/com/curiosityengine/api/suggestion/Section.java`, `SectionRepository.java`, `Places.java`
- Create: `api/src/main/java/com/curiosityengine/api/page/PlaceCard.java`
- Create: `api/src/main/java/com/curiosityengine/api/error/NotFoundAnswer.java`
- Modify: `suggestion/SuggestionController.java`, `suggestion/SuggestionService.java`, `page/PageService.java`, `page/ContentRepository.java`, `page/ItemController.java`, `error/ProblemAnswers.java`, `OpenApiConfiguration.java`
- Test: `api/src/test/java/com/curiosityengine/api/suggestion/SectionTest.java`, `SectionIT.java`; modify `PositionPrivacyIT.java`, `OpenApiIT.java`

**Interfaces:**
- Consumes: `ContentRepository.hooks(Collection<String>)`, `DiscoveryProperties.littleKnownShare()`, `InvalidRangeException`, `NoSuggestionsException`.
- Produces:

```java
// suggestion
record Section(@Nullable Double west, @Nullable Double south, @Nullable Double east, @Nullable Double north) { boolean hasSides(); }
record Places(List<PlaceCard> places, int total, int remaining) {}
class SectionRepository {
    record Picks(List<String> qids, int total, int open, boolean anySuggested) {}
    Picks pick(Section section);                        // Task 3 adds two parameters
}
// SuggestionService
Places inSection(Section section);                      // Task 3 adds two parameters
// page
public record PlaceCard(String qid, String label, @Nullable String description, Location location,
        @Nullable Hook hook, @Nullable Image image, Source source) {}
// PageService
public List<PlaceCard> cards(List<String> qids);        // in the order of the IDs
// ContentRepository; item(qid) and image(qid) now use them, as hook(qid) uses hooks(...)
Map<String, Item> items(Collection<String> qids);
Map<String, Image> images(Collection<String> qids);
```

- [ ] **Step 1: Write `SectionTest`** (no database), one test for each rule, checked in this order. Each asserts an `InvalidRangeException` with exactly this message:

| Sides (west, south, east, north) | Message |
|---|---|
| NaN, 47.5, -122.2, 47.7 | `The parameter 'west' must be a finite number.` |
| -122.4, 47.5, null, null | `The parameters 'west', 'south', 'east' and 'north' belong together. Give all or none.` |
| -181, 47.5, -122.2, 47.7 | `The parameter 'west' must be between -180 and 180.` |
| -122.4, 47.5, -122.2, 90.1 | `The parameter 'north' must be between -90 and 90.` |
| -122.2, 47.5, -122.4, 47.7 | `The parameter 'west' must be less than 'east'.` |
| -122.4, 47.7, -122.2, 47.7 | `The parameter 'south' must be less than 'north'.` |

  And: four nulls are valid with `hasSides()` false; `new Section(-122.4, 47.5, -122.2, 47.7).toString()` equals `Section[sides=given]`.

- [ ] **Step 2: Run it:** `./gradlew :api:test --tests '*SectionTest'`. Expected: does not compile, `Section` is missing.
- [ ] **Step 3: Write `Section`** after the model of `Range`. If the checks for "finite" and "within" would be written twice, move them from `Range` into a package-private `Numbers` class and use it in both. Run again, expected: PASS.
- [ ] **Step 4: Write `SectionIT`** (extends `ApiTestBase`). `SECTION` is `/api/v1/suggestions?west=-122.4&south=47.5&east=-122.2&north=47.7`, so a field is 0.05 degrees wide and high. Helpers `withAHook(int firstId, int count, double lat, double lon)` and `littleKnown(...)` as in `NearbyIT`. `TIMES` is 20.

```java
@Test void sixWithAHookAndTwoWithout()          // 12 of each kind at 47.6, -122.3; 20 times: size 8, 2 with "hook" null
@Test void howManyAreLittleKnownIsASetting()    // new SectionRepository(jdbc, new DiscoveryProperties(share)): 0 -> 0, 0.5 -> 4, 1 -> 8
@Test void oneKindFillsInForTheOther()          // 10 with a hook, none without: size 8. Then 1 without: size 8, 1 of them without
@Test void everyFieldGetsItsTurn() {            // the crowd does not push out the ones that stand alone
    withAHook(100, 20, 47.51, -122.39);
    withAHook(201, 1, 47.56, -122.34); withAHook(202, 1, 47.61, -122.29); withAHook(203, 1, 47.66, -122.24);
    withAHook(204, 1, 47.51, -122.24); withAHook(205, 1, 47.66, -122.39);
    for (int i = 0; i < TIMES; i++) {
        assertThat(qids(ok(SECTION))).hasSize(8).contains("Q201", "Q202", "Q203", "Q204", "Q205");
    }
}
@Test void noFieldIsAlwaysLast()                // one with a hook in the middle of each of the 16 fields; after 40 requests all 16 have come up
@Test void edgesBelongToTheSection()            // places at exactly 47.5/-122.4 and 47.7/-122.2 come, one at 47.7001 does not; total is 2
@Test void onlySuggestedPlaces()                // a place without a suggestion never comes and is not counted
@Test void countsWhatIsThere()                  // 12 places: total 12, remaining 4. 3 places: total 3, remaining 0, size 3
@Test void withoutSidesEveryPlaceCounts()       // places at 46.9/-123.2 and 48.4/-121.9: both come, total 2
@Test void placesAtOnePointNeedNoWidth()        // 3 suggested places at one point, no sides: all 3 come
@Test void emptySectionIsAnEmptyList()          // one suggested place outside: 200, places [], total 0, remaining 0
@Test void withoutAnySuggestionIs503()          // same body as RandomSuggestionIT.emptyGraphIs503, with and without sides
@Test void aCardHasEverythingToShow()           // whole JSON of one place with description, written hook and image, each with its source
@Test void missingPartsAreNull()                // description, hook and image are there and null
@Test void answerIsNotCached()                  // Cache-Control: no-store
@Test void wrongSidesAre400()                   // ?west=abc&... "The parameter 'west' must be a number."; west alone: the message of Step 1
```

- [ ] **Step 5: Run it:** `./gradlew :api:test --tests '*SectionIT'`. Expected: every test fails with 404 "There is nothing at this address.", or does not compile.
- [ ] **Step 6: Write `SectionRepository.pick`.** One statement that always returns one row. The order is what the tests cannot fully pin, so here is its core:

```sql
with suggested as (
    select g.qid, g.has_hook, st_x(i.geog::geometry) as lon, st_y(i.geog::geometry) as lat
    from curated.suggestion g join curated.item i using (qid)
),
side as (   -- without sides, the smallest section that holds them all
    select coalesce(cast(:west as double precision), min(lon)) as west, ...
    from suggested
),
inside as materialized (   -- 4 by 4 fields; a section without width is one field
    select s.qid, s.has_hook,
           coalesce(least(floor((s.lon - west) / nullif(east - west, 0) * 4), 3), 0) as x,
           coalesce(least(floor((s.lat - south) / nullif(north - south, 0) * 4), 3), 0) as y
    from suggested s, side
    where s.lon between west and east and s.lat between south and north
),
with_turn as (
    select *, row_number() over (partition by has_hook, x, y order by random()) as turn from inside
),
in_order as (   -- within one turn every row is from another field, so random() shuffles the fields
    select *, row_number() over (partition by has_hook order by turn, random()) as nth from with_turn
)
-- picked: order by nth > (case when has_hook then :withHook else :littleKnown end), turn, random() limit 8
```

  The row holds the picked IDs as an array in that order, the number inside, the number that is open, and whether anything is suggested at all. `littleKnown` is computed as in `NearbyRepository`.

- [ ] **Step 7: Write `cards`, `Places`, `inSection` and the request.** `inSection` has `@ReadsOneGraph` and throws `NoSuggestionsException` if nothing is suggested at all. The request is `GET /api/v1/suggestions`. Its description says: "Up to 8 of the suggested places in a part of the map, or of all without its sides. How they are picked may change."
- [ ] **Step 8: Split the documented errors.** This request never answers 404. `@ProblemAnswers` keeps 400 and 503, the new `@NotFoundAnswer` carries the 404, and the two existing requests get both.
- [ ] **Step 9: Run `SectionIT`.** Expected: PASS.
- [ ] **Step 10: Extend the tests of the whole API,** then make them pass:
  - `OpenApiIT`: the third address with the parameters `west, south, east, north` and the answers 200, 400, 503; the records `PlaceCard` and `Places`; the nullable fields `PlaceCard.description`, `PlaceCard.hook`, `PlaceCard.image`; `doesNotPromiseHowAPlaceIsPicked` for this request too.
  - `PositionPrivacyIT`: a second test, `sidesAreNotLogged`, with the sides `-122.3398765`, `47.6123456`, `-122.2398765`, `47.7123456`. It expects 200, a 400 for `west` greater than `east`, a 400 for `47.6123456x`, a 503 while the suggestions are locked, and a raw 400 for `%zz`. Neither the answers nor the log may hold `3398765`, `6123456`, `2398765` or `7123456`.
  - The text on top of the documentation says "random places worth a visit".
- [ ] **Step 11: Run** `./gradlew :api:test --tests '*suggestion*' --tests '*OpenApiIT' --tests '*page*'`. Expected: PASS.
- [ ] **Step 12: Commit:** `feat(m5): places in a part of the map`.

---

### Task 3: Without repeats, and with a wanted place

**Files:**
- Create: `api/src/main/java/com/curiosityengine/api/page/ItemIds.java`
- Modify: `suggestion/SectionRepository.java`, `suggestion/SuggestionService.java`, `suggestion/SuggestionController.java`, `page/ItemController.java`
- Test: create `api/src/test/java/com/curiosityengine/api/page/ItemIdsTest.java`; modify `SectionIT.java`, `RequestLimitsIT.java`, `OpenApiIT.java`

**Interfaces:**
- Consumes: Task 2.
- Produces:

```java
public final class ItemIds {
    public static final int MOST = 400;
    static String one(String value);                                        // or 400, with the text ItemController has today
    public static List<String> list(String parameter, @Nullable String value); // null and "" are an empty list
    public static @Nullable String optional(String parameter, @Nullable String value);
}
Picks pick(Section section, @Nullable String include, Collection<String> exclude);
Places inSection(Section section, @Nullable String include, List<String> exclude);
```

- [ ] **Step 1: Write `ItemIdsTest`.** `list("exclude", "Q1,Q22")` is `[Q1, Q22]`. Null and `""` are empty. 400 IDs pass. Each of these is a `ResponseStatusException` with status 400 and this reason, which never holds the value:
  - `"Q1,,Q2"`, `"Q1,"`, `"q1"`, `"Q0"`, `"Q1 "`, `"Q1,47.6123456"`: `The parameter 'exclude' must hold item IDs, separated by commas. An item ID is a Q and a number, for example Q5317.`
  - 401 IDs: `The parameter 'exclude' must hold at most 400 item IDs.`
  - `optional("include", "x")`: `The parameter 'include' must be an item ID: a Q and a number, for example Q5317.`
- [ ] **Step 2: Run it,** expected: does not compile. Write `ItemIds`, use `one` in `ItemController`, run again. Expected: PASS, and `ItemPageIT` too.
- [ ] **Step 3: Add to `SectionIT`:**

```java
@Test void shownPlacesDoNotComeAgain() {        // 20 places; three requests, each with all shown so far in exclude
    // sizes 8, 8, 4; no ID twice; total always 20; remaining 12, 4, 0
}
@Test void everythingShownIsAnEmptyList()       // 3 places, all three excluded: places [], total 3, remaining 0
@Test void foreignIdsDoNotCount()               // 10 places, exclude=Q1 of them, one outside the section and Q999999: remaining 1
@Test void wantedPlaceComesFirst()              // 20 with a hook, include one without: 20 times first, size 8
@Test void wantedPlaceComesWhateverTheShare()   // share 0 through the constructor, include a lesser-known one: it is first
@Test void includeWinsOverExclude()             // the same ID in both: first, and remaining counts it as shown
@Test void unsuitableWantedPlaceIsIgnored()     // not suggested, outside the section, unknown: the answer is as without it
```

- [ ] **Step 4: Run them,** expected: FAIL. Then change the statement: `inside` stays what is counted as `total`; what is open leaves out `:exclude` except `:include`; the picked rows are ordered by `coalesce(qid = :include, false) desc` first. `open` counts the open ones, so `remaining` is `open` minus the size of the answer. Run again, expected: PASS.
- [ ] **Step 5: Add `fullListOfShownPlacesFits` to `RequestLimitsIT`:** 400 IDs of 10 characters joined with `%2C`, four sides with 3 decimals, an `include`, and the headers that Chrome sends to a page of its own (`User-Agent`, `Accept`, `Accept-Language`, `Accept-Encoding`, `Referer`, `sec-ch-ua` and the `Sec-Fetch` ones). The answer starts with `HTTP/1.1 200`. Expected: PASS at once; if not, the limit of 400 in the spec is wrong and Dylan decides.
- [ ] **Step 6: Extend `OpenApiIT`** by the two parameters, and run `./gradlew :api:test --tests '*suggestion*' --tests '*OpenApiIT' --tests '*page*' --tests '*RequestLimitsIT'`. Expected: PASS.
- [ ] **Step 7: Commit:** `feat(m5): no place twice, and a wanted one first`.

---

### Task 4: Other places nearby, and what a page says about itself

**Files:**
- Create: `api/src/main/java/com/curiosityengine/api/page/NearbyPlaces.java`
- Modify: `page/NearbyRepository.java`, `page/Neighbor.java`, `page/Page.java`, `page/PageService.java`, `page/ContentRepository.java`, `page/ItemController.java`
- Test: modify `NearbyIT.java`, `ItemPageIT.java`, `LicenseBoundaryIT.java`, `OpenApiIT.java`

**Interfaces:**
- Consumes: `ItemIds` (Task 3), `@NotFoundAnswer` (Task 2).
- Produces:

```java
record NearbyPlaces(List<Neighbor> places, int total, int remaining) {}
record Neighbor(SmallItem item, Location location, int distanceMeters, @Nullable Hook hook) {}
NearbyPlaces nearby(String qid, Collection<String> exclude);        // NearbyRepository, instead of nearby(String)
public NearbyPlaces nearby(String qid, List<String> exclude);       // PageService; ItemNotFoundException for an unknown item
// Page: "boolean suggested" after "description", "int nearbyTotal" after "nearby"
// ContentRepository.Item: "boolean suggested", read in the query for the item, so a page still takes 15 queries
```

- [ ] **Step 1: Change `NearbyIT`** to the new signature and add:

```java
@Test void otherPlacesNearby()                  // 20 within 5 km; /api/v1/items/Q1/nearby?exclude=<the 8 of the page>: 8 others, total 20, remaining 4
@Test void theLastOnesAndThenNone()             // 10 within 5 km: 8, then 2 with remaining 0, then an empty list; total always 10
@Test void otherPlacesOfAnUnknownItemAre404()   // the same body as for the page
@Test void otherPlacesOfATopicAreNone()         // 200, places [], total 0, remaining 0
@Test void otherPlacesAreNotCached()            // Cache-Control: no-store
@Test void wrongIdsAre400()                     // exclude=abc: the text of ItemIds
@Test void neighborsSayWhereTheyAre()           // Q100 at 47.601, -122.31: location has exactly these values, not swapped
@Test void pageCountsWhatIsNearby()             // 12 within 5 km, 1 beyond: nearbyTotal 12
@Test void pageSaysWhetherThePlaceIsSuggested() // suggested true for Q100; false for a school with neighbors, whose nearby is not empty; false for a topic
```

- [ ] **Step 2: Run** `./gradlew :api:test --tests '*NearbyIT'`. Expected: does not compile, then the new tests fail.
- [ ] **Step 3: Implement.** The rule of picking stays as it is. The statement also returns the number within 5 km and the number that is open, also if no row is left. The new request is `GET /api/v1/items/{qid}/nearby`, described as "Other places near a place. They are picked as in `nearby` of its page, without those in `exclude`. The `source` of the item's page covers their names, positions and distances." The answer has no `source` of its own, because the app always has the page.
- [ ] **Step 4: Run `NearbyIT`,** expected: PASS.
- [ ] **Step 5: Bring the other tests up to date:** `ItemPageIT` (the two fields of the page in the full, the empty and the topic page), `LicenseBoundaryIT` (`location` of a neighbor is Wikidata's and not OpenStreetMap's: no marker there), `OpenApiIT` (the fourth address, the record `NearbyPlaces`).
- [ ] **Step 6: Run** `./gradlew :api:test --tests '*page*' --tests '*OpenApiIT' --tests '*RandomSuggestionIT'`. Expected: PASS.
- [ ] **Step 7: Commit:** `feat(m5): other places nearby, and whether a place is suggested`.

---

### Task 5: The description that the app's types come from

**Files:**
- Create: `web/src/api/openapi.json`
- Create: `api/src/test/java/com/curiosityengine/api/OpenApiFileIT.java`
- Modify: `api/build.gradle.kts`

**Interfaces:**
- Consumes: the finished API of Tasks 2 to 4.
- Produces: `web/src/api/openapi.json`, from which the plan for the app generates its types with `openapi-typescript` 7.13.0.

- [ ] **Step 1: Write `OpenApiFileIT.fileIsUpToDate`.** It reads `/v3/api-docs`, removes `servers` (the address of whoever asked), and compares it as a tree with `../web/src/api/openapi.json`. The order of the fields does not matter. If they differ or the file is missing, it writes the current description to `api/build/openapi.json`, with sorted fields and indented, and fails with: `The API has changed. Copy api/build/openapi.json to web/src/api/openapi.json, and generate the types of the app anew.`
- [ ] **Step 2: Run** `./gradlew :api:test --tests '*OpenApiFileIT'`. Expected: FAIL with that text.
- [ ] **Step 3: Name the file as an input of the tests** in `api/build.gradle.kts` (`tasks.test { inputs.files(rootDir.resolve("web/src/api/openapi.json")) }`), because Gradle would otherwise skip the test if only the file has changed.
- [ ] **Step 4: Copy the file as the text says and run again.** Expected: PASS. Run once more, change one word in the copied file and run again. Expected: FAIL. Copy it again, expected: PASS.
- [ ] **Step 5: Try the generator** in the scratchpad, not in the repository: `npx --yes openapi-typescript@7.13.0 web/src/api/openapi.json -o <scratchpad>/schema.d.ts`. Expected: `PlaceCard` has `hook: components["schemas"]["Hook"] | null` and no field with a `?`.
- [ ] **Step 6: Commit:** `test(m5): the app's description of the API cannot fall behind`.

---

### Task 6: Documents, the whole suite, and a try with the real data

**Files:**
- Create: `docs/adr/0014-web-app-and-its-map.md`
- Modify: `README.md` ("The API"), `docs/superpowers/plans/2026-12-19-m1-pipeline-foundation.md` (roadmap, M5: "In progress"), `docs/adr/0008-separate-read-only-api.md` and `docs/adr/0012-nearby-and-little-known-places.md` (dated notes)

**Interfaces:**
- Consumes: everything above.
- Produces: the text of the pull request, in `.superpowers/pr-m5-api.md`.

- [ ] **Step 1: Write ADR 0014,** status "Proposed", in the form of the others. Three decisions with their options, from the spec: the map (OpenFreeMap with MapLibre, an own map file, Leaflet), how places come without repeats (the app sends what it has shown, the app picks by itself, the API remembers), and how the types stay right (a file held by a test, types written by hand). Rules worth defending: a place that is not suggested gets no map and no directions; the position stays in the browser, but the section around it does not; the map never swaps the places by itself.
- [ ] **Step 2: Bring the README up to date:** four requests in the table, an example with `curl` for a section, the new fields, the errors of the new parameters, and that the sides are private like a position. ADR 0008 gets a note on the two requests, ADR 0012 one that the interface sends what it has shown.
- [ ] **Step 3: Run the whole suite** with a copy of `.superpowers/sdd/2026-12-26-m4c-written-hooks/alltests.sh` whose `S` is this session's scratchpad. Expected: no failure, and every test class of both modules ran. Then `./gradlew build -x test`. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 4: Try it on a copy of the live data** (`rehearse-db.sh` of the same folder, port 5544; the live database is only read). Start the API against the copy and measure 200 requests each. Expected: 95 of 100 within 50 ms for the section around downtown, for the whole region, with 400 excluded IDs, and for places nearby.
  - Walk through a small part, Port Townsend within 5 km, with `exclude` until `remaining` is 0. Expected: no ID twice, and as many as `total`.
  - Ask for all 8,789 pages. Expected: every one answers 200, and `suggested` is true for as many as `curated.suggestion` holds.
  - Stop the program and remove the container afterwards, both started here.
- [ ] **Step 5: Commit:** `docs(m5): ADR 0014 and the new requests`.
- [ ] **Step 6: Report to Dylan** in the form of `DEVELOPMENT_GUIDELINES.md`, section 8, with the numbers of Steps 3 and 4. Ask for a yes to push. Dylan opens and merges the pull request.
