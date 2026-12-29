import { useState } from 'react'
import type { Image } from '../api/client.ts'
import { isWeb } from './web.ts'

/** The picture, or null if there is none or it cannot be shown, and what to call when it does not load. */
export function useShownImage(image: Image | null | undefined): [Image | null, () => void] {
  const [failed, setFailed] = useState<string[]>([])
  const shown = image && isWeb(image.thumbUrl) && !failed.includes(image.thumbUrl) ? image : null
  return [shown, () => shown && setFailed((before) => [...before, shown.thumbUrl])]
}
