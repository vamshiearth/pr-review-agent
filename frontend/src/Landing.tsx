import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import { Architecture, icons, Logo } from './Diagrams';
import { AUTH_URL, type Me } from './api';
import { ReviewDemo, animateCount } from './ReviewDemo';
const INSTALL_URL = 'https://github.com/apps/vamshi-pr-review-agent/installations/new';
const DEMO_URL = 'https://github.com/vamshiearth/CloudPilot/pull/4';
const REPO_URL = 'https://github.com/vamshiearth/pr-review-agent';

function AuthControl({ user, onLogout }: { user: Me | null; onLogout: () => void }) {
  if (user)
    return (
      <span className="authchip">
        {user.avatarUrl && <img className="avatar" src={user.avatarUrl} alt="" />}
        <b>{user.login}</b>
        <button className="linkbtn" onClick={onLogout}>
          Sign out
        </button>
      </span>
    );
  return (
    <a className="btn small" href={AUTH_URL}>
      Sign in with GitHub
    </a>
  );
}

export function Nav({ user, onLogout }: { user: Me | null; onLogout: () => void }) {
  return (
    <nav className="nav">
      <a className="wordmark" href="#/">
        <Logo />
        <span>PR Review Agent</span>
      </a>
      <span className="navlinks">
        <a href="#features">Features</a>
        <a href="#how">How it works</a>
        <a href="#architecture">Architecture</a>
        <a href="#/dashboard">Dashboard</a>
      </span>
      <AuthControl user={user} onLogout={onLogout} />
    </nav>
  );
}

const FEATURES: [keyof typeof icons, string, string][] = [
  [
    'comment',
    'Inline reviews on exact lines',
    'Findings are posted as review comments anchored to the changed lines, with the summary on the PR itself.',
  ],
  [
    'gauge',
    'Risk score 0–100',
    'Every review carries one score: blocker 25 · warning 10 · nit 3. Low score, low worry.',
  ],
  [
    'refresh',
    'Re-review on push',
    'Push a fix and the app reviews the new commits. Webhooks are idempotent, so duplicate deliveries never double-post.',
  ],
  [
    'sliders',
    'Custom rules',
    'Drop a .pr-agent.yaml in your repo to tune which checks run, ignore paths, and set thresholds.',
  ],
  [
    'database',
    'Repo-pattern context',
    'When a repository is indexed, the agent can cite patterns from matching code snippets.',
  ],
  [
    'wrench',
    'Suggested fixes',
    'Where a fix is mechanical, the review includes replacement code you can apply directly.',
  ],
  [
    'grid',
    'Live dashboard',
    'Every installation, review, and finding in one place — the same data this site shows.',
  ],
];
const STACK = [
  'Java 21',
  'Spring Boot',
  'PostgreSQL + pgvector (Neon)',
  'React + TypeScript',
  'Render',
  'Netlify',
];

function useVisible(whenVisible: () => void | (() => void), threshold: number) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const node = ref.current;
    if (!node) return;
    if (
      !('IntersectionObserver' in window) ||
      window.matchMedia('(prefers-reduced-motion: reduce)').matches
    ) {
      return whenVisible();
    }
    let cleanup: void | (() => void);
    const observer = new IntersectionObserver(
      (entries) => {
        if (entries.some((entry) => entry.isIntersecting)) {
          observer.disconnect();
          cleanup = whenVisible();
        }
      },
      { threshold },
    );
    observer.observe(node);
    return () => {
      observer.disconnect();
      cleanup?.();
    };
  }, [whenVisible, threshold]);
  return ref;
}

function Reveal({ children, variant = 'up' }: { children: ReactNode; variant?: 'up' | 'side' }) {
  const [shown, setShown] = useState(false);
  const show = useCallback(() => setShown(true), []);
  const ref = useVisible(show, 0.1);
  return (
    <div ref={ref} className={'reveal ' + variant + (shown ? ' in' : '')}>
      {children}
    </div>
  );
}

function Stat({ value, label }: { value: number; label: string }) {
  const [number, setNumber] = useState(0);
  const show = useCallback(() => {
    if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) return setNumber(value);
    return animateCount(value, 850, setNumber);
  }, [value]);
  const ref = useVisible(show, 0.4);
  return (
    <div className="stat" ref={ref}>
      <b>{number}</b>
      <span>{label}</span>
    </div>
  );
}

function Chapter({ no, title }: { no: string; title: string }) {
  return (
    <div className="chaphead">
      <span className="chapno">{no}</span>
      <h2>{title}</h2>
      <span className="chaprule" />
    </div>
  );
}

const TERMS = [
  'NULL_SAFETY',
  'STYLE',
  'MISSING_TEST',
  'BLOCKER · 25',
  'WARNING · 10',
  'NIT · 3',
  'RE-REVIEW ON PUSH',
  '.pr-agent.yaml',
  'IDEMPOTENT WEBHOOKS',
  'INLINE COMMENTS',
  'RISK SCORE 0–100',
];
function Ticker() {
  return (
    <div className="ticker" aria-label="Finding categories and review vocabulary">
      {[0, 1].map((i) => (
        <div className="ticker-row" key={i} aria-hidden={i === 1}>
          {TERMS.map((label) => (
            <span key={label} className="tick">
              {label}
              <i>•</i>
            </span>
          ))}
        </div>
      ))}
    </div>
  );
}

const STATIONS = [
  ['branch', 'Pull Request', 'opened · updated'],
  ['bolt', 'GitHub App', 'webhook fires'],
  ['gauge', 'Review Engine', 'LLM · MIXED · RULES'],
  ['comment', 'Review Posted', 'comments · risk score'],
] as const;
function Pipeline() {
  return (
    <div
      className="aline"
      role="img"
      aria-label="Opening or updating a pull request sends a GitHub webhook to the review engine. The bot posts comments and a risk score."
    >
      <div className="aline-track">
        <span className="aline-packet" />
      </div>
      <div className="aline-stations">
        {STATIONS.map(([icon, title, sub], i) => (
          <div key={icon} className="station">
            <span className={'station-dot d' + i} />
            <span className="station-ic">{icons[icon]}</span>
            <b>{title}</b>
            <span className="station-sub">{sub}</span>
          </div>
        ))}
      </div>
      <p className="aline-cap">
        push a fix → the app re-reviews automatically · duplicate webhooks never double-post
      </p>
    </div>
  );
}

const STEPS = [
  [
    'Install the app',
    'Install the GitHub App and choose the repositories it may review. Nothing else to configure.',
  ],
  [
    'Open a pull request',
    'Open or push to a pull request in an installed repo. The webhook starts the review automatically.',
  ],
  [
    'Read the review',
    'The bot posts inline comments and a summary with a risk score on the PR. The run appears in the dashboard.',
  ],
];

export function Landing({ user, onLogout }: { user: Me | null; onLogout: () => void }) {
  return (
    <div className="wrap">
      <Nav user={user} onLogout={onLogout} />
      <section className="hero">
        <span className="eyebrow">Installable GitHub App · automatic PR reviews</span>
        <h1>
          An installable GitHub App that <em className="hl-word">reviews</em> pull requests
          automatically.
        </h1>
        <div className="hero-row">
          <div className="hero-copy">
            <p className="sub">
              Inline comments on exact lines, a PR summary with a 0–100 risk score, a re-review on every
              push, and custom rules via <code>.pr-agent.yaml</code>.
            </p>
            <div className="ctas">
              <a className="btn" href={INSTALL_URL}>
                Install the GitHub App
              </a>
              <a className="btn ghost" href={DEMO_URL}>
                See the live demo
              </a>
              <a className="btn ghost" href="#/dashboard">
                Open the dashboard
              </a>
            </div>
          </div>
          <aside className="editor-note">
            <span className="editor-note-tag">Editor's note</span>
            <p>
              Each new review shows how many files the AI reviewed and which ones used static checks. The
              dashboard shows the details for each file.
            </p>
          </aside>
        </div>
        <ReviewDemo />
      </section>
      <Ticker />
      <section id="features">
        <Chapter no="01" title="What it does" />
        <div className="feats">
          {FEATURES.map(([icon, title, text], i) => (
            <Reveal key={icon} variant={i % 2 ? 'side' : 'up'}>
              <div className="feat">
                <span className="feat-no">{String(i + 1).padStart(2, '0')}</span>
                <span className="feat-ic">{icons[icon]}</span>
                <div className="feat-body">
                  <h3>{title}</h3>
                  <p>{text}</p>
                </div>
              </div>
            </Reveal>
          ))}
        </div>
        <Reveal variant="side">
          <div className="clipping">
            <span className="clip-stamp">Live</span>
            <span className="fic">{icons.eye}</span>
            <h3>See it on a real PR</h3>
            <p>
              The demo pull request on CloudPilot carries live reviews from the bot, including the risk
              score.
            </p>
            <p>
              <a className="hl" href={DEMO_URL}>
                Open the demo PR →
              </a>
            </p>
          </div>
        </Reveal>
        <Reveal>
          <div className="scorestrip">
            <span className="scorestrip-tag">How the score is built</span>
            <div className="stats">
              <Stat value={25} label="points per blocker" />
              <Stat value={10} label="points per warning" />
              <Stat value={3} label="points per nit" />
            </div>
            <p className="scorestrip-note">
              Every review carries one score, built from its findings, on a 0–100 scale. Low score, low
              worry.
            </p>
          </div>
        </Reveal>
      </section>
      <section id="how">
        <Chapter no="02" title="How to use it" />
        <Reveal>
          <Pipeline />
        </Reveal>
        <div className="steps">
          {STEPS.map(([title, copy], i) => (
            <Reveal key={title}>
              <div className="step">
                <span className="stepnum">{i + 1}</span>
                <h3>{title}</h3>
                <p>{copy}</p>
              </div>
            </Reveal>
          ))}
        </div>
        <Reveal variant="side">
          <div className="modes">
            <h3>How the agent reviewed your files</h3>
            <p>
              <b>LLM</b> means the model returned a valid review for every file analyzed.
            </p>
            <p>
              <b>MIXED</b> means the agent ran static checks on files the model could not review.
            </p>
            <p>
              <b>RULES</b> means static checks handled the review. The summary explains whether AI was
              disabled or unavailable.
            </p>
          </div>
        </Reveal>
      </section>
      <section id="architecture">
        <Chapter no="03" title="Under the hood" />
        <Reveal>
          <div className="archcard">
            <Architecture />
          </div>
        </Reveal>
        <Reveal variant="side">
          <p className="arch-note">
            Repo learning is optional. When code snippets are indexed, the review engine can look up
            matching patterns and cite them in its findings.
          </p>
        </Reveal>
      </section>
      <section>
        <Chapter no="04" title="Built with" />
        <Reveal>
          <div className="colophon">
            {STACK.map((s) => (
              <span key={s}>{s}</span>
            ))}
          </div>
        </Reveal>
      </section>
      <footer className="muted">
        Built by Vamshi Kasarla ·{' '}
        <a className="hl" href={REPO_URL}>
          Source on GitHub
        </a>{' '}
        ·{' '}
        <a className="hl" href="https://vamshikasarla.netlify.app">
          Portfolio
        </a>
        <br />
        Findings are advisory and do not replace human review.
      </footer>
    </div>
  );
}
