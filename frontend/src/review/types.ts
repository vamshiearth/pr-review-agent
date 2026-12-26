/** What the server sends. The names match DashboardController.java. */
export type Severity = 'BLOCKER' | 'WARNING' | 'NIT'
export type Category = 'CORRECTNESS' | 'NULL_SAFETY' | 'N_PLUS_ONE' | 'TRANSACTION' | 'SECURITY' | 'MISSING_TEST' | 'STYLE' | 'PERFORMANCE'
/** LLM: the AI read it. RULES: the fixed checks did. MIXED: some files each. */
export type Engine = 'LLM' | 'MIXED' | 'RULES'
export type Status = 'QUEUED' | 'RUNNING' | 'DONE' | 'FAILED' | 'REPLACED'

export type Draft = { filePath: string; line: number | null; severity: Severity; category: Category; message: string; suggestedFix: string | null }
export type Finding = Draft & { id: number; engine: Engine | null; carried: boolean }
export type Counts = { blockers: number; warnings: number; nits: number }
export type Review = {
  id: number; repo: string; isPrivate: boolean; number: number; title: string; author: string | null; url: string | null
  state: 'OPEN' | 'MERGED' | 'CLOSED'; status: Status; engine: Engine; risk: number | null; error: string | null; headSha: string | null
  files: number | null; aiFiles: number | null; createdAt: string; startedAt: string | null; finishedAt: string | null
}
export type ReviewSummary = { review: Review; counts: Counts }
export type FileResult = { path: string; engine: Engine; attempts: number; elapsedMs: number; providerMs: number; httpStatus: number | null; failure: string | null; group: number | null; reader?: string | null }
export type Trace = {
  llmConfigured: boolean; eligibleFiles: number | null; files: FileResult[]; timingsMs: Record<string, number>; requests: number | null
  fixed: { filePath: string; line: number | null; severity: Severity; category: Category; message: string }[]
}
export type Coverage = { reviewedFiles: number; llmFiles: number; rulesFiles: number; fallbackFiles: number; percent: number | null; attempts: number; retries: number }
export type ReviewDetail = {
  review: Review; counts: Counts; findings: Finding[]; coverage: Coverage | null; trace: Trace | null; history: Review[]
  configProblems: string[]; canRerun: boolean
}
export type Code = { path: string; status: string; patch: string }
export type Repository = {
  id: number; name: string; isPrivate: boolean; account: string; defaultBranch: string; config: string | null; configProblems: string[]
  reviews: number; openPullRequests: number; lastReviewAt: string | null; lastRisk: number | null; open: Counts
}
export type Installation = { id: number; accountLogin: string; suspended: boolean; repos: string[] }
export type Insights = {
  days: number
  reviews: { id: number; repo: string; number: number; at: string; risk: number | null; files: number | null; aiFiles: number | null; seconds: number }[]
  categories: { category: Category; severity: Severity; count: number }[]
}
export type ServiceStatus = { ai: { on: boolean; name?: string | null; model: string | null; restingSeconds: number }; waiting: number; signIn: boolean; signInAt?: string | null; installUrl: string; example: string }
export type Me = { login: string; name: string; avatarUrl: string }

export const SEVERITIES: Severity[] = ['BLOCKER', 'WARNING', 'NIT']
export const CATEGORIES: Category[] = ['SECURITY', 'CORRECTNESS', 'NULL_SAFETY', 'N_PLUS_ONE', 'TRANSACTION', 'PERFORMANCE', 'MISSING_TEST', 'STYLE']
export const POINTS: Record<Severity, number> = { BLOCKER: 25, WARNING: 10, NIT: 3 }
export const riskOf = (findings: { severity: Severity }[]) => Math.min(100, findings.reduce((sum, { severity }) => sum + POINTS[severity], 0))
export const countsOf = (findings: { severity: Severity }[]): Counts => ({
  blockers: findings.filter((f) => f.severity === 'BLOCKER').length,
  warnings: findings.filter((f) => f.severity === 'WARNING').length,
  nits: findings.filter((f) => f.severity === 'NIT').length,
})
