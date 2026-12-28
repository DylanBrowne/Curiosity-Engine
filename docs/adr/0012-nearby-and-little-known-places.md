# ADR 0012: The app leads only to places you may go to, and the lesser-known ones get a share

- Status: Accepted by Dylan, 2026-12-27. Dylan made the choices marked below on 2026-12-26.
- Date: 2026-12-26
- Changed by [ADR 0013](0013-full-articles.md): the readers read the full article where the introduction says too little
- Changes: [ADR 0011](0011-written-hooks.md) (random suggestions) and the spec, sections 3, 6 and 7
- Plans: `docs/superpowers/plans/2026-12-26-m4d-nearby-and-little-known.md` and `2026-12-26-m4e-suggestible.md`
- Rule for the readers: [`docs/m4/hook-rule.md`](../m4/hook-rule.md), "Which places may be suggested?"

## Decision

The `nearby` list of a page shows up to 8 places within 5 km that may be suggested, 6 with a hook and 2 lesser-known ones.
They are picked anew at each request: one at random from the first kilometer, one from the second, up to the fifth, then again
from the first. Each of the two kinds takes its own turns, so the 2 lesser-known ones come from the two closest kilometers that have
any. One in four random suggestions is a lesser-known place (one in five since 2026-12-27, see below). Whether a place may be suggested takes a reader's yes: you can, or
likely can, experience there what makes the place interesting. Where music happened and nobody has read about the place, the music
moment is enough.

## What "may be suggested" means

Dylan's definition, 2026-12-26, after the first live run:

> A place is suggestible when there is a reasonable, lawful way for an ordinary person to experience the thing that makes the
> place interesting.

- **It is about legitimate public access,** not about popularity, how well a place is documented, or how attractive it seems.
- **Standing outside a building is not always enough.** It does not necessarily let anybody experience the building's history.
- **Closed for now is not closed for good.** A restaurant under renovation is not the same as one that closed five years ago.

So the file has four answers. The first sorting on the same day had only asked whether one can legally go there or see it, and knew only
`yes` and `no`. All its places were read again, except those on the list `never`, and so were the 1,169 without a photo.

| `suggest` | Meaning | Suggested | A trail may lead through it | Places |
|---|---|---|---|---|
| `yes` | There is a way, or there likely is one | yes | yes | 1,579 |
| `unknown` | Nothing we know makes it interesting, or nothing speaks for a way in | no | yes | 846 |
| `closed for now` | Shut, and likely to open again, or not open yet. With a date to look again | no | no | 18 |
| `no` | There is surely no way, or it is no place to go to | no | yes, unless it is on `never` | 416 |

- **A closed place never comes back by itself.** When its date has come, the build warns and names it, and somebody finds out. The Egyptian
  Theater in Seattle shows why: it was on the list `never` as closed, and it opened again in December 2026.
- **The readers' knowledge has limits.** They had no network. Doubtful cases were looked up: there is no road to Mowich Lake since
  the Fairfax Bridge closed for good in 2025, so the ten places around it are closed for now. The 90 restaurants,
  bars and shops that OpenStreetMap does not show were looked up one by one: two had closed for good, and the position of four was an old
  address. For many others the web shows only that nothing speaks against them.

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
  see is on the list `never`: 43 places joined it after the first sorting, 83 after the second, and two recording studios and a radio
  station that have a music hook but likely no way in (Dylan). A place that is only no destination may be a link on the way, as a
  library system links its libraries. It is never the end of a trail.
- **A written hook comes before a music hook.** A saxophonist once played at the art museum, but nobody can experience that
  there. For such a place somebody writes a hook about what one finds there today. The music moments stay on its page.
- **A photo is not needed.** A place is not worse because nobody has photographed it.
- **`connected` stays complete.** It states facts, such as who built a school. It is not a suggestion.
- **The mix is one setting,** `curiosity.api.little-known-share`, for `nearby` and for random suggestions. It can be changed at the start
  of the program, without a change to the code.
- **25% is a starting value, not a rule of the product** (Dylan). The goal is that lesser-known places get meaningful exposure. A fixed
  share does not promise that: among 370 of them, one came up 62% as often in the random suggestions as a place with a hook. Among the 658
  of today it is 47%. At a share of 35% it would be 76%, and at 42% both would come up equally often.
  *Note, 2026-12-27:* the share is 20% now (Dylan). The hooks from full articles ([ADR 0013](0013-full-articles.md)) leave 376 lesser-known
  places next to 1,361 with a hook. At 25% each would come up 1.2 times as often as a place with a hook, at 20% it is 0.9 times.

## Consequences

- **A page differs at each request,** so it is sent with `Cache-Control: no-store`. What follows from that:
  - The address of a place stays the same and can be shared, but a list cannot. A saved or shared list has to store its places.
  - The API does not remember what it has shown, so places can come again. The interface (M5) should remember, and keep its list when
    somebody goes back.
    *Note, 2026-12-27:* it will send the IDs of the places it has shown, and the API leaves them out
    ([ADR 0014](0014-web-app-and-its-map.md)). The places nearby have a request of their own for that. A second new request
    picks places in a part of the map with the same mix, and with fields in place of kilometers.
  - Programs can ask for new lists without end. A limit on requests has to come before the app is hosted (ADR 0008).
- **A new region shows nothing until somebody has read its places,** except those with a music moment. The build names the
  places nobody has read yet. It does not name those with a music hook: nothing is missing on their page.
- **Distances are straight lines.** A place across the water can look close.
- **1,584 places are suggested,** 926 with a hook and 658 without (live since 2026-12-27). There were 1,698 before this
  decision and 1,062 after the first sorting. Since [ADR 0013](0013-full-articles.md) there are 1,737, 1,361 with a hook and 376 without.
- **The list `never` has 224 entries.** It holds what a trail must not lead through. Should it grow much further, a fifth answer in the file
  would be the better place for it.
- **Fewer pages have a trail** than before this decision: 862 of the 1,584 (54%), against 60%.
