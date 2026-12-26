import { useDeferredValue, useMemo, useRef, useState } from 'react'
import { checkChange, checkFile } from '../review/checks'
import { Highlight } from '../review/highlight'
import { asNewFile } from '../review/patch'
import { Remark } from '../review/Remark'
import { Score } from '../review/Score'
import { riskOf } from '../review/types'
import { useMargin } from '../review/useMargin'
import { useMedia } from '../ui/hooks'
import { Mark } from '../ui/Pen'
import { SAMPLES } from './samples'

const LANGUAGES = [['.java', 'Java'], ['.ts', 'TypeScript or JavaScript'], ['.py', 'Python']] as const
const endingOf = (path: string) => path.slice(path.lastIndexOf('.'))

/** Real code, the real checks, and a red pencil. Everything happens in the browser. */
export function Try() {
  const [file, setFile] = useState(SAMPLES[0])
  const code = useDeferredValue(file.code)
  const sheet = useRef<HTMLDivElement>(null)
  const wide = useMedia('(min-width: 1081px)')
  const findings = useMemo(() => {
    const diff = { path: file.path, patch: asNewFile(code) }
    return [...checkFile(diff), ...checkChange([diff])].sort((a, b) => (a.line ?? 0) - (b.line ?? 0))
  }, [file.path, code])
  useMargin(sheet, wide, findings)

  const lines = file.code.split('\n')
  const risk = riskOf(findings)
  const write = (text: string) => setFile((now) => ({ ...now, code: text }))
  const use = (line: number, text: string) => write(lines.map((old, i) => (i === line - 1 ? text : old)).join('\n'))

  return (
    <section className="try" id="try">
      <div className="wrap">
        <header className="part-head">
          <h2>Now you. Write something it won’t like.</h2>
          <p>This is the real reviewer, not a video. Change the code and watch the margin. It works in your browser, and what you type stays there.</p>
        </header>
        <div className="try-bar">
          <div role="group" aria-label="Examples">
            {SAMPLES.map((sample) => <button type="button" key={sample.name} aria-pressed={sample.path === file.path} onClick={() => setFile(sample)}>{sample.name}</button>)}
            <button type="button" aria-pressed={file.name === ''} onClick={() => { setFile({ name: '', path: 'YourCode.java', code: '' }); sheet.current?.querySelector('textarea')?.focus() }}>Your own code</button>
          </div>
          <label>Language <select value={endingOf(file.path)} onChange={(event) => setFile((now) => ({ ...now, path: now.path.replace(/\.\w+$/, event.target.value) }))}>
            {LANGUAGES.map(([ending, name]) => <option key={ending} value={ending}>{name}</option>)}
          </select></label>
        </div>
        <div className="try-sheet marked" ref={sheet}>
          <div className="sheet editor">
            <div className="editor-head">
              <p className="file-name">{file.path}</p>
              <Score risk={risk} size={64} label />
            </div>
            <div className="editor-code">
              <div className="editor-print" aria-hidden="true">
                {lines.map((text, i) => {
                  const marked = findings.some((finding) => finding.line === i + 1)
                  return (
                    <div className="editor-line" key={i}>
                      <span className="editor-number">{i + 1}</span>
                      <span data-line={i + 1}><span className="editor-words">{text.match(/^\s*/)![0]}<span className="editor-text"><Highlight text={text.trimStart() || ' '} path={file.path} />{marked && <Mark shape="underline" width={3.2} />}</span></span></span>
                    </div>
                  )
                })}
              </div>
              <textarea value={file.code} onChange={(event) => write(event.target.value)} aria-label={`Code of ${file.path}`} spellCheck={false} autoCapitalize="off" autoCorrect="off" autoComplete="off" placeholder="Paste or write some code" />
            </div>
          </div>
          <div className="margin" aria-live="polite">
            {findings.map((finding) => (
              <article className="remark" key={`${finding.line}-${finding.category}-${finding.message.slice(0, 12)}`} data-for={finding.line ?? 1}>
                <Remark finding={finding} onApply={finding.suggestedFix && finding.line ? () => use(finding.line!, finding.suggestedFix!) : undefined}>
                  {!wide && finding.line && <p className="remark-foot">Line {finding.line}</p>}
                </Remark>
              </article>
            ))}
            {!findings.length && (
              <article className="remark" data-for={1}>
                <p className="remark-head"><strong>Nothing to report</strong></p>
                <p>{file.code.trim() ? 'The fixed checks have nothing to say here. In a pull request, the AI would read it too, for the mistakes that no pattern can find.' : 'Write or paste a few lines.'}</p>
              </article>
            )}
          </div>
        </div>
      </div>
    </section>
  )
}
