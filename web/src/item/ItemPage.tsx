// The screen of a place or topic: the way back at once, and the page when its answer is there.
import { useEffect, useLayoutEffect, useRef, useState, useSyncExternalStore, type Ref } from 'react'
import { Link, useLoaderData, useRevalidator } from 'react-router'
import type { Page } from '../api/client.ts'
import { announce } from '../frame/announce.ts'
import { useHeading } from '../frame/useHeading.ts'
import { Wait } from '../frame/Wait.tsx'
import { SourceLink } from '../parts/ExternalLink.tsx'
import { words } from '../words.ts'
import { About } from './About.tsx'
import { Books } from './Books.tsx'
import { Connected } from './Connected.tsx'
import { GoingThere } from './GoingThere.tsx'
import { Hero } from './Hero.tsx'
import { Music } from './Music.tsx'
import { Nearby } from './Nearby.tsx'
import { pages, type Answer, type loadItem } from './pages.ts'
import { connections, fromWikidata } from './relations.ts'
import './ItemPage.css'

export function ItemPage() {
  const { qid, found } = useLoaderData<typeof loadItem>()
  // Each item starts anew.
  return <Item key={qid} found={found} />
}

function titleOf(answer: Answer | null): string {
  if (answer === null) return words.name
  if (answer === 'notFound') return words.item.unknown
  if (answer === 'failed') return words.trouble.notLoaded
  return answer.label
}

function Item({ found }: { found: ReturnType<typeof loadItem>['found'] }) {
  const waiting = found instanceof Promise ? found : null
  // The last answer, and which request it was for.
  const [came, setCame] = useState<{ from: Promise<Answer>; answer: Answer } | null>(null)

  useEffect(() => {
    // An answer for a page that was left changes nothing on the screen.
    let wanted = true
    void waiting?.then((answer) => {
      if (!wanted) return
      setCame({ from: waiting, answer })
    })
    return () => {
      wanted = false
    }
  }, [waiting])

  // While it is tried again, what went wrong stays, with its button.
  const answer = found instanceof Promise ? (came?.answer ?? null) : found
  const busy = waiting !== null && came !== null && came.from !== waiting
  const heading = useHeading(titleOf(answer))
  const revalidator = useRevalidator()
  const retried = useRef(false)

  // What came is said by its title, unless its heading has just got the focus and is read out for
  // that. A page opened by its address moves no focus, so "Loading the page" would be the last thing
  // heard. This effect comes after the one of useHeading, which moves the focus.
  useEffect(() => {
    if (came && document.activeElement !== heading.current) announce(titleOf(came.answer))
  }, [came, heading])

  function retry() {
    if (busy) return
    retried.current = true
    void revalidator.revalidate()
  }

  useLayoutEffect(() => {
    if (!retried.current || answer === null || answer === 'failed') return
    retried.current = false
    // The button is gone and would leave the focus nowhere.
    if (document.activeElement === document.body) heading.current?.focus()
  })

  return (
    <article className="page">
      <Link className="back" to="/">
        <svg viewBox="0 0 16 16" width="16" height="16" aria-hidden="true">
          <path d="M10 3 5 8l5 5" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
        <span>{words.item.back}</span>
      </Link>
      {answer === null && <Wait what={words.item.loading} />}
      {answer === 'failed' && (
        <div className="went-wrong">
          <h1 ref={heading} tabIndex={-1}>
            {words.trouble.notLoaded}
          </h1>
          <button type="button" className="button" aria-busy={busy} onClick={retry}>
            {words.trouble.retry}
          </button>
          {busy && <Wait what={words.item.loading} />}
        </div>
      )}
      {answer === 'notFound' && (
        <div className="went-wrong">
          <h1 ref={heading} tabIndex={-1}>
            {words.item.unknown}
          </h1>
          <p>
            <Link to="/">{words.nothingHere.back}</Link>
          </p>
        </div>
      )}
      {typeof answer === 'object' && answer !== null && <Body loaded={answer} heading={heading} />}
    </article>
  )
}

function Body({ loaded, heading }: { loaded: Page; heading: Ref<HTMLHeadingElement> }) {
  // Other places nearby change the held page while it is on the screen.
  const held = useSyncExternalStore(pages.subscribe, () => pages.entry(loaded.qid))
  const page = held?.page ?? loaded
  const location = page.suggested ? page.location : null
  const terms = connections(page.connected, page.trails)

  return (
    <>
      <Hero page={page} heading={heading} />
      <Music page={page} />
      {page.summary && (
        <About summary={page.summary} unfolded={held?.unfolded ?? false} onUnfold={(open) => pages.unfold(page.qid, open)} />
      )}
      {location && <GoingThere page={page} location={location} />}
      <Nearby page={page} held={held} />
      <Connected page={page} terms={terms} />
      <Books books={page.books} />
      <p className="credit data">
        <span>{words.item.data(location !== null, page.nearby.length > 0, fromWikidata(page.connected, page.trails))}</span>
        <SourceLink source={page.source} />
      </p>
    </>
  )
}
