import { useEffect } from 'react'
import { End, HouseRules, Shelf, Start } from './Sections'
import { useData, useSession } from '../app/api'
import { Film } from './Film'
import { INSTALL } from './links'
import { Menu } from './Menu'
import { Quota } from './Quota'
import { startSmoothScroll } from './scroll'
import { Try } from './Try'
import '../review/review.css'
import '../app/app.css'
import './site.css'

export default function Home() {
  const { data: status } = useData('status', (api) => api.status())
  // Only the main reader gets a mention here. The backup may be out of quota, and then the promise would be wrong.
  const reader = status?.ai.on && status.ai.name === 'Claude' ? 'Claude' : null
  useEffect(() => startSmoothScroll(), [])
  return (
    <div className="site" id="top">
      <Menu install={INSTALL} signedIn={!!useSession()} />
      <main>
        <Film install={INSTALL} reader={reader} />
        <Try />
        <Quota reader={reader} />
        <HouseRules />
        <Shelf />
        <Start install={INSTALL} reader={reader} />
      </main>
      <End install={INSTALL} />
    </div>
  )
}
