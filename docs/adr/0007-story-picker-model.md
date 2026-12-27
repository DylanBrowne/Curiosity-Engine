# ADR 0007: Claude Haiku picks the history sentence, although it missed the bar

- Status: **Superseded by [ADR 0011](0011-written-hooks.md) on 2026-12-26:** hooks are written in advance. Accepted by Dylan on
  2026-12-23. The same day the picks missed the check on real places twice, so no history sentence was ever published.
- **Removed on 2026-12-27:** the job `pick-stories`, its settings, its three tables and Anthropic's SDK. The rest of this text is as
  it was, so it describes code that is now only in the Git history (last in commit `70619dc`). Dylan has the 3,284 stored
  answers in a backup file, outside this repository.
- Date: 2026-12-23
- Spec: `docs/superpowers/specs/2026-12-23-m3c-reasons-to-go-design.md`, section 5

## Context

A place can show one sentence from its Wikipedia summary as a reason to go there. Something has to choose that sentence,
or say that there is none. The spec asked for a comparison before anything was built, with a bar set beforehand: at
least 80% of the picks are right, and at least half of the places that have a hook are found.

200 places were labeled. 60 were for tuning the instructions, 140 were used once, for the score; 33 of those have a hook.
Dylan made the first labels, then asked for AI to do it. Three separate readers (Claude Sonnet) followed one written rule
(`docs/m3c/story-label-rule.md`), and a mark counts if two of them made it.

## Result on the 140 places

| Candidate | Picks that were right | Places found | One pass over 3,284 places |
|---|---|---|---|
| Bar | 80% | 50% | |
| **Claude Haiku 5.5** | **24 of 31 (77%)** | **24 of 33 (73%)** | about $0.75 |
| `qwen3.5:4b`, local | 21 of 34 (62%) | 21 of 33 (64%) | free |
| Keyword rule | 7 of 31 (23%) | 7 of 33 (21%) | free |

**No candidate cleared the bar.** Haiku missed it by one pick. With 31 picks its true rate lies between about 60% and 89%,
so the test shows neither that it is good enough nor that it isn't.

- `qwen3.5:9b` was no better than the smaller model on the tuning places (8 of 13 right). Letting the small model think
  first took about 45 seconds a place, some 40 hours for all of them.
- Claude Opus 5.6 was a candidate in the spec but was not tested, see option B.
- The whole comparison cost about $0.06.

## Decision

Dylan chose to go on with Haiku and to let real picks decide.

| | Option | Trade-off |
|---|---|---|
| **A (chosen)** | Build it with Haiku, run it once, and show nothing until Dylan has read 20 random picks and at least 16 are good | Cheap, and it asks the real question: would someone go there? It relaxes the bar after the result was known. |
| B | Test Claude Opus 5.6 as well | Might pass. About $1.50 for the test and $15 to $35 for each full pass. |
| C | No history hooks | Safest, and what the first bar said. Loses the kind of reason that reaches the most places. |

**This moved the goalposts, and that is on record here.** What protects the reader is the second gate. It was in the spec
from the start and still stands: `build-graph` publishes only the hooks of a picker that `curiosity.stories.approved-picker`
names, and it names none until the 20 picks have been read. The check went from 50 picks to 20 because long judging made
the first labels worse. 20 picks are a rough check as well: 16 good ones fit a true rate from about 58% to 92%.

## Outcome of the check on real picks (2026-12-23)

The full run asked about 3,284 places and found 779 sentences. Dylan read 20 random ones, without the 60 places used for
tuning, and found **12 good. The gate asks for 16, so `approved-picker` stays empty and no history sentence is published.**

- 12 of 20 fits a true rate from about 36% to 81%. The labels had said 77%: following the written rule and making a person
  want to go are not the same thing.
- Five of the eight rejected picks belong to a business or a sports venue: a bookshop, a restaurant, a shopping mall, an
  office tower and a stadium. Only one of the twelve good ones does, a bar with live music. This was seen after the fact
  in 20 picks, so it is an idea to test on new picks, not a result.

**One second try, agreed with Dylan before it was made.** Shops, restaurants and bars, hotels, offices and companies, and
sports venues join the types that get no history sentence (`not-a-destination`). They were chosen by the names of the
types, before any new sentence was read. Museums, theatres, music venues and markets stay in, and so does any place with
one other type. 639 of the 779 sentences remain. The cost: landmarks that Wikidata types only as a skyscraper or a
stadium, such as Smith Tower, get none.

Dylan then read 20 new random picks, and again at least 16 had to be good. **14 were, so M3c ships without history
sentences.** There is no third try, because trying until a sample passes would prove nothing. 14 of 20 fits a true rate from
about 46% to 88%: the rule may have helped, but 20 picks can't show it.

**What stays:** the job, its stored answers and the gate, all tested and off by default. Another picker, for example a larger
model or instructions written from Dylan's 40 answers, needs a new prompt version or model name, new picks to read and its own
decision. The 40 places already read can't be used to judge it.

## Consequences

- **The tested request is the one that runs:** model `claude-haiku-5-5`, the instructions in
  `pipeline/src/main/resources/story/prompt-v1.txt`, effort `medium`, at most 2,000 tokens for an answer, and the same
  answer format. Changing any of them means a new prompt version, new answers and a new check.
- **New dependency:** Anthropic's official Java SDK, approved by Dylan. It brings Kotlin's library, OkHttp and Jackson 2,
  which the pipeline otherwise doesn't use. The alternative was our own HTTP client for signing in, retries and errors.
- **A run costs money,** so the picker is off unless `curiosity.stories.model` is set. Every answer is stored, and a
  place is asked again only when its text, the model or the prompt version changes. A second run over the same places
  asks nothing.
- **What leaves the machine:** a place's name, its description and its summary, all public text from Wikidata and
  Wikipedia. The credential comes from the environment or from `ant auth login` and is never logged.
- **The labels are AI's judgment, not a reader's.** Haiku and the readers are from one maker and may share a taste. Only
  Dylan's look at the picks tests that.
