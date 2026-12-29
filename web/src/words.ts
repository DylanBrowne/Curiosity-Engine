// Every word of the interface is here, so that a language can be added without touching the screens.
const name = 'Curiosity Engine'
// A day as the API writes it in its sentences, such as "31 October 1991".
const day = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'long', year: 'numeric', timeZone: 'UTC' })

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
  places: {
    chosen: 'The chosen place',
    all: 'The places',
    new: 'New places',
    loading: 'Loading places',
    none: 'We have no places in this part of the map',
    region: 'Show the whole region',
    last: 'These are the last new ones here',
    startedOver: 'You have seen them all here, so they start over',
    lesser: 'Lesser known: we have no story for this one yet',
    // Read after the name in the list, where the shape of the sign says it to the eye.
    lesserAfterName: ', lesser known',
    // What is read out when a set has come, with the sentence about it if there is one.
    came: (count: number, notice?: string) => {
      const places = count === 1 ? '1 new place' : `${count} new places`
      return notice ? `${places}. ${notice}` : places
    },
    photoOf: (place: string) => `Photo of ${place}`,
    open: 'Open',
    // What is read out when going back has brought another set.
    chosenNow: (place: string) => `${place} is chosen`,
    data: 'Names, descriptions and positions from ',
    wikidata: 'Wikidata',
  },
  item: {
    back: 'Map',
    loading: 'Loading the page',
    unknown: 'We have no page for this',
    notSuggested: "We don't suggest a visit here. It may be private or closed, or we know too little about it.",
    // Before the link to Wikidata. It names what the page shows.
    data: (positions: boolean, distances: boolean) => {
      if (positions) return distances ? 'Names, descriptions, positions and distances from ' : 'Names, descriptions and positions from '
      return distances ? 'Names, descriptions and distances from ' : 'Names and descriptions from '
    },
    music: 'Music',
    about: 'About',
    goingThere: 'Going there',
    nearby: 'Nearby',
    otherNearby: 'Other places nearby',
    straightLines: 'Distances are straight lines',
    website: 'Website',
    wheelchair: {
      yes: 'Wheelchair accessible',
      limited: 'Limited wheelchair access',
      no: 'Not wheelchair accessible',
      designated: 'Made for wheelchair users',
    },
    // A unit that is only a number or a letter gets the sign that says what it is.
    unit: (unit: string) => (/^(\d|.$)/.test(unit) ? `#${unit}` : unit),
    entry: 'the entry',
    snapshot: (time: number) => `Data of ${day.format(time)}`,
  },
  directions: {
    open: 'Directions',
    ask: 'Open directions in',
    remember: 'Remember my choice',
    cancel: 'Cancel',
    apps: { google: 'Google Maps', apple: 'Apple Maps', waze: 'Waze' },
    // The name of the link once an app is remembered. It starts with what the link shows.
    openIn: (app: string) => `Directions in ${app}`,
  },
  map: {
    label: 'Map of the places',
    nearbyLabel: (place: string) => `Map of ${place} and places nearby`,
    loading: 'Loading the map',
    missing: 'The map is missing.',
    missingWithList: 'The map is missing. The places are in the list.',
    zoomIn: 'Zoom in',
    zoomOut: 'Zoom out',
    mark: (number: number, place: string, lesser: boolean) => `${number} ${place}${lesser ? ', lesser known' : ''}`,
    // Shown over the map when one tries to move it the way that scrolls the page.
    gestures: {
      windows: 'Use Ctrl and scroll to zoom the map',
      mac: 'Use \u2318 and scroll to zoom the map',
      touch: 'Use two fingers to move the map',
    },
    credit: {
      openFreeMap: 'OpenFreeMap',
      openMapTiles: '\u00a9 OpenMapTiles',
      osm: 'Data from OpenStreetMap',
    },
  },
  // The words between the links of a credit. Each keeps its spaces.
  credit: {
    written: 'Written by AI from ',
    from: 'From ',
    writtenList: 'Written by AI from Wikipedia: ',
    musicBrainz: 'From MusicBrainz: ',
    osm: '\u00a9 OpenStreetMap contributors',
    photo: 'Photo: ',
    unknownAuthor: 'author not named',
    noLicense: 'no license named',
    bySa: 'CC BY-SA 4.0',
    comma: ', ',
    between: '. ',
  },
  fold: {
    more: 'Read more',
    less: 'Read less',
  },
  trouble: {
    notLoaded: 'This could not be loaded',
    broken: 'Something went wrong',
    retry: 'Try again',
  },
  nothingHere: {
    heading: 'There is nothing here',
    back: 'Go to Explore',
  },
} as const
