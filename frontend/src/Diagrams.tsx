import type { ReactNode } from 'react';
const icon = (shape: ReactNode) => (
  <svg
    viewBox="0 0 24 24"
    width="22"
    height="22"
    fill="none"
    stroke="currentColor"
    strokeWidth="1.7"
    strokeLinecap="round"
    strokeLinejoin="round"
    aria-hidden="true"
  >
    {shape}
  </svg>
);
export const icons = {
  comment: icon(
    <>
      <path d="M21 11.5a8.38 8.38 0 0 1-.9 3.8 8.5 8.5 0 0 1-7.6 4.7 8.38 8.38 0 0 1-3.8-.9L3 21l1.9-5.7a8.38 8.38 0 0 1-.9-3.8 8.5 8.5 0 0 1 4.7-7.6 8.38 8.38 0 0 1 3.8-.9h.5a8.48 8.48 0 0 1 8 8v.5z" />
      <line x1="8" y1="10" x2="16" y2="10" />
      <line x1="8" y1="13.5" x2="13" y2="13.5" />
    </>,
  ),
  gauge: icon(
    <>
      <path d="M4.5 19a9 9 0 1 1 15 0" />
      <path d="M12 14l4.2-4.7" />
      <circle cx="12" cy="14" r="1.5" />
    </>,
  ),
  refresh: icon(
    <>
      <polyline points="23 4 23 10 17 10" />
      <polyline points="1 20 1 14 7 14" />
      <path d="M3.51 9a9 9 0 0 1 14.85-3.36L23 10M1 14l4.64 4.36A9 9 0 0 0 20.49 15" />
    </>,
  ),
  sliders: icon(
    <>
      <line x1="4" y1="21" x2="4" y2="14" />
      <line x1="4" y1="10" x2="4" y2="3" />
      <line x1="12" y1="21" x2="12" y2="12" />
      <line x1="12" y1="8" x2="12" y2="3" />
      <line x1="20" y1="21" x2="20" y2="16" />
      <line x1="20" y1="12" x2="20" y2="3" />
      <line x1="1" y1="14" x2="7" y2="14" />
      <line x1="9" y1="8" x2="15" y2="8" />
      <line x1="17" y1="16" x2="23" y2="16" />
    </>,
  ),
  database: icon(
    <>
      <ellipse cx="12" cy="5" rx="9" ry="3" />
      <path d="M21 12c0 1.66-4 3-9 3s-9-1.34-9-3" />
      <path d="M3 5v14c0 1.66 4 3 9 3s9-1.34 9-3V5" />
    </>,
  ),
  wrench: icon(
    <>
      <path d="M14.7 6.3a1 1 0 0 0 0 1.4l1.6 1.6a1 1 0 0 0 1.4 0l3.77-3.77a6 6 0 0 1-7.94 7.94l-6.91 6.91a2.12 2.12 0 0 1-3-3l6.91-6.91a6 6 0 0 1 7.94-7.94l-3.76 3.76z" />
    </>,
  ),
  grid: icon(
    <>
      <rect x="3" y="3" width="7" height="7" rx="1" />
      <rect x="14" y="3" width="7" height="7" rx="1" />
      <rect x="14" y="14" width="7" height="7" rx="1" />
      <rect x="3" y="14" width="7" height="7" rx="1" />
    </>,
  ),
  eye: icon(
    <>
      <path d="M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8z" />
      <circle cx="12" cy="12" r="3" />
    </>,
  ),
  branch: icon(
    <>
      <line x1="6" y1="3" x2="6" y2="15" />
      <circle cx="18" cy="6" r="3" />
      <circle cx="6" cy="18" r="3" />
      <path d="M18 9a9 9 0 0 1-9 9" />
    </>,
  ),
  bolt: icon(
    <>
      <polygon points="13 2 3 14 12 14 11 22 21 10 12 10 13 2" />
    </>,
  ),
};
export function Logo() {
  return (
    <svg viewBox="0 0 32 32" width="30" height="30" aria-hidden="true">
      <rect x="1.5" y="1.5" width="29" height="29" rx="4" className="logo-box" />
      <path
        d="M10 12.5h8M10 17h5"
        stroke="currentColor"
        strokeWidth="2.2"
        strokeLinecap="round"
        fill="none"
      />
      <path
        d="M17.5 20.5l2.4 2.4 4.4-4.9"
        className="logo-check"
        strokeWidth="2.6"
        strokeLinecap="round"
        strokeLinejoin="round"
        fill="none"
      />
    </svg>
  );
}
export function Architecture() {
  return (
    <svg
      className="diagram arch"
      viewBox="0 0 760 316"
      role="img"
      aria-label="GitHub sends webhooks to Spring Boot on Render. The React dashboard calls its API. The backend stores reviews in Neon PostgreSQL and calls Gemini."
    >
      <defs>
        <marker
          id="arr2"
          viewBox="0 0 10 10"
          refX="8"
          refY="5"
          markerWidth="6"
          markerHeight="6"
          orient="auto-start-reverse"
        >
          <path d="M0 0L10 5L0 10z" className="arrowhead" />
        </marker>
      </defs>
      <g className="fnode">
        <rect x="16" y="18" width="212" height="66" rx="4" />
        <text x="34" y="48" className="fnode-t">
          GitHub
        </text>
        <text x="34" y="68" className="fnode-s">
          PRs · webhooks · review API
        </text>
      </g>
      <g className="fnode">
        <rect x="532" y="18" width="212" height="66" rx="4" />
        <text x="550" y="48" className="fnode-t">
          This site
        </text>
        <text x="550" y="68" className="fnode-s">
          React + TypeScript · Netlify
        </text>
      </g>
      <g className="fnode core">
        <rect x="272" y="118" width="216" height="72" rx="4" />
        <text x="380" y="150" textAnchor="middle" className="fnode-t">
          Spring Boot API
        </text>
        <text x="380" y="170" textAnchor="middle" className="fnode-s">
          Java 21 · Render
        </text>
      </g>
      <g className="fnode">
        <rect x="40" y="234" width="252" height="66" rx="4" />
        <text x="58" y="264" className="fnode-t">
          Neon PostgreSQL
        </text>
        <text x="58" y="284" className="fnode-s">
          reviews · pgvector-ready schema
        </text>
      </g>
      <g className="fnode">
        <rect x="468" y="234" width="252" height="66" rx="4" />
        <text x="486" y="264" className="fnode-t">
          Gemini LLM
        </text>
        <text x="486" y="284" className="fnode-s">
          via adapter · RULES fallback
        </text>
      </g>
      <path d="M228 62 C 300 84, 320 96, 344 112" className="arch-line" markerEnd="url(#arr2)" />
      <path d="M416 112 C 440 96, 460 84, 532 62" className="arch-line" markerEnd="url(#arr2)" />
      <path d="M532 62 C 460 84, 440 96, 416 112" className="arch-line dim" />
      <path d="M344 112 C 320 96, 300 84, 228 62" className="arch-line dim" />
      <path
        d="M330 190 C 300 210, 260 222, 210 232"
        className="arch-line"
        markerStart="url(#arr2)"
        markerEnd="url(#arr2)"
      />
      <path
        d="M430 190 C 460 210, 500 222, 550 232"
        className="arch-line"
        markerStart="url(#arr2)"
        markerEnd="url(#arr2)"
      />
      <text x="238" y="98" className="arch-lab">
        webhook
      </text>
      <text x="468" y="98" className="arch-lab">
        REST /api
      </text>
      <text x="196" y="224" className="arch-lab">
        JDBC
      </text>
      <text x="512" y="224" className="arch-lab">
        chat completions
      </text>
    </svg>
  );
}
