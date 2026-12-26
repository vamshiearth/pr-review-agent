import type { Category, Severity } from './types'
import { CATEGORIES, SEVERITIES } from './types'

/** The house rules of a repository: the file .pr-agent.yaml. The server reads it in PrAgentConfig.java. */
export type HouseRules = {
  ignored: string[]
  overrides: Partial<Record<Category, Severity>>
  disabled: Category[]
  minimum: Severity
  guidelines: string[]
  learn: boolean
}

export const NO_RULES: HouseRules = { ignored: [], overrides: {}, disabled: [], minimum: 'NIT', guidelines: [], learn: false }

export const CHECK_NAMES: Record<Category, { name: string; about: string }> = {
  SECURITY: { name: 'Security', about: 'Secrets in the code, SQL glued together, checks turned off' },
  CORRECTNESS: { name: 'Correctness', about: 'Code that does something else than it looks like' },
  NULL_SAFETY: { name: 'Missing values', about: 'Code that stops when something isn’t there' },
  N_PLUS_ONE: { name: 'Questions in a loop', about: 'One database call per item instead of one for all' },
  TRANSACTION: { name: 'Transactions', about: 'Writes that can end up half done' },
  PERFORMANCE: { name: 'Speed', about: 'Work that gets slow with more data' },
  MISSING_TEST: { name: 'Missing tests', about: 'Code changed, and no test did' },
  STYLE: { name: 'Leftovers', about: 'Debug output and other small things' },
}
export const SEVERITY_NAMES: Record<Severity, string> = { BLOCKER: 'Blocker', WARNING: 'Warning', NIT: 'Nit' }

const quote = (text: string) => (/^[\w./ -]+$/.test(text) && !/^[-\s]|\s$/.test(text) ? text : JSON.stringify(text))

export function toYaml(rules: HouseRules) {
  const out: string[] = []
  if (rules.minimum !== 'NIT') out.push(`min_severity: ${rules.minimum}`)
  if (rules.disabled.length) out.push('disabled_checks:', ...rules.disabled.map((name) => `  - ${name}`))
  const overrides = Object.entries(rules.overrides)
  if (overrides.length) out.push('severity_overrides:', ...overrides.map(([name, severity]) => `  ${name}: ${severity}`))
  if (rules.ignored.length) out.push('ignored_paths:', ...rules.ignored.map((path) => `  - ${JSON.stringify(path)}`))
  if (rules.guidelines.length) out.push('guidelines:', ...rules.guidelines.map((line) => `  - ${quote(line)}`))
  if (rules.learn) out.push('learn_from_repo: true')
  return out.length ? `${out.join('\n')}\n` : '# Everything is on. Nothing is ignored.\n'
}

/** Reads back what toYaml writes and what people usually type. The server has the last word on unusual files. */
export function fromYaml(text: string | null): HouseRules {
  const rules: HouseRules = structuredClone(NO_RULES)
  let list = ''
  const clean = (value: string) => value.trim().replace(/^(["'])(.*)\1$/, '$2').replace(/\s+#.*$/, '')
  const put = (key: string, value: string) => {
    if (!value) return
    const name = value.toUpperCase().replace(/[- ]/g, '_')
    if (key === 'ignored_paths') rules.ignored.push(value)
    else if (key === 'guidelines') rules.guidelines.push(value)
    else if (key === 'disabled_checks' && CATEGORIES.includes(name as Category)) rules.disabled.push(name as Category)
  }
  for (const line of (text ?? '').split('\n')) {
    if (!line.trim() || line.trim().startsWith('#')) continue
    const top = /^(\w+):\s*(.*)$/.exec(line)
    if (top) {
      const [, key, raw] = top
      const value = clean(raw)
      list = key
      if (key === 'min_severity' && SEVERITIES.includes(value.toUpperCase() as Severity)) rules.minimum = value.toUpperCase() as Severity
      else if (key === 'learn_from_repo') rules.learn = value === 'true'
      else if (/^\[.*\]$/.test(value)) value.slice(1, -1).split(',').forEach((item) => put(key, clean(item)))
      else if (/^\{.*\}$/.test(value)) value.slice(1, -1).split(',').forEach((item) => override(item))
    } else if (/^\s*-\s/.test(line)) put(list, clean(line.replace(/^\s*-\s/, '')))
    else if (list === 'severity_overrides') override(line)
  }
  function override(item: string) {
    const [name, severity] = item.split(':').map((part) => clean(part).toUpperCase().replace(/[- ]/g, '_'))
    if (CATEGORIES.includes(name as Category) && SEVERITIES.includes(severity as Severity)) rules.overrides[name as Category] = severity as Severity
  }
  return rules
}

/** ** is any number of folders, * is anything inside one folder, ? is one letter. */
export function matches(glob: string, path: string) {
  const pattern = glob.replace(/\*\*\/|\*\*|\*|\?|[^*?]+/g, (part) =>
    part === '**/' ? '(?:.*/)?' : part === '**' ? '.*' : part === '*' ? '[^/]*' : part === '?' ? '[^/]' : part.replace(/[.+^${}()|[\]\\]/g, '\\$&'))
  return new RegExp(`^${pattern}${glob.endsWith('/') ? '.*' : ''}$`).test(path)
}
export const isIgnored = (rules: HouseRules, path: string) => rules.ignored.some((glob) => matches(glob, path))
export const isDefault = (rules: HouseRules) => toYaml(rules) === toYaml(NO_RULES)
