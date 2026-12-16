import assert from 'node:assert/strict';
import {after, test} from 'node:test';
import {createElement} from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import {createServer} from 'vite';

const vite = await createServer({server:{middlewareMode:true, hmr:false}, appType:'custom'});
after(() => vite.close());
const {ReviewRow} = await vite.ssrLoadModule('/src/ReviewRow.tsx');

function row(overrides = {}) {
  const review = {id:1, repo:'demo/repo', prTitle:'Example', prNumber:1, status:'DONE',
    scoringMode:'LLM', riskScore:0, findings:[], ...overrides};
  return renderToStaticMarkup(createElement(ReviewRow, {review}));
}

test('historical reviews do not imply complete AI coverage', () => {
  const html = row();
  assert.match(html, /Coverage unknown/);
  assert.doesNotMatch(html, /100%/);
});

test('mixed reviews show recovery, fallback, timing and engine per finding', () => {
  const html = row({
    scoringMode:'MIXED',
    coverage:{reviewedFiles:2,llmFiles:1,rulesFiles:1,fallbackFiles:1,percent:50,attempts:3,retries:1},
    trace:{llmConfigured:true,eligibleFiles:2,timingsMs:{queue:20,analysis:1100,total:1420},files:[
      {path:'A.java',engine:'LLM',attempts:2,providerMs:500,elapsedMs:1100},
      {path:'B.java',engine:'RULES',attempts:1,providerMs:100,elapsedMs:105,httpStatus:403,failure:'HTTP_ERROR'}
    ]},
    findings:[{id:2,filePath:'B.java',category:'STYLE',message:'Example',severity:'NIT'}]
  });
  for (const text of ['MIXED','AI 1/2 · 50%','1.42 s processing','HTTP 403','Recovered on attempt 2',
    'File analysis','1.10 s','B.java','RULES']) assert.ok(html.includes(text), text);
  assert.doesNotMatch(html, /AI was disabled/);
});

test('no eligible files and queued reviews show no invented percentage', () => {
  const empty = row({scoringMode:'RULES', coverage:{reviewedFiles:0,percent:null},
    trace:{eligibleFiles:0,files:[],timingsMs:{total:8}}});
  assert.match(empty, /No eligible files/);
  assert.doesNotMatch(empty, /0%/);
  assert.doesNotMatch(row({status:'RUNNING', scoringMode:'RULES'}), /RULES|0%/);
});

test('landing page keeps the interactive demo, links and architecture diagram', async () => {
  const {Landing} = await vite.ssrLoadModule('/src/Landing.tsx');
  const html = renderToStaticMarkup(createElement(Landing, {user:null, onLogout:()=>{}}));
  for (const text of ['CostSource.java', 'scene-grid', 'diagram arch', 'id="architecture"',
    'href="#/dashboard"', 'CloudPilot/pull/4', 'installations/new', 'MIXED', 'RULES',
    'How the score is built', 'Sign in with GitHub']) assert.ok(html.includes(text), text);
});
