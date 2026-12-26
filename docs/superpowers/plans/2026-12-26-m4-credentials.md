# M4 — The Database Credentials: Design and Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** No password stands in a file, and no program connects to the database as the superuser.

**Architecture:** One SQL script, `docker/postgres/roles.sql`, makes the database users and gives the pipeline's user what it needs. A new database runs it at its first start, an existing one once by hand, and both test suites run it too. The programs have no default password and stop at the start without one.

**Tech Stack:** as before. Nothing is added; `spring-boot-testcontainers` goes, because nothing uses it any more.

**Spec:** the design below. It follows from ADR 0008, "What hosting still needs". ADR 0010 (Task 3) records the decisions.

Dylan approved the options and tasks 1 to 3 on 2026-12-26, and task 4 separately the same day.

*Result, 2026-12-26.* Tasks 1 to 4 are done, and everything in task 4 came as expected. The final review found three things
that were fixed: a dump leaves out the schema `topology`, `roles.sql` looks only at Postgres's own names, and a changed
script needs a new container (ADR 0010).

## Design

**Why.** The superuser's password has been public since the first commit, and the pipeline works as this superuser. ADR 0008 wants both ended before anybody else can reach the API.

| Question | Chosen | Not chosen |
|---|---|---|
| How does the pipeline get a restricted user? | A new user, `curiosity_pipeline`, takes over the database and its tables in place, in one transaction | Restoring into a new volume: more steps for the same result. Two users, one for migrations and one for rows: the pipeline runs its own migrations, so it would hold both passwords |
| What happens to the superuser's password? | It is removed. `curiosity` stays as the administrator and works only inside the container, which asks for no password | A new password: a second secret, for a login that nobody needs |
| Where is the pipeline's password kept? | Nowhere. It is typed once for each terminal, as for the API | A file that Git ignores: plain text on the disk |

**Tried on 2026-12-26 in throwaway containers, with a copy of the live data:**

- A dump took 7 s (53 MB), restoring it 10 s, and all 44 tables had the same number of rows afterwards.
- `reassign owned` is refused for the first superuser ("required by the database system"), so the script moves the tables one by one. Running it twice does no harm.
- `build-graph` ran as the new user on the taken-over copy, and the graph was promoted.
- On a new database all 35 migrations run as the new user, also with the two locks of V35 closed before. V35 then only warns, because the script gives the pipeline's user the large object functions. ADR 0008 had the locks closed after the migrations.
- All 1,252 tests pass as the new user.

**What this does not protect.** The pipeline's user owns the tables, so a mistake in the pipeline can still delete data. Only a backup helps there. What it can no longer do: run programs on the database server, read its files, change its settings, or make and change users.

**Not part of this:** the connection limit of `curiosity_api`, rate limits, allowed origins, encrypted connections. They wait for the choice of a host.

## Global Constraints

- **No password** in code, configuration, tests, docs, logs or the chat. Tests make a random one for each run.
- **Applied migrations are not edited.** Flyway would refuse the database.
- **The live database is not touched** in tasks 1 to 3. Read-only checks are allowed.
- **Names:** administrator `curiosity`, pipeline `curiosity_pipeline`, API `curiosity_api`, database `curiosity`.
- **Variables:** `CURIOSITY_DB_USER` and `CURIOSITY_DB_PASSWORD` mean the pipeline's user only. `docker-compose.yml` reads no variable.
- **Commits:** one per task on `m4-credentials`, each ending with the `Co-Authored-By` line. No push without asking Dylan.
- **Tests:** never weaken one. `./gradlew build` is green at the end of every task.

## Review Focus

1. **The script fails in the middle.** Nothing may change. It is one transaction (Task 1: `aFailureChangesNothing`).
2. **The script runs a second time.** Nothing may change or fail (Task 1: `takesOverAnExistingDatabase` runs it twice).
3. **A test meets the real database,** because it falls back to `localhost:5432`. Task 2: the start test uses an address where nothing answers.
4. **The pipeline starts without a password.** It must name the variable, not try to log in with the text `${CURIOSITY_DB_PASSWORD}` (Task 2: `doesNotStartWithoutAPasswordAndNamesWhatIsMissing`).
5. **PowerShell breaks a dump.** Its `>` changes the bytes. The README writes the dump inside the container and copies it out (Task 3).

---

### Task 1: One script for the users, and tests that use them

**Files:**
- Create: `docker/postgres/roles.sql`
- Create: `pipeline/src/test/java/com/curiosityengine/pipeline/DatabaseUserIT.java`
- Modify: `pipeline/build.gradle.kts`, `api/build.gradle.kts`, `PostgresTestBase.java`, `ApiTestBase.java`

**Interfaces:**
- Produces: `roles.sql`, run by a superuser who is connected to the pipeline's database. It is one transaction and may run again. Afterwards:
  - `curiosity_pipeline` and `curiosity_api` exist, may log in and have no password;
  - PostGIS is installed;
  - `curiosity_pipeline` owns the database, the schemas `raw`, `staging`, `curated` and `ops` with their tables and views, and `public.flyway_schema_history`, as far as they exist;
  - everybody but `curiosity_pipeline` has lost the right to temporary tables and to `lo_creat(integer)`, `lo_create(oid)` and `lo_from_bytea(oid, bytea)`.
- Produces: both `processTestResources` tasks copy `roles.sql` to the root of the test classpath. The containers run it at their first start as `/docker-entrypoint-initdb.d/20-roles.sql`, after the image's own `10_postgis.sh`.
- Produces: `PostgresTestBase.POSTGRES`, open to subclasses. Its superuser is the container's own user.

- [ ] **Step 1: Write the failing tests** in `DatabaseUserIT extends PostgresTestBase`:
  - `isNoAdministrator`: `current_user` is `curiosity_pipeline`; none of `rolsuper`, `rolcreaterole`, `rolcreatedb`, `rolreplication`, `rolbypassrls`; member of no role.
  - `cannotLeaveTheDatabase`: "permission denied" for `copy (select 1) to program 'true'`, `select pg_read_file('/etc/passwd')`, `create role intruder`, `alter role curiosity_api password null` and `alter system set log_statement = 'all'`.
  - `ownsWhatTheMigrationsMade`: no table, view, sequence or schema of the four schemas has another owner.
  - `takesOverAnExistingDatabase`: a second database in the same container, made from `template0` and migrated by the superuser, as the live one was. After the script ran twice, nothing in the four schemas belongs to the superuser, Flyway as `curiosity_pipeline` validates and finds nothing to migrate, a row can be written to `ops.pipeline_runs`, and `curiosity_api` may read exactly as many tables as before.
  - `aFailureChangesNothing`: in a third database, a table `raw.locked` makes the script fail (an event trigger refuses `ALTER TABLE` on it). Afterwards the database and the schemas still belong to the superuser.
- [ ] **Step 2: Run them.** Expected: `isNoAdministrator` fails, because the tests connect as the superuser `test`.
- [ ] **Step 3: Write `roles.sql`,** copy it to both test classpaths, and connect `PostgresTestBase` as `curiosity_pipeline` through `@DynamicPropertySource`. The password is a random UUID. `ApiTestBase` runs the migrations and writes its test data as `curiosity_pipeline`.
- [ ] **Step 4: Run all tests.** Expected: green, 1,252 plus the new ones.
- [ ] **Step 5: Commit** `feat(m4): the pipeline has a database user of its own`.

### Task 2: No default password

**Files:**
- Modify: `docker-compose.yml`, `pipeline/src/main/resources/application.yml`, `PipelineApplication.java`
- Create: `pipeline/src/test/java/com/curiosityengine/pipeline/PipelineApplicationTest.java`
- Delete: `.env.example`

**Interfaces:**
- Consumes: `docker/postgres/roles.sql` (Task 1).
- Produces: `spring.datasource.username` is `${CURIOSITY_DB_USER:curiosity_pipeline}`, `spring.datasource.password` is `${CURIOSITY_DB_PASSWORD}`. `PipelineApplication(@Value("${spring.datasource.password}") String password)`, as in `ApiApplication`.
- Produces: `docker-compose.yml` with fixed names, `POSTGRES_PASSWORD_FILE: /proc/sys/kernel/random/uuid` (a random password that nobody sees, used only when a new database is made) and `roles.sql` mounted read-only as `/docker-entrypoint-initdb.d/20-roles.sql`.

- [ ] **Step 1: Write the failing test** `doesNotStartWithoutAPasswordAndNamesWhatIsMissing`, like the API's in `DatabaseConnectionIT`: without the environment variables, with `spring.datasource.url=jdbc:postgresql://127.0.0.1:9/none`, the failure's stack trace contains `CURIOSITY_DB_PASSWORD`.
- [ ] **Step 2: Run it.** Expected: FAIL, another failure or none is reported.
- [ ] **Step 3: Change the three files,** delete `.env.example`.
- [ ] **Step 4: Run all tests.** Expected: green.
- [ ] **Step 5: Start the real `docker-compose.yml`** under another project name and port, next to the live database. Expected: healthy; both users exist without a password; a login over the port as `curiosity` with the old default password is refused. Remove that project with its volume.
- [ ] **Step 6: Commit** `feat(m4): no default password`.

### Task 3: Documentation

**Files:**
- Create: `docs/adr/0010-database-users.md`
- Modify: `README.md`, `docs/adr/0008-separate-read-only-api.md`, `docs/superpowers/plans/2026-12-19-m1-pipeline-foundation.md` (roadmap row M4)

- [ ] **Step 1: ADR 0010,** status "Proposed": the three decisions with their options, what the users may and may not do, how an administrator works, what a restored dump needs, and what it does not protect. The written hooks get ADR 0011.
- [ ] **Step 2: ADR 0008:** the points that are done leave the hosting list and point to ADR 0010. The order "locks after the migrations" is corrected.
- [ ] **Step 3: README:** the setup of a new database with both passwords, for bash and PowerShell; the variables of the pipeline; how an existing database is backed up and taken over; how a backup is restored.
- [ ] **Step 4: Run every command of the README's new parts** against a throwaway project of `docker-compose.yml`.
- [ ] **Step 5: Commit** `docs(m4): the database users`.

### Task 4: The live database (needs a second yes from Dylan)

No job and no API may run. Claude does steps 1 to 3 and 6, Dylan steps 4 and 5.

- [ ] **Step 1: Backup** to `C:\Users\dylan\curiosity-backups`, restored into a throwaway container; the row counts of all tables are equal.
- [ ] **Step 2: `docker compose up -d`.** The container is made anew with the new settings, the volume stays. The old password still works at this point.
- [ ] **Step 3: Run `roles.sql`.** Check the owners, and that `curiosity_api` still reads 13 tables.
- [ ] **Step 4: Dylan sets the password:** `\password curiosity_pipeline` in psql.
- [ ] **Step 5: Dylan runs `build-graph`.** Expected: promoted, 96 exceptions found, 1,698 suggested.
- [ ] **Step 6: Remove the old password:** `alter role curiosity password null`. Expected: a login over the port as `curiosity` with the old default password is refused, and the API still works.
- [ ] **Step 7: Way back,** if step 3 or 5 fails: the script is one transaction, so a failure changes nothing. After it, `curiosity` can still do everything from inside the container, and the backup holds the state before.

### Task 5: Pull request

- [ ] **Step 1: Ask Dylan before the push.** The description names the decisions and the two commits that were already on the branch (ADR 0008 accepted, two Navy ships not suggested). Dylan opens and merges it.
