import { Fragment } from 'react'

/** Colours for words, texts and comments. Enough to read code by, and small. */
const WORDS: Record<string, string> = {
  java: 'abstract assert boolean break byte case catch char class continue default do double else enum extends final finally float for if implements import instanceof int interface long new null package private protected public record return sealed short static super switch synchronized this throw throws true false try var void volatile while yield',
  ts: 'as async await break case catch class const continue debugger default delete do else enum export extends false finally for from function if implements import in instanceof interface let new null of private public readonly return static super switch this throw true try type typeof undefined var void while yield',
  py: 'and as assert async await break class continue def del elif else except False finally for from global if import in is lambda None nonlocal not or pass raise return True try while with yield',
  yaml: 'true false null',
}
const languageOf = (path: string) => {
  const ending = path.slice(path.lastIndexOf('.') + 1).toLowerCase()
  if (/^(java|kt|kts|scala|groovy|cs|go|rs|swift|php|c|cpp|h)$/.test(ending)) return 'java'
  if (/^([cm]?[jt]sx?|vue|svelte|json|css)$/.test(ending)) return 'ts'
  if (/^(py|rb|sh)$/.test(ending)) return 'py'
  return 'yaml'
}
const PATTERNS = Object.fromEntries(Object.entries(WORDS).map(([language, words]) => {
  const comment = language === 'java' || language === 'ts' ? String.raw`\/\/.*|\/\*.*?(?:\*\/|$)|^\s*\*(?=\s|\/|$).*` : String.raw`(?<![\w"'])#.*`
  return [language, new RegExp(`(${comment})|("(?:[^"\\\\]|\\\\.)*"?|'(?:[^'\\\\]|\\\\.)*'?|\`(?:[^\`\\\\]|\\\\.)*\`?)|\\b(${words.replaceAll(' ', '|')})\\b|(@\\w+|\\b\\d[\\d_.]*[LfFdD]?\\b)`, 'g')]
}))

export function Highlight({ text, path }: { text: string; path: string }) {
  const parts: React.ReactNode[] = []
  let end = 0
  for (const match of text.matchAll(PATTERNS[languageOf(path)])) {
    if (match.index > end) parts.push(text.slice(end, match.index))
    const kind = match[1] ? 'c' : match[2] ? 's' : match[3] ? 'k' : 'n'
    parts.push(<span className={`h-${kind}`} key={match.index}>{match[0]}</span>)
    end = match.index + match[0].length
  }
  parts.push(text.slice(end))
  return <>{parts.map((part, i) => <Fragment key={i}>{part}</Fragment>)}</>
}
