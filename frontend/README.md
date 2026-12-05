# TraceNest Frontend

Enterprise dark-mode observability dashboard for **TraceNest**, built with React 19, Vite 8, React Router, Axios, Recharts, and Lucide React.

## Architecture

```
src/
├── api/                 # Centralized Axios client & modular API services
├── components/
│   ├── layout/          # Sidebar, Navbar, AppLayout
│   ├── traces/          # TraceWaterfall & SpanDetailsPanel (Step 11 Explorer)
│   └── common/          # MetricCard, StatusBadge, DataTable, ChartCard, PageHeader, States
├── hooks/               # useBackendHealth (live connectivity & alert badge polling)
├── pages/               # Overview, Services, Service Health, Traces, Trace Explorer & Comparison, Critical Path, Anomalies, Alerts & Notifications, RCA, Settings
├── styles/              # Dark observability design tokens (tokens.css) & responsive styles
└── utils/               # Formatters & span hierarchy tree builder (traceTree.js)
```

## Configuration

Set `VITE_API_BASE_URL` in `.env.development` (default: `http://localhost:8080/api`). Never store API keys or secrets in `VITE_*` variables.

## Running Locally

```bash
npm install
npm run dev      # http://localhost:5173
npm run lint     # oxlint
npm run build    # Production bundle -> dist/
```
