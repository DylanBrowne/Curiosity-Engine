// Every word of the interface is here, so that a language can be added without touching the screens.
const name = 'Curiosity Engine'
// A day as the API writes it in its sentences, such as "31 October 1991".
const day = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'long', year: 'numeric', timeZone: 'UTC' })
// "A, B and C".
const list = new Intl.ListFormat('en-GB')

// What a link says: first as the item of the page states it, then as the other item does.
const relations = {
  recorded_here: { out: 'Recorded here', in: 'Recorded at' },
  architect: { out: 'Designed by', in: 'Designed' },
  creator: { out: 'Made by', in: 'Made' },
  named_after: { out: 'Named after', in: 'Gave its name to' },
  commemorates: { out: 'Remembers', in: 'Remembered by' },
  main_subject: { out: 'About', in: 'Is the subject of' },
  genre: { out: 'Genre', in: 'Examples' },
  architectural_style: { out: 'Style', in: 'Built in this style' },
  part_of: { out: 'Part of', in: 'Includes' },
  nearby: { out: 'Close to', in: 'Close to' },
} as const

// The same for a step that leads the same way back: "Designed by", and who "Also designed". Whole
// words, because "Also" before them does not always make a sentence. A trail never turns back with
// "nearby".
const also = {
  recorded_here: { out: 'Also recorded here', in: 'Also recorded at' },
  architect: { out: 'Also designed by', in: 'Also designed' },
  creator: { out: 'Also made by', in: 'Also made' },
  named_after: { out: 'Also named after', in: 'Also gave its name to' },
  commemorates: { out: 'Also remembers', in: 'Also remembered by' },
  main_subject: { out: 'Also about', in: 'Also the subject of' },
  genre: { out: 'Also of the genre', in: 'Other examples' },
  architectural_style: { out: 'Also in the style', in: 'Also built in this style' },
  part_of: { out: 'Also part of', in: 'Also includes' },
} satisfies Record<Exclude<keyof typeof relations, 'nearby'>, { out: string; in: string }>

// Further steps of a trail follow a comma, in lower case. These four would not make a sentence that way.
const later: Partial<Record<keyof typeof relations, { out?: string; in?: string }>> = {
  genre: { out: 'of the genre', in: 'for example' },
  architectural_style: { out: 'in the style' },
  main_subject: { in: 'the subject of' },
}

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
  list: (items: string[]) => list.format(items),
  // The same for things that are not words, such as links: their places, with the words between them.
  listParts: (count: number) =>
    list.formatToParts(Array.from({ length: count }, (_, i) => String(i))).map((part) => (part.type === 'element' ? Number(part.value) : part.value)),
  places: {
    chosen: 'The chosen place',
    all: 'The places',
    new: 'Search this area',
    // Without a map there is no area to see.
    newWithoutMap: 'New places',
    around: 'See what\u2019s around you',
    // The switch for the dots on the map, and what is said if they cannot come.
    others: 'All places',
    othersNotLoaded: 'The other places could not be loaded',
    // The same for the place of one dot.
    loadingPlace: 'Loading the place',
    placeNotLoaded: 'This place could not be loaded',
    offer: 'Your browser asks first. Our server gets the area around you, never the exact spot.',
    looking: 'Looking for your location',
    denied: 'This app may not use your location. You can allow it in your browser\u2019s settings for this site',
    notShared: 'Your browser did not share your location',
    notFound: 'Your location could not be found',
    noneAround: 'We have nothing around you yet',
    // What came with a set.
    opensHere: 'From now on the app opens at your location, if your browser allows it. You can change this in Settings',
    notLocated: 'Your location could not be found, so this is downtown Seattle',
    notAllowed: 'This app may not use your location, so this is downtown Seattle. You can allow it in your browser\u2019s settings for this site',
    notSharedAtOpening: 'Your browser did not share your location, so this is downtown Seattle',
    askAgain: 'Your browser wants to ask again before it shares your location, so this is downtown Seattle',
    nothingAround: 'We have nothing around you yet, so this is downtown Seattle',
    fromYou: (distance: string) => `${distance} from you`,
    loading: 'Loading places',
    none: 'We have no places in this part of the map',
    region: 'Show the whole region',
    last: 'These are the last new ones here',
    startedOver: 'You have seen them all here, so they start over',
    lesser: 'Lesser known: we have no story for this one yet',
    // Read after the name in the list, where the shape of the sign says it to the eye.
    lesserAfterName: ', lesser known',
    // What is read out when a set has come, with the sentences about it if there are any.
    came: (count: number, ...notices: (string | undefined)[]) => {
      const places = count === 1 ? '1 new place' : `${count} new places`
      return [places, ...notices.filter(Boolean)].join('. ')
    },
    photoOf: (place: string) => `Photo of ${place}`,
    open: 'Open',
    // What is read out when going back has brought another set, and when a dot has brought its place.
    chosenNow: (place: string) => `${place} is chosen`,
    data: 'Names, descriptions and positions from ',
    wikidata: 'Wikidata',
  },
  item: {
    back: 'Map',
    loading: 'Loading the page',
    unknown: 'We have no page for this',
    showOnMap: 'Show on the map',
    notSuggested: "We don't suggest a visit here. It may be private or closed, or we know too little about it.",
    // Before the link to Wikidata. It names what the page shows.
    data: (positions: boolean, distances: boolean, connections: boolean) => {
      const shown = ['Names', 'descriptions', positions && 'positions', distances && 'distances', connections && 'connections']
      return `${list.format(shown.filter((what) => what !== false))} from `
    },
    music: 'Music',
    about: 'About',
    goingThere: 'Going there',
    nearby: 'Nearby',
    otherNearby: 'Other places nearby',
    connected: 'Connected',
    connections: (shown: number, total: number) => `${shown} of ${total} connections`,
    books: 'Books',
    // Why a book is on the page.
    book: { about_place: 'about the area', written_by: 'by this person' },
    straightLines: 'Distances are straight lines',
    website: 'Website',
    wheelchair: {
      yes: 'Wheelchair accessible',
      limited: 'Limited wheelchair access',
      no: 'Not wheelchair accessible',
      designated: 'Made for wheelchair users',
    },
    // A unit that is only a number, perhaps with a letter, or only a letter gets the sign that says what it is.
    unit: (unit: string) => (/^(\d+\p{L}?|\p{L})$/u.test(unit) ? `#${unit}` : unit),
    entry: 'the entry',
    snapshot: (time: number) => `Data of ${day.format(time)}`,
  },
  relations,
  unknownRelation: 'Connected with',
  // A trail, told from the link it starts with: "Also designed", then each further step after a comma.
  trail: {
    also,
    later,
    start: (word: string) => `${word} `,
    next: (word: string) => `, ${word} `,
  },
  about: {
    heading: 'About',
    what: {
      heading: 'What this is',
      lines: [
        'Curiosity Engine gives you reasons to go outside. A map shows up to 8 places around Seattle at a time, most of them with a reason to go.',
        'Most of these reasons are written by AI from Wikipedia articles. They can be wrong. Each one names its article, so you can check it.',
        'A few are about music instead. They come from MusicBrainz and say so.',
      ],
    },
    data: {
      heading: 'Your data',
      lines: [
        'The app has no accounts and counts nobody. It sets no cookies of its own.',
        'Your settings are kept in this browser.',
        'This tab remembers the places it has shown and pages you have opened, so that you can go back. It forgets the places when you close it, and the pages when you reload it. \u201cReset all settings\u201d makes it forget both.',
        'The app looks for your location when you click \u201cSee what\u2019s around you\u201d. From the first time on it also looks when it opens, if your browser allows it, unless you choose otherwise in Settings. Your exact position is never stored, and the app never sends it. This tab does keep the part of the map around you until you close it.',
        'To find places, the app asks our server. It sends the sides of a part of the map and which places it has already shown, and gets back places in that part. The sides are rounded to about 100 meters. Around your location, you are in the middle of them. Our server also sees your IP address and which pages you open.',
        'The map comes from OpenFreeMap. It sees your IP address and which part of the map is loaded. When the map shows what is around you, that is where you are.',
        'The pictures come from Wikimedia. It sees your IP address and which pictures are loaded. It can set cookies of its own in your browser.',
        'Links and \u201cDirections\u201d lead to other sites. Nothing goes to them until you click. A directions app then gets the position of the place, not yours.',
      ],
    },
    sources: {
      heading: 'Where it comes from',
      wikidata: { name: 'Wikidata', use: 'Names, short descriptions, positions and connections.', license: 'CC0 1.0' },
      wikipedia: { name: 'Wikipedia', use: 'The introductions, and the articles the reasons to go are written from. Those reasons are under the same license.', license: 'CC BY-SA 4.0' },
      commons: { name: 'Wikimedia Commons', use: 'The pictures. Each is shown with its author and license.', license: 'Each picture has its own license' },
      musicBrainz: { name: 'MusicBrainz', use: 'Music that happened at a place.', license: 'CC0 1.0' },
      openLibrary: { name: 'Open Library', use: 'Books about an area or by a person.', license: 'Names no license for its data' },
      osm: { name: 'OpenStreetMap', use: '\u00a9 OpenStreetMap contributors. Addresses, websites, wheelchair access and the data of the map.', license: 'Open Database License 1.0' },
      openFreeMap: { name: 'OpenFreeMap', use: 'The service that sends the map.', license: 'MIT' },
      openMapTiles: { name: 'OpenMapTiles', use: '\u00a9 OpenMapTiles. How the map is built up and drawn, here in our own colors.', license: 'CC BY 4.0' },
      terrain: { name: 'Terrain Tiles (USGS and others)', use: 'The shore that the paper layers are cut from, on Hood Canal.', license: 'Public domain' },
      ambientCg: { name: 'ambientCG', use: 'The paper.', license: 'CC0 1.0' },
      monaSans: { name: 'Mona Sans', use: 'The typeface of the app.', license: 'SIL Open Font License 1.1' },
      nationalPark: { name: 'National Park', use: 'The typeface of the names on the map.', license: 'SIL Open Font License 1.1' },
    },
    // The words that the providers of the terrain data ask for, exactly.
    terrainCredit: [
      'United States 3DEP (formerly NED) and global GMTED2010 and SRTM terrain data courtesy of the U.S. Geological Survey',
      'Global ETOPO1 terrain data U.S. National Oceanic and Atmospheric Administration',
    ],
    osmExport: 'Whoever wants the OpenStreetMap data that this app uses gets an export on request.',
    contact: {
      heading: 'Contact and version',
      line: 'To ask something, or to say what is wrong, go to the project\u2019s page on GitHub.',
      project: 'The project on GitHub',
      version: (version: string) => `Version ${version}`,
    },
  },
  settings: {
    heading: 'Settings',
    display: 'Display',
    goingPlaces: 'Going places',
    // For the settings that can follow the device.
    sameAsDevice: 'Same as device',
    on: 'On',
    off: 'Off',
    appearance: { title: 'Appearance', note: 'Light for the day, dark for the evening.', dark: 'Dark', light: 'Light' },
    textSize: { title: 'Text size', note: 'Changes the words on every page.', normal: 'Normal', large: 'Large', larger: 'Larger' },
    contrast: { title: 'High contrast', note: 'Stronger letters and lines.' },
    motion: { title: 'Less motion', note: 'The map jumps to a place instead of gliding there.' },
    directions: { title: 'Open directions in', note: 'Ask me shows the choice each time.', ask: 'Ask me', google: 'Google', apple: 'Apple', waze: 'Waze' },
    distances: { title: 'Distances', note: 'As the crow flies, not by road.', mi: 'Miles', km: 'Kilometers' },
    location: {
      title: 'Open at my location',
      note: 'Your exact position stays in this browser. The map service sees which part of the map is loaded.',
      always: 'Always',
      ask: 'When I ask',
      never: 'Never',
      notAllowedYet: 'This works once your browser allows it. It asks after a click on \u201cSee what\u2019s around you\u201d on the map.',
    },
    reset: {
      title: 'Start over',
      note: 'Puts every setting back to how it was.',
      button: 'Reset all settings',
      ask: 'Reset all settings?',
      what: 'All settings go back to how they were at first, and the places start over.',
      cancel: 'Cancel',
      // What is read out after it.
      done: 'Settings reset. The places start over.',
    },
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
    // The place of a dot has no number.
    mark: (number: number | null, place: string, lesser: boolean) => `${number ? `${number} ` : ''}${place}${lesser ? ', lesser known' : ''}`,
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
    listFrom: (source: string) => `From ${source}: `,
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
