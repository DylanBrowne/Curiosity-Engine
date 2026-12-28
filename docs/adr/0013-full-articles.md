# ADR 0013: Places whose introduction says too little are read with their full article

- Status: Accepted, 2026-12-27. Dylan chose approach A, approved the design, read 10 random results and published the hooks.
- Date: 2026-12-27
- Changes: [ADR 0011](0011-written-hooks.md) (what a hook may rest on) and [ADR 0012](0012-nearby-and-little-known-places.md)
  (what the readers read)
- Spec: `docs/superpowers/specs/2026-12-27-full-articles-design.md`
- Plan: `docs/superpowers/plans/2026-12-27-full-articles.md`
- Rule for the readers: [`docs/m4/hook-rule.md`](../m4/hook-rule.md)

## Decision

`enrich` also fetches the full Wikipedia article of every place that needs one, and stores it in `raw` and `staging` next to the
introduction. The words a written hook rests on may stand anywhere in the article. `build-graph` looks for them in both texts at
every build.

## Context

- Hooks were written from the introduction of an article only. 658 suggested places have none, and 846 more are left out as `unknown`,
  because that short text does not say whether one can go there.
- In a sample of 24 full articles, a hook was possible for 6 of 8 places that are suggested without one, and for 3 of 16 that are
  `unknown`. 9 of the 24 articles say nothing beyond their introduction.
- The check of ADR 0011 compares a hook with the introduction. So it would leave out every hook from the rest of an article.

## Options (Dylan's choice)

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | Store the articles, and check every hook against them at each build | Two tables and a longer `enrich`. A hook goes away when its article changes, as today, and new places need no extra step |
| B | Read once from a local folder, and trust those lines | Least code. But nothing notices when a bar closes and its article changes |
| C | Full articles instead of the introductions everywhere | One text for each item. But about 3,900 requests, and the page and the rule for places that are gone both need the introduction |

## Which articles are needed

A place needs its article if both are true:

1. It is suggested, or somebody could still decide that it is: the rules for suggestions drop it not at all, or only as `unknown`, `closed
   for now` or not read yet.
2. Its introduction does not carry its hook already: it has no line in the file, a line without a hook, or a hook with a passage that is
   not in the introduction.

These are 1,527 of about 3,900 articles, counted on a copy of the live database on 2026-12-27. Two of them are closed places, because `enrich`
does not ask for closing dates. The second point also keeps a hook alive when an edit moves its quoted words out of the introduction. A name or
number of the hook that is not in the quoted words must still stay in the introduction.

## Rules worth defending

- **Only the quoted passages count, not the whole article.** The numbers and names of a hook must be in the place's name, the
  introduction or the passages it rests on. Somewhere in a long article one finds almost any of them, which proves nothing.
- **A passage must not cut a word or a number.** Otherwise "200 workers" out of "1,200 workers" would prove a wrong number.
- **A passage has at least three words.** Otherwise "40" quoted alone would prove any 40 in the hook. This makes a careless mistake harder and
  does not prove that the words fit: the second reader still has to compare them.
- **The introduction stays what it is.** The page shows it, and the rule for places that are gone reads it. A long article says "was"
  about many things.
- **The articles are not published.** They are not in `curated`, and the API has no right to read them.
- **The drop guard compares with what is needed, not with the last run.** Fewer articles are needed whenever somebody answers `no`, and
  that is no mistake. But if fewer than 80% of the needed ones are usable, the run stops. Otherwise a bug would take hundreds of hooks out of the
  app with only a warning.

## Consequences

- **The first `enrich` takes at least 25 minutes longer,** one request a second. Later runs fetch only what is new or was edited. A run
  that breaks off keeps what it has fetched, and the next one goes on from there.
- **A hook from the body of an article needs an `enrich` first.** If somebody writes one before its article is stored, the build
  leaves the hook out and names it.
- **A hook from the body of an article goes away when an edit changes its quoted words,** as one from the introduction does. The check
  `written_hooks` names the place.
- **If fewer places are without a hook, each of them comes up more often,** because their share of the random suggestions is fixed
  (ADR 0012). With the real numbers known, Dylan lowered it from 25% to 20% on 2026-12-27.
- **Raw text grows by about 5 million characters,** and by each edited article after that.

## Result

Live since 2026-12-27. The full articles of 1,153 places were read: 617 `unknown` ones and 536 that had an answer but no hook.

| | Before | After |
|---|---|---|
| Suggested places | 1,584 | 1,737 |
| with a hook | 926 | 1,361 |
| without a hook | 658 | 376 |
| Left out as `unknown` | 846 | 687 |

- **A full article seldom tells whether one can visit.** 164 of the 617 `unknown` places became a `yes`, 154 of them with a hook
  (25%), and 4 became a `no`. In the sample a hook was possible for 3 of 16.
- **It often gives a hook where one can.** 283 places that were suggested already got their first one.
- **372 more places have no text beyond their introduction.** Nothing was read again there.
- **Dylan found 9 of 10 random results good.** The limit was 8. The bad one told only the past of a building and nothing about the pub in it. Nine
  more like it were found and corrected, and the rule for the readers now names the case.
