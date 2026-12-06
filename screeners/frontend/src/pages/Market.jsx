import { useState } from 'react'
import OptionsColumn from '../components/OptionsColumn.jsx'
import RefreshSelect from '../components/RefreshSelect.jsx'

const INDICES = [
  { key: 'nifty', title: 'Nifty' },
  { key: 'banknifty', title: 'Bank Nifty' },
  { key: 'sensex', title: 'Sensex' },
]

export default function Market() {
  const [refreshMin, setRefreshMin] = useState(1)

  return (
    <main className="page">
      <RefreshSelect value={refreshMin} onChange={setRefreshMin} />
      <h1 className="page-title">Options</h1>
      <div className="columns">
        {INDICES.map(({ key, title }) => (
          <OptionsColumn key={key} indexKey={key} title={title} refreshMs={refreshMin * 60 * 1000} />
        ))}
      </div>
    </main>
  )
}
