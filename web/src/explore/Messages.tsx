// What became of a request: the sign of loading, or a sentence and the way on.
import { Trouble as CouldNotLoad } from '../frame/Trouble.tsx'
import { Wait } from '../frame/Wait.tsx'
import { words } from '../words.ts'
import type { useAsking } from './useAsking.ts'

type Asking = ReturnType<typeof useAsking>

export function Messages({ now, ask }: Pick<Asking, 'now' | 'ask'>) {
  const trouble = now?.trouble
  return (
    <>
      {now?.asking && <Wait what={now.looking ? words.places.looking : words.places.loading} />}
      {trouble?.what === 'failed' && (
        <CouldNotLoad busy={now?.by === 'retry'} onRetry={() => void ask(trouble.request, 'retry')} />
      )}
      {(trouble?.what === 'empty' || trouble?.what === 'emptyAround') && (
        <div className="trouble">
          <p>{trouble.what === 'empty' ? words.places.none : words.places.noneAround}</p>
          <button type="button" className="button" aria-busy={now?.by === 'region'} onClick={() => void ask({ section: null }, 'region')}>
            {words.places.region}
          </button>
        </div>
      )}
      {trouble?.what === 'denied' && <p>{words.places.denied}</p>}
      {trouble?.what === 'notShared' && <p>{words.places.notShared}</p>}
      {trouble?.what === 'notFound' && <p>{words.places.notFound}</p>}
    </>
  )
}
