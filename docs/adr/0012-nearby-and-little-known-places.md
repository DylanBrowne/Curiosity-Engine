# ADR 0012: The app leads only to places you may go to, and the lesser-known ones get a share

- Status: Proposed. Dylan made the choices marked below on 2026-12-26.
- Date: 2026-12-26
- Changes: [ADR 0011](0011-written-hooks.md) (random suggestions) and the spec, sections 3, 6 and 7
- Plan: `docs/superpowers/plans/2026-12-26-m4d-nearby-and-little-known.md`
- Rule for the readers: [`docs/m4/hook-rule.md`](../m4/hook-rule.md), "Places without a hook"

## Decision

The `nearby` list of a page shows up to 8 places within 5 km that may be suggested, 6 with a hook and 2 lesser-known ones.
They are picked anew at each request: one at random from the first kilometer, one from the second, up to the fifth, then again
from the first. Each of the two kinds takes its own turns, so the 2 lesser-known ones come from the two closest kilometers that have
any. One in four random suggestions is a lesser-known place. Whether a place may be suggested takes a reader's yes: you can, or
likely can, legally go there or see it. Where music happened, the music moment is enough.

## Context

- `nearby` listed the 8 closest places as they are on the map. Of the entries on pages with a hook, 17% had a hook and 41% were
  only a name. Wedgwood Rock listed a private house, a middle school and a closed restaurant.
- Random suggestions showed a place without a hook only if the range had none with one. So 1,003 places hardly ever came up,
  among them the Blue Moon Tavern, whose article says little more than that it is a tavern.
- "No hook" means two things: the text says too little, or the place is no destination. The app could not tell them apart.

## Options

### What `nearby` shows (Dylan's choice)

| | Option | Trade-off |
|---|---|---|
| A | Everything, as on the map | Honest about the surroundings, but mostly no reason to go |
| B | Everything except schools and the exceptions | Removes only 4% of the entries |
| C | Only places with a hook | Every entry is a reason, but lesser-known places never come up |
| **D (chosen)** | Places with a hook, and a share of lesser-known ones | Some of them will be duds. In return there are places nobody would have found |

### How they are picked (Dylan's choice)

| | Option | Trade-off |
|---|---|---|
| A | Fill up from the closest kilometer | In town nothing beyond 1 km ever shows, and elsewhere the list is the same every time |
| **B (chosen)** | One of each kilometer in turn | Not everyone has the same experience from the same place. Fewer of the places right next door are shown |

### Who decides that one may go there

| | Option | Trade-off |
|---|---|---|
| A | A list of exceptions, as so far | Only what somebody noticed is on it. Hundreds of entries would fill the configuration |
| **B (chosen)** | A column in the file with the hooks, for every place that was read | One place for all that was found out by reading. A place nobody has read is not suggested |

## Rules worth defending

- **In doubt about the interest a place stays, and likely open is enough** (Dylan). That is where the gems are. Only what is
  surely not available goes, and what nothing speaks for a way into. The price: now and then somebody finds a door closed.
- **No trespassing, also not to a gem.** Ruins on public land, tours and a view from the street are in.
- **Trails go around schools, around what is gone, closed or private, and around services for people in need.** What the rules cannot
  see is on the list `never`: 46 places joined it: 43 found by reading, and two recording studios and a radio
  station that have a music hook but likely no way in (Dylan). A place that is only no destination may be a link on the way, as a
  library system links its libraries. It is never the end of a trail.
- **A photo is not needed.** A place is not worse because nobody has photographed it.
- **`connected` stays complete.** It states facts, such as who built a school. It is not a suggestion.
- **The mix is one setting,** `curiosity.api.little-known-share`, for `nearby` and for random suggestions.

## Consequences

- **A page differs at each request,** so it is sent with `Cache-Control: no-store`.
- **A new region shows nothing until somebody has read its places,** except those with a music moment. The build names the
  places nobody has read yet. It does not name those with a music hook: nothing is missing on their page.
- **Distances are straight lines.** A place across the water can look close.
- **1,169 places without a photo wait to be read.** Dylan put that off on 2026-12-26. Until then the check `written_hooks`
  warns, and its list of ten names can hide a new place among them. The count shows it.
- **Fewer places are suggested: 1,062 instead of 1,698** (live since 2026-12-26). 633 of the 1,002 places without a hook in the file are left out,
  among them 92 found earlier. The first build with this file therefore needs `--accept-drop`, because the guard blocks a loss
  of more than 20%.
- **Fewer pages have a trail,** because there are fewer places for one to end at: 558 of the 1,062 suggested places, against 623 of
  the same places before.
