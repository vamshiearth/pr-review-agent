import { Check, Copy, Plus, X } from 'lucide-react'
import { useId, useMemo, useState } from 'react'
import type { ReactNode } from 'react'
import { apply } from './checks'
import { useCopy } from './Remark'
import { CHECK_NAMES, isIgnored, SEVERITY_NAMES, toYaml } from './rules'
import type { HouseRules } from './rules'
import { Score } from './Score'
import { CATEGORIES, riskOf, SEVERITIES } from './types'
import type { Category, Draft, Severity } from './types'

type Props = { rules: HouseRules; onChange: (rules: HouseRules) => void; example: Draft[]; actions?: (yaml: string) => ReactNode; short?: boolean }

/** Makes the file .pr-agent.yaml, and shows what it does to a review. */
export function RulesBuilder({ rules, onChange, example, actions, short }: Props) {
  const [copied, copy] = useCopy()
  const yaml = useMemo(() => toYaml(rules), [rules])
  const after = useMemo(() => apply(example.filter((finding) => !isIgnored(rules, finding.filePath)), rules), [example, rules])
  const shown = short ? CATEGORIES.filter((category) => example.some((finding) => finding.category === category)) : CATEGORIES

  const set = (category: Category, value: string) => {
    const overrides = { ...rules.overrides }
    delete overrides[category]
    if (SEVERITIES.includes(value as Severity)) overrides[category] = value as Severity
    onChange({ ...rules, overrides, disabled: value === 'off' ? [...rules.disabled.filter((name) => name !== category), category] : rules.disabled.filter((name) => name !== category) })
  }

  return (
    <div className="rules">
      <div className="rules-form">
        <fieldset>
          <legend>What it looks for</legend>
          {shown.map((category) => {
            const value = rules.disabled.includes(category) ? 'off' : rules.overrides[category] ?? 'as it is'
            return (
              <label className="rule" key={category} data-off={value === 'off' || undefined}>
                <span><strong>{CHECK_NAMES[category].name}</strong><small>{CHECK_NAMES[category].about}</small></span>
                <select value={value} onChange={(event) => set(category, event.target.value)}>
                  <option value="as it is">It decides</option>
                  {SEVERITIES.map((severity) => <option key={severity} value={severity}>Always a {SEVERITY_NAMES[severity].toLowerCase()}</option>)}
                  <option value="off">Don’t look for it</option>
                </select>
              </label>
            )
          })}
        </fieldset>
        <fieldset className="minimum">
          <legend>What it tells you about</legend>
          {([['NIT', 'Everything'], ['WARNING', 'Warnings and blockers'], ['BLOCKER', 'Only blockers']] as const).map(([value, name]) => (
            <label key={value}><input type="radio" name="minimum" checked={rules.minimum === value} onChange={() => onChange({ ...rules, minimum: value })} />{name}</label>
          ))}
        </fieldset>
        <Lines title="Files it leaves alone" hint="docs/** or *.sql" lines={rules.ignored} onChange={(ignored) => onChange({ ...rules, ignored })} />
        <Lines title="Rules of your own, for the AI" hint="Money is always BigDecimal" lines={rules.guidelines} onChange={(guidelines) => onChange({ ...rules, guidelines })} />
        {!short && (
          <label className="learn">
            <input type="checkbox" checked={rules.learn} onChange={(event) => onChange({ ...rules, learn: event.target.checked })} />
            <span><strong>Learn from the code that’s already there</strong><small>Short pieces of your code are kept on the server, so the AI can compare new code with how you usually do it.</small></span>
          </label>
        )}
      </div>
      <div className="rules-result">
        <div className="sheet yaml">
          <p className="file-name"><span>.pr-agent.yaml</span><button type="button" className="link" onClick={() => copy(yaml)}>{copied ? <Check size={14} /> : <Copy size={14} />}{copied ? 'Copied' : 'Copy'}</button></p>
          <pre aria-live="polite">{yaml}</pre>
        </div>
        {actions && <div className="actions">{actions(yaml)}</div>}
        <div className="effect">
          <div className="effect-head">{short ? <h3>What it does to a review</h3> : <h2>What it does to a review</h2>}<Score risk={riskOf(after)} size={50} /></div>
          <ul>
            {example.map((finding, i) => {
              const now = apply(isIgnored(rules, finding.filePath) ? [] : [finding], rules)[0]
              return (
                <li key={i} data-off={!now || undefined}>
                  <strong className={`severity ${now?.severity ?? finding.severity}`}>{SEVERITY_NAMES[now?.severity ?? finding.severity]}</strong>
                  <span>{CHECK_NAMES[finding.category].name}<small>{finding.filePath}{finding.line && `:${finding.line}`}</small></span>
                </li>
              )
            })}
          </ul>
        </div>
      </div>
    </div>
  )
}

function Lines({ title, hint, lines, onChange }: { title: string; hint: string; lines: string[]; onChange: (lines: string[]) => void }) {
  const [text, setText] = useState('')
  const id = useId()
  const add = () => {
    const line = text.trim()
    if (line && !lines.includes(line)) onChange([...lines, line])
    setText('')
  }
  return (
    <form className="lines" onSubmit={(event) => { event.preventDefault(); add() }}>
      <label htmlFor={id}>{title}</label>
      <ul>{lines.map((line) => <li key={line}><code>{line}</code><button type="button" aria-label={`Remove ${line}`} onClick={() => onChange(lines.filter((other) => other !== line))}><X size={15} /></button></li>)}</ul>
      <div className="lines-add"><input id={id} value={text} onChange={(event) => setText(event.target.value)} placeholder={hint} maxLength={200} /><button type="submit" className="button plain small"><Plus size={16} />Add</button></div>
    </form>
  )
}
