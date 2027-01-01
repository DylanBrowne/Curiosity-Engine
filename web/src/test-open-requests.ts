// The requests of a test that no answer has come to. The app gives one up after 10 s, on a real clock:
// left open, it would change what a later test sees. So each is hung up when its test ends.
const open: (() => void)[] = []

export const stillOpen = (hangUp: () => void) => void open.push(hangUp)

export const hangUpAll = () => open.splice(0).forEach((hangUp) => hangUp())
