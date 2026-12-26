import { Check, Copy } from 'lucide-react'
import { useEffect, useState } from 'react'
import { Highlight } from './highlight'
import { CHECK_NAMES, SEVERITY_NAMES } from './rules'
import type { Draft, Engine } from './types'

export function useCopy() {
  const [copied, setCopied] = useState(false)
  useEffect(() => {
    if (!copied) return
    const timer = setTimeout(() => setCopied(false), 1800)
    return () => clearTimeout(timer)
  }, [copied])
  return [copied, (text: string) => navigator.clipboard.writeText(text).then(() => setCopied(true), () => {})] as const
}

type Props = { finding: Draft & { engine?: Engine | null; carried?: boolean }; reader?: string | null; onApply?: () => void; children?: React.ReactNode }

/** One thing the reviewer has to say. */
export function Remark({ finding, reader, onApply, children }: Props) {
  const [copied, copy] = useCopy()
  const { severity, category, message, suggestedFix, filePath, engine, carried } = finding
  return (
    <>
      <p className="remark-head">
        <strong className={`severity ${severity}`}>{SEVERITY_NAMES[severity]}</strong>
        <span>{CHECK_NAMES[category].name}</span>
        {carried && <span title="An earlier review said this already">Said before</span>}
      </p>
      <p>{message}</p>
      {suggestedFix && (
        <div className="fix">
          <pre><Highlight text={suggestedFix.trim()} path={filePath} /></pre>
          {onApply
            ? <button type="button" className="link" onClick={onApply}>Use this line</button>
            : <button type="button" className="link" onClick={() => copy(suggestedFix)}>{copied ? <Check size={14} /> : <Copy size={14} />}{copied ? 'Copied' : 'Copy this line'}</button>}
        </div>
      )}
      {engine !== undefined && <p className="remark-foot">{engine === 'LLM' ? `Seen by ${reader && reader !== 'AI' ? reader : 'the AI'}` : 'Seen by a fixed check'}</p>}
      {children}
    </>
  )
}
