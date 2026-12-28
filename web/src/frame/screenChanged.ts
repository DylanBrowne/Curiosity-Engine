import { createContext } from 'react'

// Has the reader left the screen the app was opened with? Only Frame can know, because it stays.
export const ScreenChanged = createContext(false)
