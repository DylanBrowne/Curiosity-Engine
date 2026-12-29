import type { Page } from '../api/client.ts'

/** The hook as the page shows it. Nobody is sent to a place that is not suggested, so it gets no reason to go. */
export const shownHook = (page: Page) => (page.kind === 'place' && !page.suggested ? null : page.hook)
