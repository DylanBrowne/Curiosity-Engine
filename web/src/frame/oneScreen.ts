// A double click is meant for what was under the mouse at its first click. If that one changed the
// screen, the second would press whatever stands there now, so it is held back. A dialog that opens
// or closes changes the screen without changing the address.
export function oneScreen(): () => void {
  // The screen of the first click: its address and the open dialog.
  let first: { address: string; dialog: Element | null } | null = null
  const now = () => ({ address: window.location.pathname, dialog: document.querySelector('dialog[open]') })
  const check = (event: MouseEvent) => {
    // The clicks of a double click are counted. The keyboard's count is 0.
    if (event.detail === 1) first = now()
    else if (event.detail > 1 && first !== null) {
      const { address, dialog } = now()
      if (address === first.address && dialog === first.dialog) return
      event.preventDefault()
      event.stopPropagation()
    }
  }
  // Before the app hears of the click.
  window.addEventListener('click', check, true)
  return () => window.removeEventListener('click', check, true)
}
