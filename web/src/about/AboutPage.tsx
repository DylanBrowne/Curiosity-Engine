import { version } from '../../package.json'
import { useHeading } from '../frame/useHeading.ts'
import { ExternalLink } from '../parts/ExternalLink.tsx'
import { words } from '../words.ts'
import './AboutPage.css'

const say = words.about
const sources = say.sources

const PROJECT = 'https://github.com/DylanBrowne/Curiosity-Engine'
const CC0 = 'https://creativecommons.org/publicdomain/zero/1.0/'
const OFL = 'https://openfontlicense.org/'

// Each source with its address and that of its license, in the order of the list.
const LIST = [
  { ...sources.wikidata, url: 'https://www.wikidata.org/', licenseUrl: CC0 },
  { ...sources.wikipedia, url: 'https://en.wikipedia.org/', licenseUrl: 'https://creativecommons.org/licenses/by-sa/4.0/' },
  { ...sources.commons, url: 'https://commons.wikimedia.org/', licenseUrl: 'https://commons.wikimedia.org/wiki/Commons:Licensing' },
  { ...sources.musicBrainz, url: 'https://musicbrainz.org/', licenseUrl: 'https://musicbrainz.org/doc/About/Data_License' },
  { ...sources.openLibrary, url: 'https://openlibrary.org/', licenseUrl: 'https://openlibrary.org/developers/licensing' },
  { ...sources.osm, url: 'https://www.openstreetmap.org/copyright', licenseUrl: 'https://opendatacommons.org/licenses/odbl/1-0/' },
  { ...sources.openFreeMap, url: 'https://openfreemap.org/', licenseUrl: 'https://github.com/hyperknot/openfreemap/blob/main/LICENSE.md' },
  { ...sources.openMapTiles, url: 'https://www.openmaptiles.org/', licenseUrl: 'https://creativecommons.org/licenses/by/4.0/' },
  { ...sources.terrain, url: 'https://registry.opendata.aws/terrain-tiles/', licenseUrl: 'https://github.com/tilezen/joerd/blob/master/docs/attribution.md' },
  { ...sources.ambientCg, url: 'https://ambientcg.com/', licenseUrl: 'https://docs.ambientcg.com/license/' },
  { ...sources.monaSans, url: 'https://github.com/github/mona-sans', licenseUrl: OFL },
  { ...sources.nationalPark, url: 'https://github.com/benhoepner/National-Park', licenseUrl: OFL },
]

/** What the app is, what happens to the reader's data, where everything is from, and whom to ask. */
export function AboutPage() {
  const heading = useHeading(say.heading)

  return (
    <article className="about-page">
      <h1 ref={heading} tabIndex={-1}>
        {say.heading}
      </h1>
      <section className="lines">
        <h2>{say.what.heading}</h2>
        {say.what.lines.map((line) => <p key={line}>{line}</p>)}
      </section>
      <section className="lines">
        <h2>{say.data.heading}</h2>
        {say.data.lines.map((line) => <p key={line}>{line}</p>)}
      </section>
      <section>
        <h2>{sources.heading}</h2>
        <ul>
          {LIST.map((source) => (
            <li key={source.name}>
              <h3>
                <ExternalLink href={source.url}>{source.name}</ExternalLink>
              </h3>
              <p>{source.use}</p>
              {source.name === sources.terrain.name && say.terrainCredit.map((line) => <p key={line} className="small">{line}</p>)}
              {source.name === sources.osm.name && (
                <>
                  <p>{say.osmExport}</p>
                  <div><Project /></div>
                </>
              )}
              <div className="small">
                <ExternalLink href={source.licenseUrl}>{source.license}</ExternalLink>
              </div>
            </li>
          ))}
        </ul>
      </section>
      <section className="lines">
        <h2>{say.contact.heading}</h2>
        <p>{say.contact.line}</p>
        <div><Project /></div>
        <p className="small">{say.contact.version(version)}</p>
      </section>
    </article>
  )
}

const Project = () => <ExternalLink href={PROJECT}>{say.contact.project}</ExternalLink>
