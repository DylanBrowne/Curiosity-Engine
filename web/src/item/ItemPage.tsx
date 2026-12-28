// The screen of a place or topic: the way back at once, and the page when its answer is there.
import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { Link, useLoaderData, useRevalidator } from 'react-router'
import { announce } from '../frame/announce.ts'
import { Trouble } from '../frame/Trouble.tsx'
import { useHeading } from '../frame/useHeading.ts'
import { Wait } from '../frame/Wait.tsx'
import { SourceLink } from '../parts/ExternalLink.tsx'
import { words } from '../words.ts'
import { Hero } from './Hero.tsx'
import type { Answer, loadItem } from './pages.ts'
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
      if (answer === 'failed') announce(words.trouble.notLoaded)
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
          <Trouble busy={busy} onRetry={retry} />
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
      {typeof answer === 'object' && answer !== null && (
        <>
          <Hero page={answer} heading={heading} />
          <p className="credit data">
            <span>{answer.location ? words.places.data : words.item.data}</span>
            <SourceLink source={answer.source} />
          </p>
        </>
      )}
    </article>
  )
}
