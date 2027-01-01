import { useEffect, useState } from 'react'
import RefreshSelect from '../components/RefreshSelect.jsx'

const INDEX_OPTIONS = [
  { value: 'sensex', label: 'Sensex' },
  { value: 'nifty', label: 'Nifty' },
  { value: 'banknifty', label: 'Bank Nifty' },
]

const fmtInt = (n) => Number(n).toLocaleString('en-IN')
const fmtPrice = (n) =>
  Number(n).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const fmtSigned = (n) => `${n > 0 ? '+' : ''}${fmtInt(n)}`

/** Today's date in local time as YYYY-MM-DD, the format a date input expects. */
function todayLocal() {
  const d = new Date()
  const pad = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

/** Signed change cell: green when positive, red when negative. */
function Change({ value }) {
  if (value == null) return <td className="num muted">—</td>
  const cls = value > 0 ? 'chg up' : value < 0 ? 'chg down' : ''
  return <td className={`num ${cls}`}>{fmtSigned(value)}</td>
}

/** Arrow for the direction change: green up when the difference rose, red down when it fell. */
function Arrow({ arrow }) {
  if (arrow === 'UP') return <td className="num oi-arrow up" title="Difference rose">▲</td>
  if (arrow === 'DOWN') return <td className="num oi-arrow down" title="Difference fell">▼</td>
  if (arrow === 'FLAT') return <td className="num oi-arrow muted" title="Difference unchanged">▬</td>
  return <td className="num muted">—</td>
}

export default function OI() {
  const [form, setForm] = useState(() => ({
    date: todayLocal(),
    index: 'nifty',
    strikes: '5',
    expiry: '',
  }))
  const [expiries, setExpiries] = useState([])
  const [expiriesLoading, setExpiriesLoading] = useState(true)
  const [expiriesError, setExpiriesError] = useState(null)

  // The table's query, set on Submit. Null until the form has been submitted once.
  const [query, setQuery] = useState(null)
  const [refreshMin, setRefreshMin] = useState(1)
  const [table, setTable] = useState(null)
  const [tableError, setTableError] = useState(null)
  const [tableLoading, setTableLoading] = useState(false)

  const update = (field) => (e) => setForm((prev) => ({ ...prev, [field]: e.target.value }))

  // Load the expiry dates of the selected index; each index has its own list, so a change of index
  // clears the old choice and selects the nearest expiry of the new one.
  useEffect(() => {
    const controller = new AbortController()
    setExpiriesLoading(true)
    setExpiriesError(null)
    setExpiries([])
    setForm((prev) => ({ ...prev, expiry: '' }))

    fetch(`/api/options/${form.index}/expiries`, { signal: controller.signal })
      .then((res) => {
        if (!res.ok) throw new Error(`HTTP ${res.status}`)
        return res.json()
      })
      .then((dates) => {
        setExpiries(dates)
        setForm((prev) => ({ ...prev, expiry: dates[0] ?? '' }))
      })
      .catch((err) => {
        if (err.name !== 'AbortError') setExpiriesError(err.message)
      })
      .finally(() => {
        if (!controller.signal.aborted) setExpiriesLoading(false)
      })

    return () => controller.abort()
  }, [form.index])

  // The exchanges publish only the current open interest, so each request records a snapshot on the server.
  // Polling at the chosen interval is what builds the trend; the table is whatever has been recorded so far.
  useEffect(() => {
    if (!query) return
    const controller = new AbortController()
    const params = new URLSearchParams({ strikes: String(query.strikes) })
    if (query.expiry) params.set('expiry', query.expiry)
    const url = `/api/options/${query.index}/oi?${params}`

    const load = () => {
      setTableLoading(true)
      fetch(url, { signal: controller.signal })
        .then((res) => {
          if (!res.ok) throw new Error(`HTTP ${res.status}`)
          return res.json()
        })
        .then((json) => {
          setTable(json)
          setTableError(null)
        })
        .catch((err) => {
          if (err.name !== 'AbortError') setTableError(err.message)
        })
        .finally(() => {
          if (!controller.signal.aborted) setTableLoading(false)
        })
    }

    load()
    const timer = setInterval(load, refreshMin * 60 * 1000)
    return () => {
      controller.abort()
      clearInterval(timer)
    }
  }, [query, refreshMin])

  const handleSubmit = (e) => {
    e.preventDefault()
    setTable(null)
    setTableError(null)
    setQuery({ index: form.index, expiry: form.expiry, strikes: Number(form.strikes) })
  }

  const indexLabel = INDEX_OPTIONS.find((o) => o.value === form.index)?.label

  let expiryPlaceholder = null
  if (expiriesLoading) expiryPlaceholder = 'Loading…'
  else if (expiriesError) expiryPlaceholder = 'Failed to load'
  else if (expiries.length === 0) expiryPlaceholder = 'No expiries available'

  // Newest first, so the latest reading is at the top.
  const rows = table ? [...table.rows].reverse() : []

  return (
    <main className="page">
      <h1 className="page-title">OI</h1>

      <form className="oi-form" onSubmit={handleSubmit}>
        <label className="oi-field">
          Date
          <input type="date" value={form.date} onChange={update('date')} required />
        </label>

        <label className="oi-field">
          Index
          <select value={form.index} onChange={update('index')} required>
            {INDEX_OPTIONS.map((o) => (
              <option key={o.value} value={o.value}>
                {o.label}
              </option>
            ))}
          </select>
        </label>

        <label className="oi-field">
          No. of strikes
          <input
            type="number"
            min="1"
            max="200"
            step="1"
            value={form.strikes}
            onChange={update('strikes')}
            required
          />
        </label>

        <label className="oi-field">
          Expiry date
          <select
            value={form.expiry}
            onChange={update('expiry')}
            disabled={expiryPlaceholder !== null}
            required
          >
            {expiryPlaceholder !== null ? (
              <option value="">{expiryPlaceholder}</option>
            ) : (
              expiries.map((d) => (
                <option key={d} value={d}>
                  {d}
                </option>
              ))
            )}
          </select>
        </label>

        <button type="submit" disabled={!form.expiry}>
          Submit
        </button>
      </form>

      {expiriesError && <p className="error">Could not load expiry dates: {expiriesError}</p>}
      {!expiriesLoading && !expiriesError && expiries.length === 0 && (
        <p className="muted small-text">No expiry dates are listed for {indexLabel} right now.</p>
      )}

      {query && (
        <section className="oi-result">
          <div className="oi-result-head">
            <RefreshSelect value={refreshMin} onChange={setRefreshMin} />
            <p className="muted small-text">
              {indexLabel} · expiry {query.expiry || table?.expiry} · {query.strikes} strikes nearest the money
              {table && (
                <>
                  {' '}
                  · index <strong>{fmtPrice(table.ltp)}</strong> · exchange as of {table.asOf}
                </>
              )}
              {tableLoading && ' · updating…'}
            </p>
          </div>

          {tableError && <p className="error">Failed to load open interest: {tableError}</p>}
          {!table && !tableError && <p className="muted">Loading…</p>}

          {table && rows.length === 0 && (
            <p className="muted">No open interest recorded yet for these strikes.</p>
          )}

          {table && (
            <div className="oi-day">
              <div className="oi-day-item">
                <span className="oi-day-label">Open</span>
                <span className="oi-day-value">{table.day.open == null ? '—' : fmtPrice(table.day.open)}</span>
              </div>
              <div className="oi-day-item">
                <span className="oi-day-label">High</span>
                <span className="oi-day-value up">{table.day.high == null ? '—' : fmtPrice(table.day.high)}</span>
              </div>
              <div className="oi-day-item">
                <span className="oi-day-label">Low</span>
                <span className="oi-day-value down">{table.day.low == null ? '—' : fmtPrice(table.day.low)}</span>
              </div>
              <div className="oi-day-item">
                <span className="oi-day-label">Last</span>
                <span className="oi-day-value">{fmtPrice(table.ltp)}</span>
              </div>
            </div>
          )}

          {table && table.strikePrices.length > 0 && (
            <div className="oi-strikes">
              <span className="oi-strikes-label">
                OI is calculated over these {table.strikePrices.length} strikes (call and put at each), nearest the
                money
              </span>
              <div className="oi-strike-chips">
                {table.strikePrices.map((s) => (
                  <span key={s} className={s === table.atmStrike ? 'oi-strike-chip atm' : 'oi-strike-chip'}>
                    {fmtInt(s)}
                  </span>
                ))}
              </div>
            </div>
          )}

          {table && rows.length > 0 && !rows[0].changeAvailable && (
            <p className="oi-nochange">no change data from {table.source}</p>
          )}

          {table && rows.length > 0 && (
            <div className="chain-wrapper">
              <table className="chain oi-table">
                <thead>
                  <tr>
                    <th className="num">Time</th>
                    <th className="num">LTP</th>
                    <th className="num">Chng. in Call OI</th>
                    <th className="num">Chng. in Put OI</th>
                    <th className="num">Diff. in OI</th>
                    <th className="num">Chng. in Direction</th>
                    <th className="num">Arrow</th>
                    <th className="num">Net PCR</th>
                    <th className="num">Support / Resistance</th>
                    <th>View</th>
                  </tr>
                </thead>
                <tbody>
                  {rows.map((r) => (
                    <tr key={r.time}>
                      <td className="num muted">
                        {new Date(r.time).toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit', second: '2-digit' })}
                      </td>
                      <td className="num">{fmtPrice(r.ltp)}</td>
                      <Change value={r.callChangeOi} />
                      <Change value={r.putChangeOi} />
                      <Change value={r.diff} />
                      <Change value={r.directionChange} />
                      <Arrow arrow={r.arrow} />
                      <td className="num">{r.netPcr == null ? <span className="muted">—</span> : r.netPcr.toFixed(2)}</td>
                      <td className="num">
                        {r.support == null && r.resistance == null
                          ? <span className="muted">—</span>
                          : `${fmtInt(r.support ?? 0)} / ${fmtInt(r.resistance ?? 0)}`}
                      </td>
                      <td>
                        {r.view == null ? (
                          <span className="muted">—</span>
                        ) : (
                          <span className={`oi-view ${r.view.toLowerCase()}`}>{r.view}</span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}
    </main>
  )
}
