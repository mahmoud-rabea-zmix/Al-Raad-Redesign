// Runs an Al-Raad add-on file outside the app, so an add-on can be exercised
// against the real site before anyone installs it.
//
//   node tools/addon-harness.mjs docs/addons/arabic-live.js
//   node tools/addon-harness.mjs docs/addons/mycima.js --search=حدوتة
//
// It stubs the bridge the app provides (http, storage, log), calls home() and
// then detail() and streams() for the first item of every row, and checks that
// the answers have the shape the app parses and that the stream links answer
// with a playlist. Nothing here is used at runtime on a phone.

import { readFile } from 'node:fs/promises'
import { execFileSync } from 'node:child_process'
import vm from 'node:vm'

const file = process.argv[2]
if (!file) {
  console.error('usage: node tools/addon-harness.mjs <addon.js>')
  process.exit(2)
}

const source = await readFile(file, 'utf8')
const storage = new Map()
const logs = []

// --settings key=value,key2=value2 presets what the user would have typed on the
// add-on's settings screen, so an add-on that needs a link or a login can be run.
let searchQuery = ''
for (const argument of process.argv.slice(3)) {
  if (argument.startsWith('--search=')) {
    searchQuery = argument.slice('--search='.length)
    continue
  }
  if (!argument.startsWith('--settings=')) continue
  for (const pair of argument.slice('--settings='.length).split(',')) {
    const index = pair.indexOf('=')
    if (index > 0) storage.set(pair.slice(0, index), pair.slice(index + 1))
  }
}

const bridge = {
  log: (line) => logs.push(String(line)),
  storage: {
    get: (key, fallback) => (storage.has(key) ? storage.get(key) : fallback === undefined ? null : fallback),
    set: (key, value) => storage.set(key, String(value)),
    remove: (key) => storage.delete(key),
  },
  // Synchronous on purpose: the app's bridge answers before the add-on's line
  // finishes, so an add-on never awaits it. curl keeps the harness the same.
  http: {
    get: (url, headers) => {
      const args = ['-sS', '-L', '--max-time', '60', '-A', 'AlRaadAddonHarness/1']
      for (const [name, value] of Object.entries(headers ?? {})) args.push('-H', `${name}: ${value}`)
      args.push(url)
      return execFileSync('curl', args, { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 })
    },
    json: (url, headers) => JSON.parse(bridge.http.get(url, headers)),
  },
}

const context = vm.createContext({
  AlRaadAddon: bridge,
  console,
  JSON,
  Math,
  String,
  Number,
  Object,
  Array,
  RegExp,
  encodeURIComponent,
  decodeURIComponent,
  setTimeout,
})
vm.runInContext(source, context, { filename: file })

const call = async (name, argument) => {
  if (typeof context[name] !== 'function') return { missing: true }
  return await context[name](argument)
}

const problems = []
const check = (condition, message) => {
  if (!condition) problems.push(message)
}

const home = await call('home')
const rows = (home && home.rows) || []
console.log(`home rows: ${rows.length}`)
for (const row of rows) {
  console.log(`  - ${row.title}: ${(row.items || []).length} items`)
  check(typeof row.title === 'string' && row.title.length > 0, `row without a title`)
  check((row.items || []).length > 0, `row "${row.title}" has no items`)
  for (const item of row.items || []) {
    check(item && item.title && item.url, `item in "${row.title}" missing title or url`)
  }
}

if (searchQuery) {
  const found = await call('search', searchQuery)
  if (found.missing) {
    console.log(`search(${searchQuery}): missing`)
  } else {
    const list = Array.isArray(found) ? found : []
    console.log(`search(${searchQuery}): ${list.length} items`)
    for (const item of list.slice(0, 3)) console.log(`   - ${item.title} -> ${String(item.url).slice(0, 70)}`)
    check(list.length > 0, `search returned nothing for "${searchQuery}"`)
    for (const item of list) check(item && item.title && item.url, 'search item without a title or url')
  }
}

let streamsChecked = 0
for (const row of rows.slice(0, 3)) {
  const item = (row.items || [])[0]
  if (!item) continue
  const detail = await call('detail', item.url)
  console.log(`detail(${item.title}): ${detail.missing ? 'missing' : JSON.stringify({ title: detail.title, poster: !!detail.poster, description: (detail.description || '').slice(0, 60), episodes: (detail.episodes || []).length })}`)
  if (!detail.missing) check(detail && detail.title, `detail has no title for ${item.url}`)

  const links = await call('streams', item.url)
  if (links.missing) {
    console.log('streams: missing')
    continue
  }
  const list = Array.isArray(links) ? links : []
  console.log(`streams(${item.title}): ${list.length}`)
  for (const link of list.slice(0, 2)) {
    check(/^https?:\/\//i.test(link.url || ''), `stream url is not http(s): ${link.url}`)
    const head = await fetch(link.url, { headers: link.headers ?? {}, redirect: 'follow' })
    const body = (await head.text()).slice(0, 120)
    const playlist = body.includes('#EXTM3U')
    console.log(`   ${link.url.slice(0, 70)} -> HTTP ${head.status} ${playlist ? 'playlist ok' : 'NOT a playlist'}`)
    check(head.ok && playlist, `stream did not answer with a playlist: ${link.url}`)
    streamsChecked++
  }
}

console.log('logs:', logs.slice(-4))
if (problems.length) {
  console.error('PROBLEMS:')
  for (const problem of problems) console.error(` - ${problem}`)
  process.exit(1)
}
console.log(`ok: ${rows.length} rows, ${streamsChecked} streams checked`)
