// A double click is meant for what was under the mouse at its first click. If that one changed the
// screen, the second would press whatever stands there now, so it is held back.
export function oneScreen(): () => void {
  // The screen of the first click.
  let first: string | null = null
  const check = (event: MouseEvent) => {
    // The clicks of a double click are counted. The keyboard's count is 0.
    if (event.detail === 1) first = window.location.pathname
    else if (event.detail > 1 && first !== null && first !== window.location.pathname) {
      event.preventDefault()
      event.stopPropagation()
    }
  }
  // Before the app hears of the click.
  window.addEventListener('click', check, true)
  return () => window.removeEventListener('click', check, true)
}
