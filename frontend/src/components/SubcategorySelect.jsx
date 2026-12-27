/**
 * Subcategory dropdown for one review row. Options come EXCLUSIVELY from the closed
 * taxonomy's children for the row's category (never free text), mirroring the server
 * invariant that an out-of-set subcategory is 422. A category with no children (Rent)
 * renders a disabled "—" — subcategory stays null. `name` is what a screen reader calls it.
 */
export default function SubcategorySelect({ category, taxonomy, value, onChange, name = 'Subcategory', style }) {
  const options = (taxonomy && taxonomy[category]) || [];

  if (options.length === 0) {
    return <span style={{ color: 'oklch(0.6 0.012 260)' }} title="This category has no subcategories">—</span>;
  }
  return (
    <select
      aria-label={name}
      value={value ?? ''}
      onChange={(e) => onChange(e.target.value || null)}
      style={style ?? { padding: '4px 6px', borderRadius: 6, border: '1px solid oklch(0.88 0.006 260)', background: '#fff', fontSize: 13 }}
    >
      <option value="" disabled>choose…</option>
      {options.map((sub) => (
        <option key={sub} value={sub}>{sub}</option>
      ))}
    </select>
  );
}
