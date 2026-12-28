# How a hook is written

A hook is the one or two sentences an app shows first about a place. Claude writes it in a Claude Code session, from the
place's stored Wikipedia article and nothing else. All of them are in
[`written-hooks.tsv`](../../pipeline/src/main/resources/hooks/written-hooks.tsv) (ADR 0011).

**The text** is the full article where `enrich` has stored one, otherwise its introduction ([ADR 0013](../adr/0013-full-articles.md)).

**The test:** would a curious person who reads only this sentence think about going?

## What it must do

- Name something to see, do, taste or stand in front of, or a story that changes how the place looks.
- Say only what the text says. No knowledge from elsewhere, also not if it is true.
- Be one sentence, two if the first is a short question. At most 160 characters, in plain words.
- Come with the exact words of the text it rests on. **They must carry every number and every name in the hook** that is not in the
  introduction or in the place's name. `build-graph` does not accept them from elsewhere in the article.
- Quote whole statements, at least three words each. A number or name quoted alone proves nothing: "40" is somewhere in almost every
  long article. The quoted words must say about the number or name what the hook says.

## When there is no hook

Most often because the text gives no reason to go. In doubt there is none. Never for:

- a private home or farm, unless the text says that visitors are welcome
- offices, apartments, stations and streets with nothing to do or see
- a place people only pass through on the way elsewhere, such as a ferry terminal. Dylan rejected the one for Colman
  Dock; the reason given here is Claude's reading of that.
- a shop or restaurant of which the text only says what kind it is
- a bar, restaurant, shop, hotel or museum of which the text tells only the past of the building. The hook must say something about
  what is there today. Dylan on a pub in an old library, 2026-12-27: "Why should I go there?"
- a town of which the text only says where it is and how many people live there
- a service for people in need, such as a shelter. It also goes on the list of places that are never suggested.

## What to avoid

- Praise without a fact: "a must-see", "hidden gem", "stunning".
- Opening hours, prices and anything else that goes out of date. The page has no way to know.
- Deaths, crimes and disasters as an attraction.

## Made clear while writing (2026-12-26)

These are Claude's readings of the rule, from 1,624 places:

- **The swap test:** if the sentence would fit a hundred other places with another name put in, it is too weak. "This chili
  parlor has been on television" is, and so is "volunteers run this museum".
- **A story from the past needs something that is still there.** "The tallest tower in the city for three years" is a record
  nobody can see. A first library or a former owner is no reason either.
- **Offices, apartments and stations** may have a hook if the text names something to see from the street or the platform: 33
  shades of brick, fishing lures that move in the wind.
- **A festival that comes back every year** may have a hook that says when it is. An event that is over may not.
- **If nobody may enter,** the hook says so, or there is none.
- **Two facts are not a cause.** "Because", "so" and "thanks to" only where the text says it.

Since the readers have the full article (2026-12-27):

- **A long article holds more old news.** An event, an exhibit or a dish counts only if the article describes it as still going on.
  "In 2013 the bar held a contest" is no promise for today.
- **What belongs to another place of ours stays with that place.** A town gets no hook about a lighthouse that has a line of its own.

**Somebody else than the writer reads every hook** with the whole text next to it, and corrects or drops it. They also
check the counts, because no program looks at a number in words ("two islands"). Of 710 hooks about one in five was corrected
or dropped.

## Which places may be suggested?

**The question** (Dylan, 2026-12-26): is there a reasonable, lawful way for an ordinary person to experience the thing that makes the
place interesting? The column `suggest` has the answer, for places with and without a hook. A `yes` without a hook comes up as a
lesser-known place (ADR 0012).

Ask in this order:

1. **What makes the place interesting?** Often the place itself: a park, a lake, a peak, a trail, a restaurant, a shop, a museum, a
   sculpture. Then a text that says little is no problem. For a building, a town or a neighborhood it is something particular.
2. **How does an ordinary person experience exactly that?** They see it, go in, walk it, taste it, hear it or take part.

| `suggest` | When |
|---|---|
| `yes` | There is a way, or there likely is one. Tours, reservations, tickets and guests count, and so do ruins on public land |
| `unknown` | Nothing we know makes the place interesting, or nothing speaks for a way in. Somebody would have to find out |
| `closed for now` | It is shut and likely to open again: a renovation, damage, a new operator. Or it is not open yet, but will be. With a date to look again |
| `no` | There is surely no way, or it is no place to go to |

Made clear by Dylan:

- **Likely is enough.** Now and then somebody finds a door closed.
- **It is about access, not about popularity, a long article or good looks.** "The text says too little" is never a reason for `no`.
- **A view from the street is not always enough.** It does not necessarily let anybody experience the history of a building.
- **Never:** private homes, private land without public access, restaurants that closed for good, schools below college.
- **A plain neighborhood is no reason to go** (Ravenna).

Claude's readings of that:

- **The view counts where the look is the point:** an unusual tower, a facade the text describes, a mural, a mountain. It does not count
  where the text only tells who once met, worked or lived inside. Then the place is `unknown`, unless something of the story can still
  be seen, such as an exhibit, a sign or a room that is open.
- **A peak or a glacier on public land is `yes`,** also if only climbers reach the top. A lake, a creek or an island is `yes` if anything
  speaks for a public shore, park, trail or ferry, otherwise `unknown`.
- **A restaurant, bar, shop, theater, library, community center or church that is in use is `yes`:** one can go in, which is what it is
  for.
- **A concert or a recording of the past counts only where one can still go in and hear or see something,** as in a music venue or a
  hall. At a hotel or an office it does not.
- **A campus is `yes`** if the text names something a visitor can see there. Offices, apartments, stations, malls, plain towns and
  neighborhoods are `unknown`, unless the text names something particular to see or do. A town that people visit for its old center or its
  waterfront is `yes` even if its text is thin, such as Coupeville. A community whose only draw is a park with a line of its own is `unknown`.
- **A place that moved while our position is the old address is `unknown`.** We would send people to the wrong door.
- **A road or trail that closes every winter is open.** A place is `closed for now` only while it is shut in its usual season.
- **`no` is also for what is no place to go to:** agencies, tribes, areas on a map, events that are over, hospitals, freeways, services for
  people in need, clubs for members, casinos, and shops for cannabis or sex. A display outside for everybody still counts, such as the
  Christmas lights at the Tulalip Resort Casino.
- **The reader's own knowledge counts for the access,** unlike for a hook. It must be sure knowledge.
- **Closed, private and off limits, a service for people in need, or a deadly event: also on the list `never`** in `application.yml`. A `no` or `unknown`
  alone still lets a trail lead through the place and does not hide its visit info.

- **Where music happened, the place has a music hook already.** Write one only if the music is no reason to go there today. It replaces the
  music hook.

**A hook needs a `yes`.** It names the thing that makes the place interesting, so it must be something one can experience. The one
exception is a place that is closed for now: it keeps its hook in the file, and nobody sees it until the place opens.

## Result of the trial

Dylan read 20 hooks of random new places on 2026-12-24 and found 19 good. The gate was 16. Of 10 random results from the full articles
they found 9 good on 2026-12-27. The gate was 8.
