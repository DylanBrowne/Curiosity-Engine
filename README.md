# Curiosity-Engine

[![build](https://github.com/DylanBrowne/Curiosity-Engine/actions/workflows/build.yml/badge.svg)](https://github.com/DylanBrowne/Curiosity-Engine/actions/workflows/build.yml)

A discovery app that widens people's interests by showing unfamiliar places, culture, and knowledge
as a web of connected discoveries, built on an open-data ingestion pipeline.

**What's here today:** a Java 25 / Spring Boot batch pipeline that ingests Wikidata, plus Wikipedia
summaries, Commons images, OpenStreetMap data, MusicBrainz records and Open Library book facts, into
PostgreSQL through layered `raw` → `staging` → `curated` storage.
- Ingest is incremental by Wikidata revision ID, so an unchanged re-run makes no entity calls for places. Neighbor
  targets that were deleted or redirected upstream are re-checked each run.
- Items that disappear upstream are retired.
- Ingest also pulls in the people, styles and subjects that places link to.
- A `build-graph` job turns staging into a graph of places and topics. Edges are typed links plus
  PostGIS "nearby" links.
- The graph is promoted in one transaction, and only if its quality gates pass. A bad build never
  replaces a good one.
- Every run is logged, raw history is append-only, and bad records are rejected with a reason
  instead of failing the run.
- An `enrich` job adds each item's English Wikipedia intro and a Commons image, with license and
  attribution stored per record. Only allow-listed image licenses are kept. Where the intro says too little about a
  place, it also stores the full article, for whoever writes the hooks.
- An `enrich-music` job adds up to three music moments to a place from MusicBrainz, such as a session or
  a release recorded there. `build-graph` links the place to their artists.
- `build-graph` also decides which places are worth suggesting (`curated.suggestion`) and gives about four in five of them
  one or two sentences to show first, their main hook. Most hooks were written by AI from the place's Wikipedia article.
- An `enrich-books` job adds a few books from Open Library: books about a town or county, and books by the
  people that places link to.
- An `enrich-osm` job links places to OpenStreetMap by ID for outlines, opening hours, website, address
  and wheelchair access, and reports where OpenStreetMap and Wikidata disagree. It also checks that a
  linked feature has the place's name: in doubt, its address and website are not to be shown. That data
  stays in its own tables because of its license.
- A read-only web API answers five requests: the page of a place or topic, other places near a place, places worth
  suggesting in a part of the map, where all of those are, and a random one, within a distance if asked. It runs on this
  computer only, there is no hosting yet.
- A web app in `web/`: a map with up to 8 places and the reason to go to the chosen one, a page for every place and
  topic, your location if you want it, settings, and an About page with the sources and what happens to your data. It runs
  on this computer only, see [The web app](#the-web-app).
- It is tested against real PostGIS with Testcontainers and a local fake server for Wikidata,
  Wikipedia, Commons, MusicBrainz, Open Library and the OpenStreetMap download.

The graph holds 8,253 Puget Sound places and 536 topics (2026-12-24). The
[roadmap](docs/superpowers/plans/2026-12-19-m1-pipeline-foundation.md) shows every milestone and its status.

- Design: [`docs/superpowers/specs/2026-12-19-curiosity-engine-design.md`](docs/superpowers/specs/2026-12-19-curiosity-engine-design.md)
- M2 (curated graph) design: [`docs/superpowers/specs/2026-12-20-m2-curated-graph-design.md`](docs/superpowers/specs/2026-12-20-m2-curated-graph-design.md)
- M3 (enrichment) design: [`docs/superpowers/specs/2026-12-22-m3-enrichment-design.md`](docs/superpowers/specs/2026-12-22-m3-enrichment-design.md)
- M3b (OpenStreetMap) design: [`docs/superpowers/specs/2026-12-22-m3b-osm-design.md`](docs/superpowers/specs/2026-12-22-m3b-osm-design.md)
- M4 (the API) design: [`docs/superpowers/specs/2026-12-24-m4-api-design.md`](docs/superpowers/specs/2026-12-24-m4-api-design.md).
  All three parts are built: the pipeline's decisions about what to show, the API, and the written hooks.
- M5 (the interface) design: [`docs/superpowers/specs/2026-12-27-m5-interface-design.md`](docs/superpowers/specs/2026-12-27-m5-interface-design.md)
- Architecture decisions: [`docs/adr/`](docs/adr/)

OpenStreetMap data is © OpenStreetMap contributors, available under the
[Open Database License](https://www.openstreetmap.org/copyright).

## Prerequisites

- Java 25 (the Gradle wrapper downloads Gradle itself; no global install needed)
- Docker Desktop, running (local database, integration tests and `enrich-osm`)
- Node 24, only for the web app

## Getting started

```bash
docker compose up -d        # local Postgres+PostGIS on port 5432, for this computer only
./gradlew build             # compiles and runs all tests (tests start their own Postgres)
```

**Set two passwords once.** A new database has a user for each program, and they have no password yet, so nobody can log
in as one. Open `psql`:

```bash
docker compose exec postgres psql -U curiosity -d curiosity
```

Then type these two lines. Each asks for a new password and keeps it out of the history:

```
\password curiosity_pipeline
\password curiosity_api
```

| Database user | Who uses it | What it may do |
|---|---|---|
| `curiosity_pipeline` | The pipeline | Owns the tables. No superuser |
| `curiosity_api` | The API | Read 13 tables of `curated` |
| `curiosity` | You, as the administrator | Everything, but only inside the container, as above. No password is needed there, and nobody knows one |

Why it is like this: [ADR 0010](docs/adr/0010-database-users.md). If your database is from before 2026-12-26, see
[An existing database](#an-existing-database) first.

**Give a program its password** in the terminal where you start it. It is not shown and not stored:

```bash
read -rsp "Pipeline password: " CURIOSITY_DB_PASSWORD && export CURIOSITY_DB_PASSWORD
```

In PowerShell:

```powershell
$env:CURIOSITY_DB_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host "Pipeline password" -AsSecureString)).Password
```

| Variable | Default | Meaning |
|---|---|---|
| `CURIOSITY_DB_PASSWORD` | none | The password of the pipeline's user. Without it the pipeline does not start, and says so. |
| `CURIOSITY_DB_USER` | `curiosity_pipeline` | The pipeline's user. |
| `CURIOSITY_DB_URL` | `jdbc:postgresql://localhost:5432/curiosity` | The database, for the pipeline and the API. |

The API has variables of its own, see [The API](#the-api).

### An existing database

Until 2026-12-26 the pipeline worked as the superuser `curiosity`, with a default password that is public. This moves the
tables to `curiosity_pipeline` and ends that password. No job and no API may run meanwhile.

1. Make a backup. `pg_dump` writes the file inside the container, because `>` in PowerShell would change its bytes. It
   leaves out the schema `topology`, which the image puts into every new database and which would stop the loading:

   ```bash
   docker compose exec postgres pg_dump -U curiosity -d curiosity -N topology -Fc -f curiosity.dump
   docker compose cp postgres:curiosity.dump ../curiosity.dump
   ```

2. Take over the new settings. The container is made anew, and the data stays in its volume:

   ```bash
   docker compose up -d
   ```

3. Run the script that makes the users. It is one transaction, so if it fails, nothing has changed. It must end with
   `COMMIT`:

   ```bash
   docker compose exec postgres psql -U curiosity -d curiosity -v ON_ERROR_STOP=1 -f docker-entrypoint-initdb.d/20-roles.sql
   ```

4. Set the password of `curiosity_pipeline`, as above. The one of `curiosity_api` stays, if it has one.
5. Run `build-graph` with the new password (below). If that works, end the old password:

   ```bash
   docker compose exec postgres psql -U curiosity -d curiosity -c "alter role curiosity password null"
   ```

**Load a backup** into a new, empty database, before the first job:

```bash
docker compose cp ../curiosity.dump postgres:curiosity.dump
docker compose exec postgres pg_restore -U curiosity -d curiosity --single-transaction --exit-on-error curiosity.dump
```

A backup holds no users and no passwords, so set the two passwords again. If it is from before step 3, run step 3
afterwards.

## Modules

| Module | What it does |
|---|---|
| `pipeline/` | Batch jobs: `ingest` (Wikidata → `raw` → `staging`), `enrich-music` (MusicBrainz → `raw` → `staging`), `enrich-books` (Open Library → `raw` → `staging`), `enrich` (Wikipedia and Commons → `raw` → `staging`), `enrich-osm` (OpenStreetMap → `raw` → `staging`) and `build-graph` (`staging` → `curated`), with a run log and quality-check results in `ops` |
| `api/` | A read-only web program over `curated`: the page of a place or topic, and places worth suggesting, near a place, in a part of the map or at random. It shares the database schema with the pipeline, but no code |
| `web/` | The web app, in React and TypeScript, built with Vite and npm. Gradle does not know it. Of this project's programs it talks only to the API. [The web app](#the-web-app) says what else it contacts |

## Running the pipeline

Wikimedia asks automated clients to identify themselves. Set your own User-Agent with contact info
(a project URL or email), in your environment, not in committed files. The same User-Agent goes to
MusicBrainz and Open Library.

```bash
# Spring maps curiosity.http.user-agent to this variable (dashes dropped)
export CURIOSITY_HTTP_USERAGENT="CuriosityEngine/0.1 (https://github.com/<you>/curiosity-engine; <contact>)"
docker compose up -d
read -rsp "Pipeline password: " CURIOSITY_DB_PASSWORD && export CURIOSITY_DB_PASSWORD   # it is not shown
./gradlew :pipeline:bootRun --args="ingest --region=puget-sound"
./gradlew :pipeline:bootRun --args="enrich-music --region=puget-sound"   # --accept-drop works here too
./gradlew :pipeline:bootRun --args="enrich-books --region=puget-sound"   # --accept-drop works here too
./gradlew :pipeline:bootRun --args="enrich"                 # add --accept-drop to accept an intended shrink
docker compose build osmium                                 # once; the image enrich-osm needs
./gradlew :pipeline:bootRun --args="enrich-osm --region=puget-sound"   # --accept-drop works here too
./gradlew :pipeline:bootRun --args="build-graph"            # add --accept-drop to promote an intended shrink
```

Run them in this order: `ingest` → `enrich-music` → `enrich-books` → `enrich` → `enrich-osm` → `build-graph`.
Nothing enforces it, but each step reads what an earlier one wrote:
- `enrich-music` looks up the region's current places by their MusicBrainz IDs, so it needs an `ingest`
  first. It runs before `enrich` because the artists it finds become topics, and `enrich` fetches their
  summaries and images.
- **On a database that already holds places, run `ingest` once before the first `enrich-music`.** That
  fills the new table of MusicBrainz IDs. Without it the run fails with
  `no place has a MusicBrainz ID; run ingest first`.
- `enrich-books` picks its towns and people by their external IDs, so it needs an `ingest` first. It runs
  after `enrich-music` because that job stages the artists it finds, with their IDs: a person among them
  with an Open Library author ID gets books.
- **The same holds for `enrich-books`: on a database that already holds places, run `ingest` once first.**
  That fills the new tables of external IDs. If they give no town and no person, the run fails with
  `no town has a MusicBrainz area ID and no person an Open Library ID; run ingest first`.
- `enrich` picks its targets (items with a Wikipedia sitelink or a P18 image) from staging, so it
  finds nothing before the first `ingest`.
- `enrich-osm` links the region's current places, so it needs an `ingest` first. It does not depend on
  `enrich`, and either can fail without affecting the other.
- **If you upgrade a database from M3, run `ingest` once before `enrich-osm`,** even if it already holds
  places. That fills the new table of OpenStreetMap IDs that Wikidata claims. Without it, `enrich-osm`
  still works but only logs a warning and misses the places that only Wikidata links.
- **If you upgrade a database from M3c, run `enrich-osm` before `build-graph`.** The links that are already
  there have no name check yet, so a build alone marks no visit info as fit to show.
- **If you upgrade a database from before 2026-12-27,** the first run of any job drops the three tables of the removed job
  `pick-stories`, also the answers it paid for (`raw.story_answer`). Nothing reads them any more. Save them first if you
  want to keep them ([ADR 0007](docs/adr/0007-story-picker-model.md)).
- `build-graph` copies enrichment staging into `curated`. If you `ingest` and then `build-graph`
  without the jobs in between, the graph is rebuilt from fresh places
  but the music, books, summaries, images and OpenStreetMap data are whatever the last run left in staging,
  which can be stale or missing for new items.

Exit codes: `0` success, `1` the run failed or was blocked (a quality gate in `build-graph`, or the
drop guard in `enrich-music`, `enrich-books`, `enrich` or `enrich-osm`; see `ops.pipeline_runs` and
`ops.quality_check_result`), `2` bad arguments.
Re-running is always safe. Unchanged Wikidata items and Wikipedia pages are not fetched again (Commons metadata is re-fetched
and deduplicated in raw, as are MusicBrainz records and Open Library replies), and staging is re-derived from
raw.

### Enrich and the drop guard

`enrich` fetches the English Wikipedia intro and the Commons image metadata for every current place
and linked topic that has them. Wikipedia is incremental by revision: an unchanged re-run fetches no
extracts. Commons is fetched each run and raw drops identical payloads. Every summary is
CC-BY-SA-4.0. An image is kept only if its license is on the allow-list
(`curiosity.enrich.allowed-image-licenses`: public domain, CC0, CC BY, CC BY-SA, the Free Art
License and Commons' "Attribution"; not GFDL) and its required attribution is present; otherwise it
is rejected with a reason.

**Full articles.** After the introductions, `enrich` fetches the whole article of each place that needs it, as plain text
([ADR 0013](docs/adr/0013-full-articles.md)). A place needs it if it is or may become a suggestion and its introduction does not carry
its hook already: nobody has read about it yet, its line in the [file of written hooks](#written-hooks) has no hook, or the words the
hook rests on are not in the introduction. The API gives one article per request, so the first run takes at least 25 minutes
longer, for 1,527 articles. It logs its progress after every 100. Later runs fetch only new and edited ones. **If a run breaks off
or hangs, stop it and start it again:** what it has fetched is stored, and the next run goes on from there. The articles
are not published, and one that no place needs any more leaves staging.

Before writing staging, `enrich` parses everything in memory and checks, per source, that at least
80% of the rows staged now would remain (`summary_count_drop`, `image_count_drop`), and that at least 80% of the full articles
it needs are usable (`article_count_drop`). If a check
fails, the run is FAILED, **staging is left exactly as it was**, and the CLI exits `1`:

```
Enrichment not written; blocked by: summary_count_drop (current=3900 next=1200 min=3120)
```

The run's `error_message` in `ops.pipeline_runs` states the same failure as
`summary_count_drop: 1200 of 3900 (30%) < 80%` (plain numbers, percentage rounded down; several
failed checks are joined by `; `).
For summaries and images the first run (nothing staged yet) always passes.

Look at why first: query the run's `ops.rejected_record` rows (below), which are recorded even when the
guard stops the run. If the drop is real and intended, for example Wikipedia really removed many
articles, or you tightened the license allow-list on purpose, re-run with `--accept-drop`:

```bash
./gradlew :pipeline:bootRun --args="enrich --accept-drop"
```

`--accept-drop` skips only the 80% drop guard, and when the flag lets a failing check
pass, its `detail` records `overridden by --accept-drop`. Parsing, the license allow-list, the attribution rule, and the
`image_license_allowed` check in `build-graph` still apply. It is the only override; there is no
config setting that disables the guard.

### MusicBrainz: `enrich-music`

`enrich-music` gives places a reason to visit. For each current place in the region that has a MusicBrainz
place ID, it fetches that venue and each release the venue lists as recorded there, and stores a record in
`raw` only if its content changed. It can add three kinds of moment:

- a **release**: an official release recorded there, as in
  `“A Love Supreme: Live in Seattle” by John Coltrane was recorded here on 2 October 1965.` One made at
  several places reads `was partly recorded here`.
- a **session**: an artist's recordings there on one date, as in `Ahmad Jamal recorded here on 20 June 1963.`
- an **event** held there, as its title and date.

Dates that are in the future or after the venue closed are left out, and so are cancelled events and
moments dated after the artist died. A place keeps at most three moments, chosen in this order:
1. releases, then sessions, then events. Events are used only if there is no release or session;
2. the artist whose Wikidata item has more sitelinks (pages on Wikipedia and its sister sites);
3. the earlier date, with undated releases last;
4. the MusicBrainz ID, so that the result is stable.

Each artist counts for at most one moment at a place (in a joint credit, one artist counts), the same
sentence is not repeated, and at most one release with no identified performer is kept. An artist with exactly one
Wikidata item for their MusicBrainz ID becomes a topic. Any other stays plain text. The job also stores when
a venue closed, if all of the place's venues closed and MusicBrainz gives a date.

The run takes several minutes: it makes one request per venue and per release recorded there, at least 2 s apart,
and MusicBrainz often answers 503 when busy, which means waiting and asking again, for up to about a minute per
record. In a busy spell the run can take half an hour or more. Settings (`curiosity.musicbrainz.*`), all with
defaults:

| Setting | Default | Meaning |
|---|---|---|
| `api-url` | `https://musicbrainz.org/ws/2` | Root of the web service. |
| `min-delay-ms` | `2000` | Minimum gap between requests. MusicBrainz allows one a second. |
| `max-attempts` | `5` | Attempts per request, including the first. Each extra one doubles the last wait, which is 32 s with the defaults. |

**Skipped** means that MusicBrainz gave no usable answer for a venue or release, after all attempts for
errors that are retried. The run uses the latest stored record, if there is one. If more than 25% of the
venues, or of the releases, are skipped, the run fails without asking for the rest. A venue or release that
is **gone** (404) is different: MusicBrainz says it has no such record, so the stored one is not used.

Before writing staging, the job checks that at least 80% of the places that have a moment now would still
have one (`music_place_count_drop`). Use `--accept-drop` as for `enrich`: only once you know why the number
fell. It does not override the 25% limit, or the failure when no venue has a usable record.

MusicBrainz core data is [CC0](https://musicbrainz.org/doc/About/Data_License). Tags, ratings and
annotations are not CC0 and are never requested. See [ADR 0006](docs/adr/0006-music-and-book-sources.md).

### Open Library: `enrich-books`

`enrich-books` adds books to two kinds of item:

- **Towns and counties:** current places in the region with a MusicBrainz area ID. Each gets up to five books
  about it. It is looked up by the Open Library place subject that Wikidata names, else by its name and the
  region's suffix, such as `place:tacoma_(wash.)`.
- **People:** humans that the region's places link to, artists included, who have an Open Library author ID
  and are not places themselves. Each gets up to three books they wrote, looked up by that ID.

A book here is a work, whatever its editions. The most printed come first, by the number of editions. No
place gets a book because it shares an author's name: a place only gets books found by a place subject.

Subjects are full of government documents, so a town's list leaves some works out: titles that start with
`[`, and works whose authors are all public bodies. A name counts as one if it starts with "United States",
contains `(state)` or the region's suffix, or has a word such as "department", "council" or "office".
`build-graph` copies the books into `curated`. They make no edges and are never a place's main hook.

The job makes one search request per place subject or author ID, at least 1 s apart, and stores a reply in
`raw` only if it changed. Settings (`curiosity.openlibrary.*`), all with defaults:

| Setting | Default | Meaning |
|---|---|---|
| `base-url` | `https://openlibrary.org` | Root of the site. |
| `min-delay-ms` | `1000` | Minimum gap between requests. |
| `max-attempts` | `3` | Attempts per request, including the first. |

A region needs `open-library-place-suffix` in its config (`curiosity.regions.<code>`): what Open Library adds
to a place name in its subjects, `(wash.)` for `puget-sound`. Without it, or if it is blank, the command
exits `2` and nothing runs.

Unlike `enrich-music`, one request that still fails ends the run, and nothing is written to staging. Only
429, 502, 503, 504 and I/O errors are retried. The run also fails, even with `--accept-drop`, if Open Library has no
book for any town or person: check `base-url`. Before writing staging, the job checks that at least 80% of
the places and linked people that have a book now would still have one (`book_item_count_drop`). Use
`--accept-drop` as for `enrich`: only once you know why the number fell.

Open Library names no license for its data, so the `license` field says `none-named`. Only facts are stored:
work and author keys, titles, author names, first publication years and edition counts, with a link to the
book's page. Descriptions and covers are never requested. See
[ADR 0006](docs/adr/0006-music-and-book-sources.md).

### OpenStreetMap: `enrich-osm`

`enrich-osm` adds outlines, opening hours, website, address and wheelchair access from OpenStreetMap to
places we already have, and records where the two sources disagree. A place and a feature are linked only
by ID: Wikidata names the OSM feature, or the OSM feature carries a `wikidata` tag. Names and distances
never create a link.

Build the filter image once, and again after a change in `docker/osmium/`:

```bash
docker compose build osmium
```

On the first run, Docker Desktop may ask whether it can access the cache folder. Look for that window and
answer it: the job waits for it, and fails after `filter-timeout`.

The job then:
1. downloads the region's extract from [Geofabrik](https://download.geofabrik.de/), or uses the cached copy
   if Geofabrik has nothing newer, and checks its MD5;
2. runs osmium in a container to narrow the extract down to features that may be ours;
3. stores each linked feature in `raw.osm_feature`, only if it changed;
4. links, measures distances with PostGIS, picks one main feature per place, checks its name and records
   findings;
5. checks that at least 80% of the places that show a link now would still show one
   (`osm_link_count_drop`), and writes staging only then.

If any step fails, staging stays as it was. Use `--accept-drop` as for `enrich`: only once you know why
the number fell.

A place can have several linked features, but its outline and visit info all come from the main one. The job
picks it in this order:
1. a feature with an area outline;
2. one that both sides name, then one that only OpenStreetMap tags, then one that only Wikidata names;
3. one within `outline-tolerance-m` of the Wikidata point, or whose distance cannot be measured;
4. relation, then way, then node;
5. the lowest ID.

Settings (`curiosity.osm.*`), all with defaults:

| Setting | Default | Meaning |
|---|---|---|
| `cache-dir` | `.osm-cache` | Where extracts are kept, relative to where the program runs. With `bootRun` that is `pipeline/.osm-cache`. You can empty it when no run is active; the next run downloads again. |
| `download-timeout` | `30m` | Limit for one attempt. There are three, so the worst case is about 90 minutes. |
| `filter-command` | `docker run … curiosity-osmium …` | The program that filters the extract, one list entry per word. See below. |
| `filter-timeout` | `15m` | Limit for the filter. If you kill the job, the container may run on until this limit. |
| `max-distance-m` | `10000` | A point or outline farther than this from the Wikidata point is held back. |
| `outline-tolerance-m` | `250` | A Wikidata point farther than this outside the outline is reported. It is also the limit for "near" when the main feature is picked. |
| `generic-name-words` | a list in `application.yml` | Words that many places have in their name, such as `park`. Two names that share only these do not fit, unless the two names are the same. |
| `name-review` | `classpath:osm/name-review.tsv` | The file with a person's decisions about matches. |

A region needs `osm-extract-url` in its config (`curiosity.regions.<code>`). Its `common-name-words` lists
words that many of its places have in their name, such as `seattle`, so that they do not tell one place from
another. Write the words of both lists in lower case, without accents.

To use an osmium installed on the host, set `filter-command` to run
[`docker/osmium/filter-extract.sh`](docker/osmium/filter-extract.sh) directly. It takes two arguments: the
extract and the run folder. The job replaces `{cacheDir}`, `{extract}` (a file name in that folder),
`{runDir}` (a folder name in it) and `{timeoutSeconds}` in the command:

```yaml
curiosity:
  osm:
    filter-command: [bash, /path/to/filter-extract.sh, "{cacheDir}/{extract}", "{cacheDir}/{runDir}"]
```

After a successful run the job deletes the older extracts it downloaded for the same area. It knows them by
the `.md5` file it writes beside each download. An extract without that file is never deleted.

#### The name check: whose visit info may be shown

A linked feature can be a neighbour or the business that came after, and a wrong address is worse than a
missing one. So `enrich-osm` checks each main feature that has a street, website or wheelchair access, in
this order:

1. **A person's decision** in [`name-review.tsv`](pipeline/src/main/resources/osm/name-review.tsv):
   `show` or `hide`, stored as `confirmed` or `rejected`. A decision whose feature has another name by now is
   void, and the link goes to review. So does a link without a decision of its own whose place has a `hide` for
   another feature, so that a `hide` is not lost when the place gets a new feature. A `show` for another feature
   changes nothing. The run warns how many decisions match no main link.
2. **The names fit** (`names_fit`): they are the same, or every telling word of the shorter one is in the
   longer one. Compared are our label and Wikipedia title with the feature's current names (`name`,
   `alt_name`, `official_name`, `short_name` and the like).
3. **Everything else** is `to_review`, with a `name_mismatch` finding. That both sides name the feature, that
   it is close or that an old name fits is only told to the reviewer.

The result is in `staging.osm_link.visit_check`. `build-graph` sets `curated.osm_link.show_visit` to true
only for `names_fit` and `confirmed`, and never for a place on the `never` list of the
[suggestion rules](#suggestions-and-main-hooks-build-graph). **Anything that shows visit info must ask
`show_visit`:** `curated.osm_feature` holds all the columns either way. Why:
[ADR 0009](docs/adr/0009-pipeline-decides-what-is-shown.md).

To review:

1. List what waits, the strongest cases first:

   ```sql
   select f.qid, f.feature_id, f.detail
   from ops.osm_finding f
   left join staging.osm_link l on l.qid = f.qid and l.feature_id = f.feature_id
   where f.kind = 'name_mismatch' and f.run_id = (select max(run_id) from ops.osm_finding)
   order by cardinality(l.found_by) desc nulls last, l.distance_m nulls last, f.qid;
   ```

2. Add a line to `name-review.tsv`: nine fields separated by tabs, named in its first line. `decision` is
   `show` or `hide`, and `reason` must not be empty. `osm_name` must be the feature's name exactly as the
   finding quotes it (empty for `no name`), or the decision is void. For a void decision, change its old line:
   a second line for the same place and feature is an error.
   A wrong feature whose name fits is not listed in step 1. It can be hidden with a `hide` line all the same; its
   `osm_name` is `staging.osm_feature.name`.
3. Run `enrich-osm`, then `build-graph`.

**Homes are kept out by hand.** The check asks whether place and feature are the same, never whether someone lives
there. So a house or a landing place goes on the `never` list unless its text says that it is public today (museum,
park, offices, hotel, public-use airport). Apartment buildings stay: they are not one person's home. The list hides
only the places somebody put on it, so someone has to look for new houses and landing places. Do it after an `ingest`
that adds places, once all later jobs up to `build-graph` have run, and again after each later `enrich` or
`enrich-music` with its `build-graph`: a new place is suggested only once somebody has read about it, or once it has a
music moment. This query only reads. It lists the suggested or shown places that sound like a home; those already on the
list are neither, so they do not appear. It knows only these words, so it can miss a home with an unusual name:

```sql
select i.qid, i.label, i.description
from curated.item i
where (exists (select 1 from curated.suggestion s where s.qid = i.qid)
       or exists (select 1 from curated.osm_link l where l.qid = i.qid and l.show_visit))
  and concat_ws(' ', i.label, i.description)
      ~* '\m(house|home|residence|mansion|cottage|villa|farm|cabin|gated|heliport|airfield|airport)\M'
order by i.label;
```

A mistake in the file stops the program at start, whichever job was asked for, and names the line.

#### Findings

A finding is a disagreement for a person to look at. It never fails a run. Two kinds also hold the link
back, so it does not reach `curated`. One hides only its visit info.

| Kind | Meaning | Link shown? |
|---|---|---|
| `id_disagreement` | Wikidata names a feature whose `wikidata` tag names another item | no |
| `too_far` | The feature is more than 10 km from the Wikidata point (lines are exempt) | no |
| `point_outside_outline` | The Wikidata point is more than 250 m outside the outline | yes, unless one of the first two also applies |
| `different_feature` | Wikidata names one feature, and the tag for this item is on another | yes, unless one of the first two also applies |
| `claim_not_found` | The feature Wikidata names is not in the extract, or has no tags | there is none |
| `name_mismatch` | The main feature has visit info, but its names do not fit, a decision about it is void, or the place has a `hide` for another feature | yes, but its visit info is hidden |

```sql
-- the latest findings, with links to both sites
select f.kind, p.label, f.detail,
       'https://www.wikidata.org/wiki/' || f.qid as wikidata,
       'https://www.openstreetmap.org/' || case left(f.feature_id, 1)
           when 'n' then 'node' when 'w' then 'way' else 'relation' end || '/' || substr(f.feature_id, 2) as osm
from ops.osm_finding f left join staging.place p on p.qid = f.qid
where f.run_id = (select max(run_id) from ops.osm_finding)
order by f.kind, p.label;
```

**Correcting Wikidata needs evidence other than OSM,** such as the place's own website. Copying a value
from OSM into Wikidata would put ODbL data into a CC0 database.

#### License

© OpenStreetMap contributors, available under the
[Open Database License (ODbL)](https://www.openstreetmap.org/copyright). Everything from OSM, or computed
with it, is in tables named `osm_*`, and every row carries its license. The other tables hold no OSM data.
The review file `name-review.tsv` holds OpenStreetMap names, so it is under the ODbL too.
See [ADR 0004](docs/adr/0004-osm-odbl-boundary.md) and [ADR 0005](docs/adr/0005-osm-extract-and-osmium.md).

This exports all of it, for anyone who asks for the data:

```bash
docker compose exec -T postgres pg_dump -U curiosity -d curiosity --table='*.osm_*' \
    --section=pre-data --section=data --no-owner --no-privileges > osm-tables.sql
```

It holds the tables and their rows, without indexes, foreign keys and rights. To load it, the recipient needs a
PostGIS database with these schemas:

```sql
create extension if not exists postgis;
create schema raw; create schema staging; create schema curated; create schema ops;
```

### Suggestions and main hooks: `build-graph`

The app should put forward a place only if there is a reasonable, lawful way for an ordinary person to experience the thing
that makes it interesting. `build-graph` writes these places to `curated.suggestion`. A place is in it if it passes seven
rules, checked in this order:

| Rule | A place is left out if | Counted as |
|---|---|---|
| 1 | it has neither a summary nor a music moment. A picture is not needed. | `nothing_to_show` |
| 2 | it is a school below college level and not on `open-schools` | `school` |
| 3 | the first "is", "are", "was" or "were" of its summary, outside parentheses, says that it is gone ("was a restaurant") and it is not on `still-there` | `gone` |
| 4 | it has a closing date | `closed` |
| 5 | it is on the `never` list | `exception` |
| 6 | whoever read about it answered something other than `yes` in the [file of written hooks](#written-hooks): there is surely no way, or it is no place to go to | `no_destination` |
| | nothing we know makes it interesting, or nothing speaks for a way in | `unknown` |
| | it is closed for now | `closed_for_now` |
| 7 | nobody has read about it yet, and it has no music moment | `not_read` |

So a place without a hook is suggested too, if somebody has read about it. The API gives these lesser-known places a share
of its own, see [ADR 0012](docs/adr/0012-nearby-and-little-known-places.md).

Settings (`curiosity.suggestions.*` in [`application.yml`](pipeline/src/main/resources/application.yml)):

| Setting | Meaning |
|---|---|
| `school-types` | Wikidata types of schools below college level. Must not be empty. |
| `open-schools` | Schools that stay, because anyone can go to their events or classes. |
| `still-there` | Places that stay although their summary reads as gone. |
| `never` | Places that are never suggested, such as private homes, private islands, closed venues and shelters. No trail leads through them, and their visit info is not shown. |

**To add an exception,** add the place's Wikidata ID with a reason to the list, then run `build-graph`:

```yaml
curiosity:
  suggestions:
    never:
      Q123: "Example House: a private home"   # an invented entry
```

An entry without a reason, or with a malformed ID, stops the program at start. So does a place that is on
`never` and also on `open-schools` or `still-there`. The lists were made for Puget Sound.

`build-graph` also stores in `curated.suggestion_exception` where nobody should be led: the entries of `never`, as far as
they are in the graph, and every place that rules 2 to 5 leave out or that is closed for now. The API needs them, because no trail may lead through
one. If an entry of `never` matches no item, the check
`suggestion_exceptions_found` warns and names it (10 at most). Otherwise a private home that Wikidata merged into another
ID would come back without anyone knowing.

**Main hooks** (`curated.place_hook`) go to suggested places only. The first of these that a place has:

- the written hook (see [below](#written-hooks)). Where music happened, one is written only if the music is no reason to go
  there today, as at an art museum where a saxophonist once played. The music moments stay on the page.
- a release or session by an artist whose item has an English Wikipedia article. The artist with the most
  sitelinks wins, then the moment ranked first. Events are no hooks.

If the record names the exact day, the hook reads "<artist> played here on 4 October 1992.", and for a
release it adds that you can still hear the show on it. The moment's own sentence stays if there is no exact
day, at a recording studio or radio station (`curiosity.graph.studio-types`), and for a release that was only
partly recorded there.

#### Written hooks

Most hooks were written by an AI, Claude Opus 5.6, from the place's stored Wikipedia article and nothing else: from its
introduction, or from the full article where `enrich` has stored it. They are
lines of a file, [`written-hooks.tsv`](pipeline/src/main/resources/hooks/written-hooks.tsv), so no job asks a language
model. The rule for them is [`docs/m4/hook-rule.md`](docs/m4/hook-rule.md), and the reasons are in
[ADR 0011](docs/adr/0011-written-hooks.md) and [ADR 0013](docs/adr/0013-full-articles.md).

Each line is one place: the hook, the exact words of the article it rests on, and the revision of the article, or the reason
why there is no hook. `https://en.wikipedia.org/w/index.php?oldid=<revision_id>` shows that revision. **To correct a hook,**
edit its line and run `build-graph`. A mistake in the form stops the program and names the line. The columns, with a tab
between them:

| Column | What it holds |
|---|---|
| `qid`, `place` | The Wikidata ID, and the name for whoever reads the file. |
| `revision_id` | The revision of the article the line was written from: `staging.wikipedia_article.revision_id`, or `curated.item_summary.revision_id` if only the introduction was read. |
| `hook` | One or two sentences, at most 160 characters. Empty if there is none. |
| `based_on` | The exact words it rests on, from the introduction or the full article, in whole words and numbers. Between two passages stands ` [...] `, with a space on each side. |
| `no_hook_because` | The reason, if there is no hook. A line has either a hook or a reason. |
| `suggest` | `yes`, `unknown`, `closed for now` or `no`, by the question at the top of [Suggestions and main hooks](#suggestions-and-main-hooks-build-graph). With a hook always `yes` or `closed for now`. |
| `look_again` | Only for a place that is closed for now: the date to find out whether it is open again, such as `2027-06-30`. |
| `written_by` | Who wrote or corrected it: the model, or a person. Never empty. |

`build-graph` publishes a hook only if it still fits the place's current article. The words it rests on must be in the
introduction or in the stored full article, word for word. Its numbers in digits and its words with a capital letter must be in those
words, in the introduction or in the place's name. Elsewhere in the article they do not count: in a long text almost any number can be found. The check `written_hooks` warns otherwise, and names up to 10 places
for each case:

- `left out`: hooks whose words (`quote`), numbers (`number`) or names (`name`) are not there any more. Compare the
  article and correct the line. If the article was never stored, run `enrich` first.
- `places nobody has read yet`: places with a summary that no other rule leaves out, but without a hook or a line, for example
  after an `ingest`. Run `enrich` first, which also fetches the full articles of new places, then write a line for each. Until then they are suggested only if they have a music moment.

The check compares single words, not the sense. It does not see a number in words ("two islands"), a new name made of known
words, or a name at the start of a sentence. So somebody else than the writer has to read every new hook.

**When a closed place is due:** from its date on, the check `closed_places_due` warns and names it. Find out whether it is open.
It never comes back by itself.

- Open: set `suggest` to `yes` and empty `look_again`.
- Closed for good: set `suggest` to `no` and empty `look_again`. If the line has a hook, empty `hook` and `based_on` too, and write the
  reason into `no_hook_because`. Then add the place to `never`.
- Neither: write a later date.

**License:** the hooks and the passages in the file are taken from Wikipedia articles, partly changed, and are available under
[CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). The authors are in the history of each article.

### The API

The API is a program of its own in `api/`. It reads the graph and answers five requests, as JSON:

| Request | Answer |
|---|---|
| `GET /api/v1/items/{qid}` | The page of a place or topic, by its Wikidata ID. Its places nearby are picked anew at each request. |
| `GET /api/v1/items/{qid}/nearby` | Other places near a place, picked like those on its page, without the ones in `exclude`. |
| `GET /api/v1/suggestions` | Up to 8 suggested places in a part of the map, or from everywhere, without the ones in `exclude`. How they are picked may change. |
| `GET /api/v1/suggestions/positions` | Where all suggested places are, for the dots of the map: `{ "places": [ { "qid", "lat", "lon" } ] }`. |
| `GET /api/v1/suggestions/random` | A random place from `curated.suggestion`, with its page. One in five is a lesser-known one, without a hook. If the range has none of the wanted kind, the other kind answers. How it is picked may change. |

It can only read: its database user, `curiosity_api`, may read 13 tables of `curated` and change nothing. It answers
this computer only. Why it is built like this: [ADR 0008](docs/adr/0008-separate-read-only-api.md).

**Set it up once:**

1. Set the password of `curiosity_api`, if it has none yet ([Getting started](#getting-started)).
2. Run `build-graph`. It contacts nobody. Any job applies the migrations, but only `build-graph` fills the list of
   exceptions, which the API needs:

   ```bash
   ./gradlew :pipeline:bootRun --args="build-graph"
   ```

   **Go on only if the run logs `Run <number>: graph promoted`.** Before the first such build the list of exceptions is
   empty, so nothing keeps a trail from leading through a private home, and the API would not say so. If the run logs
   `graph NOT promoted, blocked by: …` or `Run <number> failed`, the old graph stays: remove the cause (the failed
   checks are in `ops.quality_check_result`) and run it again. Only `failed (graph was promoted)` means that the new
   graph is there all the same.

**After an update of the programs,** run `build-graph` before you start the API again: the new API may need a column that only
a job of the pipeline adds.

**Start it:**

```bash
read -rsp "API password: " CURIOSITY_API_DB_PASSWORD && export CURIOSITY_API_DB_PASSWORD   # it is not shown
./gradlew :api:bootRun
```

In PowerShell, one line after the other, because the first one waits for the password:

```powershell
$env:CURIOSITY_API_DB_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host "API password" -AsSecureString)).Password
.\gradlew :api:bootRun
```

It is ready when the log says `Started ApiApplication`. Gradle then stays below 100%, because the program keeps running.

| Variable | Default | Meaning |
|---|---|---|
| `CURIOSITY_API_DB_PASSWORD` | none | The password of the database user. Without it the program does not start, and says so. |
| `CURIOSITY_API_DB_USER` | `curiosity_api` | The database user. Never use the pipeline's: it may change every table. |
| `CURIOSITY_DB_URL` | `jdbc:postgresql://localhost:5432/curiosity` | The database, as for the pipeline. |

The share of lesser-known places is a setting, `curiosity.api.little-known-share` in
[`application.yml`](api/src/main/resources/application.yml): from 0 (none) to 1 (only those). It counts for random
suggestions, for the places nearby and for those in a part of the map.

**Ask it.** <http://127.0.0.1:8080/swagger-ui.html> describes every request and every field, and can send them. The same
as a file: <http://127.0.0.1:8080/v3/api-docs>. Or without a browser:

```bash
curl "http://127.0.0.1:8080/api/v1/items/Q5317"            # the Space Needle
curl "http://127.0.0.1:8080/api/v1/suggestions/random"     # any suggested place
# 10 to 20 km from downtown Seattle
curl "http://127.0.0.1:8080/api/v1/suggestions/random?lat=47.608&lon=-122.335&minKm=10&maxKm=20"
# places around downtown Seattle, without the Space Needle and Gas Works Park
curl "http://127.0.0.1:8080/api/v1/suggestions?west=-122.47&south=47.518&east=-122.2&north=47.698&exclude=Q5317,Q5526323"
# other places near the Space Needle, without the Museum of Pop Culture
curl "http://127.0.0.1:8080/api/v1/items/Q5317/nearby?exclude=Q1384356"
```

The random request takes a position (`lat` and `lon`, both or neither) and with it a range (`minKm`, `maxKm`, or one of
them). It answers, for example, `{ "distanceKm": 12.3, "place": { the page } }`; without a position `distanceKm` is
`null`.

**Places in a part of the map.** `GET /api/v1/suggestions` takes the four sides in degrees: `west`, `south`, `east` and
`north`, all or none. Without them every suggested place counts. It answers, for example,
`{ "places": [ up to 8 ], "total": 868, "remaining": 860 }`:

- `places`: 6 with a hook and 2 lesser-known ones, spread over the part of the map. If there are too few of one kind, the
  other fills in. Each has `qid`, `label`, `description`, `location`, `hook`, `image` and `source`.
- `total` counts all suggested places there, `remaining` those that are neither left out nor in this answer.

Two more parameters, which can be left out:

- `exclude`: the IDs of places to leave out, at most 400, separated by commas. The API does not remember what it has shown.
  Whoever sends the IDs of the places already shown gets none twice. Once `remaining` is 0, all have been shown; where many
  more than 400 lie, as around downtown Seattle, it does not get there.
- `include`: the ID of a place that comes first, as one of the 8, even if it is in `exclude`. It is ignored if the place is
  not suggested or lies outside.

Why it works like this: [ADR 0014](docs/adr/0014-web-app-and-its-map.md).

An example of a page, shortened. It is from a test (`ItemPageIT`), so the place is invented:

```json
{
  "qid": "Q1", "kind": "place", "label": "A hall", "description": "music hall in Seattle",
  "suggested": false,
  "hook": {
    "kind": "music", "text": "An artist played here.",
    "source": { "name": "MusicBrainz", "url": "https://example.org/Q1", "license": "CC0-1.0",
                "licenseUrl": "https://creativecommons.org/publicdomain/zero/1.0/" }
  },
  "location": { "lat": 47.6, "lon": -122.3 },
  "nearby": [
    { "item": { "qid": "Q3", "kind": "place", "label": "A house", "description": null, "hasContent": false },
      "location": { "lat": 47.601, "lon": -122.3 },
      "distanceMeters": 111,
      "hook": { "kind": "written", "text": "A house with a slide.",
                "source": { "name": "Wikipedia", "url": "https://example.org/Q3", "license": "CC-BY-SA-4.0",
                            "licenseUrl": "https://creativecommons.org/licenses/by-sa/4.0/" } } }
  ],
  "nearbyTotal": 1,
  "trails": []
}
```

Left out here are `summary`, `image`, `music`, `books`, `visit`, `connected`, `connectedTotal` and the page's own
`source`. In a real answer every field is there: a part we do not have is `null`, a list is empty. Every part names its
source and license, or the page's `source` covers it, and whoever shows the part must show them. A hook of the kind `written`
is by AI: please say so, for example "Written by AI from the Wikipedia article", with the link. A **trail** is a way of 2 or 3
links to a suggested place.

**`suggested`** says whether we suggest going there. Where it is `false`, please offer no map and no directions: the place may
be private or closed, or we know too little about it. For a topic it is always `false`.

**`nearby`** holds up to 8 suggested places within 5 km, closest first: 6 with a hook and 2 lesser-known ones, whose `hook`
is `null`. If there are too few of one kind, the other fills in. They are picked at random, one from the first kilometer, one
from the second, up to the fifth, and then again from the first, each kind for itself. So the list differs at each request, and the page is sent
with `Cache-Control: no-store`. `nearbyTotal` counts all suggested places within 5 km.

`GET /api/v1/items/{qid}/nearby` answers with others: `places`, with the same entries, `total` and `remaining`. It takes
`exclude` as above. The answer has no `source` of its own, because the one of the page covers it. A topic has no places nearby.

**Errors** are JSON with `title`, `status` and `detail`, the standard problem format (RFC 9457). `detail` says what is
wrong, and never holds SQL, your position or the sides you sent.

| Status | When |
|---|---|
| 400 | An ID is not a Q and a number, `exclude` holds more than 400 of them, or the position, the range or the sides make no sense. |
| 404 | There is nothing at this address, no such item, or no place in the range. For a range, the text says how far away the place closest to the range is; with only `minKm`, that is the farthest one. A part of the map without places is no error: its list is empty. |
| 503 | The database is away or too slow, or no place can be suggested at all. |
| 500 | Something else went wrong. The log says what. |

One exception: an address with a character that is not allowed, such as `{`, or a request with more than 8 KB of address
and headers gets a plain 400 page from the web server.

**Your position is private.** The API neither stores nor logs it. The same is true for the sides of a part of the map, because
whoever asks may be in the middle of it. That holds for the log levels as they are set. **Set
no logger to `debug` or `trace` where others use the API,** also not with `debug: true`: whole addresses or the values
of a query then go to the log, position or sides included. The web app never sends the position itself. But it sends
the sides of the part of the map around it, so that part does leave the browser.

**For the decision about hosting:** whatever serves the app in public may write the address of a request, with its four
sides, to its log, and must be told not to. Vite's server here does so while the API is down.

**When to restart it.** Not after an ordinary `build-graph`: that replaces rows in one transaction, and the next request
reads the new graph. A migration that changes a column the API reads does not require one either, but a restart avoids
some errors then: a kept connection still has the old query plan, and Postgres refuses it
(`cached plan must not change result type`). Each such connection fails once with a 503, then it is replaced.

**OpenStreetMap.** The part `visit` (address, website, wheelchair access) is
[© OpenStreetMap contributors](https://www.openstreetmap.org/copyright), under the ODbL, and nothing from OpenStreetMap
appears outside it. Whoever shows it must show that credit, which is in its `source`. `snapshotAt` says how old the data
is. Whoever wants the whole OpenStreetMap layer gets an export on request through the
[project's GitHub page](https://github.com/DylanBrowne/Curiosity-Engine). It is made with the command under
[License](#license) and names the extract it was built from.

**For the web app,** `web/src/api/openapi.json` is the description of the API, from which the app's types are made. If the
test `OpenApiFileIT` fails, the API has changed: copy `api/build/openapi.json`, which the test writes, to
`web/src/api/openapi.json` and run `npm run types` in `web/`.

### The web app

Start the API first, as above. Then, in another terminal:

```bash
cd web
npm ci         # once, and after package-lock.json has changed
npm run dev
```

Open <http://127.0.0.1:5173>. The app sends its requests to `/api` there, and the server passes them on to the API on port
8080. Without the API the app says that it could not load.

**What you can do:**

- On the map: choose one of the places, move the map anywhere and ask for "Search this area", and go back to earlier ones.
- "All places" on the map shows every other suggested place as a small dot. It is off at first. A click on a dot shows
  its place beside the map, like one of the 8.
- "See what's around you" shows places near you and how far each is, after your browser has asked you. From your first
  yes on the app opens there, if your browser allows it; "Settings" can change that. The exact position stays in your
  browser.
- "Open" leads to the page of the chosen place: why to go, music that happened there, the introduction from Wikipedia, a
  small map with address, website and wheelchair access, places nearby, connections to follow, and books. A part is only
  there if there is something for it, and each names its source.
- "Directions" opens Google Maps, Apple Maps or Waze, and can remember the choice.
- "Show on the map" shows the place again among up to 7 others within about 10 km.
- By keyboard one reaches everything but the small dots; "Search this area" leads to the same places. A screen reader hears
  when new places have come. High contrast, less motion and light or dark, the map included, follow the device until you
  choose otherwise, and the text follows the size set in the browser.
- On a phone, and wherever the map is as high as the window, one finger scrolls the page and two move the map.
- "Settings" has light or dark, the size of the text, high contrast, less motion, the app for directions (also to change a
  remembered one), miles or kilometers, and a way to start over.
- "About" says what the app is, what happens to your data, where everything comes from and under which license, how to
  get the OpenStreetMap data, and which version this is.

A place that is not suggested has a page too, because links lead there, but no map, no directions, no address and no
website: it may be private or closed. Each page has its own address, such as `http://127.0.0.1:5173/items/Q5317` (the
Q number is the item's ID on Wikidata).

**What the app contacts:** the API; `tiles.openfreemap.org` for the map; `upload.wikimedia.org` and `thumb.wikimedia.org`
for pictures. The map service and Wikimedia see the reader's IP address and what is loaded, so roughly which part of the
map is on the screen. Wikimedia can set cookies of its own with a picture. The app has no accounts, counts nobody and sets
no cookies of its own. A link to another site is only followed when clicked.

**Its tests** need neither the API nor the network:

```bash
npm test                           # logic and components
npx playwright install chromium    # once: downloads the browser for the next line
npm run e2e                        # builds the app and tries every screen in that browser
```

The browser tests include an automatic accessibility check (axe, WCAG 2.2 A and AA) on every screen. It cannot measure
contrast on the paper, so `npm test` calculates it from the colors (`web/src/styles/contrast.test.ts`).

`npm run lint`, `npm run build`, `npm run size` and `npm run types:check` are the other checks that GitHub runs.

### Live runs

First live run (2026-12-19, Puget Sound, 42 tiles): 8,279 items stored in raw and staged, 0 rejected,
0 skipped, 3 min 28 s. An immediate re-run stored 0 new raw rows and changed 0 staged rows; it took
just as long because M1 re-fetched every item (M1 history; M2 ingest is incremental).

M2 live runs (2026-12-22, Puget Sound):

| Run | Result |
|---|---|
| First M2 ingest | 1 min 11 s. Places stored by M1 were not re-fetched, because their revisions were unchanged. 488 neighbor items were fetched and 458 topics staged. 26 places were rejected as `outside region`. |
| Unchanged re-run | 57 s, with 0 entity fetches and 0 new raw rows. Most of that time is the 42 polite SPARQL tile queries. |
| `build-graph` | 2.2 s. Both blocking checks passed. |

The graph from that build:
- **Items:** 8,253 places and 458 topics.
- **Nearby edges:** 45,004.
- **Property edges** (1,444 links, 0 unresolved):

  | Edge type | Count |
  |---|---|
  | `part_of` | 534 |
  | `architect` | 271 |
  | `architectural_style` | 267 |
  | `named_after` | 265 |
  | `creator` | 50 |
  | `genre` | 43 |
  | `commemorates` | 7 |
  | `main_subject` | 7 |

- **Warnings:** 528 places (6.4%) have no edges, a warning only. No topic exceeds the hub threshold of 200 links.

M3 live runs (2026-12-22, Puget Sound):

| Run | Result |
|---|---|
| `ingest` | 1 min 1 s. 6 changed items fetched, `image_file` backfilled into staging (2,739 rows touched). |
| First `enrich` | 5 min 46 s. 3,942 Wikipedia title targets and 2,993 image targets; 6,863 pages fetched and stored in raw. 3,798 summaries and 2,955 images staged (6,753 rows). 182 rejected: 144 `wikipedia: sitelink mismatch` (the sitelink is a redirect to a broader article, e.g. "One Lincoln Tower" → "Lincoln Square (Bellevue)"), 18 `commons: attribution missing`, 20 `commons: license not allowed (none)`. Both drop checks passed as a first run. |
| Unchanged re-run | 2 min 21 s. 0 Wikipedia extract fetches and 0 new raw rows; the 2,921 Commons files were re-fetched and all deduplicated. Both drop checks passed (3,798 → 3,798, 2,955 → 2,955). |
| `build-graph` | 3.7 s. `image_license_allowed` passed (2,955 images, 0 violations). |

Coverage after that build: places have a summary 41.6% (3,434 / 8,253) and an image 32.8% (2,710);
topics have a summary 79.5% (364 / 458) and an image 53.5% (245). Image licenses: CC BY-SA 3.0
(1,148), CC BY-SA 4.0 (788), public domain (560), CC BY 2.0 (126), CC BY-SA 2.0 (116), CC0 (88),
and 129 others on the allow-list. The 20 `license not allowed (none)` files carry no machine-readable
license code on Commons (their short names are GFDL, Free Art License, "Attribution", and one
CC BY-SA 3.0 IGO). After that run the Free Art License and "Attribution" were admitted through
`curiosity.enrich.license-codes-by-short-name` (they always require attribution); GFDL and
CC BY-SA 3.0 IGO stay excluded by decision. See ADR 0003, Decision 3. The re-run after that change (2 min 21 s, 0 new raw rows) staged
9 more images (2 Free Art License, 7 "Attribution"): 2,964 images, `image_license_allowed` passed
with 0 violations, and image coverage rose to 32.9% of places and 54.1% of topics. 11 items stay
rejected as `license not allowed (none)` (GFDL and IGO files).
- **Spot check, the Space Needle (Q5317):**
  - 8 `nearby` edges, from SkyCity at 23 m to MoPOP at 128 m;
  - `architect` → John Graham & Company;
  - `architectural_style` → Googie;
  - `part_of` → Seattle Center.

M3b live runs (2026-12-23, Puget Sound, extract with data up to 2026-12-22 21:21 UTC):

| Run | Result |
|---|---|
| `ingest` | 1 min 13 s. 266 changed items fetched. 4,181 staged rows changed, mostly to add the OpenStreetMap IDs that Wikidata names. |
| First `enrich-osm` | 1 min 22 s, with the 351 MB extract already in the cache. 4,680 features stored in raw. 4,658 links shown and 29 held back. |
| Unchanged re-run | 1 min 20 s. No download, 0 new raw rows and 0 staged changes. Most of that time is osmium reading the extract. |
| `enrich-osm` with a new order for the main feature | 1 min 28 s. 0 new raw rows. 22 links changed: 11 places got another main feature. Another run changed 0. |
| `build-graph` | 5 s. All blocking checks passed. |

Of the 8,253 places, 4,254 (51.5%) have a link, 2,521 (30.5%) an outline and 1,504 (18.2%) some visit info:
1,194 an address, 1,038 a website, 494 opening hours and 190 wheelchair access.

The 142 findings: 66 `point_outside_outline`, 36 `claim_not_found`, 18 `too_far`, 11 `id_disagreement` and
11 `different_feature`.

- **Why the order changed:** the first run showed Tahoma Senior High School with the hours of a middle school,
  and a college with its branch 7.9 km away. See section 7 of the
  [design](docs/superpowers/specs/2026-12-22-m3b-osm-design.md).
- **Spot check against openstreetmap.org:** Seattle Central Library (opening hours), Gas Works Park (outline),
  Anderson Creek (a stream, no outline) and both corrected schools have the same version and tags there.
- **Not tested live then:** a run with a newer extract. That came with M4, see below.

M3c live runs (2026-12-23, Puget Sound):

| Run | Result |
|---|---|
| `ingest` | 1 min 18 s. Filled the tables of MusicBrainz and Open Library IDs. |
| First `enrich-music` runs | Two failed because MusicBrainz was busy (503) and the retries came too fast: more than 25% of the releases, then of the venues, did not arrive. One in between succeeded with 11 releases missing. |
| `enrich-music` after the fix | 4 min 37 s. All 63 venues and 58 releases answered, 0 skipped. |
| Unchanged re-run | 5 min 22 s. The same 121 requests, 0 new raw rows and 0 staged changes. |
| `enrich-books` | 2 min 33 s. 153 lists of works stored. An unchanged re-run took as long and changed 0 staged rows. |
| `pick-stories` | 84 min. 3,284 places asked, 779 history sentences, 0 rejected, 0 skipped, about $0.73. The re-run took 2 s and asked nothing. Without businesses and sports venues, 639 sentences remain. |
| `build-graph` | 9 s. All blocking checks passed. |

- **Music:** 121 moments at 58 places, with 97 `recorded_here` edges to artists. Each of the 58 has a main hook.
- **Books:** 346 books for 58 places and 68 people.
- **History sentences: none is published.** Dylan read 20 random ones and found 12 good. After businesses and sports venues
  were left out, 14 of 20 new ones were good. The check asked for 16, so M4 replaced
  the job. See [ADR 0007](docs/adr/0007-story-picker-model.md).

M4 live runs, part A (2026-12-25, Puget Sound, extract with data up to 2026-12-25 21:21 UTC):

| Run | Result |
|---|---|
| `enrich-osm` | 1 min 50 s, with migrations V31 to V33 applied before it. The first run with a newer extract: 19 features new or changed. The name check: 1,305 fit, 74 confirmed, 37 rejected, 0 waiting for a review. |
| `build-graph` | 7 s. All blocking checks passed. |

- **Suggestions:** 1,719 of 8,253 places. Left out: 6,222 with nothing to show, 118 schools, 131 gone, 2 closed, 61 exceptions.
- **Visit info:** shown for 1,358 places. The three more than calculated are explained in
  [the name check, measured](docs/m4/osm-name-check.md#the-live-run).
- **Music hooks:** 34.

M4 live run, part B, the API (2026-12-25, same extract):

| Run | Result |
|---|---|
| `build-graph` | 8 s, with migrations V34 and V35 applied before it. All blocking checks passed. |
| All 8,789 pages, four at a time | 27 s, every answer a 200. Half within 11 ms, 95 of 100 within 17 ms (the goal was 50). The slowest took 367 ms in this first run after the start, and 40 ms in a second run. |
| 2,000 random places | 1,144 different ones, none more than 6 times. No exception among them. |

- **Suggestions:** 1,700, so 19 fewer: the military sites and the Navy ship that are new on the list of exceptions. All 94
  entries were found; 80 places are left out by this list, 14 by an earlier rule.
- **Trails:** 1,020 of the 1,700 suggested places have one (60%). None leads through an exception.
- **Visit info:** on 1,356 pages. Two of the new exceptions had it before, and exceptions never show it.
- **Sources:** every part of every page names its source and license. Only books, whose source names no license, and
  pictures under "Public domain" or "Attribution" have no address for the license text.
- **Neighbors at 0 m:** 304 links join places less than half a meter apart, most of them with the very same coordinates.

M4, the database users (2026-12-26, same extract):

- **Takeover:** the backup restored with the same row counts in all 45 tables (53 MB). The script moved the tables to
  `curiosity_pipeline`, and the counts stayed the same. The old public password is refused for every user.
- **`build-graph` as `curiosity_pipeline`:** promoted, 1,698 suggestions. That is two fewer: the Navy supply ships USNS
  Rainier and USNS Bridge are new on the list of exceptions. All 96 match an item.

M4 live run, part C, the written hooks (2026-12-26, same extract):

| Run | Result |
|---|---|
| `build-graph` | 8 s, with migration V36 applied before it. All blocking checks passed. |
| All 8,789 pages, four at a time | 29 s, every answer a 200. Half within 12 ms, 95 of 100 within 18 ms. |
| 2,000 random places | 651 different ones, none more than 9 times. Each of 450 more had a hook: 431 written, 19 about music. |

- **Hooks:** 695 of the 1,698 suggested places have one (41%): 661 written, 34 about music. None was left out by the check,
  and no place is waiting to be read.
- **The writing:** 710 first drafts. The second reading kept 577 as they were, corrected 60, dropped 73 and added 12. Dylan
  read 10 random ones and found all 10 good.

M4 live run, part D, nearby and lesser-known places (2026-12-26, same extract):

| Run | Result |
|---|---|
| `build-graph --accept-drop` | 8 s. All blocking checks passed; the loss of suggestions was intended. |
| All 8,789 pages, four at a time | 30 s, every answer a 200. Half within 12 ms, 95 of 100 within 20 ms. |
| 8,000 random places | 25.7% of them lesser known. The share was set to 25% then. |

- **Suggestions:** 1,062, so 636 fewer: 692 with a hook (661 written, 31 about music) and 370 lesser-known ones. Left out: 590 that are no
  destination and 1,169 that nobody has read yet. All 142 exceptions match an item.
- **`nearby`:** every entry is a suggested place within 5 km. Of the 1,062 pages 745 have a full list of 8, and 42 have none within 5 km.
- **Trails:** 558 of the 1,062 places have one (53%). Of the same places 623 had one before.
- **Visit info:** on 1,348 pages. The 8 others belong to new exceptions.
- **The sorting:** AI sorted the 1,002 places without a hook, and a second reader checked them. Dylan read 10 random lesser-known places and
  found all 10 good.

M4 live run, part E, every place sorted by the new definition (2026-12-27, same extract):

| Run | Result |
|---|---|
| `build-graph` | 23 s. All blocking checks passed, without `--accept-drop`. |
| All 8,789 pages, four at a time | 59 s on a busy computer, every answer a 200. Half within 24 ms, 95 of 100 within 45 ms. On a copy with the same data and nothing else running: 30 s, 12 ms and 21 ms. |

- **Suggestions:** 1,584, so 522 more: 926 with a hook (908 written, 18 about music) and 658 lesser-known ones. Left out: 846 unknown, 18 closed
  for now and 291 that are no destination. All 224 exceptions match an item, and no place is waiting to be read.
- **`nearby`:** every entry is a suggested place within 5 km. 1,160 of the 1,584 pages have a full list of 8, and 40 have none within 5 km.
- **Trails:** 862 of the 1,584 places have one (54%).
- **Visit info:** on 1,342 pages.
- **The sorting:** a second reader checked every new place, every new hook and every changed answer. Dylan read 10 random new places and found 9
  good. The other one is a small cemetery.

M4 live run, part F, `pick-stories` removed (2026-12-27, same extract): `build-graph` took 8 s, dropped the three story tables
(migration V37) and promoted the graph. The suggestions, the hooks and everything else in `curated` stayed the same, but for the
8th neighbor (`nearby` edge) of a few places, where several places share one spot. On a copy of that database all 8,789 pages
answered.

Live run of the hooks from full articles (2026-12-27, same extract):

| Run | Result |
|---|---|
| `enrich` | 28 min, with migration V38 applied before it. 1,528 full articles stored. |
| `build-graph` | 8 s. All blocking checks passed, without `--accept-drop`. |
| All 8,789 pages, four at a time | 29 s, every answer a 200. Half within 12 ms, 95 of 100 within 20 ms. |
| 5,000 random places | 20.5% of them lesser known. The share is set to 20% since this run. |

- **Suggestions:** 1,737, so 153 more: 1,361 with a hook (1,345 written, 16 about music) and 376 lesser-known ones. Left out: 687 unknown, 19
  closed for now and 293 that are no destination. All 227 exceptions match an item, and no place is waiting to be read.
- **The reading:** AI read the full articles of 1,153 places, 617 of them `unknown`. 164 of those are suggested now, 154 with a hook. 283 places
  that were suggested before got their first hook. No older hook changed.
- **The checking:** a second reader compared every answer with its article and changed 96. Dylan read 10 random results and found 9 good. The other
  one sent people to a pub and told only the past of its building. Nine more like it were corrected before the run.
- **`nearby`:** every entry is a suggested place within 5 km. 1,297 of the 1,737 pages have a full list of 8, and 39 have none within 5 km.
- **Trails:** 955 of the 1,737 places have one (55%).
- **Visit info:** on 1,341 pages.
- **Corrected on the same day:** four older hooks also told only the past of a museum, restaurant or hotel. Their full articles gave one new hook.
  Two places stay without one, and a hotel that was put up for sale is `unknown`. Since then 1,736 places are suggested, 1,358 with a hook and 378
  without. All pages were requested again, every answer a 200.

Inspect the results as the pipeline's user, so that no query runs with an administrator's rights. Inside the container it
needs no password either:

```bash
docker compose exec postgres psql -U curiosity_pipeline -d curiosity
```

```sql
-- latest runs
select id, job_name, region_code, status, discovered, fetched, raw_inserted, staged_upserted, enriched,
       rejected, skipped, retired, topics_staged,
       finished_at - started_at as duration, error_message
from ops.pipeline_runs order by id desc limit 5;

-- a sample of staged places
select qid, label, description, latitude, longitude from staging.place
where region_code = 'puget-sound' order by label limit 20;

-- why items were rejected
select reason, count(*) from ops.rejected_record group by reason;

-- the latest graph build's checks (summary holds item and edge counts)
select check_name, severity, passed, detail from ops.quality_check_result
where run_id = (select max(id) from ops.pipeline_runs where job_name = 'build-graph');

-- what links to the Space Needle, and what is near it
select e.edge_type, i.label, e.distance_m from curated.edge e join curated.item i on i.qid = e.dst_qid
where e.src_qid = 'Q5317' order by e.edge_type, e.distance_m;

-- staged Wikipedia summaries
select qid, title, revision_id, left(extract, 120) as start, license from staging.wikipedia_summary
order by updated_at desc limit 10;

-- staged full articles, longest first, and how many there are
select qid, revision_id, length(full_text) as characters, count(*) over () as articles from staging.wikipedia_article
order by characters desc limit 10;

-- staged images, with license and attribution
select qid, file_name, license_code, attribution_required, artist from staging.item_image
order by updated_at desc limit 10;

-- enrichment rejections by source and reason (latest enrich run)
select source, reason, count(*) from ops.rejected_record
where run_id = (select max(id) from ops.pipeline_runs where job_name = 'enrich')
group by source, reason order by count(*) desc;

-- the latest enrich run, including enriched count and any guard failure
select id, status, fetched, raw_inserted, enriched, rejected, finished_at - started_at as duration, error_message
from ops.pipeline_runs where job_name = 'enrich' order by id desc limit 3;

-- Space Needle: curated summary and image
select s.extract, i.license_code, i.attribution_required, i.artist
from curated.item_summary s left join curated.item_image i using (qid) where s.qid = 'Q5317';

-- Space Needle: OpenStreetMap visit info and outline (ODbL). No row if its visit info may not be shown.
select f.name, f.opening_hours, f.website, f.wheelchair, ST_NPoints(f.geom) as outline_points, f.osm_url, f.license
from curated.osm_link l join curated.osm_feature f using (feature_id) where l.qid = 'Q5317' and l.show_visit;
```

A transient blank extract stays until the article's next edit (see Known limitations). To force a
refetch, delete that title's latest row in `raw.wikipedia_page`, or in `raw.wikipedia_article` for a full article, and re-run `enrich`.

## How the pipeline works

1. **Discover**: the region's bounding box is split into tiles; one SPARQL query per tile asks
   the Wikidata Query Service for items with coordinates there.
2. **Fetch**: full item data comes from the Wikidata entity API, 50 items per request, with a
   politeness delay between requests and retries on rate limits.
3. **Raw**: each item is stored as fetched (including its Wikidata revision id), with source URL,
   fetch time, license, and run id. Identical payloads are never stored twice; every new revision,
   even a revert to older content, adds a new row, keeping history.
4. **Staging**: every run re-derives staging from the latest raw copy of every discovered item,
   whether or not it was fetched this run. A pure parser turns the JSON into typed place rows and
   their whitelisted links (architect, style, named after, part of, commemorates, main subject,
   creator, genre). Some items break the rules: no label, invalid coordinates, or coordinates
   outside the region. Those are removed from staging and recorded in `ops.rejected_record` with a
   reason. Items no longer discovered are retired, but only after a fully successful run.
5. **Neighbors**: the items those links point to are fetched (again only when their revision
   changed) and staged as topics.
6. **Music** (`enrich-music`): fetches venues and releases into `raw.musicbrainz_venue` and
   `raw.musicbrainz_release`, chooses the moments in memory, applies the drop guard, then stages the
   artists as topics, and after them `staging.music_moment` and `staging.venue_end` in one transaction.
7. **Books** (`enrich-books`): fetches lists of works into `raw.openlibrary_result`, chooses the books in
   memory, applies the drop guard, then writes `staging.book` and `staging.book_link` in one transaction.
8. **Enrich** (`enrich`): fetches Wikipedia intros and Commons image metadata into
   `raw.wikipedia_page` and `raw.commons_file`, and parses them in memory. Then it fetches the full articles of the places that need
   them into `raw.wikipedia_article` and parses those too. It applies the drop guard, then
   writes `staging.wikipedia_summary`, `staging.item_image` and `staging.wikipedia_article`. Items that fail a rule are removed
   from staging and recorded in `ops.rejected_record` with their `source`.
9. **OpenStreetMap** (`enrich-osm`): downloads the region's extract, filters it with osmium, stores the
   linked features in `raw.osm_feature`, then links, cross-checks, applies the drop guard and writes
   `staging.osm_feature` and `staging.osm_link` in one transaction.
10. **Graph** (`build-graph`): rebuilds `curated.item` and `curated.edge` in one REPEATABLE READ
    transaction, plus `curated.item_summary` and `curated.item_image` from enrichment staging, and
    `curated.osm_*` from the OpenStreetMap staging tables.
    - It also rebuilds `curated.music_moment` and `curated.venue_end` from music staging, and links each place
      to the artists of its moments with a `recorded_here` edge.
    - It writes the places worth suggesting to `curated.suggestion`. Each of them that has one gets a main hook in
      `curated.place_hook` (see [Suggestions and main hooks](#suggestions-and-main-hooks-build-graph)).
    - It stores the places that must never be suggested in `curated.suggestion_exception`.
    - It marks in `curated.osm_link.show_visit` whose visit info may be shown (see the
      [name check](#the-name-check-whose-visit-info-may-be-shown)).
    - It also rebuilds `curated.book` and `curated.book_link` from book staging, for items in the graph.
    - Each place gets up to 8 `nearby` edges to places within 1.5 km, found with a PostGIS KNN query. The API does not show
      them: its `nearby` list picks among the suggested places.
    - Blocking checks on the graph: the place count may not drop more than 20%, nor may the number of suggested
      places (`suggestion_count_drop`; `--accept-drop` covers both), and at most 10% of links from current places
      may point at a target that is not a curated item (rejected, missing or redirected upstream, or not yet
      staged).
    - Another blocking check, `image_license_allowed`: every curated image must have an allow-listed
      license and its required attribution.
    - Warnings: isolated places, hub topics, entries of the `never` list that match no item
      (`suggestion_exceptions_found`), closed places whose date to look again has come (`closed_places_due`), and
      written hooks that no longer fit or are missing (`written_hooks`).
    - Reports, for information only: `enrichment_coverage` reports how many places and
      topics have a summary and an image. `osm_coverage` reports how many places have an OpenStreetMap
      link, an outline and visit info that may be shown (a street, website or wheelchair access that passed the
      name check, not on the `never` list). `suggestion_coverage` reports how many places are suggested and how
      many each rule left out. `reasons_coverage` reports how many places have a music moment, a
      main hook and a book, and how many topics have a book.
    - If a blocking check fails, the build rolls back and the last good graph stays. The check
      results are recorded either way.
    See [ADR 0002](docs/adr/0002-curated-graph-postgis-and-transactional-build.md) and, for
    enrichment, [ADR 0003](docs/adr/0003-enrichment-sources-and-licensing.md). For OpenStreetMap, see
    [ADR 0004](docs/adr/0004-osm-odbl-boundary.md) and [ADR 0005](docs/adr/0005-osm-extract-and-osmium.md).
    For music and books, see [ADR 0006](docs/adr/0006-music-and-book-sources.md), and for written hooks
    [ADR 0011](docs/adr/0011-written-hooks.md) and [ADR 0013](docs/adr/0013-full-articles.md). For what is suggested and shown, see
    [ADR 0009](docs/adr/0009-pipeline-decides-what-is-shown.md).

## Known limitations

- **Items Wikidata reports as missing or redirected are re-requested every run.** This covers
  discovered places and neighbor link targets that were deleted or redirected upstream. They never
  get a raw row, so there is no stored revision to compare against: each run fetches them, counts
  them as skipped, and removes any topic for them. Such links count as unresolved in the build's
  `unresolved_link_ratio` gate.
- **`rejected` counts re-recorded rejections.** Staging is re-derived every run, so an item that is
  still invalid from an earlier run is recorded as rejected again; the count is "rejections recorded
  in this run", not "newly rejected".
- **Regions must not overlap.** The last run to see a place owns it for retirement.
- **A run killed mid-way stays `RUNNING`** in `ops.pipeline_runs`; nothing closes it yet. No job
  reads that status, so the next run works as usual.
- **A Wikidata query timeout fails the run** (HTTP 500 is not retried). Use a smaller `tile-degrees`.
- **A request can hang if a server stalls in the middle of a response.** The 75-second limit covers only the
  wait for the response to start. The OpenStreetMap download has a limit of its own and is not affected.
- **A few `nearby` edges can differ between two builds of the same data,** about 25 of 45,004. They are places at
  exactly the same distance competing for the last of the 8 slots, and there is no tie-break yet.
- **Skipped items are counted, not listed.** Only rejections get a row with a reason.
- **A transient blank Wikipedia extract is sticky.** It stays until the article's next edit. Delete
  that title's latest row in `raw.wikipedia_page`, or in `raw.wikipedia_article` for a full article, and re-run `enrich`.
- **Redirect retargeting is not detected,** and the Commons query does not follow redirects: a
  renamed file is rejected as `commons: file missing` until Wikidata's P18 is updated.
- **Attribution and extract are plain text that may contain a literal `<`.** The web app inserts them as text;
  whoever else shows them must escape them.
- **Some pictures name a license without a link to it,** such as "Public domain": the data has no address for it.
- **`enrich-osm` needs Docker at run time,** unless `filter-command` points to an osmium on the host.
- **`enrich-osm` reads the whole extract each run.** For Washington state that is a 351 MB cached file,
  about 800 MB of temporary space and up to 1.3 GB of container memory. A bigger extract needs more.
- **A feature that crosses the extract's border may have no outline.** Geofabrik cuts extracts at the
  state line.
- **A few places are still linked to the wrong OpenStreetMap feature.** A new business can carry the ID of
  the one it replaced, and a wrong area beats a right feature that has no outline. The name check now hides
  the visit info of such a feature if its names do not fit. Left: the link and outline are still there, and a
  wrong feature whose name fits still passes. A number alone can make two names fit ("Fire Station No. 8" and
  "Pier 8"; on the 1,413 pairs of 2026-12-24 only two matches rested on that, both right). Showing opening
  hours is still a step of its own.
- **A new region needs its own lists:** common name words, reviewed matches and suggestion exceptions, and somebody who
  reads its places.
- **Most streams have no outline.** OpenStreetMap maps a stream as a `waterway` relation, which osmium
  does not turn into a shape. Such a place still gets its link and visit info.
- **A run killed during `enrich-osm` leaves files behind:** a `run-<id>` folder or `download.part` in the
  cache directory. You can delete them, or the whole folder, when no run is active.
- **A gone venue can come back for a while.** If a venue is gone (404) in one run and does not answer in the
  next, its old moments show again until MusicBrainz answers.
- **A small region has no room for a skipped venue.** With three or fewer venues, one skipped venue is more
  than 25% and ends the run. The same holds for releases.
- **A small region has no room for an unusable article either.** If `enrich` needs four or fewer full articles, one unusable article is more
  than 20% and stops every run, because this check compares with what is needed. `--accept-drop` lets one run through at a time.
- **A full article that Wikipedia never delivers stops every `enrich`.** Only 429, 502, 503, 504 and network errors are
  tried again, up to 3 times in all. If the run fails with a server error, start `enrich` again: it goes on where it stopped. If it
  stops at the same title twice, that place blocks the run. Then answer `no` for it in `written-hooks.tsv` until Wikipedia delivers
  the article again.
- **About one in five suggested places has no main hook** (378 of 1,736), because what was read about them gives no reason to go. These are
  the lesser-known places: one in five random suggestions, and 2 of 8 places nearby or in a part of the map.
- **A closed venue can still be suggested** if its Wikipedia article has not noticed. The rules know only what the texts say.
- **A place nobody has read is not suggested,** unless it has a music moment. After an `ingest`, the check `written_hooks` counts the new ones.
- **Some positions are wrong.** They come from Wikidata. A place that moved can still have its old position, and the Suquamish Museum is 3 km
  from the building that OpenStreetMap shows.
- **A closing date is known only where MusicBrainz has one** (`curated.venue_end`). Such a place is not suggested and has no
  main hook, but its music moments remain. The API does not show the date, because it was wrong for 2 of the 7 places
  that have one: KEXP and the Hall of Justice studio are in use. The summaries of the other 5 say "was".
- **Distances in the API are straight lines,** not ways by road. A place across the water can be close on the page and
  far by car.
- **The API is not hosted.** It answers this computer only. What hosting still needs is in
  [ADR 0008](docs/adr/0008-separate-read-only-api.md).
- **A book subject is a loose match.** A town's list can hold novels set there and census reports.
- **An author name that contains `|` is treated as spam and ignored.** A work with no other author name is
  left out.
- **The town filter also drops works by some private groups:** those whose name carries the region's
  suffix, such as a historical society, or has a word such as "council" or "board". A work is dropped for
  this reason only if every listed author counts as a public body.
- Details and the A→B→A same-revision staleness case: [ADR 0003](docs/adr/0003-enrichment-sources-and-licensing.md).
