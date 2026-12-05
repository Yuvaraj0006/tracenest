import { useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { Bell, Menu, Moon, Search, Sun } from 'lucide-react';

function resolvePageTitle(pathname) {
  if (pathname === '/') return 'Dashboard Overview';
  if (pathname.startsWith('/health')) return 'Service Health Monitoring';
  if (pathname.startsWith('/services/')) return 'Service Details';
  if (pathname.startsWith('/services')) return 'Monitored Services';
  if (pathname === '/traces/compare') return 'Trace Comparison';
  if (pathname.startsWith('/traces/')) return 'Trace Execution Inspector';
  if (pathname.startsWith('/traces')) return 'Distributed Traces';
  if (pathname.startsWith('/critical-path')) return 'Critical Path Analysis';
  if (pathname.startsWith('/anomalies')) return 'Anomaly Detection';
  if (pathname.startsWith('/alerts')) return 'Alerts & Notifications';
  if (pathname.startsWith('/rca')) return 'Root Cause Analysis';
  if (pathname.startsWith('/settings')) return 'Platform Settings';
  return 'TraceNest';
}

export default function Navbar({
  onMenuToggle,
  backendStatus,
  anomalyCount,
  unreadNotifications = 0,
  theme = 'dark',
  onToggleTheme,
}) {
  const location = useLocation();
  const navigate = useNavigate();
  const [searchTerm, setSearchTerm] = useState('');

  const pageTitle = resolvePageTitle(location.pathname);

  const handleSearchSubmit = (event) => {
    event.preventDefault();
    const trimmed = searchTerm.trim();
    if (!trimmed) {
      return;
    }
    // 16–32 hex trace IDs navigate directly to trace inspection; otherwise search traces list
    if (/^[a-f0-9-]{16,64}$/i.test(trimmed)) {
      navigate(`/traces/${encodeURIComponent(trimmed)}`);
    } else {
      navigate(`/traces?q=${encodeURIComponent(trimmed)}`);
    }
  };

  const statusLabel =
    backendStatus === 'up' ? 'Backend UP' : backendStatus === 'down' ? 'Backend Offline' : 'Checking…';

  return (
    <header className="navbar">
      <div className="navbar-left">
        <button
          type="button"
          className="icon-btn mobile-menu-btn"
          onClick={onMenuToggle}
          aria-label="Open navigation menu"
        >
          <Menu size={18} />
        </button>
        <h2 className="navbar-title">{pageTitle}</h2>
      </div>

      <div className="navbar-right">
        <form className="navbar-search" onSubmit={handleSearchSubmit}>
          <Search size={14} className="navbar-search-icon" />
          <input
            type="search"
            className="navbar-search-input"
            placeholder="Search trace ID or service…"
            value={searchTerm}
            onChange={(e) => setSearchTerm(e.target.value)}
            aria-label="Global trace or service search"
          />
        </form>

        <div className="conn-pill" title="Live connection status to TraceNest Spring Boot API">
          <span className={`conn-dot ${backendStatus}`} />
          <span className="conn-pill-text">{statusLabel}</span>
        </div>

        <button
          type="button"
          className="icon-btn"
          onClick={onToggleTheme}
          title={theme === 'light' ? 'Switch to dark theme' : 'Switch to light theme'}
          aria-label={theme === 'light' ? 'Switch to dark theme' : 'Switch to light theme'}
        >
          {theme === 'light' ? <Moon size={16} /> : <Sun size={16} />}
        </button>

        <Link
          to="/alerts?tab=notifications"
          className="icon-btn"
          title="View alerts & unread notifications"
          aria-label="Unread notifications"
        >
          <Bell size={16} />
          {(unreadNotifications > 0 || anomalyCount > 0) && (
            <span className="notif-count">
              {unreadNotifications > 0
                ? unreadNotifications > 99
                  ? '99+'
                  : unreadNotifications
                : anomalyCount > 99
                  ? '99+'
                  : anomalyCount}
            </span>
          )}
        </Link>

        <div className="profile-chip" title="Platform Engineer Workspace">
          <span className="profile-avatar">OP</span>
          <span className="profile-name">SRE Console</span>
        </div>
      </div>
    </header>
  );
}
