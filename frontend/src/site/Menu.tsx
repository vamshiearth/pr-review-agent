import { useEffect, useState } from 'react'
import { Logo } from '../ui/Pen'

/** Out of the way when reading on, and back when scrolling up. */
export function Menu({ install, signedIn }: { install: string; signedIn: boolean }) {
  const [state, setState] = useState({ solid: false, away: false })
  useEffect(() => {
    let last = window.scrollY
    const look = () => {
      const y = window.scrollY
      if (Math.abs(y - last) < 6) return
      const film = document.querySelector<HTMLElement>('.film')
      const next = { solid: y > (film ? film.offsetHeight - window.innerHeight * 1.05 : 80), away: y > last && y > window.innerHeight * 0.3 }
      last = y
      setState((now) => (now.solid === next.solid && now.away === next.away ? now : next))
    }
    window.addEventListener('scroll', look, { passive: true })
    return () => window.removeEventListener('scroll', look)
  }, [])
  return (
    <header className="menu" data-solid={state.solid || undefined} data-away={state.away || undefined}>
      <a href="#top" aria-label="PR Review Agent, to the top"><Logo /></a>
      <nav aria-label="On this page"><a href="#try">Try it</a><a href="#rules">House rules</a><a href="#start">Set up</a></nav>
      <a className="menu-reviews" href="#/reviews">{signedIn ? 'My reviews' : 'Open the reviews'}</a>
      <a className="button" href={install}>Add it to GitHub</a>
    </header>
  )
}
