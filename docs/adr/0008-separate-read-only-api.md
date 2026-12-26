# ADR 0008: The API is a program of its own that can only read

- Status: Proposed, for Dylan to review
- Date: 2026-12-25
- Spec: `docs/superpowers/specs/2026-12-24-m4-api-design.md`, sections 1 to 6 and 9
- Plan: `docs/superpowers/plans/2026-12-25-m4b-api.md`. Numbers without another source are from there.

What the API may suggest and show is decided by the pipeline, see [ADR 0009](0009-pipeline-decides-what-is-shown.md).

## Decision

| Question | Answer |
|---|---|
| Where does the API run? | In a program of its own, the Gradle module `api/`. It shares the database schema with the pipeline, but no code. |
| Where does a page come from? | From the tables in `curated`, read anew for each request. Nothing is stored. |
| Who is the API in the database? | The user `curiosity_api`, made by migration V35. It may read 13 tables of `curated` and change none. |

## Context

The pipeline runs one job and ends. It owns the database schema, runs the migrations and asks other services for data.
The API is different: it runs all the time and answers whoever asks.

- The graph is small: 8,253 places and 536 topics (README). It changes only when `build-graph` replaces it, in one
  transaction (ADR 0002).
- The pipeline's database user is a superuser. Its default password stands in `docker-compose.yml`, in a public
  repository.
- There is no hosting yet. The API answers this computer only (`127.0.0.1`), and with this change the same is true for
  the port of the database.
- Following links while the reader waits is fast. Measured read-only on the live database on 2026-12-25, planning
  included, for all 8,789 items: the query for trails takes 3.1 ms on average, 95 of 100 take at most 4.4 ms, the
  slowest 9.9 ms. The exceptions were given as a list then, because their table comes with V34.
- Whole pages have not been timed yet. That is part of the live run.

## Options

### One program or two

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | A program of its own | What answers strangers holds only what it needs: no migrations, no jobs, no clients for other services. It can be started, stopped and hosted without the pipeline. The cost: two programs to run, and some set-up exists twice, such as the test database. The compiler does not see that both use the same tables, so a renamed column would only show when a request fails. That is why the API's tests run the pipeline's migrations: such a change fails the build. |
| B | A web part inside the pipeline | One program and one configuration, and the two could share code. But the program that answers strangers would also hold every job and the pipeline's database user. And a program that runs one job and ends would need a second way to run. |

### Reading live or storing finished pages

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | Read the tables for each request | A page always shows the last build, no fact is stored twice, and a change to the page needs no new build. The cost: 15 queries for each page (counted in the code; the number does not grow with the links), and the SQL that follows links is part of the API. |
| B | `build-graph` also stores a finished page for each item | The least work per request. But the data is stored twice, and every change to the page needs a new build. It solves a speed problem that nobody has measured. |

### A database user of its own: now or with hosting

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | Now | A hole in the API meets a user that cannot write. The tests use this user too, so a missing right shows at once and not on the day of hosting. The cost: somebody sets a password once for each database, and a migration that adds a table for the API must also grant it. |
| B | With hosting; until then the pipeline's user on read-only connections, as the spec first planned | Nothing to set up. But then one hole in the API opens the whole database, because behind the setting stands a superuser. |

## Rules worth defending

- **The rights are the lock, the settings are the second one.** Read-only mode is a setting, and any session can switch
  it off. A test does that, and the insert still ends with "permission denied". The settings stay because they
  stop our own mistakes: read-only connections, 3 seconds to wait for a connection, 2 for one query, 5 for the
  transaction. The 5 seconds start once there is a connection, so the worst case is about 8.
- **Large objects are closed too.** Postgres lets every user store large objects, which are data outside all tables.
  The first version of V35 missed that, and its review found it by trying. V35 now takes the three functions that
  create one (`lo_creat`, `lo_create`, `lo_from_bytea`) away from everybody, and the right to make temporary tables too.
- **One request reads one state of the graph.** A build can replace the graph while a page is being read. So all queries
  of a request run in one `REPEATABLE READ` transaction (`@ReadsOneGraph`), and a page never mixes two builds. Neither
  side waits for the other, because the build deletes rows and does not truncate tables (ADR 0002).
- **Random is even and has no memory.** Every suggested place in the range is equally likely, because we have no measure
  yet of which one is better. The server does not remember what it has shown, so the same place can come twice: 1 in 6
  where only six places fit. Most answers lie near Seattle, because most places do: 1,028 of the 1,719 are within 20 km
  of downtown. Whoever wants to go farther gives a `minKm`.
- **The distance range does not use the position index of ADR 0002.** It measures the distance to every suggested place.
  Measured on the live database on 2026-12-25, that takes about 4 ms for 1,719 places, whatever the range. With the
  index it took 6 to 52 ms, because Postgres misjudges how few places are suggested. The time grows with the number of
  places: above some 20,000 it would be about 50 ms, and the index is worth another look. The index itself stays,
  because `build-graph` finds the `nearby` links with it.
- **The position of a reader is private.** It is used for the one query, and is not stored, not logged and not repeated
  in an error. That took work, because the libraries repeat what they are sent. A test found that an address Tomcat
  cannot decode (`?lat=…%zz`) had put the position into the log. It is a 400 now and is not logged.

## Consequences

- **A migration can break the API.** If a table is not granted, the API answers 503. After a migration that changes a
  column the API reads, the API needs a restart: a kept connection still has the old query plan, and Postgres refuses it
  ("cached plan must not change result type"). An ordinary build needs no restart, because it replaces rows only.
- **The pipeline comes first.** `build-graph` must have run once with V34 and V35: V35 makes the user, and only the
  build fills the list of exceptions, which no trail may lead through.
- **When to look again:** if the live run shows slow pages (the spec wants 95 of 100 within 50 ms), stored pages; if
  there are many more suggested places, the index.
- **This covers reading only.** Accounts and collections (M6) must write, and that needs a decision of its own.

### What hosting still needs

**The database**

- A user for the pipeline that is no superuser. An administrator creates the PostGIS extension. The pipeline only owns
  its schemas and may create the role `curiosity_api`.
- A database that cannot be reached from the internet, and encrypted connections to it.
- A limit on the connections of `curiosity_api`.
- A check with `has_function_privilege` that V35 really closed the large object functions. Changing them needs rights
  that the owner of a hosted database may not have.
- Two things V35 does not stop: the role may still connect to other databases on the same server, and it can change its
  own password.

**The web server**

- Rate limits, and a decision about which other web addresses may call the API (CORS).
- A decision whether the documentation page stays public. Today it is always on.
- `spring.web.resources.add-mappings` must not be set to `false`. Spring would then repeat unknown addresses in its
  answer and log them, and a mistyped address can hold a position.

**Logs without positions.** The position stands in the address of the request, so each of these could log it:

- the access log of Tomcat, which is off by default, and the log of a proxy in front of it;
- debug logging for the web in Spring (`logging.level.web`, `logging.level.org.springframework.web` or `debug: true`).
  This was tried: it logs whole addresses;
- Postgres with `log_statement` or `log_min_duration_statement`. Both can log the values of a query
  ([documentation](https://www.postgresql.org/docs/17/runtime-config-logging.html)).
