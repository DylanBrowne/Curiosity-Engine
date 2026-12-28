// Every word of the interface is here, so that a language can be added without touching the screens.
const name = 'Curiosity Engine'

export const words = {
  name,
  title: (screen: string) => `${screen}, ${name}`,
  menu: 'Main',
  distance: {
    feet: (count: number) => `${count} ft`,
    miles: (count: string) => `${count} mi`,
    meters: (count: number) => `${count} m`,
    kilometers: (count: string) => `${count} km`,
  },
  explore: 'Explore',
  start: {
    heading: 'Explore',
    what: 'A map of places around you, with a reason to go to each.',
  },
  nothingHere: {
    heading: 'There is nothing here',
    back: 'Go to Explore',
  },
} as const
