import type { ReactNode } from 'react'
import type { Hook, Image } from '../api/client.ts'
import { words } from '../words.ts'
import { ExternalLink, SourceLink } from './ExternalLink.tsx'
import { Folded } from './Folded.tsx'

// From here on the author of a picture is so long that the line is folded.
const LONG_AUTHOR = 80

/** Who the hook and the picture are from, together in one line. */
export function Credits({ hook, image }: { hook?: Hook | null; image?: Image | null }) {
  if (!hook && !image) return null
  const author = image ? (image.artist ?? image.credit ?? words.credit.unknownAuthor) : ''

  const line: ReactNode = (
    <>
      {hook && <HookCredit hook={hook} />}
      {hook && image && <span>{words.credit.between}</span>}
      {image && (
        <>
          <span>{words.credit.photo}</span>
          <span>{author}</span>
          <span>{words.credit.comma}</span>
          <ExternalLink href={image.source.licenseUrl}>
            {image.source.license === 'none-named' ? words.credit.noLicense : image.source.license}
          </ExternalLink>
          <span>{words.credit.comma}</span>
          <SourceLink source={image.source} />
        </>
      )}
    </>
  )

  return <div className="credit">{author.length > LONG_AUTHOR ? <Folded lines={2}>{line}</Folded> : <p>{line}</p>}</div>
}

function HookCredit({ hook }: { hook: Hook }) {
  // Only a hook that AI wrote from an article carries the article's license (ADR 0011).
  const written = hook.kind === 'written'
  return (
    <>
      <span>{written ? words.credit.written : words.credit.from}</span>
      <SourceLink source={hook.source} />
      {written && (
        <>
          <span>{words.credit.comma}</span>
          <ExternalLink href={hook.source.licenseUrl}>{words.credit.bySa}</ExternalLink>
        </>
      )}
    </>
  )
}
