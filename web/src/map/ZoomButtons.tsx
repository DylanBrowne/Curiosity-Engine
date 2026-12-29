import { words } from '../words.ts'
import type { MapHandle } from './create.ts'

export function ZoomButtons({ map }: { map: MapHandle }) {
  return (
    <div className="zoom">
      {([1, -1] as const).map((by) => (
        <button key={by} type="button" aria-label={by > 0 ? words.map.zoomIn : words.map.zoomOut} onClick={() => map.zoom(by)}>
          <svg viewBox="0 0 20 20" width="20" height="20" aria-hidden="true">
            <path d={by > 0 ? 'M10 3v14M3 10h14' : 'M3 10h14'} stroke="currentColor" strokeWidth="1.8" fill="none" />
          </svg>
        </button>
      ))}
    </div>
  )
}
