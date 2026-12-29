import type { Summary } from '../api/client.ts'
import { ExternalLink, SourceLink } from '../parts/ExternalLink.tsx'
import { Folded } from '../parts/Folded.tsx'
import { words } from '../words.ts'
import { Section } from './Section.tsx'

/** The introduction of the Wikipedia article, folded: the app should not make people read. */
export function About({ summary: { text, source }, unfolded, onUnfold }: {
  summary: Summary
  unfolded: boolean
  onUnfold: (open: boolean) => void
}) {
  return (
    <Section title={words.item.about}>
      <div className="body">
        <Folded lines={4} startOpen={unfolded} onToggle={onUnfold}>
          {text
            .split('\n')
            .filter((part) => part.trim())
            .map((part, index) => (
              <p key={index}>{part}</p>
            ))}
        </Folded>
        <p className="credit">
          <span>{words.credit.from}</span>
          <SourceLink source={source} />
          <span>{words.credit.comma}</span>
          <ExternalLink href={source.licenseUrl}>{words.credit.bySa}</ExternalLink>
        </p>
      </div>
    </Section>
  )
}
