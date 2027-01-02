# ADR 0008: The API is a program of its own that can only read

- Status: Accepted by Dylan, 2026-12-26
- Date: 2026-12-25
- Spec: `docs/superpowers/specs/2026-12-24-m4-api-design.md`, sections 1 to 6 and 9
- Plan: `docs/superpowers/plans/2026-12-25-m4b-api.md`. Numbers without another source are from there.

What the API may suggest and show is decided by the pipeline, see [ADR 0009](0009-pipeline-decides-what-is-shown.md).

*Note, 2026-12-26.* The pipeline is no superuser any more and has no default password, see
[ADR 0010](0010-database-users.md). What this record says about its user describes the time before. In a new database
`docker/postgres/roles.sql` makes `curiosity_api` too, and V35 only gives it its tables. The list of what hosting still
needs is up to date.

*Note, 2026-12-26.* The places in `nearby` are picked anew at each request, so a page is not to be kept either, see
[ADR 0012](0012-nearby-and-little-known-places.md).

*Note, 2026-12-27.* The API answers two more requests: places in a part of the map (`GET /api/v1/suggestions`) and other places
near a place (`GET /api/v1/items/{qid}/nearby`). They read the same tables and store nothing. The sides of the part of the map are
private like a position, so what this record says about positions and logs holds for them too. See
[ADR 0014](0014-web-app-and-its-map.md).

*Note, 2027-01-01.* One more request, `GET /api/v1/suggestions/positions`, answers where all suggested places are. It takes no
parameters, so there is nothing private in it. Places that are not suggested stay out of it, as one may be somebody's home.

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
- Whole pages are fast too. In the live run on 2026-12-25, all 8,789 were asked for, four at a time: half were answered
  within 11 ms, 95 of 100 within 17 ms. The spec wants 50.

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
| B | `build-graph` also stores a finished page for each item | The least work per request. But the data is stored twice, and every change to the page needs a new build. It solves a speed problem that the measurements do not show. |

### A database user of its own: now or with hosting

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | Now | A hole in the API meets a user that cannot write. The tests use this user too, so a missing right shows at once and not on the day of hosting. The cost: somebody sets a password once for each database, and a migration that adds a table for the API must also grant it. |
| B | With hosting; until then the pipeline's user on read-only connections, as the spec first planned | Nothing to set up. But then one hole in the API opens the whole database, because behind the setting stands a superuser. |

## Rules worth defending

- **The rights are the lock, the settings are the second one.** Read-only mode is a setting, and any session can switch
  it off. A test does that, and the insert still ends with "permission denied". The settings stay because they
  stop our own mistakes: read-only connections, 3 seconds to wait for a connection, 2 for one query, 5 for the
  transaction. The 5 seconds start once there is a connection, so with a slow database the worst case is about 8.
- **A silent database needs limits of the driver.** The server keeps the limit for a query, and the driver's own only
  asks the server to stop. Against a database that stops answering, neither ends the wait: in the final review, 10 of
  12 requests had no answer after 45 seconds. So the driver waits 5 seconds for any answer (`socketTimeout`) and 2 for
  its request to stop a query (`cancelSignalTimeout`, 10 if not set, and then a request in a query took 15 seconds
  instead of 7). A query that starts just before the transaction's 5 seconds are over can end 10 after its start. With
  the time to get a connection, up to 5 seconds where the pool checks an idle one first, the worst case is about 15.
- **Large objects are closed too.** Postgres lets every user store large objects, which are data outside all tables.
  The first version of V35 missed that, and its review found it by trying. V35 now takes the three functions that
  create one (`lo_creat`, `lo_create`, `lo_from_bytea`) away from everybody, and the right to make temporary tables too.
  Only a superuser can do the first, so since ADR 0010 `docker/postgres/roles.sql` does both before the migrations.
- **One request reads one state of the graph.** A build can replace the graph while a page is being read. So all queries
  of a request run in one `REPEATABLE READ` transaction (`@ReadsOneGraph`), and a page never mixes two builds. Neither
  side waits for the other, because the build deletes rows and does not truncate tables (ADR 0002).
- **How a place is picked can change without a new API.** The address and the form of the answer say nothing about it,
  and the documentation promises only a suggested place in the range. The code decides it in one line
  (`SuggestionRepository.PICK_ONE`). What a better pick needs to know about a place, such as a weight, comes from the
  pipeline as a column of `curated.suggestion` (ADR 0009): one migration and one changed query. A pick for one reader is
  something else. It needs to know that reader, so it would be a request of its own next to this one.
- **Today the pick is even and has no memory.** Every suggested place in the range is equally likely, because we have no
  measure yet of which one is better. (Since ADR 0011, 2026-12-26: places with a hook come first, and among them the pick is
  even. The others come only if none in the range has a hook.
  Since [ADR 0012](0012-nearby-and-little-known-places.md), 2026-12-26: one in four is a place without a hook.) The server does not remember what it has shown, because that would mean keeping
  something about each reader, and the API stores nothing. So the same place can come twice: 1 in 6 where only six
  places fit.
  Most answers lie near Seattle, because most places do: 1,028 of the 1,719 are within 20 km of downtown. Whoever wants
  to go farther gives a `minKm`.
- **The distance range does not use the position index of ADR 0002.** It measures the distance to every suggested place.
  Both ways were timed on the live database on 2026-12-25, read-only, with 1,719 suggested places and six ranges
  (median of 20 runs each, planning included):

  | Range | Every place measured | With the index |
  |---|---|---|
  | Downtown Seattle, 0 to 2 km | 4.2 ms | 52.2 ms |
  | Downtown Seattle, 10 to 20 km | 3.7 ms | 5.3 ms |
  | Downtown Seattle, 0 to 50 km | 4.1 ms | 7.3 ms |
  | Downtown Seattle, 0 to 200 km | 4.0 ms | 6.2 ms |
  | Port Townsend, 0 to 5 km | 3.7 ms | 1.6 ms |
  | North Bend, 0 to 5 km | 3.7 ms | 1.4 ms |

  So the index is not always slower: it wins for the two small ranges far from Seattle. But it saves about 2 ms
  there and costs 48 ms in the worst case, and a steady 4 ms is fast enough everywhere. The plan names a cause, that
  Postgres misjudges how few places are suggested; that was not checked again. The steady time should grow with the
  number of places. By that estimate it reaches about 50 ms at some 20,000, and then the index is worth another look.
  The index itself stays, because `build-graph` finds the `nearby` links with it.
  *Note, 2026-12-26:* the API uses it too now, for the places within 5 km of a page ([ADR 0012](0012-nearby-and-little-known-places.md)).
- **A client may send little, and may not go silent.** The address and the headers may have 8 KB together. No request has
  a body. If one comes all the same, the connection is closed after its first piece; Tomcat would read up to 2 MB. A
  client that is silent for 10 seconds in the middle of a request is given up; with Tomcat's own limit it would be 60.
  Tests hold these limits (`RequestLimitsIT`). They do not end every misuse: a client that announces a body and sends
  nothing still holds a thread for the 10 seconds, and one that sends a byte now and then is never silent. Against that
  helps only what stands in front of the API: a rate limit, and a limit for the whole time of a request.
- **The position of a reader is private.** It is used for the one query. It is not stored, not repeated in an error, and
  not logged as long as the log levels stay as they are set. That took work, because the libraries repeat what they are
  sent. A test found that an address Tomcat cannot decode (`?lat=…%zz`) had put the position into the log. It is a 400
  now and is not logged.

## Consequences

- **A migration can break the API.** If a table is not granted, the API answers 503. After a migration that changes a
  column the API reads, a kept connection still has the old query plan, and Postgres refuses it ("cached plan must not
  change result type"). Each such connection fails once with a 503, then it is replaced; a restart avoids that. Tried
  with 10 connections in use and one column type changed: 10 answers were 503, then none. An ordinary build needs no
  restart, because it replaces rows only.
- **The pipeline comes first.** `build-graph` must have run once with V34 and V35: V35 makes the user, and only the
  build fills the list of exceptions, which no trail may lead through. Until the first such build is promoted, the list
  is empty: a build that is blocked or fails leaves the old graph, and the API runs on it and says nothing. So the setup
  goes on only once a build says that the graph was promoted (README).
- **When to look again:** at stored pages, if 95 of 100 pages no longer come within the 50 ms that the spec wants; at the
  index, if there are many more suggested places.
- **This covers reading only.** Accounts and collections (M6) must write, and that needs a decision of its own.

### The connection budget

Postgres allows a fixed number of connections, and every running API keeps 10 (`maximum-pool-size`).

| | Connections |
|---|---|
| Postgres allows (`max_connections`, its default) | 100 |
| Reserved for superusers | 3 |
| The pipeline, while a job runs (the pool's default) | 10 |
| Kept free for an administrator and tools | 7 |
| **Left for the API** | **80, so 8 running at once** |

During an update the old and the new ones run side by side, so plan with 4. Then
`alter role curiosity_api connection limit 80` makes sure that the API never takes the pipeline's. Whoever changes one of
these numbers has to check the others.

What happens when connections are short:

- **More requests than connections:** a request waits up to 3 seconds for one, and then gets a 503. A page takes about
  10 ms, so a connection is free again soon.
- **More APIs than there is room for:** Postgres refuses the connections that are too many, and the API works on with the
  ones it has. Tried with a pool of 4 and 20 readers at once: with 2 connections, all 100 requests were answered. With
  none, all 100 got a 503, each after 3 seconds.
- **A connection breaks:** the pool drops it and opens a new one. In the final review all were cut at once: one request
  got a 503, and the next was fine.

### What hosting still needs

**Before anybody else can reach the API,** these things from the lists below must be done: the limit on connections, the
rate limits, and the allowed origins. The pipeline's password and user are done
([ADR 0010](0010-database-users.md)).

**The database**

- An administrator who runs `docker/postgres/roles.sql` before the first migration. It makes both users, installs PostGIS
  and closes the two locks of V35.
- A database that cannot be reached from the internet, and encrypted connections to it.
- A limit on the connections of `curiosity_api`, from the budget above.
- A check that the two locks are closed. All four answers must be `false`:

  ```sql
  select has_database_privilege('curiosity_api', current_database(), 'temporary'),
         has_function_privilege('curiosity_api', 'lo_creat(integer)', 'execute'),
         has_function_privilege('curiosity_api', 'lo_create(oid)', 'execute'),
         has_function_privilege('curiosity_api', 'lo_from_bytea(oid, bytea)', 'execute');
  ```

  Only a superuser can close the large object functions. A host that gives nobody one may leave them open. Then somebody
  has to decide whether that is acceptable.
- A dump moved to another server does not bring the users along, because `pg_dump` writes no roles. So `roles.sql` runs
  first, because the dump's `GRANT` and `OWNER` lines need the users. Tried in a throwaway database.
- Two things V35 does not stop: the role may still connect to other databases on the same server, and it can change its
  own password.

**The web server**

- Rate limits, and a limit for the whole time of a request. They belong in front of the API, in the proxy or at the
  host: with more than one API running, each would count for itself, and behind a proxy all requests seem to come from
  the proxy.
- The allowed origins (CORS): only the address of the web app. **This is no security boundary.** Browsers keep to it, and
  every other program ignores it. It is no sign-in either. What protects the data is the database user, and what protects
  the server are the limits.
- A proxy in front must close an idle connection before the API does, which is after 60 seconds (`keep-alive-timeout`).
  Else it may send a request over a connection that is just being closed.
- A decision whether the documentation page stays public. Today it is always on.
- `spring.web.resources.add-mappings` must not be set to `false`. Spring would then repeat unknown addresses in its
  answer and log them, and a mistyped address can hold a position.

**Logs without positions.** The position stands in the address of the request, so each of these could log it:

- the access log of Tomcat, which is off by default, and the log of a proxy in front of it;
- the API itself, once loggers are set to `debug` or `trace`. Tried: at `debug` Spring logs whole addresses, and at
  `trace` Spring's JDBC classes and the PostgreSQL driver log the values of a query. The rule is simple: no logger at
  `debug` or `trace` where others use the API;
- Postgres with `log_statement` or `log_min_duration_statement`. Both can log the values of a query
  ([documentation](https://www.postgresql.org/docs/17/runtime-config-logging.html)).
