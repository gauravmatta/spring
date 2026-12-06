import { useState } from 'react'
import Navbar from './components/Navbar.jsx'
import Market from './pages/Market.jsx'
import NiftyStrikes from './pages/NiftyStrikes.jsx'
import Tutorial from './pages/Tutorial.jsx'

const PAGES = {
  Tutorial,
  Market,
  NiftyStrikes,
}

const TABS = Object.keys(PAGES)

export default function App() {
  const [tab, setTab] = useState('Market')
  const Page = PAGES[tab]

  return (
    <>
      <Navbar tabs={TABS} active={tab} onChange={setTab} />
      <Page />
    </>
  )
}
