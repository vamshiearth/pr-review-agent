
export interface Finding { id:number; filePath:string; line:number|null; severity:string; category:string; message:string; suggestedFix:string|null; patternReference:string|null }
export interface Review { id:number; repo:string; prTitle:string; prNumber:number; status:string; scoringMode:string; riskScore:number|null; errorMessage:string|null; findings:Finding[] }
export interface Stats { totalReviews:number; completed:number; repos:number; installations:number; findingsBySeverity:Record<string,number> }
export interface Installation { id:number; accountLogin:string; repos:string[] }
export interface Me { login:string; name:string; avatarUrl:string }
const base = import.meta.env.VITE_API_BASE ?? '';
export const AUTH_URL = `${base}/auth/github`;
export const api = {
  reviews: (severity?:string) => fetch(`${base}/api/reviews${severity?`?severity=${severity}`:''}`).then(r=>r.json() as Promise<Review[]>),
  stats: () => fetch(`${base}/api/stats`).then(r=>r.json() as Promise<Stats>),
  installations: () => fetch(`${base}/api/installations`).then(r=>r.json() as Promise<Installation[]>),
  me: (token:string) => fetch(`${base}/api/me`,{headers:{Authorization:`Bearer ${token}`}})
    .then(r=>r.ok? r.json() as Promise<Me> : null).catch(()=>null),
  logout: (token:string) => fetch(`${base}/api/auth/logout`,{method:'POST',headers:{Authorization:`Bearer ${token}`}}).catch(()=>{}),
};
