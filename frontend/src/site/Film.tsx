import { useEffect, useRef } from 'react'
import { Mark } from '../ui/Pen'
import type { Desk } from './desk'
import { everyFrame } from './loop'
import { clamp, ease, prefersCalm } from './motion'
import { scrollToY } from './scroll'
import { DEMO_PULL_REQUEST } from './links'

const STEPS = [
  { title: 'You open a pull request. It reads every line you changed.', text: 'Within a minute or so, before anyone else has time to look.' },
  { title: 'It writes next to the line, not somewhere below.', text: 'Here, one line stops with an error when nothing was passed in. The code around it doesn’t catch that.' },
  { title: 'It says how risky the change is.', text: 'A blocker counts 25, a warning 10, a small thing 3. Two warnings make 20.' },
  { title: 'You push a fix. It looks again.', text: 'What you fixed is ticked off. What it already said, it doesn’t say twice.' },
]
const LAST = STEPS.length + 1
/** Where in the film each text comes, to match what the pencil does in desk.ts. */
const FROM = [0, 0.46, 1.3, 2.72, 3.5, 4.86]
/** The film ends this many screens before its section does, so the next part slides in right away. */
const TAIL = 1.3

/** The opening: a printed pull request on a desk, and a red pencil. Scrolling moves the reviewer's hand. */
export function Film({ install, reader }: { install: string; reader: string | null }) {
  const film = useRef<HTMLElement>(null)
  const stage = useRef<HTMLDivElement>(null)
  const words = useRef<HTMLDivElement>(null)
  const light = useRef<HTMLDivElement>(null)

  useEffect(() => {
    const [section, screen] = [film.current!, stage.current!]
    const lines = [...words.current!.children] as HTMLElement[]
    const calm = prefersCalm()
    const leaving = new AbortController()
    const pointer = { x: 0, y: 0, slowX: 0, slowY: 0 }
    let desk: Desk | null = null
    let seen = true
    let length = 1
    let before = performance.now()
    let p = 0
    let written = -1

    const measure = () => { length = section.offsetHeight - window.innerHeight * TAIL }
    measure()
    const size = new ResizeObserver(measure)
    size.observe(section)

    function write() {
      if (Math.abs(p - written) < 0.0005) return
      written = p
      lines.forEach((node, i) => {
        // Each text is there while the pencil does what it says.
        const shown = i === 0 ? 1 - ease(0.1, 0.3, p) : ease(FROM[i] - 0.1, FROM[i] + 0.02, p) * (1 - ease(FROM[i + 1] - 0.24, FROM[i + 1] - 0.12, p))
        node.style.opacity = shown.toFixed(3)
        node.style.visibility = shown < 0.01 ? 'hidden' : 'visible'
        if (!calm) node.style.transform = `translate3d(0, ${((i === 0 ? -p : (FROM[i] + FROM[i + 1]) / 2 - p) * 60 * (1 - shown)).toFixed(1)}px, 0)`
      })
      light.current!.style.opacity = ease(4.62, 4.98, p).toFixed(3)
    }

    const stopLoop = everyFrame((now) => {
      const dt = Math.min(0.1, (now - before) / 1000)
      before = now
      if (!seen) return
      const to = clamp(window.scrollY / length) * LAST
      p = calm || Math.abs(to - p) < 0.0004 ? to : p + (to - p) * (1 - Math.exp(-dt * 10))
      const follow = 1 - Math.exp(-dt * 3.4)
      pointer.slowX += (pointer.x - pointer.slowX) * follow
      pointer.slowY += (pointer.y - pointer.slowY) * follow
      write()
      if (p < LAST - 0.01) desk?.draw(p, calm ? 2 : now / 1000, pointer.slowX, pointer.slowY)
    })

    const point = (event: PointerEvent) => {
      pointer.x = event.clientX / window.innerWidth - 0.5
      pointer.y = event.clientY / window.innerHeight - 0.5
    }
    if (!calm) window.addEventListener('pointermove', point, { passive: true })
    const watch = new IntersectionObserver(([entry]) => { seen = entry.isIntersecting })
    watch.observe(section)

    // Without WebGL a still picture takes the place of the scene.
    import('./desk')
      .then(({ buildDesk }) => buildDesk(screen, calm, leaving.signal))
      .then((built) => {
        if (leaving.signal.aborted) return built.dispose()
        desk = built
        screen.dataset.live = ''
      })
      .catch((error) => {
        if (leaving.signal.aborted) return
        screen.dataset.still = ''
        console.info('Showing a still picture instead of the 3D scene.', error)
      })

    return () => {
      leaving.abort()
      stopLoop()
      size.disconnect()
      window.removeEventListener('pointermove', point)
      watch.disconnect()
      desk?.dispose()
    }
  }, [])

  const watchIt = () => scrollToY(((film.current!.offsetHeight - window.innerHeight * TAIL) * 1) / LAST)

  return (
    <section className="film" ref={film} aria-label="How a review goes">
      <div className="stage" ref={stage} />
      <div className="film-words" ref={words}>
        <div className="opening">
          <h1><span className="lgtm">“Looks good<Mark shape="strike" width={8} delay={700} /></span> <span className="lgtm">to me”<Mark shape="strike" width={8} delay={1150} /></span> is not a review.</h1>
          <p>{reader ? `With PR Review Agent, ${reader} reads every pull request.` : 'PR Review Agent is a second reader for every pull request.'} It marks the lines that will cause trouble, right on GitHub, and leaves the decision to you.</p>
          <p className="actions"><a className="button" href={install}>Add it to GitHub</a><button type="button" className="button plain" onClick={watchIt}>Watch it read</button></p>
        </div>
        {STEPS.map(({ title, text }, i) => (
          <div className="slip" key={title}>
            <h2>{title}</h2>
            <p>{text}</p>
            {i === 1 && <p><a className="link" href={DEMO_PULL_REQUEST}>This is a real review. See it on GitHub</a></p>}
          </div>
        ))}
      </div>
      <div className="film-light" ref={light} aria-hidden="true" />
    </section>
  )
}
