import { Component, type ReactNode } from 'react'

/** An error inside the map takes the map away and nothing else. */
export class MapBoundary extends Component<{ children: ReactNode; onBroken: () => void }, { broken: boolean }> {
  state = { broken: false }

  static getDerivedStateFromError() {
    return { broken: true }
  }

  componentDidCatch() {
    this.props.onBroken()
  }

  render() {
    return this.state.broken ? null : this.props.children
  }
}
