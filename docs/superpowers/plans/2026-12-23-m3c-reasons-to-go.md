# M3c — Reasons to Go: Music Moments, Books and History Hooks: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give places one short reason to visit, from MusicBrainz music moments and from history sentences a language model picks, and add books to town and people pages.

**Architecture:** Three new jobs, `enrich-music`, `enrich-books` and `pick-stories`, each its own run, each following the existing shape: fetch into append-only raw, decide in memory, pass the drop guard, then write staging in one transaction. `build-graph` copies the results and gives each place at most one main hook.

**Tech Stack:** As M3b. No new dependency in parts A and B. Part C adds one only if a hosted model wins the comparison, and only after Dylan approves it.

**Spec:** `docs/superpowers/specs/2026-12-23-m3c-reasons-to-go-design.md`. Read it with this plan. Section numbers (§N) refer to it. Also binding: ADR 0006 (sources and licenses), which Dylan must accept before Task 1.

The plan has three parts. Each ends with a live run by Dylan and is useful on its own:

| Part | Tasks | Delivers |
|---|---|---|
| A | 1–8 | Music moments, artists in the graph, main hooks from music |
| B | 9–12 | Books on town and people pages |
| C | 13–18 | History hooks. Task 14 is a decision point: if no candidate clears the bar, stop there. |

Paths below abbreviate:
- `pipeline/src/main/java/com/curiosityengine/pipeline/` as `main/…`;
- `pipeline/src/test/java/com/curiosityengine/pipeline/` as `test/…`;
- `pipeline/src/main/resources/db/migration/` as `db/…`.

New packages: `music`, `books`, `story`. Classes are package-private unless another package needs them, as the jobs, `StoryProperties` and `TopicStager` do. Raw storage goes in `raw`, curated copies in `graph`.

## Global Constraints

- **Dependencies:** none new without Dylan's approval.
- **License:** every new table has `source_url text not null` and `license text not null`. Values: `CC0-1.0` (MusicBrainz), `none-named` (Open Library), `CC-BY-SA-4.0` (history sentences), each pinned by a `check`.
- **OSM boundary (ADR 0004):** no new table takes a value from an `osm_*` table. `OsmLicenseBoundaryIT` covers new curated tables by itself.
- **MusicBrainz:** 2,000 ms minimum delay, 5 attempts. Never request tags, ratings or annotations.
- **Open Library:** 1,000 ms minimum delay, 3 attempts. Never store descriptions or covers.
- **No staging write before the drop guard passes.** Raw rows may be written earlier.
- **Drop guard:** the existing 80% rule, `--accept-drop` override and messages.
- **No new blocking check in `build-graph`** (§9).
- **The model is never called in a test,** and no money is spent without Dylan's OK.
- **Privacy:** no real contact address or credential in code, tests, docs or logs. Live runs are Dylan's.
- **Commits:** one per task on branch `m3c-reasons-to-go`, each ending with the `Co-Authored-By` line. Never push without asking Dylan.
- **Build:** `./gradlew build` must be green at the end of every task. Docker must be running.

## Review Focus

1. **Dates that mislead.** A range shown as one day, or a session after the venue closed. Both are in the live data. Task 3: `rangeWithinAYearShowsTheYear`, `sessionAfterTheVenueClosedIsDropped`.
2. **MusicBrainz is down for a long time.** Sixty venues with five attempts each could hang for an hour. The run must give up as soon as more than 25% have failed. Task 6: `stopsEarlyWhenTooManyVenuesFail`.
3. **A MusicBrainz ID that was merged.** The reply then carries a different ID. It must be stored and found under the ID we asked for. Task 2: `mergedIdIsKeptUnderTheRequestedId`.
4. **Sentence splitting on abbreviations.** "St. Mark's", "A.M.A." and "U.S. Army" must not end a sentence, or a hook is a fragment. Task 13: `abbreviationsDoNotEndASentence`.
5. **A summary that changed after the pick.** The old sentence must not be shown beside new text. Task 17: `hookWhoseSentenceIsGoneIsLeftOut`.

---

## Part A: Music

### Task 1: Stage the external IDs

**Files:**
- Create: `db/V22__external_ids.sql`, `main/staging/ExternalId.java`
- Modify: `main/staging/WikidataJson.java`, `WikidataPlaceParser.java`, `WikidataTopicParser.java`, `StagedPlace.java`, `StagedTopic.java`, `StagedPlaceRepository.java`, `StagedTopicRepository.java`
- Test: `WikidataPlaceParserTest`, `WikidataTopicParserTest`, `StagedPlaceRepositoryIT`, `StagedTopicRepositoryIT`

**Interfaces:**
- Produces:
  - Tables `staging.place_external_id` and `staging.topic_external_id`: `(qid references staging.place / staging.topic on delete cascade, property text, value text, primary key (qid, property, value))`.
  - `record ExternalId(String property, String value)`.
  - `StagedPlace` and `StagedTopic` gain a last component `List<ExternalId> externalIds`, copied defensively.
  - `static List<ExternalId> WikidataJson.externalIds(String qid, JsonNode claims, Map<String, Pattern> wanted)`: truthy string values, in the map's order. A value that does not match its pattern is skipped with a WARN naming QID and property.
- Values taken: places P1004, P982 (a lowercase UUID) and P3847 (`\S+`); topics P648 (`OL[1-9][0-9]*[AMW]`).

- [ ] **Step 1: Failing tests.** Parsers: `placeExternalIds` (two P1004 values, one P982, one P3847), `malformedMusicBrainzIdIsIgnored`, `topicOpenLibraryId`. Repositories: `upsertReplacesExternalIds` (changed set returns true, same set returns false), `deletingTheItemDeletesItsIds`, for both.
- [ ] **Step 2: Run them.** Expected: FAIL to compile.
- [ ] **Step 3: Implement.** Write IDs the way `replaceOsmClaims` does, and include them in the return value of `upsert`.
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m3c): stage MusicBrainz and Open Library IDs`.

### Task 2: MusicBrainz client and raw storage

**Files:**
- Create: `db/V23__raw_musicbrainz.sql`; `main/raw/FetchedJson.java`, `CanonicalJson.java`, `RawJsonStore.java`; `main/music/MusicBrainzProperties.java`, `MusicBrainzClient.java`
- Test: `test/raw/CanonicalJsonTest.java`, `RawJsonStoreIT.java`; `test/music/MusicBrainzClientTest.java`

**Interfaces:**
- Produces:
  - `record FetchedJson(String key, String json, String sourceUrl, Instant fetchedAt)`, where `key` is what we asked for.
  - `static String CanonicalJson.of(ObjectMapper mapper, String json)`: object fields sorted at every level, arrays in their given order.
  - `RawJsonStore` with `enum Table { MUSICBRAINZ_VENUE, MUSICBRAINZ_RELEASE }`, each naming its table and license; `boolean insertIfChanged(Table table, FetchedJson fetched, long runId)`; `Map<String, String> latestPayloads(Table table, Collection<String> keys)` through `LatestPayloads`. The hash is taken over the canonical form, and compared with the key's latest row as `RawOsmRepository` does.
  - Tables as §7, with `lastrevid bigint` always null, and an index on `(key)`.
  - `record MusicBrainzProperties(URI apiUrl, long minDelayMs, int maxAttempts)`, bound to `curiosity.musicbrainz`, defaults `https://musicbrainz.org/ws/2`, `2000`, `5`.
  - `Optional<FetchedJson> MusicBrainzClient.venue(String mbid)` and `release(String mbid)`: empty on 404, `UpstreamException` on anything else that fails.
- Requests: `/place/{mbid}?fmt=json&inc=recording-rels+release-rels+event-rels+artist-credits` and `/release/{mbid}?fmt=json&inc=artist-credits`.
- The client builds its own `HttpFetcher` from the shared User-Agent and its own delay and attempts. Do not register a second `HttpFetcher` bean: every other client injects it by type.

- [ ] **Step 1: Failing tests.** `sameContentInAnotherFieldOrderIsNotStoredAgain`; `changeAndChangeBackIsStoredThreeTimes`; `arrayOrderIsKept`; `venueRequestAsksForArtistCreditsAndNoTags` (exact query); `missingVenueIsEmpty`; `keepsTryingFiveTimes`; `mergedIdIsKeptUnderTheRequestedId`.
- [ ] **Step 2: Run them.** Expected: FAIL to compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m3c): MusicBrainz client and raw store`.

### Task 3: Turn venue records into moments

Pure code, no I/O.

**Files:**
- Create: `main/music/VenueParser.java`, `VenueRecord.java`, `ReleaseRecord.java`, `Credit.java`, `MomentDate.java`, `MomentKind.java`, `Moment.java`, `MomentBuilder.java`
- Test: `test/music/VenueParserTest.java`, `MomentDateTest.java`, `MomentBuilderTest.java`; a trimmed real venue reply in `pipeline/src/test/resources/musicbrainz/`

**Interfaces:**
- Produces:
  - `record Credit(String text, String artistName, String artistMbid)`: `text` is every name with its join phrase; the other two are the first artist's. `boolean isPlaceholder()`: the first name is `Various Artists` or is wrapped in square brackets.
  - `record VenueRecord(String mbid, boolean ended, String endedOn, List<RecordingLink> recordings, List<ReleaseLink> releases, List<EventLink> events)`, with nested `RecordingLink(String begin, String end, Credit credit)`, `ReleaseLink(String mbid, String title, String begin, String end)`, `EventLink(String mbid, String title, String begin, String end, boolean cancelled)`. Only the relation types `recorded at` and `held at` are read.
  - `record ReleaseRecord(String mbid, String title, String status, Credit credit)`.
  - `VenueRecord VenueParser.venue(String requestedMbid, String json)`; `ReleaseRecord VenueParser.release(String requestedMbid, String json)`.
  - `record MomentDate(int year, int endYear, LocalDate day)` with `static Optional<MomentDate> of(String begin, String end)` and `String phrase()`.
  - `enum MomentKind { RELEASE, SESSION, EVENT }`, in ranking order.
  - `record Moment(MomentKind kind, Credit credit, String title, MomentDate date, String text, String sourceUrl, String stableId)`. `credit` is null for events and for releases by a placeholder. `date` is null only for a release.
  - `List<Moment> MomentBuilder.candidates(List<VenueRecord> venuesOfOnePlace, Map<String, ReleaseRecord> releases, LocalDate today)`.

**Date rules** (§2):

| begin | end | day | phrase |
|---|---|---|---|
| `1963-06-20` | the same, or none | 1963-06-20 | `on 20 June 1963` |
| `1962-02-07` | `1962-10-31` | none | `in 1962` |
| `1966` | `1967` | none | `between 1966 and 1967` |
| `1965-08` or none | none or `1965-08` | none | `in 1965` |
| none | none | no date at all | |

**Texts:** release `<credit> recorded "<title>" here <phrase>.`, or `"<title>" was recorded here <phrase>.` for a placeholder, with no phrase when undated; session `<credit> recorded here <phrase>.`; event `<title> (20 June 1963)` or `<title> (1963)`.

**Links:** release `https://musicbrainz.org/release/<mbid>`, event `https://musicbrainz.org/event/<mbid>`, session `https://musicbrainz.org/place/<mbid>`.

- [ ] **Step 1: Failing tests.**
  - `MomentDateTest`: one test per row above, `rangeWithinAYearShowsTheYear` among them, and `endBeforeBeginIsNoDate`.
  - `MomentBuilderTest`: `groupsRecordingsByDateAndFirstArtist`; `twoIdsOfOnePlaceShareASession` (one moment); `onlyOfficialReleasesCount` (`Bootleg` and a missing status are dropped); `releaseWithoutARecordIsDropped`; `sessionTextNeverNamesARelease`; `jointCreditShowsEveryoneAndCountsTheFirst`; `placeholderSessionIsDropped`; `placeholderReleaseKeepsItsTitle`; `undatedSessionIsDropped`; `cancelledEventIsDropped`; `futureDateIsDropped`; `sessionAfterTheVenueClosedIsDropped` (closed 1968, dated 1996-04); `eventAfterTheVenueClosedIsDropped`; `sessionInTheClosingYearIsKept`. A place with two venue IDs checks each record against its own closing date.
- [ ] **Step 2: Run them.** Expected: FAIL to compile.
- [ ] **Step 3: Implement.** Month names use `Locale.ENGLISH`. Log each session or event dropped for being after the closing date.
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m3c): derive music moments from venue records`.

### Task 4: Find the artists in Wikidata and choose the moments

**Files:**
- Create: `main/wikidata/ArtistItem.java`, `main/music/MomentSelector.java`
- Modify: `main/wikidata/WikidataClient.java`
- Test: `WikidataClientTest`, `test/music/MomentSelectorTest.java`

**Interfaces:**
- Produces:
  - `record ArtistItem(String qid, int sitelinks)`.
  - `Map<String, ArtistItem> WikidataClient.artistItems(Collection<String> artistMbids)`: P434 lookup through the Query Service, 50 per request. An ID that several items share is left out.
  - `List<Moment> MomentSelector.select(List<Moment> candidates, Map<String, ArtistItem> artists)`: at most 3.
- The spec ranks by Wikipedia language editions. This uses `wikibase:sitelinks`, which also counts sister projects. It is one cheap value and orders artists almost the same way.

**Selection:** drop events if there is any release or session. Keep one moment per artist: a release before a session, then the earlier one. Then order by kind, more sitelinks (0 if unknown), earlier date (undated last), `stableId`.

- [ ] **Step 1: Failing tests.** Client: `artistItemsByMusicBrainzId`; `sharedMusicBrainzIdIsLeftOut`; `artistLookupIsBatched` (51 IDs, 2 requests); `noIdsMakesNoRequest`. Selector: `eventsOnlyWithoutOtherMoments`; `oneMomentPerArtist`; `betterKnownArtistComesFirst`; `atMostThree`; `inputOrderDoesNotMatter`.
- [ ] **Step 2: Run them.** Expected: FAIL to compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m3c): choose the moments of a venue`.

### Task 5: Music staging, and one rule for which topics count

**Files:**
- Create: `db/V24__staging_music.sql`; `main/music/StagedMusicRepository.java`, `VenueEnd.java`; `main/ingest/TopicStager.java`
- Modify: `main/ingest/NeighborIngestStep.java`, `main/graph/GraphBuilder.java`, `main/enrich/EnrichmentTargets.java`
- Test: `test/music/StagedMusicRepositoryIT.java`, `EnrichmentTargetsIT`, `GraphBuilderIT`; `NeighborIngestIT` must pass unchanged

**Interfaces:**
- Produces:
  - `staging.music_moment` and `staging.venue_end` as §7, both `on delete cascade` from `staging.place`, plus a column `text text not null` on moments. Checks: `position between 1 and 3`; a session has an artist name and a year; a release and an event have a title; an `artist_qid` needs an `artist_mbid`.
  - View `staging.current_topic_link (src_qid, dst_qid)`: the links of current places from `staging.place_link`, union those from `staging.music_moment.artist_qid`. `GraphBuilder.insertTopics` and `EnrichmentTargets` read it instead of their own copies of the rule.
  - `NeighborResult TopicStager.stage(SortedSet<String> qids, long runId)` (public): the body of `NeighborIngestStep.run` after the targets are known, moved without change. `NeighborIngestStep` calls it.
  - `record VenueEnd(String endedOn, String sourceUrl)`.
  - `SortedMap<String, List<String>> StagedMusicRepository.venues(String regionCode)`: current places to their P1004 values. `int placesWithMoments(String regionCode)`. `int replace(String regionCode, Map<String, List<Moment>> moments, Map<String, String> artistQids, Map<String, VenueEnd> ends, long runId)`: one transaction, returns rows inserted, changed or deleted. An unchanged row keeps its `source_run_id` and `updated_at`.

- [ ] **Step 1: Failing tests.** Repository: `venuesOfCurrentPlacesOnly`; `replaceWritesMomentsInOrder`; `replaceWithTheSameDataChangesNothing`; `anotherRegionIsUntouched`; `failedReplaceLeavesStagingAsItWas`. Targets: `artistOfAMomentIsATarget`; `artistOfARetiredPlaceIsNot`. Graph: `artistOfAMomentBecomesATopic`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** The unresolved-link count in `GraphBuilder.stats` keeps reading `staging.place_link` only.
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m3c): stage music moments and their artists`.

### Task 6: The `enrich-music` job and command

**Files:**
- Create: `main/music/EnrichMusicJob.java`
- Modify: `main/graph/DropGuard.java` (constant `MUSIC_PLACE_COUNT_DROP = "music_place_count_drop"`), `main/run/RunCounts.java` (Javadoc), `main/cli/PipelineCommand.java`
- Test: `test/music/EnrichMusicJobIT.java`, `PipelineCommandIT`

**Interfaces:**
- Consumes: Tasks 1–5.
- Produces: `EnrichResult EnrichMusicJob.run(String regionCode, boolean acceptDrop)`, `JOB_NAME = "enrich-music"`; the command `enrich-music --region=<code> [--accept-drop]`, with messages `Music not written; blocked by: …` and `Enrich-music failed: <e>`, and exit codes as `enrich-osm`.

**Flow:**
1. Unknown region: `IllegalArgumentException` before a run is recorded. No venue IDs in staging: fail with `no place has a MusicBrainz ID; run ingest first`.
2. Fetch each venue and store it. A 404 means the venue is gone: do not use its raw row. An `UpstreamException` means skipped: log the ID and use the latest raw row, if any.
3. **As soon as more than 25% of the venue IDs are skipped, fail the run.** Do not wait for the rest.
4. Fetch each release linked by the usable venue records, by the same 404 and skip rules. Skipped releases are counted, but not toward the 25%.
5. Build candidates per place, look up all their artists, select.
6. A place gets a `VenueEnd` only when all its venue records have ended and at least one names a date. The latest date wins.
7. Drop guard on places with moments. If it passes, stage the chosen artists with `TopicStager`, then call `replace`. An artist that `TopicStager` could not stage keeps its moment and has no edge.
8. Counts: `discovered` venue IDs, `fetched` requests answered, `rawInserted`, `skipped`, `topicsStaged`, `enriched` rows changed by `replace`.

- [ ] **Step 1: Failing tests,** with `FakeWikidataServer` for both services.
  - `stagesMomentsArtistsAndClosingDate`; `unchangedRerunStoresAndChangesNothing` (`rawInserted == 0`, `enriched == 0`, with the fake shuffling field order); `skippedVenueKeepsItsOldMoments`; `goneVenueLosesItsMoments`; `stopsEarlyWhenTooManyVenuesFail` (8 venues: 2 failures pass, the third ends the run with no further venue request); `failedReleaseLookupDropsOnlyThatRelease`; `placeWithOneOpenVenueHasNoClosingDate`; `artistWithoutAnItemStaysText`.
  - Guard from 10 places: 8 written; 7 not written, staging and topics unchanged; 7 with `acceptDrop` written.
  - Command: `enrichMusicRequiresRegion`, `enrichMusicPassesRegionAndAcceptDrop`, `enrichMusicBlockedExitsOne`, `enrichMusicFailureExitsOne`, `usageListsEnrichMusic`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** Failure handling as in `EnrichJob`.
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m3c): enrich-music job and command`.

### Task 7: Curated music and the main hook

**Files:**
- Create: `db/V25__curated_music.sql`; `main/graph/MusicLayerBuilder.java`, `HookBuilder.java`, `ReasonStats.java`
- Modify: `main/graph/GraphBuilder.java`, `GraphStats.java`, `QualityChecks.java`; `test/graph/StagingFixtures.java`
- Test: `test/graph/MusicLayerBuilderIT.java`, `HookBuilderIT.java`, `QualityChecksTest`, `BuildGraphJobIT`

**Interfaces:**
- Produces:
  - `curated.music_moment`, `curated.venue_end` and `curated.place_hook` as §7. `place_hook` has `qid` as primary key, so one hook per place is a database rule.
  - `curated.edge` rows with `edge_type = 'recorded_here'`, place to artist, `property` null, only when both are in `curated.item` and differ.
  - `MusicLayerBuilder` and `HookBuilder`, each with `void clear()` and `void rebuild()`, called like `OsmLayerBuilder`. Hooks are built last.
  - `record ReasonStats(int placesWithMoments, int musicHooks)`, a new last component of `GraphStats`. Later parts add components.
  - INFO check `reasons_coverage`, last in the list.
- Hook rule for now (§6, steps 1 and 3): the first `release` or `session` in position order whose artist is in `curated.item`, else the first moment. Task 17 puts history between them.

- [ ] **Step 1: Failing tests.** `copiesMomentsOfCurrentPlaces`; `artistEdgeOnlyWhenTheArtistIsCurated`; `twoVenuesShareAnArtist`; `placeThatIsItsOwnArtistHasNoEdge`; `hookPrefersAKnownArtist`; `hookFallsBackToTheFirstMoment`; `placeWithoutAMomentHasNoHook`; `rebuildReplacesTheLayer`; `buildWorksWithoutAnyMusic`; `reasonsCoverageIsRecorded`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m3c): curated music and main hooks`.

### Task 8: Live run of part A

- [ ] **Step 1:** README: the new command and order, `curiosity.musicbrainz.*`, what "skipped" means, and the one `ingest` an existing database needs first.
- [ ] **Step 2: Dylan runs** `ingest`, `enrich-music`, `enrich-music` again, `enrich`, `build-graph`. Expected: all SUCCEEDED; the second `enrich-music` has `rawInserted = 0` and `enriched = 0` unless MusicBrainz was edited in between.
- [ ] **Step 3: Compare with §"What the data looks like".** About 50 places with a moment. Investigate fewer than 45. List the venues that were skipped, and note whether a real contact address in the User-Agent helped.
- [ ] **Step 4: Dylan reads every main hook** (about 50) and checks three against MusicBrainz: The Penthouse, Reciprocal Recording, Bear Creek Studio.
- [ ] **Step 5: Commit** `docs(m3c): music in the README, with live results`.

---

## Part B: Books

### Task 9: Open Library client and book selection

**Files:**
- Create: `db/V26__raw_openlibrary.sql`; `main/books/OpenLibraryProperties.java`, `OpenLibraryClient.java`, `Book.java`, `BookParser.java`, `BookSelector.java`
- Modify: `main/raw/RawJsonStore.java` (`OPENLIBRARY_RESULT`, license `none-named`); `main/region/Region.java`, `RegionProperties.java`, `RegionCatalog.java`; `application.yml`
- Test: `test/books/OpenLibraryClientTest.java`, `BookParserTest.java`, `BookSelectorTest.java`, `RegionConfigBindingIT`

**Interfaces:**
- Produces:
  - `Region` and `RegionConfig` gain a last component `String openLibraryPlaceSuffix`, nullable. `puget-sound` gets `(wash.)`.
  - `record OpenLibraryProperties(URI baseUrl, long minDelayMs, int maxAttempts)`, bound to `curiosity.openlibrary`, defaults `https://openlibrary.org`, `1000`, `3`.
  - `FetchedJson OpenLibraryClient.subject(String subjectKey)`: `/subjects/<key>.json?limit=50`, stored under `subject:<key>`. Results come sorted by edition count. An unknown subject answers with `work_count: 0`, not 404.
  - `FetchedJson OpenLibraryClient.author(String authorId)`: `/search.json?q=author_key:<id>&fields=key,title,author_name,author_key,first_publish_year,edition_count&sort=editions&limit=10`, stored under `author:<id>`.
  - `static String OpenLibraryClient.placeSubject(String label, String suffix)`: lower case, spaces to `_`, for example `place:port_townsend_(wash.)`.
  - `record Book(String workKey, String title, List<String> authors, Integer firstPublishYear, int editions)`; `workKey` is `OL…W`.
  - `List<Book> BookParser.subject(String json)`, `author(String json)`.
  - `List<Book> BookSelector.forTown(List<Book> books, String suffix)`: at most 5. `forPerson(List<Book> books)`: at most 3.
- **Town filter:** drop a title starting with `[`. Drop a work when every author is a public body: the name starts with `United States`, contains `(State)` or the region's suffix (ignoring case), or contains one of the words Dept, Department, Commission, Council, Committee, Board, Bureau, Office.

- [ ] **Step 1: Failing tests.** `placeSubjectFromLabel` (`Port Townsend`, `SeaTac`, and a name with an apostrophe); `requestIsEncoded`; `emptySubjectGivesNoBooks`; `parsesBothResponseShapes`; `workWithoutTitleOrAuthorIsDropped`; `governmentWorksAreDroppedForTowns` (`[Relief of C. J. Baronett.]`; `Tacoma (Wash.)`); `mixedAuthorsAreKept`; `mostEditionsFirstThenKey`; `limitsAreFiveAndThree`.
- [ ] **Step 2: Run them.** Expected: FAIL to compile.
- [ ] **Step 3: Implement,** with an own `HttpFetcher` as in Task 2.
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m3c): Open Library client and book selection`.

### Task 10: The `enrich-books` job and command

**Files:**
- Create: `db/V27__staging_books.sql`; `main/books/StagedBookRepository.java`, `BookTarget.java`, `EnrichBooksJob.java`
- Modify: `main/graph/DropGuard.java` (`BOOK_ITEM_COUNT_DROP = "book_item_count_drop"`), `main/cli/PipelineCommand.java`
- Test: `test/books/StagedBookRepositoryIT.java`, `EnrichBooksJobIT.java`, `PipelineCommandIT`

**Interfaces:**
- Produces:
  - `staging.book (work_key pk, title, authors text[], first_publish_year, source_url, license, source_run_id, updated_at)` and `staging.book_link (qid, work_key references staging.book, relation check in ('about_place', 'written_by'), position, primary key (qid, work_key))`. `source_url` is `https://openlibrary.org/works/<work_key>`.
  - `record BookTarget(String qid, String relation, String label, List<String> ids)`.
  - `List<BookTarget> StagedBookRepository.targets(String regionCode)`: current places of the region with a P982 value, with their P3847 values as `ids`; and topics in `staging.current_topic_link` of the region's places that have P31 = Q5 and a P648 value ending in `A`.
  - `int itemsWithBooks(Collection<String> qids)`; `int replace(Set<String> targetQids, Map<BookTarget, List<Book>> books, long runId)`: one transaction. It replaces the links of the given targets, removes links of items that are no longer current, and deletes books without a link.
  - `EnrichResult EnrichBooksJob.run(String regionCode, boolean acceptDrop)`, `JOB_NAME = "enrich-books"`, and the command, by the pattern of Task 6. A region without a suffix is a bad argument.
- An `UpstreamException` fails the run, as in `enrich`. A place with a P3847 value uses that key instead of its name. A person with several author IDs gets the combined list, without duplicates.

- [ ] **Step 1: Failing tests.** `townAndPersonTargets`; `organizationWithAnAuthorIdIsNotATarget`; `ownSubjectIdBeatsTheName`; `stagesBooksInOrder`; `unchangedRerunStoresAndChangesNothing`; `personSharedByTwoRegionsKeepsBooks`; `upstreamFailureLeavesStagingUntouched`; `regionWithoutSuffixRecordsNoRun`; the three guard cases of Task 6; the command tests of Task 6 for `enrich-books`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m3c): enrich-books job and command`.

### Task 11: Curated books

**Files:**
- Create: `db/V28__curated_books.sql`, `main/graph/BookLayerBuilder.java`
- Modify: `main/graph/GraphBuilder.java`, `ReasonStats.java` (`placesWithBooks`, `topicsWithBooks`), `QualityChecks.java`, `test/graph/StagingFixtures.java`
- Test: `test/graph/BookLayerBuilderIT.java`, `HookBuilderIT`, `QualityChecksTest`

**Interfaces:**
- Produces: `curated.book` and `curated.book_link` with the staging columns that readers need (no run or update columns), and `BookLayerBuilder` with `clear()` and `rebuild()`.

- [ ] **Step 1: Failing tests.** `copiesBooksOfCuratedItems`; `bookWithoutACuratedItemIsLeftOut`; `placeNamedAfterAnAuthorHasNoBooks` (the school links to the person, only the person has books); `booksNeverBecomeAHook`; `rebuildReplacesTheLayer`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m3c): curated books`.

### Task 12: Live run of part B

- [ ] **Step 1: Dylan runs** `enrich-books` twice, then `build-graph`. Expected: SUCCEEDED; about 60 towns and 60 people with books. The second run may store a few raw rows, because edition counts move.
- [ ] **Step 2: Dylan reads the lists** of Seattle, Tacoma, Olympia, Langston Hughes and one small town, and says whether the town filter needs another rule.
- [ ] **Step 3: Commit** `docs(m3c): books in the README, with live results`.

---

## Part C: History hooks

### Task 13: Sentences and candidate places

**Files:**
- Create: `main/story/SentenceSplitter.java`, `StoryProperties.java`, `StoryTarget.java`, `StoryTargets.java`
- Modify: `application.yml`
- Test: `test/story/SentenceSplitterTest.java`, `StoryTargetsIT.java`

**Interfaces:**
- Produces:
  - `static List<String> SentenceSplitter.split(String text)`: each result is an exact substring of the text, trimmed.
  - `record StoryProperties(List<String> notADestination, int maxAttempts, String approvedPicker)`, bound to `curiosity.stories`. Defaults: the list below, `2`, and an empty string.
  - `record StoryTarget(String qid, String label, String description, long revisionId, String sourceUrl, List<String> sentences)` with `String inputSha256()` over label, description and sentences.
  - `List<StoryTarget> StoryTargets.all()`: current places with a staged summary and no type on the list, ordered by QID.
- First list, from types that at least 9 of these places have: `Q14350` radio station, `Q43229` organization, `Q163740` nonprofit organization, `Q192611` electoral unit, `Q104146934` state-level electoral district, `Q7972581` state legislative district, `Q398141` and `Q15726209` school district, `Q180958` faculty.

- [ ] **Step 1: Failing tests.** `abbreviationsDoNotEndASentence` (`St. Mark's`, `A.M.A.`, `U.S. Army`, `Mt. Rainier`, `J. D. Howard`, `No. 1`); `sentenceEndingInAnAbbreviationStillEnds` (`… in the U.S. The park …`); `quotesAndBracketsStayWithTheirSentence`; `everySentenceIsInTheText`; `emptyTextGivesNothing`; `typesOnTheListAreLeftOut`; `retiredPlacesAreLeftOut`.
- [ ] **Step 2: Run them.** Expected: FAIL to compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** List the types with fewer than 9 places, with their names, and add the ones nobody can visit. **Dylan reviews the whole list.**
- [ ] **Step 5: Run** `./gradlew build`, then read the split of 50 random live summaries. Expected: green, and no broken sentence.
- [ ] **Step 6: Commit** `feat(m3c): sentences and places for history hooks`.

### Task 14: Label, compare, decide

Throwaway scripts in `.story-comparison/`, which is git-ignored. Nothing here is product code.

**Files:**
- Create: `docs/m3c/story-labels.csv` (`qid,revision_id,set,destination,good_sentences`), `docs/adr/0007-story-picker-model.md`
- Modify: `.gitignore`

- [ ] **Step 1:** Export `StoryTargets.all()` to `.story-comparison/targets.json` with a throwaway class in the test source set, not committed. Every later step reads its numbered sentences and never splits a summary again: a label is a sentence number, so another splitter would shift them. Draw 200 with a fixed seed. Mark 60 as `tune` and 140 as `test`.
- [ ] **Step 2:** Build a local HTML page that shows one place at a time with its numbered sentences and saves the CSV. It shows no model answer and no rule score.
- [ ] **Step 3: Dylan labels all 200.** Commit the CSV before any model runs. *(Done, then replaced on Dylan's request by the labels of three AI readers: spec §5, step 2.)*
- [ ] **Step 4:** Score the keyword rule (spec appendix) and the local candidates on `tune` first. Improve the instructions using `tune` only.
- [ ] **Step 5: Ask Dylan before any paid call,** with the exact number of calls and a cost from a token count. The spec's estimate for the comparison is under $3.
- [ ] **Step 6:** Freeze the instructions as prompt version 1. Run every candidate once on `test`. Report, per candidate, the picks, precision, share of story places found, cost and time, with the raw counts beside each percentage.
- [ ] **Step 7:** Apply the bar: precision at least 80%, found at least 50%. The cheapest that clears it wins, local before hosted.
- [ ] **Step 8:** Write ADR 0007 with the result, and **ask Dylan to accept it. If nothing clears the bar, stop:** skip Tasks 15–17, do Task 18 without hooks, and bring Dylan the numbers.
- [ ] **Step 9: Commit** `docs(m3c): choose the story picker`.

### Task 15: The `pick-stories` job

**Files:**
- Create: `db/V29__stories.sql`; `main/raw/RawStoryRepository.java`; `main/story/StoryPicker.java`, `StoryAnswer.java`, `AnswerCheck.java`, `StoryHook.java`, `StagedStoryRepository.java`, `PickStoriesJob.java`
- Modify: `main/graph/DropGuard.java` (`STORY_HOOK_COUNT_DROP = "story_hook_count_drop"`), `main/staging/RejectionSource.java` (`STORY = "story"`), `main/cli/PipelineCommand.java`
- Test: `test/story/FakePicker.java`, `AnswerCheckTest.java`, `PickStoriesJobIT.java`, `PipelineCommandIT`

**Interfaces:**
- Produces:
  - `raw.story_answer` and `staging.story_hook` as §7.
  - `interface StoryPicker { String model(); int promptVersion(); String ask(StoryTarget target) throws NoAnswerException; }`. `ask` returns the reply as received. `NoAnswerException` means no reply came: timeout, lost connection, overload.
  - `sealed interface StoryAnswer`: `Hook(int sentenceNo)`, `None()`, `Rejected(String reason)`.
  - `static StoryAnswer AnswerCheck.check(String reply, int sentenceCount)`. Sentence numbers start at 1. `destination: false` is `None`, whatever the sentence says.
  - `EnrichResult PickStoriesJob.run(boolean acceptDrop)`, `JOB_NAME = "pick-stories"`, and the command `pick-stories [--accept-drop]`. The job is global, like `enrich`.
- **Flow:** ask only for targets with no stored answer for the same input hash, model and prompt version. Store every reply at once, valid or not, so a crash loses nothing. A reply that is not valid JSON is stored as a JSON string. `NoAnswerException` after `maxAttempts` counts as skipped. More than 25% skipped fails the run, as in Task 6. Then derive all hooks from stored answers, run the guard, and write staging.

- [ ] **Step 1: Failing tests.** `AnswerCheckTest`: valid, null sentence, not a destination, 0, one past the end, not JSON, a missing field. Job: `hookIsTheExactSentence`; `unchangedRerunAsksNothing`; `changedSummaryIsAskedAgain`; `newPromptVersionIsAskedAgain`; `outOfRangeAnswerIsStoredRejectedAndNotAskedAgain`; `noAnswerIsSkippedAndAskedNextTime`; `crashKeepsTheAnswersSoFar`; `placeThatLeftTheListLosesItsHook`; the guard cases; the command tests.
- [ ] **Step 2: Run them.** Expected: FAIL to compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m3c): pick-stories job and command`.

### Task 16: The winning picker

**Files:**
- Create: `main/story/<Winner>StoryPicker.java`, the instructions in `pipeline/src/main/resources/story/prompt-v1.txt`
- Test: `test/story/<Winner>StoryPickerTest.java`, against a local fake HTTP server

**Interfaces:**
- Consumes: `StoryPicker`. The instructions are exactly those frozen in Task 14.
- **If a local model won:** `POST {ollama-url}/api/chat` with `stream: false`, temperature 0, a fixed seed, and the answer's JSON schema in `format`. A trial on this machine accepted a schema with a nullable integer. Use the JDK's `HttpClient`, with no new dependency and no politeness delay. A missing model fails the run with a message that names `ollama pull <model>`.
- **If a hosted model won:** Anthropic's official Java SDK, after Dylan approves the dependency. Read its current documentation first. Use structured output, and the batch API if the full run is large. The credential comes from the environment and is never logged. Check the stop reason before reading the answer. A refusal is a stored answer, not a missing one.

- [ ] **Step 1: Failing tests.** `sendsTheSentencesNumberedFromOne`; `asksForTheFixedAnswerFormat`; `returnsTheReplyAsReceived`; `timeoutIsNoAnswer`; `overloadIsNoAnswer`; `missingModelOrCredentialNamesTheFix`.
- [ ] **Step 2: Run them.** Expected: FAIL to compile.
- [ ] **Step 3: Implement,** for the winner only.
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m3c): story picker`.

### Task 17: Curated history hooks and approval

**Files:**
- Create: `db/V30__curated_stories.sql`, `main/graph/StoryLayerBuilder.java`
- Modify: `main/graph/GraphBuilder.java`, `HookBuilder.java`, `ReasonStats.java`, `QualityChecks.java`, `test/graph/StagingFixtures.java`
- Test: `test/graph/StoryLayerBuilderIT.java`, `HookBuilderIT`, `QualityChecksTest`

**Interfaces:**
- Consumes: `StoryProperties.approvedPicker()`, written as `<model>/<prompt version>`.
- Produces:
  - `curated.story_hook (qid pk, sentence, source_url, revision_id, license)`. A hook is copied only if its model and prompt version equal the approved picker, and its sentence is still part of the summary in `curated.item_summary`.
  - The full order of §6 in `HookBuilder`: known artist, history, any moment, nothing.
  - `ReasonStats` gains `historyHooks`, `unapprovedStories` and `staleStories`, shown in `reasons_coverage`.

- [ ] **Step 1: Failing tests.** `approvedHooksAreCopied`; `nothingIsCopiedWhenNoPickerIsApproved`; `hooksOfAnotherPromptVersionStayOut`; `hookWhoseSentenceIsGoneIsLeftOut`; `newRevisionWithTheSameSentenceIsKept`; `historyBeatsAnUnknownArtist`; `knownArtistBeatsHistory`; `unapprovedAndStaleAreCounted`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m3c): curated history hooks`.

### Task 18: Live run of part C, docs and review

- [ ] **Step 1: Dylan runs** `pick-stories` (after approving the cost, if any), then `pick-stories` again. Expected: SUCCEEDED; the second run asks nothing.
- [ ] **Step 2: Dylan reads 50 random hooks** from staging. At 40 good or more, set `curiosity.stories.approved-picker` and commit it. Below that, leave it empty and decide together.
- [ ] **Step 3: Dylan runs** `build-graph`. Check `reasons_coverage`, and read 20 random main hooks of all kinds.
- [ ] **Step 4:** README: all three commands, the settings, how to approve a picker, licenses and attribution, known limitations. Roadmap: M3c's new content and status. Spec status line. ADR status lines.
- [ ] **Step 5: Commit** `docs(m3c): README, roadmap and live results`.
- [ ] **Step 6:** Review the whole branch with a fresh reviewer, fix findings one commit per group, then ask Dylan before merging to `main` and before pushing.
