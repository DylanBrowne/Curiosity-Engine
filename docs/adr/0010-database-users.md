# ADR 0010: Each program has a database user of its own, and no password stands in a file

- Status: Proposed. Dylan approved the three choices below on 2026-12-26.
- Date: 2026-12-26
- Plan: `docs/superpowers/plans/2026-12-26-m4-credentials.md`. The measurements are from there.

## Decision

| User | Who uses it | What it may do | Password |
|---|---|---|---|
| `curiosity_pipeline` | The pipeline | Owns the database and its tables. No superuser | Set once with `\password`, typed once for each terminal |
| `curiosity_api` | The API | Read 13 tables of `curated` ([ADR 0008](0008-separate-read-only-api.md)) | The same way |
| `curiosity` | An administrator, by hand | Everything, it is the first superuser | None that anybody knows. It works inside the container, where Postgres asks for none |

One script, `docker/postgres/roles.sql`, makes the two users and gives them their rights. A new database runs it at its
first start, an existing one once by hand, and the tests of both programs run it too.

## Context

- The pipeline worked as the superuser `curiosity`. Its default password `curiosity` stood in three files of a public
  repository, and it stays in the Git history. Deleting it from the files does not help; a database that no longer
  accepts it does.
- A superuser can do more than change tables: run programs on the database server, read its files, change its settings
  and every other user.
- Postgres does not let the first superuser of a server give that up. So the pipeline needs a new user.
- Setting another `POSTGRES_PASSWORD` changes nothing in an existing database. The image reads it only when it makes a
  new one.

## Options

### How the pipeline gets its user

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | A new user takes the tables over in place | One transaction: if anything fails, nothing has changed. The old superuser stays, but no program uses it. |
| B | Load a backup into a new volume that was set up with the right users | The old volume would be a perfect way back. But it is more steps for the same result, and the script is needed for new databases anyway. |
| C | Two users for the pipeline: one runs the migrations, one only changes rows | The strictest. But the pipeline runs its own migrations at each start, so it would hold both passwords, and every migration would have to grant its tables. |

### The administrator's password

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | None | Nothing to keep and nothing to leak: `curiosity` cannot log in over the port at all. The cost: a database tool on the computer has to use `curiosity_pipeline`. |
| B | A new one | A second secret, for a login that nobody needs. |

### Where a program gets its password

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | An environment variable, typed for each terminal without being shown | No copy on the disk. The cost: typing it again in every new terminal. |
| B | A local file that Git ignores | More convenient, but plain text on the disk, and one wrong `git add -f` or one backup of the folder away from others. |

## Rules worth defending

- **Whoever can start a command in the container is the administrator.** Postgres asks for no password there; that is how
  the image is set up. It is no new hole: whoever may use Docker on this computer can read the database's files anyway.
- **The tests connect as the real users.** A migration that needs a superuser fails in the build and not on the day it
  runs. Such a step belongs in `roles.sql`, and an administrator runs that again, after
  `docker compose up -d --force-recreate`: a running container cannot read a file that was replaced (tried on Windows).
- **An administrator does not look at data as `curiosity`.** Whoever owns a database can put a table or function of its
  own in front of Postgres's own, and it runs with the rights of whoever uses it. In a test, a view made by the pipeline's
  user ran as the superuser when `roles.sql` ran again. The script now looks only at Postgres's own names. A query typed
  by hand has no such guard, so data is read as `curiosity_pipeline` (README).
- **A new database gets a random administrator password** (`POSTGRES_PASSWORD_FILE: /proc/sys/kernel/random/uuid`). The
  image refuses to start without one. The kernel gives a new value at each read, so nobody has ever seen it.
- **The locks of V35 are closed before the migrations.** V35 takes large objects and temporary tables away from
  everybody. For the first it needs a superuser, so `roles.sql` does it. The pipeline's user gets the three large object
  functions by name; without any right on them, the `revoke` in V35 would be an error and not a warning. So V35 prints
  three warnings in a new database, and they are expected.
- **The pipeline's user owns the database** and not only the tables, because it creates the schemas, and `enrich-osm` uses a
  temporary table.

## Consequences

- **A mistake in the pipeline can still delete data.** Its user owns the tables, so it may empty and drop them. Against that
  only a backup helps, and nothing makes one by itself yet.
- **A dump holds no users.** So the script comes first and the dump second. It leaves out the schema `topology`: the image
  makes it in every new database, and a dump that brings it along is refused there. A dump from before the takeover puts the tables
  back under `curiosity`; then the script runs once more afterwards. The README has the commands.
- **A host may give nobody a superuser.** Then parts of `roles.sql` do not work there, see ADR 0008.
- **When to look again:** at option C, if somebody else than the pipeline runs the migrations, for example a deployment.
