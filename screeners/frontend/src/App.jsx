import { useState } from 'react'
import Navbar from './components/Navbar.jsx'
import BuyableNow from './pages/BuyableNow.jsx'
import Market from './pages/Market.jsx'
import NiftyStrikes from './pages/NiftyStrikes.jsx'
import Tutorial from './pages/Tutorial.jsx'

const PAGES = {
  Tutorial,
  Market,
  NiftyStrikes,
  BuyableNow,
}

const TABS = Object.keys(PAGES)

/** Tab labels where the component name isn't readable as is. */
const LABELS = { BuyableNow: 'Buyable Now' }

export default function App() {
  const [tab, setTab] = useState('Market')
  const Page = PAGES[tab]

  return (
    <>
      <Navbar tabs={TABS} labels={LABELS} active={tab} onChange={setTab} />
      <Page />
    </>
  )
}
