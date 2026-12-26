# M4 Part A — Suggestions, Name Check and Music Hooks: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The pipeline decides which places may be suggested, which OpenStreetMap matches are trusted, and which music hooks are worth showing, so that the API of part B only reads the answers.

**Architecture:** `build-graph` gets a new step that applies five rules and fills `curated.suggestion`, and its hook step gets new rules. `enrich-osm` gets a name check that marks each main link as trusted, rejected or to review. The rules are pure classes without I/O. Word lists and exceptions are configuration, and a person's decisions are a file in the repository.

**Tech Stack:** As M3c. No new dependency.

**Spec:** `docs/superpowers/specs/2026-12-24-m4-api-design.md`, sections 1, 4, 7 and 8 (part 1), and the appendix. Section numbers (§N) refer to it. Evidence: `docs/m4/osm-name-check.md`. Also binding: ADR 0002, 0003, 0004.

Parts B (the API) and C (written hooks) get plans of their own.

Paths below abbreviate `pipeline/src/main/java/com/curiosityengine/pipeline/` as `main/…`, the same under `src/test` as `test/…`, `pipeline/src/main/resources/` as `res/…`, and `res/db/migration/` as `db/…`. New classes are package-private unless another package needs them.

## Global Constraints

- **Dependencies:** none new.
- **In doubt, hide.** A wrong address is worse than a missing one (Dylan). No signal shows visit information by itself.
- **OSM boundary (ADR 0004):** nothing computed from OpenStreetMap leaves the `osm_*` tables and `ops.osm_finding`. `curated.suggestion` and `curated.place_hook` never read an `osm_*` table. The other direction is allowed.
- **Run log:** no OpenStreetMap text in `ops.pipeline_runs`; steps that handle features use `withoutQuoting`.
- **Counts:** the spec's numbers come from the live database of 2026-12-24. They are checks for the live run, never test values.
- **Tests:** never weaken one. Where a test pins behavior that §8 replaces, the task names it.
- **Live database:** read-only for everyone but Dylan, who starts the live runs. No real contact address in code, tests, docs or logs.
- **Commits:** one per task on branch `m4-pipeline`, created from `m4-api`, each ending with the `Co-Authored-By` line. Never push without asking Dylan.
- **Build:** `./gradlew build` is green at the end of every task. Docker must be running.

## Review Focus

1. **Names without Latin letters.** Normalizing "宇和島屋" leaves nothing, and two empty names must not count as equal. Task 4: `namesWithoutLatinLettersNeverFit`.
2. **A decision whose feature was renamed.** A shop confirmed today can be another shop next month. Task 5: `decisionIsVoidWhenTheNameChanged`. Task 6: `voidDecisionGoesToReviewEvenIfNamesFit`.
3. **A build before the next `enrich-osm`.** Existing links have no check result yet. They must read as hidden, not as trusted or as an error. Task 7: `linkWithoutACheckIsHidden`.
4. **A first sentence with "was" inside parentheses,** such as "Fort Casey (it was a base) is a park". Task 1: `verbInParenthesesDoesNotCount`.
5. **A typing error in a list of exceptions.** A wrong ID would silently suggest a private home. Task 1: `malformedIdIsRejected`, `idOnTwoListsIsRejected`.

---

### Task 1: The five rules

Pure code and configuration.

**Files:**
- Create: `main/graph/SuggestionProperties.java`, `main/graph/SuggestionRules.java`
- Modify: `res/application.yml`
- Test: `test/graph/SuggestionPropertiesTest.java`, `test/graph/SuggestionRulesTest.java`

**Interfaces:**
- Produces:
  - `public record SuggestionProperties(List<String> schoolTypes, Map<String, String> openSchools, Map<String, String> stillThere, Map<String, String> never)`, bound to `curiosity.suggestions`. The maps go from QID to reason. It throws `IllegalArgumentException` naming the setting for: no school types, an ID that is not `Q[1-9][0-9]*`, a blank reason, an ID in `never` and in another map. Missing maps are empty.
  - `@Component class SuggestionRules` with
    - `enum DroppedBy { NOTHING_TO_SHOW, SCHOOL, GONE, CLOSED, EXCEPTION }`, in the order the rules are checked, with `String dbValue()` in lower case;
    - `record Candidate(String qid, List<String> types, String summary, boolean hasImage, boolean hasMoment, boolean hasEnd)`, where `summary` may be null;
    - `Optional<DroppedBy> droppedBy(Candidate place)`: the first rule that drops it;
    - `static boolean readsAsGone(String summary)`.

**Values for `application.yml`:** school types, each with its name as a comment: Q9826 high school, Q3914 school, Q9842 primary school, Q149566 middle school, Q1244442 school building, Q423208 private school, Q428602 university-preparatory school, Q1138671 Catholic school, Q22713629 girls' school, Q6190035 Jewish day school, Q1308121 one-room school, Q14551995 Waldorf school, Q269770 boarding school. `open-schools`: the five of §7. `still-there`: Q261208 Fort Casey, Q7587814 St. Edward Seminary, Q7749676 Majestic Bay Theaters. `never`: all 35 of the appendix. A reason starts with the place's name.

**`readsAsGone`,** the rule that was measured:
1. Remove `\([^()]*\)` three times, for nested parentheses. Replace runs of white space with one space. Keep the first 600 characters.
2. Find the first match of `\b(is|are|was|were)\b(?: (?:also|once|originally|formerly|first))? (\w+)`.
3. Gone if the verb is `was` or `were` and the word is one of `a an the one two part`.

- [ ] **Step 1: Failing tests.**
  - Rules: `summaryAndPictureIsEnough`; `musicMomentAloneIsEnough`; `summaryWithoutPictureIsNot`; `schoolIsDropped`; `schoolOpenToEveryoneStays`; `closingDateDrops`; `exceptionDrops`; `firstRuleIsReported` (a school that is gone reports `SCHOOL`); `placeThatStillStandsStays`.
  - `readsAsGone`: true for "Tin Table was a restaurant in Seattle." and "The Kingdome (officially X) was a multi-purpose stadium."; false for "It is a former hotel.", "The Burton Masonic Hall was built in 1894.", null and "". `verbInParenthesesDoesNotCount`.
  - Properties: `malformedIdIsRejected`; `blankReasonIsRejected`; `idOnTwoListsIsRejected`; `shippedConfigurationBinds` (13 types, 5, 3 and 35 entries).
- [ ] **Step 2: Run them.** Expected: FAIL to compile.
- [ ] **Step 3: Implement.** Register the properties the way `GraphProperties` is.
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m4): rules for which places may be suggested`.

### Task 2: `curated.suggestion`

**Files:**
- Create: `db/V31__suggestions.sql`, `main/graph/SuggestionBuilder.java`, `main/graph/SuggestionStats.java`, `main/graph/Baseline.java`
- Modify: `main/graph/GraphBuilder.java`, `GraphStats.java`, `BuildGraphJob.java`, `QualityChecks.java`; `test/graph/StagingFixtures.java`
- Test: `test/graph/SuggestionBuilderIT.java`, `QualityChecksTest`, `BuildGraphJobTest`, `BuildGraphJobIT`, `OsmLicenseBoundaryIT`

**Interfaces:**
- Consumes: Task 1.
- Produces:
  - Table `curated.suggestion (qid text primary key references curated.item (qid))`.
  - `@Component class SuggestionBuilder` with `void clear()` and `SuggestionStats rebuild()`. It opens no transaction. Candidates are the curated places, with `instance_of` from `staging.place` and the rest from `curated`.
  - `record SuggestionStats(int suggested, SortedMap<SuggestionRules.DroppedBy, Integer> dropped)`, a new last component `suggestions` of `GraphStats`. Every rule has an entry, also with 0.
  - `record Baseline(int places, int suggestions)`, read before the rebuild. `QualityChecks.run(GraphStats stats, Baseline baseline, boolean acceptDrop, Long latestIngestRunId)`.
  - Blocking check `suggestion_count_drop`: `static QualityCheckResult suggestionCountDrop(int baseline, int current, boolean acceptDrop)`, the same 80% arithmetic and detail text as `placeCountDrop`. Move that arithmetic to one private method instead of copying it.
  - Informational check `suggestion_coverage`, detail `suggested=1748; left out: nothing_to_show=6222 school=118 gone=131 closed=2 exception=32`. Both checks come last in `run`, in this order.

**Order in `GraphBuilder.rebuild`:** clear it with the hooks, before the items. Fill it after the music and story layers and before the hooks, which need it from Task 3 on.

- [ ] **Step 1: Failing tests.**
  - `SuggestionBuilderIT`: `onlyPlacesThatPassAreSuggested` (one place per rule and one that passes; compare table and stats); `topicIsNeverSuggested`; `retiredPlaceIsNeverSuggested`.
  - `QualityChecksTest`: `suggestionDropAtExactly80PercentPasses`, `suggestionDropBelow80PercentBlocks`, `firstBuildWithSuggestionsPasses`, `acceptDropLetsSuggestionsPass`.
  - `BuildGraphJobIT`: `buildThatLosesSuggestionsIsNotPromoted`: the old rows of `curated.suggestion` are still there afterwards, and the run says `blocked by: suggestion_count_drop`.
  - `OsmLicenseBoundaryIT` demands rows in every table outside `osm_*`. Its place Q9102 has a closing date, so it cannot be suggested. Add a third place with summary, picture and artist moment but no closing date. Change nothing else there.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** Insert with `unnest`, as `OsmFindingRepository` does. Add `curated.suggestion` to `StagingFixtures.clearAll` before `curated.item`.
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m4): build-graph writes the places worth suggesting`.

### Task 3: Music hooks that name someone known

**Files:**
- Create: `db/V32__topic_sitelinks.sql`
- Modify: `main/staging/StagedTopic.java`, `WikidataTopicParser.java`, `StagedTopicRepository.java`; `main/graph/HookBuilder.java`, `GraphProperties.java`; `res/application.yml`; `test/graph/StagingFixtures.java`
- Test: `WikidataTopicParserTest`, `StagedTopicRepositoryIT`, `HookBuilderIT`, `GraphPropertiesTest`

**Interfaces:**
- Consumes: `curated.suggestion` (Task 2).
- Produces:
  - `staging.topic.sitelinks int not null default 0 check (sitelinks >= 0)`. The migration fills it from each topic's latest row in `raw.wikidata_entity`, latest as `RawEntityRepository.latestPayloads` defines it. An item without pages has the array `[]` in place of an object, and counts 0.
  - `StagedTopic` gains a last component `int sitelinks`. `upsert` writes it and counts it as a data column.
  - `GraphProperties` gains `List<String> studioTypes` (`curiosity.graph.studio-types`): Q746369 recording studio, Q14350 radio station. Empty if not set.

**The rule** (§8, part 1). A place gets a music hook if it is in `curated.suggestion` and has a release or session whose artist is in the graph with a `wikipedia_en_title`. Among several, most sitelinks wins, then `position`. Its text:

| `happened_on` | Place has a studio type | Kind | Text |
|---|---|---|---|
| set | no | session | `Nirvana played here on 4 October 1992.` |
| set | no | release, all of it recorded here | `Nirvana played here on 31 October 1991. You can still hear that show on “Live at the Paramount”.` |
| set | no | release, partly recorded here | the moment's own text |
| set | yes | any | the moment's own text |
| null | any | any | the moment's own text |

The name is the artist's label in the graph, not `artist_name`: a joint credit can name people by last name only ("Parker / Schlippenbach / Lytton"). `source_url` and `license` stay the moment's. History hooks keep their place behind music and also need the place to be in `curated.suggestion`.

- [ ] **Step 1: Failing tests.**
  - Parser: `countsSitelinks`, `itemWithoutPagesHasNone` (payload with `"sitelinks":[]`). Repository: `changedSitelinksIsAChange`.
  - `HookBuilderIT`, new: `bestKnownArtistWins`; `artistWithoutAnArticleGivesNoHook`; `eventIsNeverAHook`; `placeThatIsNotSuggestedHasNoHook` (it has a closing date); `exactDaySaysPlayed`; `liveAlbumIsNamed`; `studioKeepsRecorded`; `withoutAnExactDayTheTextStays`.
  - `HookBuilderIT`, changed because §8 replaces the behavior: `hookFallsBackToTheFirstMoment` becomes `artistWithoutAnArticleGivesNoHook`. In the others, artists get a Wikipedia title and history places a picture, so that they still test the order. Their other assertions stay.
  - `OsmLicenseBoundaryIT`: the artist Q9103 gets a Wikipedia title, so that `place_hook` still has a row to compare.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** Build the date with `to_char(happened_on, 'FMDD FMMonth YYYY')`, which is always English. `StagingFixtures.moment` gets a variant with a day.
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m4): music hooks name an artist people know`.

### Task 4: Do two names fit?

Pure code and configuration.

**Files:**
- Create: `main/osm/NameCheck.java`
- Modify: `main/osm/OsmTagFields.java`, `OsmProperties.java`; `main/region/Region.java`, `RegionProperties.java`, `RegionCatalog.java`; `res/application.yml`
- Test: `test/osm/NameCheckTest.java`, `OsmTagFieldsTest`, `OsmPropertiesTest`, the region tests

**Interfaces:**
- Produces:
  - `@Component class NameCheck` with `boolean fits(Collection<String> ours, Collection<String> theirs, Set<String> regionWords)`: true if any pair fits.
  - `static List<String> OsmTagFields.currentNames(Map<String, String> tags)`: the values of `name`, `alt_name`, `official_name`, `short_name`, `loc_name`, `name:en`, `alt_name_1`, `name_1`, `bridge:name`, `official_name:en`, `alt_name:en`. `static List<String> oldNames(Map<String, String> tags)`: `old_name`, `old_name:en`, `was:name`, `former_name`, `disused:name`. Values are split at `;`, stripped, and blank ones left out.
  - `boolean OsmTagFields.hasVisitInfo()`: a website, wheelchair access or a street. Opening hours alone do not count.
  - `OsmProperties` gains `Set<String> genericNameWords` (`curiosity.osm.generic-name-words`), `Region` gains `Set<String> commonNameWords` (`curiosity.regions.<code>.common-name-words`). Both are empty if not set.

**When a pair fits,** the rule that was measured:
1. *Words:* lower case; NFKD without combining marks; delete `’ ' `` ` `` .`; split at everything but `a-z0-9`; replace saint→st, mount→mt, theatre→theater, centre→center; drop `the and for of at in on a an no by to de la llc inc`.
2. A name without words fits nothing.
3. The pair fits if the words, joined with or without spaces, are equal.
4. *Telling words* are those that are neither generic nor common in the region, and have at least 3 characters or are a number. The pair fits if both names have some and all of one are among the other's.

**Values.** `common-name-words` for `puget-sound`: seattle tacoma washington bellevue everett olympia kirkland redmond bremerton renton puget sound king county pierce snohomish kitsap thurston.

`generic-name-words`: park parks school schools high middle elementary junior senior hotel inn motel church cathedral chapel temple library branch museum gallery theatre theater cinema cinemas cafe restaurant bar grill tavern pub bakery coffee pizza house home mansion residence building tower towers block hall center centre plaza square station fire engine police hospital medical clinic college university campus academy institute airport airfield field seaplane base lake creek river bay island beach point trail trailhead mountain forest state national county city town village wildlife area natural preserve reserve recreation cemetery memorial bridge ferry terminal marina port harbor garden gardens community district neighborhood market shop store company club public north south east west northeast northwest southeast southwest new old historic lighthouse light street avenue way road first second third st ave art arts apartments condominiums office offices.

- [ ] **Step 1: Failing tests.** `sameNameFits` ("St. Mark's" and "Saint Marks"); `accentsDoNotMatter`; `genericWordAloneDoesNotFit` ("Volunteer Park", "Cowen Park"); `regionWordAloneDoesNotFit` ("Seattle Center", "Seattle Tower"); `shorterNameInsideTheLongerFits` ("Pratt Fine Arts Center", "Pratt"); `someSharedWordsDoNotFit` ("Snoqualmie Falls Hydroelectric Plant", "Snoqualmie Falls Power Plant #2"); `differentNumbersDoNotFit` ("Fire Station No. 18", "Fire Station No. 25"); `namesWithoutLatinLettersNeverFit`; `anyPairIsEnough`. Tags: `currentNamesSplitAtSemicolons`, `oldNameIsNotACurrentName`, `openingHoursAloneAreNoVisitInfo`.
- [ ] **Step 2: Run them.** Expected: FAIL to compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m4): compare names by the words that tell`.

### Task 5: A person's decisions

**Files:**
- Create: `res/osm/name-review.tsv` from `docs/m4/osm-name-review.csv`, which is deleted; `main/osm/NameReview.java`
- Modify: `main/osm/OsmProperties.java`, `docs/m4/osm-name-check.md`, `docs/superpowers/specs/2026-12-24-m4-api-design.md` (the new path)
- Test: `test/osm/NameReviewTest.java`, `NameCheckTest`

**Interfaces:**
- Produces:
  - `@Component class NameReview`, which reads the file once at start. `Optional<Decision> decision(LinkKey key)`, `record Decision(String osmName, boolean show)`, and `boolean Decision.isAbout(String currentName)`, where null and "" are equal.
  - Setting `curiosity.osm.name-review`, a Spring `Resource`, default `classpath:osm/name-review.tsv`.
- **Format:** UTF-8, a header line, tab-separated, no quoting, the CSV's nine columns in their order. Tabs need no quoting, so no CSV library is needed. Convert it with a script and compare all 111 rows field by field.
- A bad line stops the program with its line number: not nine fields, a malformed QID or feature ID, a decision other than `show` or `hide`, no reason, a pair that appears twice.

- [ ] **Step 1: Failing tests.** `readsAnswers`; `decisionIsVoidWhenTheNameChanged`; `unnamedFeatureCanBeDecided`; one test per kind of bad line; `shippedFileIsValid` (111 decisions, 74 show). In `NameCheckTest`, `judgedPairsNeverFitByThemselves`: no row fits by its two names, except the three whose `why_doubtful` is `names fit, but a person said no`.
- [ ] **Step 2: Run them.** Expected: FAIL to compile.
- [ ] **Step 3: Implement.** `osm-name-check.md` says that the file is under the ODbL and where it is.
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m4): read the reviewed OpenStreetMap matches`.

### Task 6: `enrich-osm` checks the names

**Files:**
- Create: `db/V33__osm_visit_check.sql`, `main/osm/VisitCheck.java`, `main/osm/VisitChecker.java`
- Modify: `main/osm/OsmLink.java`, `FindingKind.java`, `StagedOsmRepository.java`, `EnrichOsmJob.java`
- Test: `test/osm/VisitCheckerTest.java`, `StagedOsmRepositoryIT`, `OsmFindingRepositoryIT`, `EnrichOsmJobIT`

**Interfaces:**
- Consumes: Tasks 4 and 5.
- Produces:
  - `enum VisitCheck { NAMES_FIT, CONFIRMED, TO_REVIEW, REJECTED }` with `dbValue()` in lower case.
  - `staging.osm_link.visit_check text`, one of these four or null, and null unless `is_main`. `ops.osm_finding` accepts the kind `name_mismatch`.
  - In the same migration, for Task 7: `curated.osm_link.show_visit boolean not null default false`, false unless `is_main`.
  - `OsmLink` gains a last component `VisitCheck visitCheck` and `OsmLink withVisitCheck(VisitCheck)`. `OsmLinker` passes null. `FindingKind.NAME_MISMATCH` comes last.
  - `@Component class VisitChecker` with `LinkResult check(LinkResult linked, Map<String, OsmFeature> features, Map<String, List<String>> ourNames, Set<String> regionWords)`. The findings stay sorted by key and kind.
  - `Map<String, List<String>> StagedOsmRepository.placeNames(String regionCode)`: label, and Wikipedia title without a last part in parentheses.

**The check,** for each main link whose feature has visit info, first match wins:

| Case | Result |
|---|---|
| A decision for this pair, about the name the feature has now | `CONFIRMED` or `REJECTED` |
| A decision for this pair, about another name | `TO_REVIEW` |
| `NameCheck.fits(ourNames, currentNames)` | `NAMES_FIT` |
| Anything else, also a feature without a name | `TO_REVIEW` |

`TO_REVIEW` adds a finding with what a person needs: `ours "Capitol Cider", OpenStreetMap "a stir"; named by both; 1 m apart; the old name fits`. Say `named by Wikidata only` or `named by OpenStreetMap only`, `distance unknown`, `no name`. Leave out the last part if no old name fits. For a void decision add `; decided before for "<name>"`.

**In the job:** after `linker.link`, inside `withoutQuoting("checking names", …)`, before the findings are stored. Log the count per result. The drop guard keeps counting shown links, because the check hides visit info and not the link.

- [ ] **Step 1: Failing tests.** Checker: one per row of the table; `voidDecisionGoesToReviewEvenIfNamesFit`; `oldNameAloneGoesToReview`; `agreementNeverShowsByItself` (both sides, 0 m, other name); `linkThatIsNotMainIsNotChecked`; `featureWithoutVisitInfoIsNotChecked`; `findingTellsBothSignals` (exact text). Repository: `writesTheCheck`, `changedCheckIsAChange`, `placeNamesDropTheParentheses`. Job: `nameMismatchIsAFindingAndHidden`; `failureWhileCheckingNamesDoesNotQuoteAFeature`.
- [ ] **Step 2: Run them.** Expected: FAIL to compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m4): enrich-osm trusts a match only if the names fit or a person says so`.

### Task 7: `build-graph` marks what may be shown

**Files:**
- Modify: `main/graph/OsmLayerBuilder.java`
- Test: `OsmLayerBuilderIT`, `OsmLicenseBoundaryIT` (must pass unchanged since Task 3)

**Interfaces:**
- Consumes: `staging.osm_link.visit_check` (Task 6), `SuggestionProperties.never()` (Task 1).
- Produces: `curated.osm_link.show_visit`: true if `visit_check` is `names_fit` or `confirmed` and the place is not in `never`. This is the one column part B reads. `OsmStats.placesWithVisitInfo` counts the links with `show_visit`.

- [ ] **Step 1: Failing tests.** `namesThatFitAreShown`; `confirmedIsShown`; `toReviewAndRejectedAreHidden`; `linkWithoutACheckIsHidden`; `placeOnTheNeverListIsHidden`; `hiddenVisitInfoIsNotCounted`. Tests that count visit info today set `visit_check` in their fixture.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** The link itself stays in the table, because its outline is still useful.
- [ ] **Step 4: Run** `./gradlew build`. Expected: green.
- [ ] **Step 5: Commit** `feat(m4): show visit information only for trusted matches`.

### Task 8: Documentation and the live run

**Files:**
- Create: `docs/adr/0009-pipeline-decides-what-is-shown.md`
- Modify: `README.md`, `docs/m4/osm-name-check.md`

- [ ] **Step 1: ADR 0009.** Context, decision, and the options with trade-offs: rules in the pipeline or in the API; a name check alone, combined signals, or a person's review; exceptions as configuration, as a table, or by a language model. State the consequence that a new region needs its own lists.
- [ ] **Step 2: README.** The new table and checks; `--accept-drop` now covers both counts; the setting names; how to review: the query below, then a line in `name-review.tsv`, then `enrich-osm` and `build-graph`. Topic count 458 → 536, and the roadmap row.

  ```sql
  select f.qid, f.feature_id, f.detail
  from ops.osm_finding f
  left join staging.osm_link l on l.qid = f.qid and l.feature_id = f.feature_id
  where f.kind = 'name_mismatch' and f.run_id = (select max(run_id) from ops.osm_finding)
  order by cardinality(l.found_by) desc nulls last, l.distance_m nulls last, f.qid;
  ```

- [ ] **Step 3: Run** `./gradlew build`, commit `docs(m4): how suggestions and the name check work`.
- [ ] **Step 4: Dylan runs** `enrich-osm --region=puget-sound`, then `build-graph`. The first may download a newer extract, so small differences are normal. Read-only checks afterwards:

  | Check | Expected |
  |---|---|
  | `suggestion_coverage` | `suggested=1719; left out: nothing_to_show=6222 school=118 gone=131 closed=2 exception=61` |
  | `visit_check` | about 1,302 names fit, 74 confirmed, 37 rejected; the rest to review |
  | Links with `show_visit` | about 1,355 |
  | Music hooks | 34; The Crocodile: "Nirvana played here on 4 October 1992." Benaroya Hall: "Bob Dylan played here on 16 July 2005." Seattle Asian Art Museum: "Evan Parker played here on 14 May 2003." KNDD keeps "recorded here". |
  | Capitol Cider, Raygun Lounge, Bill Gates's house, Sam Hill House | no `show_visit` |

- [ ] **Step 5: Explain every difference** of more than a few places before the pull request. Record the results in `docs/m4/osm-name-check.md` and commit.
