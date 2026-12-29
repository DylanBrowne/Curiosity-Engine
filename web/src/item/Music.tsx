import { Fragment } from 'react'
import { Link } from 'react-router'
import type { Moment, Page } from '../api/client.ts'
import { ExternalLink } from '../parts/ExternalLink.tsx'
import { words } from '../words.ts'
import { Section } from './Section.tsx'
import { shownHook } from './shownHook.ts'

export function Music({ page }: { page: Page }) {
  // What the reason to go already tells is not told twice.
  const told = toldByHook(page)
  const moments = page.music.filter((moment) => moment !== told)
  if (moments.length === 0) return null

  return (
    <Section title={words.item.music}>
      <ul className="rows">
        {moments.map((moment) => (
          <li key={`${moment.source.url} ${moment.text}`}>
            <Sentence moment={moment} />
          </li>
        ))}
      </ul>
      <p className="credit">
        <span>{words.credit.musicBrainz}</span>
        {moments.map((moment, index) => (
          <Fragment key={`${moment.source.url} ${moment.text}`}>
            {index > 0 && <span>{words.credit.comma}</span>}
            <ExternalLink href={moment.source.url}>{moment.title ?? moment.artistName ?? moment.source.name}</ExternalLink>
          </Fragment>
        ))}
      </p>
    </Section>
  )
}

/**
 * The one moment that the hook tells, if any. The address alone does not say which: all sessions at a
 * place have the same one, so the text or the artist has to fit too.
 */
function toldByHook(page: Page): Moment | undefined {
  const hook = shownHook(page)
  if (!hook) return undefined
  return page.music.find(
    ({ source, text, artistName }) =>
      source.url === hook.source.url && (text === hook.text || (artistName !== null && hook.text.includes(artistName))),
  )
}

/** The sentence of the API, with the artist's name as a link to their page if they have one. */
function Sentence({ moment: { text, title, artistName, artistQid } }: { moment: Moment }) {
  if (!artistName || !artistQid) return <span>{text}</span>
  const link = <Link to={`/items/${artistQid}`}>{artistName}</Link>
  // A title can hold the name, so it is looked for after the title.
  const titleAt = title ? text.indexOf(title) : -1
  const at = text.indexOf(artistName, title && titleAt >= 0 ? titleAt + title.length : 0)
  if (at < 0) {
    return (
      <>
        <span>{`${text} `}</span>
        {link}
      </>
    )
  }
  const before = text.slice(0, at)
  const after = text.slice(at + artistName.length)
  return (
    <>
      {before && <span>{before}</span>}
      {link}
      {after && <span>{after}</span>}
    </>
  )
}
