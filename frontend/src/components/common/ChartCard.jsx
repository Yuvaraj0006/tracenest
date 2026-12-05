export default function ChartCard({ title, subtitle, action, children, height = 250 }) {
  return (
    <section className="card">
      <div className="card-header">
        <div>
          <h3 className="card-title">{title}</h3>
          {subtitle && <p className="card-subtitle">{subtitle}</p>}
        </div>
        {action && <div>{action}</div>}
      </div>
      <div className="card-padded" style={{ minHeight: height }}>
        {children}
      </div>
    </section>
  );
}
