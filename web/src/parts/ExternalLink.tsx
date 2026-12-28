import type { ReactNode } from 'react'
import type { Source } from '../api/client.ts'
import { isWeb } from './web.ts'

/** A link to another site, in a new tab. An address that is not of the web stays plain text. */
export function ExternalLink({ href, children }: { href: string | null; children: ReactNode }) {
  if (!isWeb(href)) return <span>{children}</span>
  return (
    <a href={href} target="_blank" rel="noopener noreferrer">
      {children}
    </a>
  )
}

/** The name of a source, as a link to the page the part comes from. */
export function SourceLink({ source }: { source: Source }) {
  return <ExternalLink href={source.url}>{source.name}</ExternalLink>
}
