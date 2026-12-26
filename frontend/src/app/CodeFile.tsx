import { Fragment, useMemo, useRef, useState } from 'react'
import { Highlight } from '../review/highlight'
import { rows as rowsOf } from '../review/patch'
import type { Row } from '../review/patch'
import { Remark } from '../review/Remark'
import type { Code, Finding } from '../review/types'
import { useMargin } from '../review/useMargin'
import { count } from '../ui/hooks'

const AROUND = 5
const SHORT = 46

type Props = { file: Code; findings: Finding[]; reader?: string | null; wide: boolean; active: number | null; onPick: (id: number) => void }

/** One file of a pull request, with the remarks beside their lines. */
export function CodeFile({ file, findings, reader, wide, active, onPick }: Props) {
  const sheet = useRef<HTMLDivElement>(null)
  const [open, setOpen] = useState<number[]>([])
  const rows = useMemo(() => rowsOf(file.patch), [file.patch])
  useMargin(sheet, wide, `${open.length} ${findings.length} ${active}`)

  // A long file shows the lines around the remarks. The rest is one click away.
  const parts = useMemo(() => {
    const near = new Set<number>()
    rows.forEach((row, i) => { if (row.number !== null && findings.some((finding) => finding.line === row.number)) for (let k = i - AROUND; k <= i + AROUND; k++) near.add(k) })
    const out: { from: number; rows: Row[]; hidden: boolean }[] = []
    rows.forEach((row, i) => {
      const hidden = rows.length > SHORT && !near.has(i) && !(near.size === 0 && i < AROUND * 2)
      const last = out.at(-1)
      if (last && last.hidden === hidden) last.rows.push(row)
      else out.push({ from: i, rows: [row], hidden })
    })
    return out
  }, [rows, findings])

  const here = new Set(rows.map((row) => row.number))
  const loose = findings.filter((finding) => finding.line === null || !here.has(finding.line))
  const remark = (finding: Finding, inline = false) => (
    <article className={`remark${inline ? ' inline' : ''}`} key={finding.id} id={`finding-${finding.id}`} tabIndex={-1} data-for={inline ? undefined : `${file.path}:${finding.line}`} data-on={finding.id === active || undefined} onClick={() => onPick(finding.id)}>
      <Remark finding={finding} reader={reader} />
    </article>
  )
  const print = (row: Row, key: number) => {
    const about = row.number === null ? [] : findings.filter((finding) => finding.line === row.number)
    if (row.kind === 'gap') return <div className="row gap" key={key} />
    return (
      <Fragment key={key}>
        <div className={`row ${row.kind}`} data-line={row.number === null ? undefined : `${file.path}:${row.number}`} data-on={about.some((finding) => finding.id === active) || undefined}>
          <span className="number">{row.number}</span>
          <span className="sign">{row.kind === 'added' ? '+' : row.kind === 'gone' ? '-' : ''}</span>
          <span className="text">{row.text.match(/^\s*/)![0]}<span className={about.length ? 'pencilled' : undefined}><Highlight text={row.text.trimStart()} path={file.path} /></span></span>
        </div>
        {!wide && about.map((finding) => remark(finding, true))}
      </Fragment>
    )
  }

  return (
    <section className="file" aria-label={file.path}>
      <h2 className="file-name">{file.path}</h2>
      <div className="marked" ref={sheet}>
        <div className="code sheet">
          {!wide && loose.map((finding) => remark(finding, true))}
          {parts.map((part) => part.hidden && !open.includes(part.from)
            ? <div className="row gap" key={part.from}><button type="button" onClick={() => setOpen((now) => [...now, part.from])}>Show {count(part.rows.length, 'line')}</button></div>
            : part.rows.map((row, i) => print(row, part.from + i)))}
        </div>
        {wide && <div className="margin">{[...loose, ...findings.filter((finding) => !loose.includes(finding)).sort((a, b) => a.line! - b.line!)].map((finding) => remark(finding))}</div>}
      </div>
    </section>
  )
}
