# ADR 0011: Hooks are written by AI in advance, and every build checks them

- Status: Accepted by Dylan, 2026-12-26
- Date: 2026-12-26
- Changed by [ADR 0012](0012-nearby-and-little-known-places.md): a share of the random suggestions has no hook, and a written hook
  comes before a music hook
- Changed by [ADR 0013](0013-full-articles.md): a hook may also rest on the rest of the article, not only on its introduction
- Spec: `docs/superpowers/specs/2026-12-24-m4-api-design.md`, section 8, part 2
- Plan: `docs/superpowers/plans/2026-12-26-m4c-written-hooks.md`
- Replaces the picker of [ADR 0007](0007-story-picker-model.md), whose picks were never published
- Rule for the writers: [`docs/m4/hook-rule.md`](../m4/hook-rule.md)

## Decision

The hook of a place without a music hook is written by Claude Opus 5.6 in a Claude Code session, from the place's stored
Wikipedia summary. All of them are lines of one file, `pipeline/src/main/resources/hooks/written-hooks.tsv`. `build-graph`
checks each one against the current summary and publishes it only if it passes. No program asks a language model.

## Context

- Of 1,698 suggested places, 34 have a music hook. The others open with nothing that makes anyone want to go.
- [ADR 0007](0007-story-picker-model.md) let a small model copy the best sentence of a summary. 14 of 20 were good where 16
  were needed. An encyclopedia sentence is not written to make anyone go, so copying is the weak point.
- Writing brings a new risk: a language model can invent.
- Dylan judged 20 written hooks of random places on 2026-12-24. 19 were good, and 16 were needed.

## Options

### Where the hooks come from

The spec has this comparison in full. Written in advance won over a job that asks the paid API, because it costs nothing
extra, every hook can be read and corrected in a pull request, and every build gives the same result. The cost: a new place
has no hook until somebody writes one. The build names these places.

### Who writes and who checks

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | Many writers with about 100 places each, and a second reader for every hook | A fresh view for each batch, and somebody other than the writer compares each hook with its source. It costs more of the Claude plan. |
| B | One session writes everything | Cheaper. But its context fills up on the way, and nobody checks it. |

The model is the one from the trial. Another one would need another trial.

### What a random suggestion shows

*Note, 2026-12-26:* replaced by B, one in four, in [ADR 0012](0012-nearby-and-little-known-places.md).

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | Places with a hook first, others only if the range has none | Every answer gives a reason to go. The places without a hook rarely come by chance; they remain as pages, neighbors and ends of trails. |
| B | Mostly places with a hook, sometimes others | More variety, but some answers without a reason. |

## Rules worth defending

- *Note, 2026-12-27:* where the next point says "summary", the words may now be anywhere in the article
  ([ADR 0013](0013-full-articles.md)).
- **The build checks what a program can check.** The words a hook rests on must be in the summary, word for word, and so
  must its numbers in digits and its words with a capital letter. A hook that fails is left out and named. So an edit of the
  article removes a hook only if it touches those words.
- **The build names what is missing.** A suggested place with a summary, without a hook and without a line in the file is a
  place nobody has read yet. The check `written_hooks` warns and names it. It never blocks, because the graph itself is fine.
- **It cannot check the sense.** A true number in a wrong claim passes. So does a number in words ("two islands"), because
  it is usually an honest count that the summary does not state, a new name made of known words ("Mount Tacoma"), and any
  name at the start of a sentence or after a colon or an abbreviation. For that there are the second reader and Dylan's
  sample.
- **In doubt there is no hook.** The file then holds the reason, so nobody reads that place twice.
- **A reader is told.** The API marks these hooks as `written`, and its documentation asks a client to say that AI wrote
  them from the Wikipedia article. A hook is a changed version of the article's text, so it is under CC BY-SA 4.0 and links
  the article.
- **A broken file stops the program,** as with the reviewed name matches. Skipping a line quietly would hide a mistake.

## Consequences

- **After an `ingest` that brings new places,** someone writes hooks for those the build names (README, "Written hooks").
- **`has_hook` is a column of `curated.suggestion`,** filled by the build. How a place is picked stays one line in the API
  (ADR 0008).
- **The job `pick-stories`, its tables and the Claude API library had no use any more.** They were removed in a change of
  their own on 2026-12-27 (migration V37). That is the one exception to "raw data is only added to": Dylan chose to save the
  stored answers to a file and to drop their table, because nothing reads them.
