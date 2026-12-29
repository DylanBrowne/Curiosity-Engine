import { Fragment, type ReactNode } from 'react'
import { words } from '../words.ts'

/** "A, B and C" of elements, such as links, each word between them in an element of its own. */
export function AndList({ items }: { items: ReactNode[] }) {
  return words.listParts(items.length).map((part, index) => (
    <Fragment key={index}>{typeof part === 'number' ? items[part] : <span>{part}</span>}</Fragment>
  ))
}
