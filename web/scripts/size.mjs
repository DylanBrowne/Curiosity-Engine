// The map library is large and loads after the first screen. This keeps what comes before it small.
import { readFileSync } from 'node:fs'
import { gzipSync } from 'node:zlib'

const LIMIT_KB = 150
const dist = new URL('../dist/', import.meta.url)
const manifest = JSON.parse(readFileSync(new URL('.vite/manifest.json', dist), 'utf8'))

// The entry and all it imports statically. What is imported dynamically is not part of the first load.
const needed = new Set(Object.keys(manifest).filter((key) => manifest[key].isEntry))
// A Set is walked in the order of insertion, so what is added here is walked too.
for (const key of needed) {
  for (const imported of manifest[key].imports ?? []) needed.add(imported)
}

let bytes = 0
for (const key of needed) bytes += gzipSync(readFileSync(new URL(manifest[key].file, dist))).length

const kb = (bytes / 1024).toFixed(1)
console.log(`Script without the map: ${kb} KB compressed, at most ${LIMIT_KB} KB`)
if (bytes > LIMIT_KB * 1024) process.exitCode = 1
