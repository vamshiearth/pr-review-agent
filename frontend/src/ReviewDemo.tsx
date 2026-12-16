import { useEffect, useRef, useState } from 'react';

const rows = [
  { n: 7, text: 'public final class CostParser {' },
  { n: 8, text: '  private CostParser() {}' },
  {
    n: 9,
    add: true,
    text: '  static CostSource parseLeniently(String raw, String fallback, String region,',
  },
  {
    n: 10,
    add: true,
    text: '      String tenant, String service, String account, String env, String version) {',
  },
  { n: 11, add: true, text: '    return CostSource.valueOf(raw);' },
  { n: 12, add: true, text: '  }' },
];

export function animateCount(value: number, duration: number, update: (n: number) => void) {
  const start = performance.now();
  let frame = 0;
  function step(now: number) {
    const t = Math.max(0, Math.min(1, (now - start) / duration));
    update(Math.round(value * (1 - Math.pow(1 - t, 3))));
    if (t < 1) frame = requestAnimationFrame(step);
  }
  frame = requestAnimationFrame(step);
  return () => cancelAnimationFrame(frame);
}

export function ReviewDemo() {
  const reduce = useRef(false);
  const [step, setStep] = useState(0);
  const [risk, setRisk] = useState(0);
  useEffect(() => {
    reduce.current = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    if (reduce.current) {
      setStep(13);
      setRisk(20);
      return;
    }
    const timer = setInterval(() => setStep((n) => (n + 1) % 16), 620);
    return () => clearInterval(timer);
  }, []);
  const phase = step === 0 ? 'reset' : step >= 11 ? 'done' : step >= 9 ? 'animate' : 'waiting';
  useEffect(() => {
    if (reduce.current) return;
    if (phase === 'reset') setRisk(0);
    if (phase === 'animate') return animateCount(20, 900, setRisk);
    if (phase === 'done') setRisk(20);
  }, [phase]);
  const status = step === 0 ? 'QUEUED' : step >= 10 ? 'DONE' : 'REVIEWING';
  return (
    <div className="scene-wrap">
      <div className={'scene-body' + (step === 14 ? ' fading' : '') + (step === 0 ? ' reset' : '')}>
        <div className="scene-grid">
          <div
            className="scene"
            role="img"
            aria-label="The CloudPilot demo shows the bot flagging unused parameters on line 9 and a possible null pointer on line 11. Two warnings give the review a risk score of 20 out of 100."
          >
            <div className="scene-head">
              <span className="scene-file">CostSource.java</span>
              <span className="scene-pr">
                vamshiearth/CloudPilot · PR #4 — Demo: PR Review Agent test
              </span>
              <span className={'scene-status st-' + status.toLowerCase()}>
                {status === 'REVIEWING' ? 'REVIEWING…' : status}
              </span>
            </div>
            <div className="diff">
              {rows.map((row, i) => {
                const flagged = (row.n === 9 && step >= 7) || (row.n === 11 && step >= 8);
                return (
                  <div
                    key={row.n}
                    className={
                      'dline' +
                      (row.add ? ' add' : '') +
                      (step >= i + 1 ? ' show' : '') +
                      (flagged ? ' flagged' : '')
                    }
                  >
                    <span className="dno">{row.n}</span>
                    <span className="dsign">{row.add ? '+' : ' '}</span>
                    <span className="dtext">{row.text}</span>
                  </div>
                );
              })}
            </div>
            <div className="scene-foot">
              <span className="risk-lab">Risk score</span>
              <div className="risk-ruler">
                <div className="risk-fill" style={{ width: risk + '%' }} />
                {[0, 25, 50, 75, 100].map((n) => (
                  <span key={n} className="risk-tick" style={{ left: n + '%' }}>
                    <i>{n}</i>
                  </span>
                ))}
              </div>
              <b className="risk-num">
                {risk}
                <small>/100</small>
              </b>
              <span className="pill">LLM</span>
              <span className={'scene-counts' + (step >= 9 ? ' show' : '')}>
                Blockers 0 · Warnings 2 · Nits 0
              </span>
            </div>
            <div className={'stamp' + (step >= 10 ? ' landed' : '')} aria-hidden="true">
              Review posted
            </div>
          </div>
          <div className="scene-notes">
            <div className={'mnote' + (step >= 7 ? ' show' : '')}>
              <p className="mnote-head">
                <span className="sev warning">WARNING</span>
                <span className="mnote-cat">STYLE</span>
                <code>CostSource.java:9</code>
              </p>
              <p>
                Unused parameters in <code>parseLeniently</code> — consider removing them.
              </p>
              <span className="mnote-from">— the reviewer, in the margin</span>
            </div>
            <div className={'mnote' + (step >= 8 ? ' show' : '')}>
              <p className="mnote-head">
                <span className="sev warning">WARNING</span>
                <span className="mnote-cat">NULL_SAFETY</span>
                <code>CostSource.java:11</code>
              </p>
              <p>
                <code>CostSource.valueOf(raw)</code> can throw a <code>NullPointerException</code> when{' '}
                <code>raw</code> is null.
              </p>
              <p className="rm-fixlab">Suggested fix</p>
              <pre>{'if (raw == null) {\n  return fallback;\n}'}</pre>
              <span className="mnote-from">— the reviewer, in the margin</span>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
