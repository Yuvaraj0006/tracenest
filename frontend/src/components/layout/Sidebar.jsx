import { NavLink } from 'react-router-dom';
import {
  Activity,
  AlertTriangle,
  BellRing,
  BrainCircuit,
  GitBranch,
  GitCompare,
  HeartPulse,
  LayoutDashboard,
  Route as RouteIcon,
  Server,
  Settings,
  X,
} from 'lucide-react';

const OBSERVABILITY_ITEMS = [
  { to: '/', label: 'Overview', icon: LayoutDashboard, end: true },
  { to: '/services', label: 'Services', icon: Server },
  { to: '/health', label: 'Service Health', icon: HeartPulse },
  { to: '/traces', label: 'Traces', icon: GitBranch, end: true },
  { to: '/traces/compare', label: 'Trace Comparison', icon: GitCompare },
  { to: '/critical-path', label: 'Critical Path', icon: RouteIcon },
];

const INTELLIGENCE_ITEMS = [
  { to: '/anomalies', label: 'Anomalies', icon: AlertTriangle },
  { to: '/alerts', label: 'Alerts & Rules', icon: BellRing },
  { to: '/rca', label: 'Root Cause Analysis', icon: BrainCircuit },
];

const SYSTEM_ITEMS = [
  { to: '/settings', label: 'Settings', icon: Settings },
];

export default function Sidebar({ isOpen, onClose }) {
  return (
    <>
      <div
        className={`sidebar-backdrop ${isOpen ? 'open' : ''}`}
        onClick={onClose}
        aria-hidden="true"
      />
      <aside className={`sidebar ${isOpen ? 'open' : ''}`} aria-label="Primary Navigation">
        <div className="sidebar-brand">
          <NavLink to="/" className="sidebar-logo" onClick={onClose}>
            <span className="sidebar-logo-mark">
              <Activity size={18} />
            </span>
            <span>TraceNest</span>
          </NavLink>
          <button
            type="button"
            className="icon-btn mobile-menu-btn"
            onClick={onClose}
            aria-label="Close navigation menu"
          >
            <X size={16} />
          </button>
        </div>

        <nav className="sidebar-nav">
          <div className="sidebar-section-label">Observability</div>
          {OBSERVABILITY_ITEMS.map((item) => {
            const Icon = item.icon;
            return (
              <NavLink
                key={item.to}
                to={item.to}
                end={item.end}
                onClick={onClose}
                className={({ isActive }) => `sidebar-link ${isActive ? 'active' : ''}`}
              >
                <Icon size={17} />
                <span>{item.label}</span>
              </NavLink>
            );
          })}

          <div className="sidebar-section-label" style={{ marginTop: 10 }}>
            Intelligence
          </div>
          {INTELLIGENCE_ITEMS.map((item) => {
            const Icon = item.icon;
            return (
              <NavLink
                key={item.to}
                to={item.to}
                onClick={onClose}
                className={({ isActive }) => `sidebar-link ${isActive ? 'active' : ''}`}
              >
                <Icon size={17} />
                <span>{item.label}</span>
              </NavLink>
            );
          })}

          <div className="sidebar-section-label" style={{ marginTop: 10 }}>
            System
          </div>
          {SYSTEM_ITEMS.map((item) => {
            const Icon = item.icon;
            return (
              <NavLink
                key={item.to}
                to={item.to}
                onClick={onClose}
                className={({ isActive }) => `sidebar-link ${isActive ? 'active' : ''}`}
              >
                <Icon size={17} />
                <span>{item.label}</span>
              </NavLink>
            );
          })}
        </nav>

        <div className="sidebar-footer">
          <div style={{ fontWeight: 600, color: 'var(--text-secondary)' }}>TraceNest Platform</div>
          <div style={{ marginTop: 2 }}>OpenTelemetry + RCA v1.0</div>
        </div>
      </aside>
    </>
  );
}
