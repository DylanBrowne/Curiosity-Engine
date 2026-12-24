# M3c — Reasons to Go: Music Moments, Books and History Hooks: Design

- Status: Approved by Dylan, 2026-12-23, including the `none-named` license label for Open Library (section 8).
  Four details were corrected the same day while planning, after checking them live. They are marked **(corrected)**.
  One more was corrected during the build, marked **(corrected in Task 3)**: how a release names its artist.
  **Built and live, 2026-12-23:** music moments and books. History hooks are built but not published (section 5, step 7).
- Date: 2026-12-23
- Builds on: `docs/superpowers/specs/2026-12-22-m3-enrichment-design.md` (M3) and
  `docs/superpowers/specs/2026-12-22-m3b-osm-design.md` (M3b)
- Bound by: ADR 0003 (one raw table per source, license per record) and ADR 0004 (OSM data stays in its own layer)
- New ADRs, written with the plan: 0006 (music and book sources, their licenses, and the first link type that does not
  come from Wikidata, which extends ADR 0002) and 0007 (a language model picks history hooks), the second one only
  after the comparison in section 5 has a result.

Items marked **(my call)** are the author's choices, not Dylan's. Dylan can overrule any of them.

## Context and why

The roadmap called M3c "books and music as new content types". Measuring first showed that only 188 of 8,253
places (2.3%) connect directly to either one, and Dylan then said what the app is for (2026-12-23):

> I dont want this to be an archive or general information website, I want this app to expose people to new things
> or give them an idea of what surrounds them that they never knew existed.

The inspirations are Meetup, Luma, open-world game maps, adventure quests, and wanting to visit a place because of a
historic event. History and books both stay in, but people should not spend most of their time reading. The app
should get them outside.

So M3c is not about adding catalogs. It gives as many places as it honestly can **one short reason to go**, and keeps
everything longer one step behind it.

## Goals

1. **Music moments:** at venues and studios, who recorded or performed there and when, from MusicBrainz.
2. **Books:** on the pages of towns and of people, from Open Library.
3. **History hooks:** one sentence, taken word for word from the Wikipedia summary we already store, for places that
   have a story worth the trip.
4. **At most one main hook per place,** kept apart from the longer text, so M4 and M5 can show the hook first.
5. Every record carries its source, link and license. Every job is safe to re-run.
6. A failure in any of these never blocks or damages the core graph.

## Non-goals

- Live events, meetups and social features. They stay outside version 1, as the project design says.
- Quests (themed chains of stops). They build on hooks and come later. Shared artists prepare for them (section 2).
- Playing, storing or linking to audio files.
- The Live Music Archive. It needs matching by venue name. It is a good next step after this milestone.
- HistoryLink. It has 144 of our places by ID, but no API, a no-derivatives license, and a block on AI crawlers. It
  needs their permission first.
- Discogs, radio aporee and the Historical Marker Database. Reasons are in "Sources considered".
- How any of this looks (M5) and API responses (M4).

## Anti-goals

- A page where a hook is generic ("This station opened in 1985").
- A book offered as the reason to visit a school that only shares its author's name.
- Sending someone to a private home, an encampment, or something that is not a place.
- A sentence shown as history that no source ever wrote.

## What the data looks like

Measured on 2026-12-23 with read-only queries on the live database and small samples of the public APIs.

| | Count |
|---|---|
| Places with a MusicBrainz venue ID | 60 (63 IDs) |
| ...that answered / never answered (HTTP 503 on every try) | 53 / 7 |
| ...with any recording, release or event | 52 |
| ...with recordings dated to a single day / at least to the year | 38 / 43 **(corrected)** |
| ...with events but no dated recording | 7 |
| Releases linked as recorded at a venue | 65, at 17 venues |
| Towns and counties with books under their Open Library place subject | 61 of 77 tried |
| Other places with an Open Library subject | 0 of 45 sampled at random |
| Items whose Open Library author ID has at least one work | 64 |
| Places with a Wikipedia summary | 3,434 |

Six facts shape the design:

1. **The IDs we hold point the wrong way for music.** 22 topics have a MusicBrainz artist ID, but they are people like
   Lincoln and Bill Gates. The value is in what MusicBrainz links *to* our venues.
2. **A venue lookup names the artist only when asked** (`inc=artist-credits`). With it, all 108 recordings at The
   Penthouse had one.
3. **Bootlegs are common.** Of three recordings sampled, two appear only on bootleg releases. A venue lookup does not
   say whether a release is official; that takes a lookup per release.
4. **Most book links fail Dylan's test.** 71 places reach an author, 52 of them only because they are named after one.
5. **Few summaries hold a story.** The author judged about 1 in 5 of 40 random ones worth a trip.
6. **A keyword rule is not good enough.** It picked a sentence for 632 places. The author judged 11 of 30 random picks
   good. Both samples are small and are one reader's opinion, so they show scale, not precision.

## Approaches considered

**What M3c should contain** (Dylan picked B, and kept books):

| | Approach | Trade-off |
|---|---|---|
| A | Music moments only | Smallest. About 50 places. |
| **B (chosen)** | **Music moments and history** | Reaches far more places and fits "visit because of a historic event". Picking the real story reliably is the hard part. |
| C | Books and music, as the roadmap said | Most book links give no reason to go. |

**How to pick the history sentence** (Dylan picked 2):

| | Approach | Trade-off |
|---|---|---|
| 1 | Rules only: keywords and dates | Free, repeatable, easy to explain. About two in three picks were poor. |
| **2 (chosen)** | **A language model picks a sentence, or says there is none** | Should judge better and cannot invent text. Adds a tool, and answers can vary, so every answer is stored with its model and prompt version. |
| 3 | Rules, then a person approves each | Best quality. Every new region means more manual work, and it misses what the rules miss. |

**Sources considered:** MusicBrainz and Open Library are used. sophiesfloorboard.blogspot.com is rejected: an mp3 blog
with no license or artist permission shown. Discogs is CC0, but its release file is 10.6 GB, it has no stories, and its
overlap with MusicBrainz is unknown. The Historical Marker Database blocked our reads and only 2 places have its ID.
radio aporee has 42 local field recordings, which are sounds and not music.

## Design

### 1. Commands and order

```
ingest --region=X
  → enrich-music --region=X [--accept-drop]
  → enrich-books --region=X [--accept-drop]
  → enrich [--accept-drop]                      (existing; now also covers artists)
  → enrich-osm --region=X [--accept-drop]       (existing)
  → pick-stories [--accept-drop]
  → build-graph
```

Each is its own job with its own run log, for the reason `enrich-osm` is: one source's outage cannot fail another.
They are built in this order: music, books, stories. Each part is useful alone, and only the last needs a new tool.

**The IDs come from staging.** Two new tables, `staging.place_external_id` and `staging.topic_external_id`, hold the
P1004, P982, P3847 and P648 values, filled by the existing parsers from payloads already in raw. They follow the
pattern of `staging.place_osm_claim`. An existing database therefore needs one `ingest` before the first
`enrich-music`; it refetches nothing that has not changed.

All three keep the existing shape: fetch into append-only raw, parse in memory, run the drop guard at 80%, then write
staging. A failure before the write leaves staging as it was.

### 2. Music moments

**Fetch.** For each current place in the region with a P1004 value, one venue lookup per ID with recording, release
and event relations and artist credits. Then one lookup per linked release, for its status, performers and places. That is about 130
requests today.

- MusicBrainz has no revision number to check, so it is always fetched, and raw keeps a row only when the content
  differs from that key's latest row (the M3b rule, not a unique hash). **(corrected)** Its JSON lists fields in a
  different order on every request, so fields are sorted before comparing.
- MusicBrainz gets its own HTTP settings: a 2,000 ms minimum delay and 5 attempts. **(my call)** Its limit is one
  request per second per address, and going over it blocks every request until the rate drops. It also answers 503
  when the whole service is busy, so refusals happen at any speed. During measurement about half of requests were
  refused, even 3 seconds apart. **(corrected)** Refusals are not independent: they come in stretches of a minute
  or more, each with `Retry-After: 1`. So that header is only a minimum, and the waits between the five attempts
  double from 4 to 32 seconds, a minute in total. The first live runs asked again every 2 seconds: one finished
  with 11 releases skipped, and two gave up at the 25% limit below.
- **A venue that still fails after the retries is skipped, and its latest raw row is used.** This differs from
  `enrich`, where a failed request fails the run, because a busy spell can outlast the retries. **(corrected)** The
  seven venues that never answered while we measured did answer in the first live run. Skips are counted and
  logged by ID. If more than 25% of venues are skipped, the run fails. **(my call)** Seven of 60 is already 12%.

**Turn relations into moments.** Three kinds:

| Kind | From | Reads as |
|---|---|---|
| `release` | a release recorded at the venue whose status is Official | "“A Love Supreme: Live in Seattle” by John Coltrane was recorded here on 2 October 1965." **(corrected in Task 3)** |
| `session` | recordings at the venue, grouped by date and artist | "Ahmad Jamal recorded here on 20 June 1963." |
| `event` | an event held at the venue | the event's own title, with its date |

- **(corrected)** A date can be a range: 466 of 4,912 dated recordings are. A day is shown only when the record names
  one single day. A range inside one year shows the year, and a longer one shows both years.
- **(corrected)** A session or event dated after its venue closed is dropped and logged. MusicBrainz lists one at The
  Penthouse in 1996, though the club closed in 1968.
- **(corrected in Task 3)** MusicBrainz credits classical releases to the composer first. "Tchaikovsky recorded here" is
  false, and McCaw Hall has such a release. So the text says "by", which is true of writers and performers. The artist
  who counts, and is linked, is the first credited one who is also credited on a recording of that release. A moment
  whose artist had died before its date is dropped.
- **(corrected in Task 3)** Links marked as partial, such as "additional", are ignored: 11 of 5,833.
- **(corrected in Task 3)** Many albums were made at several studios: 6 of 8 releases checked. The release record lists
  every place, so such a release reads "was partly recorded here". If it also credits several artists, none is linked,
  because the record does not say who played where.
- A session needs at least a year. Its text never names a release, so a bootleg can prove a date but is never
  mentioned or linked.
- "Recorded here" is used for concerts and studios alike, because it is true of both.
- Cancelled events and dates after the run date are dropped.
- Events are used only for a venue with no release or session. An event has no artist; its title is enough.
- **Joint credits (my call):** the text shows the full credit as MusicBrainz writes it, and the first credited artist is
  the one that counts and is linked.
- **Placeholder artists (my call)** such as "Various Artists" and "[unknown]" are never linked and never become a topic.
  A session credited to one is dropped. A release keeps its title and loses the artist: "“Title” was recorded here."

**Choose at most three per venue, one per artist (my call).** Order: `release`, then `session`, then `event`; then
the artist with more Wikipedia language editions; then the earlier date; then the artist's MusicBrainz ID, or the
event's, so the result is stable.

**Artists become topics.** An artist's MusicBrainz ID is looked up in Wikidata (P434). If exactly one item has it, the
artist enters the graph as a normal topic through the existing topic fetch and parser, with an edge
`recorded_here` from the place. Two venues that share an artist are then connected, which is what a quest needs.
The Wikidata ID stays the only identity. An artist with no item, or with several, is kept as plain text on the
moment, with no node. Only artists of chosen moments are added.

This widens one existing rule. "A topic is curated only while a current place links to it" is written in both
`GraphBuilder.insertTopics` and `EnrichmentTargets`. Both must also accept links from music moments, and should read
them from one shared place. The edge also goes beyond ADR 0002, which allows only links from listed Wikidata
properties. ADR 0006 records that change.

**Closed venues.** MusicBrainz records when a venue ended, and has The Penthouse closing in 1968, which Wikidata
lacks. The end date is stored with its source when every MusicBrainz ID of the place has ended. It is a fact for the
page to show, not a filter: standing where something happened is still a reason to go. Known risk: KEXP moved in 2015,
and one of its IDs is marked ended.

### 3. Books

| Page | Books shown | Found by |
|---|---|---|
| A town or county | up to 5 works | its Open Library place subject |
| A person (topic) | up to 3 works they wrote | Open Library author ID (P648) |

- **Towns:** a place counts as a town or county if it has a MusicBrainz area ID (P982). Only such areas have one, and
  that gives 77. **(my call)** The subject key is built from the name and a suffix in the region's config, for example
  `place:tacoma_(wash.)`. A place with its own P3847 value uses that instead. This is the one name match in the
  milestone. The state suffix makes it exact.
- **(corrected in Task 9)** The works of a subject come from Open Library's search (`place_key`), with only the fields we
  use. Its subject pages list the same works in the same order, but add loan dates that change whenever someone
  borrows a book, so every run would store new raw rows. An author name with a `|` in it is ignored: spammers renamed
  an author record that real works about Port Townsend point to.
- **People:** only topics that are humans (P31 = Q5). This leaves out the Forest Service and its 868 works.
- **Order:** most editions first, then the Open Library key. A work needs an author and a title. **(my call)**
- **(corrected)** For towns, government documents are left out: a title that starts with `[`, or a work whose authors
  are all public bodies. Without this rule, an 1863 Senate document with 110 editions leads Tacoma's list. With it, the
  first five for six sampled towns were ordinary books, with a few exceptions such as a census report.
- **Books never become a hook,** and never appear on a place because it shares an author's name. The school named after
  Lincoln links to Lincoln, and Lincoln's page has his books.
- Requests: about 140 per run, at one per second. Open Library asks clients not to bulk download through the API, and
  this is far from that. More regions would mean switching to its monthly dump.
- Known weakness: subjects are loose. Seattle's list includes *Twilight* and census reports.

### 4. Which places may have a history hook

A summary goes to the picker only if its place passes both rules:

1. The place is current and has a staged English Wikipedia summary.
2. It has no Wikidata type (P31), or at least one that is not on a **not-a-destination list** in config. A place is
   left out only if all its types are listed, because museums, an aquarium and a zoo are also typed as nonprofit
   organizations. The list holds types such as electoral districts, radio and television stations, sports competitions,
   and organizations with no public site. The first list is written by hand from the types these 3,434 places actually
   have, and Dylan reviews it. **(my call)**

The picker can also refuse a place itself, for what types cannot show: a private home, an encampment.

### 5. Picking the sentence

**Input and answer.** Code splits the summary into numbered sentences, and leaves out unfinished text around a line
break. The model gets the place's name, its description and the numbered sentences. It answers with a fixed structure:

```
{ "destination": true | false,       // would you send a visitor here?
  "sentence": 3 | null }             // the number of the best hook, or none
```

**It returns a number, never text,** so it cannot change or invent a sentence. Code checks that the number is in range
and copies the sentence from the summary. `destination: false` or a null sentence means no hook, and that is a normal
answer. An answer that is out of range or malformed, or a refusal, is stored like any other and counted as a rejection
with a reason.

**Instructions, in short:** pick the sentence that would make someone want to stand there. Good: something happened,
a record, a mystery, a surprising past. Bad: when it opened, what company runs it, its population. When unsure,
answer none.

**Choosing the model comes first, and labels made beforehand decide it.**

1. Take 200 summaries at random from those that pass section 4. The sample is fixed and saved.
2. Each one is labeled without seeing any candidate's answer: every sentence number that would make a good hook, or
   none, and whether it is a destination. The files in the repo hold only QIDs, revision numbers and sentence numbers,
   not Wikipedia text.
   - **Changed on 2026-12-23.** Dylan labeled all 200 first (`docs/m3c/story-labels.csv`). The marking shifted partway
     (60% destinations in the first 60, 44% in the rest), and at 34 of 86 places it fell only on the opening sentence,
     which says what the place is. Dylan then asked for AI to do this work.
   - **Who labels now:** three separate readers (Claude Sonnet, not a candidate), all 200 places each, in different
     orders, from one written rule (`docs/m3c/story-label-rule.md`). A mark counts if two of them made it
     (`docs/m3c/story-labels-ai.csv`). 52 places have a hook, 33 of them in the 140.
   - **What that costs:** the score now says how well a candidate follows the rule, not whether Dylan would go there.
     The readers are one model, so their agreement (kappa 0.84 to 0.97) shows that the rule is clear, not that it is
     right. They kept 26 of the 74 later sentences that Dylan had marked. A Claude candidate may also agree with them
     more easily than a local model does. Dylan's look at real picks (steps 6 and 7) is therefore the
     only test of taste.
3. 60 of them are for tuning the instructions. The other 140 are used once, for the score.
4. Candidates: the keyword rule as the baseline, one local model through Ollama that fits a 12 GB graphics card,
   Claude Opus 5.6, and Claude Haiku 5.5.
5. **The bar (my call): at least 80% of picks are sentences the labels call good, and it finds at least half of the
   places that have one.** The cheapest candidate that clears the bar wins, with local before hosted.
   **Outcome (2026-12-23): none cleared it.** Claude Haiku 5.5 came closest, with 24 of 31 picks right (77%) and 24 of 33
   places found. Dylan chose to go on with it and let step 6 decide. The numbers and the reasons are in ADR 0007.
6. Only 33 of the 140 have a hook, so the score is rough. After the full run, Dylan also reads 20 random picks from
   staging (50 at first; long judging had made the labels worse).
7. **Nothing goes live until Dylan approves it (my call).** A config value names the approved model and prompt version.
   `build-graph` copies only hooks that match it, and it starts empty. Dylan sets it if at least 16 of the 20 are good.
   A new model or prompt version is therefore unapproved until reviewed. A new region does not reset it.
   **Outcome (2026-12-23): 12 of 20 were good, then 14 of 20 new ones after businesses were left out, so nothing is
   approved.** See ADR 0007.

If no candidate clears the bar, no history hooks ship, and we decide again with the numbers in hand. The keyword rule
is held to the same bar; its exact definition is in the appendix. The comparison is a throwaway script. Only the winner is built into the pipeline, behind one
small interface, so a later change of model touches one class.

**Cost.** The 3,434 summaries hold about 332,000 words. The estimate for one full pass is $10 to $30 with Claude Opus
5.6 and under $1 with Claude Haiku 5.5, at list prices cached on 2026-12-10, and half that through the batch API. A
local model costs nothing per run. The comparison itself should cost under $3. Dylan approves any spending before it
happens.

**Dependencies.** A local model needs none: it is an HTTP call. A hosted one needs Anthropic's Java SDK and a
credential, which stays out of the repo. Either way, only public Wikipedia and Wikidata text is sent. Opus 5.6
requires 30-day data retention on Anthropic's side.

**Re-runs.** Every answer is stored in raw with the hash of its input, the model and the prompt version. The picker is
only called for a combination with no stored answer, so an unchanged re-run makes no calls. A changed summary, model or
prompt version does make new ones. Staging is always derived from stored answers, so it can be rebuilt without asking
a model again. Only a request that got no answer (a timeout, a lost connection, an overloaded service) is retried, then
counted as skipped and asked again on the next run.

### 6. The main hook

`build-graph` gives each place at most one main hook:

1. its first `release` or `session`, in the order of section 2, whose artist has a topic (wording aligned with the plan);
2. else its history sentence;
3. else its first music moment of any kind;
4. else nothing. **Most places will have nothing, and that is correct.**

Music comes first only with a known artist, so that an obscure session does not hide a good story. **(my call)** No
OSM value takes part, which keeps ADR 0004 intact.

### 7. Tables

```
raw.musicbrainz_venue, raw.musicbrainz_release, raw.openlibrary_result
  id pk, key text, payload jsonb, payload_sha256, lastrevid null, source_url, license, fetched_at, run_id
  -- these sources have no revision number; the empty column keeps the shared LatestPayloads rule working
raw.story_answer
  id pk, qid, input_sha256, revision_id, model, prompt_version, answer jsonb, answered_at, run_id
  unique (qid, input_sha256, model, prompt_version)

staging.place_external_id, staging.topic_external_id   (qid, property, value)
staging.music_moment   (qid, position 1..3, kind, artist_name null, artist_mbid null, artist_qid null, title null,
                        happened_on null, happened_year null, source_url, license, source_run_id, updated_at)
staging.venue_end      (qid pk, ended_on text, source_url, license, source_run_id, updated_at)
staging.book, staging.book_link (qid, work_key, relation 'about_place' | 'written_by', position)
staging.story_hook     (qid pk, sentence, sentence_no, revision_id, source_url, license, model, prompt_version, ...)

curated.music_moment, curated.venue_end, curated.book, curated.book_link, curated.story_hook
curated.place_hook     (qid pk → curated.item, kind 'music' | 'history', text, source_url, license)
curated.edge           gains edge_type 'recorded_here', with no Wikidata property
```

Table constraints enforce what each kind needs: a session has an artist and a year, a release and an event have a title.
`source_url` and `license` are `not null` everywhere, so a bad row fails its own job and never reaches `build-graph`.

`staging.story_hook` keeps the revision it came from. If the summary has moved to a newer revision and the sentence is
no longer in it, `build-graph` leaves the hook out until `pick-stories` runs again.

### 8. Licenses

| Data | License | What we do |
|---|---|---|
| MusicBrainz venues, recordings, releases, artists, relations | CC0 | Store and show, with a link |
| MusicBrainz tags, ratings and annotations | CC BY-NC-SA | Never fetched |
| Open Library titles, authors, years | None named; the Internet Archive "does not assert any new copyright or other proprietary rights" | Store only these facts and link to the book. No descriptions, no covers. The license field says `none-named` (approved by Dylan) |
| History sentence | CC BY-SA 4.0, as part of the Wikipedia summary | Shown word for word, with the article link and license |

The MusicBrainz rows were checked on 2026-12-23 against its database page, which lists places, events, recordings,
releases, artists and relationships as core data.

`none-named` states what is true: no license was given. Writing CC0 there would claim something Open Library does not
say, and leaving it empty would break the rule that every record says where it stands.

### 9. Checks

| Check | Severity |
|---|---|
| Drop guard on moments, books and hooks, each at 80% | Blocking, in the job |
| Coverage: places with a main hook, by kind, and hooks left out as stale or unapproved | Info, in `build-graph` |

There is no new blocking check in `build-graph`, so goal 6 holds. Source and license are table constraints, and a hook
whose sentence is not in the current summary is left out rather than failing the build.

## Testing

- **Unit:** session grouping and ordering, bootleg and cancelled-event rules, dates with only a year, sentence
  splitting (abbreviations such as "St." and "A.M.A." broke the test script), answer validation, the main-hook order.
- **Integration (Testcontainers):** each job against a fake server, an unchanged re-run that fetches and changes
  nothing in staging, a failed venue that keeps its old data, the drop guard, artists reaching the curated graph, and
  a hook left out when its summary changes, and an unapproved model's hooks staying out of the curated graph.
- **The model is never called in tests.** A fake picker returns fixed answers, including out-of-range numbers.
- **Live:** Dylan runs the commands, and the results are checked against the numbers above.

## What the milestone should deliver

- Music moments at about 50 venues.
- Books on about 60 town pages and about 60 people's pages.
- History hooks on several hundred places, if a picker clears the bar.
- No change to existing places, links, summaries or images.

## Left to the builder

Class and package names, migration numbering, exact config keys and defaults not named here, log wording, and the
fields of the raw payloads.

## Appendix: the keyword rule

The baseline in section 5, as measured on 2026-12-23. For each sentence of a summary:

- add 2 for each different word that matches one of these stems, ignoring case: murder, killed, died, disaster, crash,
  riot, strike, explosion, shipwreck, sank, sunk, massacre, battle, treaty, haunted, ghost, abandoned, earthquake,
  collapse, fire, robbery, mystery, secret, legend, first, oldest, largest, tallest, longest, only, last, famous,
  notable for, known for, world record, invented, discovered, birthplace, originally, internment, protest, filmed,
  recorded;
- add 1 if it holds a year from 1700 to 2029;
- subtract 2 if it is the first sentence, and 1 if it is longer than 260 characters.

The highest score wins, the earlier sentence on a tie. Below 3 there is no hook. The rule cannot say that a place is not
a destination.
