export default function Navbar({ tabs, active, onChange }) {
  return (
    <nav className="navbar">
      {tabs.map((tab) => (
        <button
          key={tab}
          type="button"
          className={tab === active ? 'nav-item active' : 'nav-item'}
          onClick={() => onChange(tab)}
        >
          {tab}
        </button>
      ))}
    </nav>
  )
}
