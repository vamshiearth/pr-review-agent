import { useLayoutEffect } from 'react'
import type { RefObject } from 'react'

/**
 * Puts remarks in the margin next to the lines they are about, and moves them down where two would overlap.
 * A remark names its line with data-for, and the line has the same name in data-line.
 */
export function useMargin(sheet: RefObject<HTMLElement | null>, wide: boolean, change: unknown) {
  useLayoutEffect(() => {
    const root = sheet.current
    if (!root) return
    const place = () => {
      const remarks = [...root.querySelectorAll<HTMLElement>('[data-for]')]
      const margin = root.querySelector<HTMLElement>('.margin')
      if (!margin) return
      if (!wide) {
        for (const remark of remarks) remark.style.top = ''
        margin.style.minHeight = ''
        return
      }
      const start = margin.getBoundingClientRect().top
      let free = 0
      const tops = remarks.map((remark) => {
        const line = root.querySelector(`[data-line="${CSS.escape(remark.dataset.for!)}"]`)
        const top = Math.max(free, line ? line.getBoundingClientRect().top - start - 8 : 0)
        free = top + remark.offsetHeight + 12
        return top
      })
      remarks.forEach((remark, i) => { remark.style.top = `${tops[i]}px` })
      margin.style.minHeight = `${free}px`
    }
    place()
    const size = new ResizeObserver(place)
    size.observe(root)
    return () => size.disconnect()
  }, [sheet, wide, change])
}
