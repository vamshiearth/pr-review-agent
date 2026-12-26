import type { HouseRules } from './rules'
import { isCode, isTest, newSide } from './patch'
import type { Category, Draft, Severity } from './types'

/**
 * The fixed checks, which need no AI. The server has the same ones in RulesEngine.java, and both have
 * to give the answers in backend/src/test/resources/checks.json.
 */
const KEY = /\bAKIA[0-9A-Z]{16}\b|\bgh[pousr]_[A-Za-z0-9]{36,}|\bgithub_pat_[A-Za-z0-9_]{50,}|\bsk-(?=[A-Za-z0-9_-]*\d)[A-Za-z0-9_-]{20,}|\bxox[abprs]-[A-Za-z0-9-]{10,}|\bAIza[0-9A-Za-z_-]{35}|-----BEGIN [A-Z ]*PRIVATE KEY-----/
const SECRET = /\b([\w.-]*(?:password|passwd|secret|api[_-]?key|token)\w*)["']?\s*[:=]\s*(["'])([^"'\s]{6,})\2/i
const PLACEHOLDER = /^(\$|\{|<|%|your|change|example|placeholder|xxx|\*\*\*|test|dummy|fake|sample|todo|env[.:])/i
const STATEMENT = '\\b(?:select\\s[^"`]*\\sfrom|insert\\s+into|update\\s+[\\w.]+\\s+set|delete\\s+from)\\b'
const SQL = new RegExp(`"[^"]*${STATEMENT}[^"]*"\\s*\\+\\s*[\\w(]|'[^']*${STATEMENT}[^']*'\\s*\\+\\s*[\\w(]|\`[^\`]*${STATEMENT}[^\`]*\\$\\{|\\bf"[^"]*${STATEMENT}[^"]*\\{|\\bf'[^']*${STATEMENT}[^']*\\{`, 'i')
const MESSAGE = /\b(?:log|logger|console)\.\w+\(|(?:Exception|Error)\(/
const HTML = /\.innerHTML\s*\+?=(?!=)(?!\s*(?:"[^"]*"|'[^']*'|`[^`$]*`)\s*;?\s*$)|dangerouslySetInnerHTML/
const NO_TLS = /rejectUnauthorized\s*:\s*false|\bverify\s*=\s*False\b|InsecureSkipVerify\s*:\s*true|NODE_TLS_REJECT_UNAUTHORIZED/
const EMPTY_CATCH = /\bcatch\s*(?:\([^)]*\))?\s*\{\s*\}|^\s*except\b[^:]*:\s*pass\s*$/
const OPEN_CATCH = /\bcatch\s*(?:\([^)]*\))?\s*\{\s*$/
const OPEN_EXCEPT = /^\s*except\b[^:]*:\s*$/
const STRING_COMPARE = /([\w.]+(?:\(\))?)\s*(==|!=)\s*("[^"]*")/
const MONEY = /\b(?:double|float)\s+\w*(?:price|amount|total|cost|balance|tax)\w*\b/i
const BARE_GET = /\b(?:find\w*|max|min|reduce|Optional\.\w+)\([^;]*\)\.get\(\)/
const LOOP = /\b(?:for|while)\s*(?:await\s*)?\(|\.forEach\(|^\s*(?:for|while)\b.*:\s*$/
const LOOKUP = /\b\w*(?:repository|repo|dao|jdbctemplate|entitymanager|client|db|prisma)\.(?:\w+\.)?(?:find|get|query|load|fetch|select|save|insert|update|delete)\w*\(|\bawait\s+fetch\(/i
const WRITE = /\b\w*(?:repository|repo|dao)\.(?:save|delete)\w*\(/i
const DEBUG = /\bSystem\.(?:out|err)\.print|\.printStackTrace\(\)|\bconsole\.log\(|^\s*debugger\b|\bbreakpoint\(\)|\bpdb\.set_trace\(/
const COMMENT = /^\s*(?:\/\/|\*|\/\*|<!--|#(?!\[))/
const SCRIPT = /(^|\/)(scripts?|bin|tools)\/|\.config\.\w+$/
const LINES_THAT_NEED_A_TEST = 10

export type FileDiff = { path: string; patch: string }

export function checkFile({ path, patch }: FileDiff, rules?: HouseRules): Draft[] {
  const found: Draft[] = []
  const lines = newSide(patch)
  const loops = new Loops(path.endsWith('.py'))
  const test = isTest(path)
  const java = path.endsWith('.java')
  let debugLine = 0
  let debugLines = 0

  lines.forEach((line, i) => {
    const { text, number } = line
    if (i > 0 && number !== lines[i - 1].number + 1) loops.reset()
    const comment = COMMENT.test(text)
    const repeated = comment ? '' : loops.repeated(text)
    if (!line.added) return
    const add = (severity: Severity, category: Category, message: string, suggestedFix: string | null = null) =>
      found.push({ filePath: path, line: number, severity, category, message, suggestedFix })

    if (KEY.test(text)) add('BLOCKER', 'SECURITY', 'This looks like a real key. Take it out and replace it where it was issued, because it stays in the Git history.')
    else if (!test && !comment) secret(path, text, add)
    if (comment || !isCode(path)) return

    if (!test) {
      if (SQL.test(text) && !MESSAGE.test(text)) add('BLOCKER', 'SECURITY', 'This SQL is glued together from text, so whoever controls the value controls the query. Pass it as a parameter.')
      if (HTML.test(text)) add('WARNING', 'SECURITY', 'If this text comes from a user, it can run as code in the page. Use textContent, or clean it first.', text.includes('.innerHTML') ? text.replace('.innerHTML', '.textContent') : null)
      if (NO_TLS.test(text)) {
        add('BLOCKER', 'SECURITY', 'This turns off the check that the other side is who it says it is. Anyone in between can read and change the traffic.',
          text.includes('rejectUnauthorized') ? text.replace(/(rejectUnauthorized\s*:\s*)false/, '$1true') : text.includes('verify') ? text.replace(/(verify\s*=\s*)False/, '$1True') : null)
      }
      if (LOOKUP.test(repeated)) add('WARNING', 'N_PLUS_ONE', 'This asks once per item in the loop. A hundred items mean a hundred round trips. Ask for all of them before the loop.')
      if (java && MONEY.test(text)) add('WARNING', 'CORRECTNESS', 'A double can’t hold every cent, so sums drift. Use BigDecimal, or whole cents in a long.')
    }
    const next = lines[i + 1]?.text.trim() ?? ''
    if (EMPTY_CATCH.test(text) || (OPEN_CATCH.test(text) && next.startsWith('}')) || (OPEN_EXCEPT.test(text) && next === 'pass'))
      add('WARNING', 'CORRECTNESS', 'The error disappears here, so nobody will know that it happened. Log it or handle it.')
    if (java) {
      const compare = STRING_COMPARE.exec(text)
      if (compare) {
        const [all, left, sign, right] = compare
        add('WARNING', 'CORRECTNESS', `${sign} asks whether two Strings are the same object, not whether they say the same. Use equals.`, text.replace(all, () => `${sign === '!=' ? '!' : ''}${right}.equals(${left})`))
      }
      if (!test && BARE_GET.test(text)) add('WARNING', 'NULL_SAFETY', 'When nothing is found, get() throws. Say what should happen then, with orElseThrow or orElse.', text.replace('.get()', '.orElseThrow()'))
      if (path.endsWith('Controller.java') && WRITE.test(text)) add('WARNING', 'TRANSACTION', 'A controller writes to the database here. If a later step fails, this write stays. Move it into a service method with @Transactional.')
    }
    if (!test && !SCRIPT.test(path) && DEBUG.test(text) && debugLines++ === 0) debugLine = number
  })
  if (debugLines > 0) {
    found.push({
      filePath: path, line: debugLine, severity: 'NIT', category: 'STYLE', suggestedFix: null,
      message: debugLines === 1 ? 'Debug output is still in here.' : `Debug output is still in here, and on ${debugLines - 1} more line${debugLines === 2 ? '' : 's'}.`,
    })
  }
  return apply(found, rules)
}

/** Remarks about the change as a whole. */
export function checkChange(files: FileDiff[], rules?: HouseRules): Draft[] {
  const added = (file: FileDiff) => newSide(file.patch).filter((line) => line.added).length
  if (files.some((file) => isTest(file.path) && added(file) > 0)) return []
  const code = files.filter((file) => isCode(file.path) && added(file) > 0)
  const lines = code.reduce((sum, file) => sum + added(file), 0)
  if (lines < LINES_THAT_NEED_A_TEST) return []
  const most = code.reduce((a, b) => (added(b) > added(a) ? b : a))
  return apply([{ filePath: most.path, line: null, severity: 'NIT', category: 'MISSING_TEST', suggestedFix: null, message: `${lines} lines of code are new or changed, and no test is. This file changed the most.` }], rules)
}

/** Severities, switched-off checks and the minimum, as the team wants them. */
export function apply(drafts: Draft[], rules?: HouseRules): Draft[] {
  if (!rules) return drafts
  const order: Severity[] = ['BLOCKER', 'WARNING', 'NIT']
  return drafts.filter((draft) => !rules.disabled.includes(draft.category))
    .map((draft) => ({ ...draft, severity: rules.overrides[draft.category] ?? draft.severity }))
    .filter((draft) => order.indexOf(draft.severity) <= order.indexOf(rules.minimum))
}

function secret(path: string, text: string, add: (severity: Severity, category: Category, message: string, fix: string | null) => void) {
  const match = SECRET.exec(text)
  if (!match || PLACEHOLDER.test(match[3])) return
  const [all, name, quote, value] = match
  // A password is suspicious as it is. "token" and "key" are also used for names, like "X-Auth-Token".
  if (!name.toLowerCase().includes('passw') && !/\d/.test(value)) return
  const variable = name.replace(/^.*\./, '').replaceAll('-', '_').replace(/([a-z0-9])([A-Z])/g, '$1_$2').toUpperCase()
  const lookup = path.endsWith('.java') ? `System.getenv("${variable}")` : /\.[cm]?[jt]sx?$/.test(path) ? `process.env.${variable}` : path.endsWith('.py') ? `os.environ["${variable}"]` : null
  const start = match.index + all.lastIndexOf(quote, all.length - 2)
  add('BLOCKER', 'SECURITY', 'A secret in the code is a secret for everyone who can read the code. Read it from the environment, and replace this one if it was ever used.',
    lookup === null ? null : text.slice(0, start) + lookup + text.slice(match.index + all.length))
}

/** Knows which part of a line runs again and again: by the braces, or by the indent in Python. */
class Loops {
  private starts: number[] = []
  private depth = 0
  private nextLine = false
  private python: boolean

  constructor(python: boolean) { this.python = python }

  reset() {
    this.starts = []
    this.depth = 0
    this.nextLine = false
  }

  repeated(text: string) {
    if (!text.trim()) return ''
    const { starts } = this
    const opens = LOOP.test(text)
    if (this.python) {
      const indent = text.length - text.trimStart().length
      while (starts.length && indent <= starts.at(-1)!) starts.pop()
      const inside = starts.length > 0
      if (opens) starts.push(indent)
      return inside ? text : ''
    }
    const inside = starts.length > 0 || this.nextLine
    this.nextLine = opens && !text.includes('{') && text.trim().endsWith(')')
    if (opens && text.includes('{')) starts.push(this.depth)
    this.depth += text.split('{').length - text.split('}').length
    while (starts.length && this.depth <= starts.at(-1)!) starts.pop()
    if (inside) return text
    // What a loop goes through is asked for once. Only what it does with each item is repeated.
    const body = text.indexOf('.forEach(')
    return body < 0 ? '' : text.slice(body)
  }
}
