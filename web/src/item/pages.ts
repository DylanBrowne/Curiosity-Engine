// The pages that were opened, so that going back to one needs no request. In memory only: after a
// reload they are asked for again, with other places nearby.
import type { LoaderFunctionArgs } from 'react-router'
import { ApiError, getPage, type Neighbor, type Page } from '../api/client.ts'

const MOST = 30

// In the order in which they were kept, the oldest first.
const held = new Map<string, Page>()

export const pages = {
  get: (qid: string) => held.get(qid) ?? null,
  keep(page: Page) {
    held.delete(page.qid)
    held.set(page.qid, page)
    for (const oldest of held.keys()) {
      if (held.size <= MOST) break
      held.delete(oldest)
    }
  },
  /** New places nearby take the place of the ones the page came with. */
  replaceNearby(qid: string, places: Neighbor[]) {
    const page = held.get(qid)
    if (page) held.set(qid, { ...page, nearby: places })
  },
  clear: () => held.clear(),
}

export type Answer = Page | 'notFound' | 'failed'

/**
 * A page that is held comes as it is, without a request. Any other comes as a promise, which the
 * router does not wait for, so that the screen is there at once. The promise never fails.
 */
export function loadItem({ params, request }: LoaderFunctionArgs): { qid: string; found: Page | Promise<Answer> } {
  const qid = params.qid ?? ''
  const found =
    pages.get(qid) ??
    getPage(qid, request.signal).then(
      (page) => {
        pages.keep(page)
        return page
      },
      (error: unknown): Answer => (error instanceof ApiError && error.kind === 'notFound' ? 'notFound' : 'failed'),
    )
  return { qid, found }
}
