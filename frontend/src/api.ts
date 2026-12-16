export interface Finding { id:number; filePath:string; line:number|null; severity:string; category:string; message:string; suggestedFix:string|null; patternReference:string|null }
export type Engine = 'LLM' | 'RULES';
export interface Coverage {
  reviewedFiles:number; llmFiles:number; rulesFiles:number; fallbackFiles:number;
  percent:number|null; attempts:number; retries:number;
}
export interface FileResult {
  path:string; engine:Engine; attempts:number; elapsedMs:number; providerMs:number;
  httpStatus:number|null; failure:string|null;
}
export interface ReviewTrace {
  llmConfigured:boolean; eligibleFiles:number|null; files:FileResult[];
  timingsMs:Record<string, number>;
}
export interface Review {
  id:number; repo:string; prTitle:string; prNumber:number; status:string;
  scoringMode:Engine|'MIXED'; riskScore:number|null; errorMessage:string|null;
  findings:Finding[]; coverage?:Coverage|null; trace?:ReviewTrace|null;
}
export interface Stats { totalReviews:number; completed:number; repos:number; installations:number; findingsBySeverity:Record<string,number> }
export interface Installation { id:number; accountLogin:string; repos:string[] }
export interface Me { login:string; name:string; avatarUrl:string }
const base = import.meta.env.VITE_API_BASE ?? '';
export const AUTH_URL = `${base}/auth/github`;
/** The dashboard API is scoped per caller: with a stored session token the
 *  backend returns only that user's own installations; without one it
 *  returns only the app owner's public demo data. So send the token on the
 *  data calls whenever we have it. */
const authHeaders = (): Record<string,string> => {
  const t = localStorage.getItem('pragent_token');
  return t ? { Authorization: `Bearer ${t}` } : {};
};
export const api = {
  reviews: (severity?:string) => fetch(`${base}/api/reviews${severity?`?severity=${severity}`:''}`,{headers:authHeaders()}).then(r=>r.json() as Promise<Review[]>),
  stats: () => fetch(`${base}/api/stats`,{headers:authHeaders()}).then(r=>r.json() as Promise<Stats>),
  installations: () => fetch(`${base}/api/installations`,{headers:authHeaders()}).then(r=>r.json() as Promise<Installation[]>),
  me: (token:string) => fetch(`${base}/api/me`,{headers:{Authorization:`Bearer ${token}`}})
    .then(r=>r.ok? r.json() as Promise<Me> : null).catch(()=>null),
  logout: (token:string) => fetch(`${base}/api/auth/logout`,{method:'POST',headers:{Authorization:`Bearer ${token}`}}).catch(()=>{}),
};
