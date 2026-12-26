import { ArrowUpRight } from 'lucide-react'
import { useState } from 'react'
import { fromYaml, NO_RULES } from '../review/rules'
import type { HouseRules } from '../review/rules'
import { RulesBuilder } from '../review/RulesBuilder'
import { RULES_EXAMPLE } from '../site/samples'
import { useApi, useData } from './api'
import { PageHead, useLink } from './parts'
import { replace } from './route'

/** The rules live in the repository, so this page only prepares the file. Committing it stays with the team. */
export function Rules({ query }: { query: URLSearchParams }) {
  const api = useApi()
  const link = useLink()
  const { data: repositories } = useData('repositories', (from) => from.repositories())
  const repo = repositories?.find((one) => one.name === query.get('repo'))
  const [edits, setEdits] = useState<{ repo: string; rules: HouseRules } | null>(null)
  const name = repo?.name ?? ''
  const rules = edits?.repo === name ? edits.rules : repo ? fromYaml(repo.config) : NO_RULES
  const existing = repo?.config != null

  return (
    <>
      <PageHead title="House rules">
        {!!repositories?.length && (
          <label className="head-field">Repository <select value={name} onChange={(event) => replace(link(`rules${event.target.value ? `?repo=${encodeURIComponent(event.target.value)}` : ''}`))}>
            <option value="">Start with an empty file</option>
            {repositories.map((one) => <option key={one.name} value={one.name}>{one.name}</option>)}
          </select></label>
        )}
      </PageHead>
      {repo && repo.configProblems.length > 0 && <div className="note"><p>Part of the file in {repo.name} isn’t used:</p><ul>{repo.configProblems.map((problem) => <li key={problem}>{problem}</li>)}</ul></div>}
      <div className="sheet rules-sheet">
        <p className="rules-intro">This makes the file <code>.pr-agent.yaml</code>. Put it in the top folder of {repo ? repo.name : 'your repository'}, on the branch {repo ? <code>{repo.defaultBranch}</code> : 'your pull requests go to'}. The next review uses it.</p>
        <RulesBuilder rules={rules} onChange={(next) => setEdits({ repo: name, rules: next })} example={RULES_EXAMPLE} actions={(yaml) => repo && !api.example && (
          existing
            ? <a className="button" target="_blank" rel="noreferrer" href={`https://github.com/${repo.name}/edit/${repo.defaultBranch}/.pr-agent.yaml`} onClick={() => { void navigator.clipboard.writeText(yaml) }}>Copy, and edit it on GitHub<ArrowUpRight size={17} /></a>
            : <a className="button" target="_blank" rel="noreferrer" href={`https://github.com/${repo.name}/new/${repo.defaultBranch}?filename=.pr-agent.yaml&value=${encodeURIComponent(yaml)}`}>Add it on GitHub<ArrowUpRight size={17} /></a>
        )} />
      </div>
    </>
  )
}
