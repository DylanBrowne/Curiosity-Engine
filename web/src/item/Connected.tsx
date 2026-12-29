import { Fragment } from 'react'
import { Link } from 'react-router'
import type { Link as Step, Page } from '../api/client.ts'
import { AndList } from '../parts/AndList.tsx'
import { ExternalLink } from '../parts/ExternalLink.tsx'
import { words } from '../words.ts'
import { alsoWord, laterWord, otherSources, relationWord, type Line, type Term } from './relations.ts'
import { Section } from './Section.tsx'
import './Connected.css'

/** What the item is linked to, under what the links say, and where the trails lead from there. */
export function Connected({ page, terms }: { page: Page; terms: Term[] }) {
  if (terms.length === 0) return null
  const shown = page.connected.length

  return (
    <Section title={words.item.connected}>
      <dl className="links">
        {terms.map(({ word, rows }) => (
          <Fragment key={word}>
            <dt>{word}</dt>
            {rows.map(({ first, lines }) => (
              <dd key={first.item.qid}>
                <ToItem step={first} />
                {lines.map((line, index) => (
                  <Beyond key={index} line={line} />
                ))}
              </dd>
            ))}
          </Fragment>
        ))}
      </dl>
      {page.connectedTotal > shown && <p className="small notice">{words.item.connections(shown, page.connectedTotal)}</p>}
      <Credit page={page} />
    </Section>
  )
}

const ToItem = ({ step }: { step: Step }) => <Link to={`/items/${step.item.qid}`}>{step.item.label}</Link>

function Beyond({ line: { also, way, ends } }: { line: Line }) {
  const [end] = ends
  return (
    <p>
      {[...way, end].map((step, index) => {
        const { relation, direction } = step
        const word = also ? alsoWord : relationWord
        return (
          <Fragment key={index}>
            <span>{index === 0 ? words.trail.start(word(relation, direction)) : words.trail.next(laterWord(relation, direction))}</span>
            {index < way.length ? (
              <ToItem step={step} />
            ) : (
              <AndList items={ends.map((one) => <ToItem key={one.item.qid} step={one} />)} />
            )}
          </Fragment>
        )
      })}
    </p>
  )
}

function Credit({ page }: { page: Page }) {
  const sources = otherSources(page.connected, page.trails)
  if (sources.length === 0) return null

  return (
    <p className="credit">
      {sources.map(([name, entries], number) => (
        <Fragment key={name}>
          {number > 0 && <span>{words.credit.between}</span>}
          <span>{words.credit.listFrom(name)}</span>
          {entries.map(({ label, source }, index) => (
            <Fragment key={source.url}>
              {index > 0 && <span>{words.credit.comma}</span>}
              <ExternalLink href={source.url}>{label}</ExternalLink>
            </Fragment>
          ))}
        </Fragment>
      ))}
    </p>
  )
}
