# Hooks from full Wikipedia articles: Design

- Status: **Draft, waiting for Dylan's approval.** Dylan decided the goal and chose approach A on 2026-12-27.
- Date: 2026-12-27
- Bound by: ADR 0003 (raw first, revision check, drop guard), ADR 0010 (what the API may read), ADR 0011 (written hooks, and every
  build checks them), ADR 0012 (Dylan's definition of a place that may be suggested)
- Rule for the readers: `docs/m4/hook-rule.md`
- New ADR, written with the plan: 0013 (full articles are stored for the places that need them, and a hook may rest on them)

Items marked **(my call)** are Claude's choices, not Dylan's. Dylan can overrule any of them.

## Context and why

The app should give people reasons to go outside. 658 of the 1,584 suggested places open without one, and 846 more are left out as
`unknown`. For most of them the reason in the file is that the text says too little. But the pipeline stores only the introduction of
each Wikipedia article, so the text we read was often not all there is.

> I also want to read the full article for places that have no hook, and then write hooks from what's there. (Dylan, 2026-12-27)

### What was measured (2026-12-27)

- **1,525 places need reading:** every line of the file without a hook, except the answer `no`. That is 671 `yes`, 846 `unknown` and
  8 `closed for now`. 14 of the `yes` places do have a hook, the one about music. One more suggested place without a hook has no article at all.
- **24 random articles were fetched and judged** by Claude, by the rule. A hook looks possible for 6 of 8 `yes` places and for 3 of 16
  `unknown` ones. The sample is small, so these are directions and not forecasts.
- **9 of the 24 are hardly longer than their introduction** (fewer than 120 characters more, mostly headings). There Wikipedia has nothing else.
- **The full text begins with the introduction, word for word,** in all 24. The longest article (Everett, 86,000 characters) arrives whole.
- **The text to read is about 5.4 million characters,** estimated from the sample. That is about two and a half times the last sorting. Leaving
  out what cannot give a hook (see "The reading") brings it to roughly 4 million.
- **35 of the 1,525 articles were edited** in the three to five days since our copy.
- **Wikipedia allows 200 requests a minute** to a client that names a contact, and 10 to one that does not. The pipeline sends at most 60.

## Goals

1. Every place without a hook has been read with its full article, and has a hook where the article gives an honest one.
2. The `unknown` places are decided again by Dylan's definition, with what the full article says.
3. The promise of ADR 0011 stays: the build checks every published hook against the current text it rests on.
4. A new place gets its full article without anybody asking for it.

## Non-goals

- Places answered `no`, and places a rule drops anyway: schools, places that are gone, the list `never`.
- Rewriting the hooks we have.
- Other sources: official websites, Wikivoyage, Wikipedia in other languages. If Wikipedia does not say whether one can visit, and the
  reader does not surely know it, the place stays `unknown`.
- Showing the full article in the app, or giving the API access to it.

## Anti-goals

- **A high number of hooks as a goal of its own.** A weak hook is worse than none, and most `unknown` places will probably stay so.
- **An invented fact that gets through because a long text contains some matching word.**

## Approaches

| | Approach | Trade-off |
|---|---|---|
| **A (Dylan's choice)** | The full articles are stored in the database next to the introductions, and `enrich` fetches them | Most new code. In return every build checks every hook, an edit that removes the quoted words removes the hook, and new places get their article by themselves |
| B | Read once from a local folder, and the build trusts these lines | Least code. But nothing notices when a bar closes and its article changes, and new places need the script again |
| C | Full articles replace the introductions everywhere | One text per item. But about 3,900 requests, and it changes parts that work: the page and the rule for places that are gone both read the introduction |

## Design

### 1. Storing the articles

- **Migration V38** adds `raw.wikipedia_article`, built like `raw.wikipedia_page` (append-only, one row per title and payload), and
  `staging.wikipedia_article` with one row per place: `qid`, `revision_id`, the text, the run and the time. Both are new, so nothing existing changes.
- **Not in `curated`, and no right for the API (my call).** Only the build reads the text. `build-graph` already reads `staging` for the
  types of a place.
- **The request** is that of the introduction without `exintro`: plain text, one article per request, because the API gives no more.

### 2. Which articles `enrich` fetches

A place's article is needed if both are true:

1. **The place is suggested, or somebody could still decide that it is.** So the rules for suggestions do not drop it, or drop it only as
   `unknown`, `closed for now` or not read yet. `enrich` asks the existing rules (`SuggestionRules`) and does not repeat them. It leaves
   music moments and closing dates out of the question (my call), so it fetches a few articles too many, and the rule stays simple.
2. **The introduction does not already carry its hook:** the place has no line in the file, or a line without a hook, or a hook with a passage that is
   not in the introduction.

That is the 1,525 places today, at least 25 minutes at one request a second. Later runs fetch only what is new or was edited.
The second point also covers an edit that moves a sentence out of the introduction: the next `enrich` fetches the article, and the hook stays.

**Order inside the job:** introductions and images as today, then parse them in memory, then fetch the articles, then the drop guard, then write
`staging`. The articles come after parsing because the choice needs the current introductions. The revisions are known from the check at the start,
so there is no extra request for them. If the run breaks off, `raw` keeps what it has, and the next run goes on from there.

**Checks on what arrives** are those of the introduction: page missing, wrong Wikidata item, empty text. A rejected article is recorded with the
source `wikipedia-article`, so it cannot overwrite a rejection of the same place's introduction.

**Drop guard:** `article_count_drop` compares the articles that would be staged with those that are needed, at 80%, and `--accept-drop` overrides it. Without
it, a bug in the parser would take hundreds of hooks out of the app with only a warning. It compares with the needed ones and not with the last run
(my call), because the number that is needed falls whenever somebody answers `no`.

Rows in `staging.wikipedia_article` whose place no longer needs its article are deleted. `raw` keeps them.

### 3. How the build checks a hook

One rule for all hooks, old and new:

- **Every quoted passage** must be in the introduction or in the full article, word for word.
- **Every number in digits and every word with a capital letter** must be in the name of the place, the introduction, or **the quoted passages**.

So the rest of the article does not count for the second point. It must not: among tens of thousands of characters almost any name or small number can
be found somewhere, and the check would hardly catch an invented one. For the hooks we have, nothing changes, because their passages are in the introduction: all 918 pass the new rule, tried on 2026-12-27
against the live texts.

- **No new column in `written-hooks.tsv` (my call).** Where a passage stands is found out by looking. `revision_id` is the revision of the article that was read.
- **A hook whose article is not stored** is left out and named by the check `written_hooks`, under `quote`, as today. That happens if somebody
  writes one from an article before `enrich` has fetched it.
- **Suggestions, pages, the API and their texts do not change.** The page already says "Written by AI from the Wikipedia article" and links it.
  The rule that recognizes places that are gone keeps reading the introduction only.

### 4. The reading

In Claude Code sessions, not through the paid API, with Claude Opus 5.6, as in ADR 0011.

- **Left out at once:** places whose article has nothing beyond the introduction. A program compares the two texts after dropping the
  headings and the sections below. Their lines stay as they are.
- **Not shown to the readers:** References, Notes, External links, See also, Bibliography, Further reading, Demographics and census sections. The database keeps the whole text.
- **First reader,** a fresh one for each batch, with the full article, the present answer and its reason. They decide the place again and write a
  hook if there is an honest one. A `yes` place can become `no` or `closed for now` if the article shows it.
- **Second reader,** somebody else: every new hook and every changed answer, next to the article.
- **A trial batch of each kind first,** read closely by Claude, before the others start.
- **Claude reads what the second readers changed or dropped,** and looks up on the web the places that would be `closed for now`.
- **A place found to be private, off limits or closed for good also goes on the list `never`** in `application.yml`, as the rule says. Otherwise a trail
  could still lead through it.
- **The 14 places with a music hook** get a written one only if the music is no reason to go there today, because a written hook replaces it.
- **The controller checks each file with a script** that applies the rule of section 3, so no line fails later in the build.

**The rule changes in four points** (`docs/m4/hook-rule.md`):

1. The text is the full article, where there was only the summary.
2. The quoted passages carry every name and number of the hook that is not in the introduction.
3. Long articles hold more old news. An event counts if the article describes it as still going on; "in 2013 the bar held" is no promise for today.
4. What belongs to another place of ours stays with that place. A town gets no hook about a lighthouse that has a line of its own.

### 5. Going live

1. Build and test on the branch `full-articles`, then rehearse on a copy of the live database.
2. **Dylan runs `enrich`,** because it sends their contact. It adds the two tables and fetches the articles. The app does not change.
3. Claude reads the stored articles, read-only, and writes the lines.
4. Rehearsal with the new file: numbers, every page, random answers, `nearby`.
5. **The gate: Dylan reads 10 random results,** 5 hooks of places that were suggested before and 5 places that were `unknown` (my call, because sending
   people to a new place is the larger risk). If more than 2 are bad, nothing is published.
6. Dylan runs `build-graph`. Claude checks the live pages. Then the pull request.

Going back is simple: the old `written-hooks.tsv` and `application.yml`, and one `build-graph`. The two tables can stay, because nothing else reads them.

## A decision for Dylan after the reading: the 25% share

One in four random suggestions is a lesser-known place, one without a hook. This work makes that group smaller, so each of its places comes
up more often. How often, compared with a place that has a hook, at a share of 25%:

| Suggested with a hook | Without | A lesser-known place comes up |
|---|---|---|
| 926 (today) | 658 | 0.47 times as often |
| 1,226 | 418 | 0.98 times |
| 1,546 (if the sample is right) | 198 | 2.6 times |

Dylan's goal is that lesser-known places get meaningful exposure, not that they come first. The share is one setting. It stays at 25% in this work, and
Claude shows the real numbers before `build-graph`, so that Dylan can decide.

## Testing

- **Fetching:** the request has no `exintro` and asks for one title; a redirect is followed; a new revision is fetched again and an unchanged one is not; a run that
  broke off goes on.
- **Which articles are needed:** one test for each answer in the file, for no line, for a school, for a place on `never`, for a hook in the introduction, and for one whose
  passage is only in the article.
- **The drop guard** stops the run and leaves all of `staging` unchanged, the introductions too.
- **The check:** a passage in the article only; a number and a name that are in the article but in no quoted passage, which must fail; passages from both texts; no stored article.
- **All 918 hooks of today** are still accepted, with and without stored articles.
- **The API's database user cannot read** the new tables.
- **A full run** from the fake Wikipedia to a published hook that rests on the body of an article.

## Documents that change

`application.yml` (the list `never`), README ("Enrich and the drop guard", "Written hooks", the order of work for new places), `docs/m4/hook-rule.md`, ADR 0013, and notes in ADR 0011 and ADR 0012 that point to it.

## Risks

- **Reading costs a good part of the Claude plan,** more than the last sorting. The batches are independent, so the work can stop and go on in another session.
- **Long articles tempt to weak hooks:** there is always some fact. The swap test, the second reader and the gate stand against that.
- **Wikipedia can be out of date** about whether a place is open. That is so today, and likely open is enough (Dylan).

## Left to the plan

Names of classes and methods, the size of batches, how many readers run at once, and the exact words of messages.
