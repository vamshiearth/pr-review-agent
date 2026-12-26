/** A line of the new version of a file, as the diff shows it. */
export type Line = { number: number; text: string; added: boolean }
/** A line of the diff itself, including the ones that are gone. */
export type Row = { kind: 'added' | 'gone' | 'same' | 'gap'; number: number | null; text: string }

const HUNK = /^@@ -\d+(?:,\d+)? \+(\d+)(?:,\d+)? @@/

export function rows(patch: string): Row[] {
  const out: Row[] = []
  let next = -1
  for (const line of patch.replace(/\n$/, '').split('\n')) {
    const hunk = HUNK.exec(line)
    if (hunk) {
      const start = Number(hunk[1])
      if (next > 0 || start > 1) out.push({ kind: 'gap', number: null, text: '' })
      next = start
    } else if (next < 0 || line.startsWith('\\')) continue
    else if (line.startsWith('-')) out.push({ kind: 'gone', number: null, text: line.slice(1) })
    else out.push({ kind: line.startsWith('+') ? 'added' : 'same', number: next++, text: line.slice(1) })
  }
  return out
}

export const newSide = (patch: string): Line[] => rows(patch).filter((row) => row.number !== null)
  .map(({ kind, number, text }) => ({ number: number!, text, added: kind === 'added' }))

/** A file that is completely new. */
export const asNewFile = (text: string) => {
  const lines = text.split('\n')
  return `@@ -0,0 +1,${lines.length} @@\n${lines.map((line) => `+${line}`).join('\n')}`
}

const TEST = /(^|\/)(tests?|__tests__|spec|e2e|fixtures?|testdata)\/|[._-](test|spec)\.\w+$|(^|\/)test_[^/]*\.py$|\/conftest\.py$/i
const JVM_TEST = /(Tests?|IT|Spec)\.(java|kt|groovy|scala)$/
export const isTest = (path: string) => TEST.test(path) || JVM_TEST.test(path)
export const isCode = (path: string) => /\.(java|kt|scala|groovy|[cm]?[jt]sx?|vue|svelte|py|go|rb|php|cs|rs|swift)$/.test(path)
