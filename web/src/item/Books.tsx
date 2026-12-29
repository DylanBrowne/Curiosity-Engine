import { Fragment } from 'react'
import type { Book } from '../api/client.ts'
import { ExternalLink } from '../parts/ExternalLink.tsx'
import { isWeb } from '../parts/web.ts'
import { words } from '../words.ts'
import { Section } from './Section.tsx'
import './Books.css'

/** Each source once, with the address of its site: the address of a book is linked from its title. */
function sitesOf(books: Book[]): [string, string | null][] {
  return [...new Map(books.map(({ source: { name, url } }) => [name, URL.canParse(url) && isWeb(url) ? new URL(url).origin : null]))]
}

const why = words.item.book
const isKnownRelation = (relation: string): relation is keyof typeof why => Object.hasOwn(why, relation)

export function Books({ books }: { books: Book[] }) {
  if (books.length === 0) return null

  return (
    <Section title={words.item.books}>
      <ul className="books">
        {books.map(({ title, authors, firstPublishYear, relation, source }) => (
          <li key={`${source.url} ${title}`}>
            <ExternalLink href={source.url}>{title}</ExternalLink>
            <p>
              {authors.length > 0 && <span>{words.list(authors)}</span>}
              {firstPublishYear !== null && <span>{firstPublishYear}</span>}
              {isKnownRelation(relation) && <span>{why[relation]}</span>}
            </p>
          </li>
        ))}
      </ul>
      <p className="credit">
        <span>{words.credit.from}</span>
        {sitesOf(books).map(([name, address], index) => (
          <Fragment key={name}>
            {index > 0 && <span>{words.credit.comma}</span>}
            <ExternalLink href={address}>{name}</ExternalLink>
          </Fragment>
        ))}
      </p>
    </Section>
  )
}
