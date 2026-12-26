import { useEffect, useRef, useState, useSyncExternalStore } from 'react'

export function useMedia(query: string) {
  return useSyncExternalStore((changed) => {
    const media = window.matchMedia(query)
    media.addEventListener('change', changed)
    return () => media.removeEventListener('change', changed)
  }, () => window.matchMedia(query).matches)
}

/** True once the element has come into view. */
export function useSeen<T extends HTMLElement>(margin = '-20%') {
  const ref = useRef<T>(null)
  const [seen, setSeen] = useState(false)
  useEffect(() => {
    if (seen || !ref.current) return
    const watch = new IntersectionObserver(([entry]) => { if (entry.isIntersecting) setSeen(true) }, { rootMargin: `0px 0px ${margin} 0px` })
    watch.observe(ref.current)
    return () => watch.disconnect()
  }, [seen, margin])
  return [ref, seen] as const
}

const RELATIVE = new Intl.RelativeTimeFormat('en', { numeric: 'auto' })
const FULL = new Intl.DateTimeFormat('en', { dateStyle: 'medium', timeStyle: 'short' })
const DAY = new Intl.DateTimeFormat('en', { day: 'numeric', month: 'short', year: 'numeric' })

export const fullTime = (iso: string) => FULL.format(new Date(iso))
export function ago(iso: string) {
  const seconds = (new Date(iso).getTime() - Date.now()) / 1000
  if (seconds > -50) return 'just now'
  if (seconds > -3000) return RELATIVE.format(Math.round(seconds / 60), 'minute')
  if (seconds > -79200) return RELATIVE.format(Math.round(seconds / 3600), 'hour')
  if (seconds > -14 * 86400) return RELATIVE.format(Math.round(seconds / 86400), 'day')
  return DAY.format(new Date(iso))
}
export const duration = (seconds: number) =>
  seconds < 9.95 ? `${seconds.toFixed(1).replace(/\.0$/, '')} s` : seconds < 90 ? `${Math.round(seconds)} s` : seconds < 5400 ? `${Math.round(seconds / 60)} min` : `${(seconds / 3600).toFixed(1)} h`
export const count = (n: number, one: string, many = `${one}s`) => `${n} ${n === 1 ? one : many}`
