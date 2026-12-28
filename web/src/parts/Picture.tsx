import type { Image } from '../api/client.ts'

/** A picture from Wikimedia. Whoever shows it takes it away, with its credit, if it does not load. */
export function Picture({ image, alt, onFail }: { image: Image; alt: string; onFail: () => void }) {
  return <img src={image.thumbUrl} alt={alt} onError={onFail} />
}
