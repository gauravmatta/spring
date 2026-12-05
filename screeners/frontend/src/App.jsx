import { useState } from 'react'
import Navbar from './components/Navbar.jsx'
import Market from './pages/Market.jsx'
import Tutorial from './pages/Tutorial.jsx'

const TABS = ['Tutorial', 'Market']

export default function App() {
  const [tab, setTab] = useState('Market')

  return (
    <>
      <Navbar tabs={TABS} active={tab} onChange={setTab} />
      {tab === 'Market' ? <Market /> : <Tutorial />}
    </>
  )
}
