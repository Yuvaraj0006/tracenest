import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import AppLayout from './components/layout/AppLayout';
import OverviewPage from './pages/OverviewPage';
import ServicesPage from './pages/ServicesPage';
import ServiceDetailPage from './pages/ServiceDetailPage';
import ServiceHealthPage from './pages/ServiceHealthPage';
import TracesPage from './pages/TracesPage';
import TraceDetailPage from './pages/TraceDetailPage';
import TraceComparisonPage from './pages/TraceComparisonPage';
import CriticalPathPage from './pages/CriticalPathPage';
import AnomaliesPage from './pages/AnomaliesPage';
import AlertsPage from './pages/AlertsPage';
import RcaPage from './pages/RcaPage';
import SettingsPage from './pages/SettingsPage';

export default function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route element={<AppLayout />}>
          <Route path="/" element={<OverviewPage />} />
          <Route path="/services" element={<ServicesPage />} />
          <Route path="/services/:id" element={<ServiceDetailPage />} />
          <Route path="/health" element={<ServiceHealthPage />} />
          <Route path="/traces" element={<TracesPage />} />
          <Route path="/traces/compare" element={<TraceComparisonPage />} />
          <Route path="/traces/:traceId" element={<TraceDetailPage />} />
          <Route path="/critical-path" element={<CriticalPathPage />} />
          <Route path="/critical-path/:traceId" element={<CriticalPathPage />} />
          <Route path="/anomalies" element={<AnomaliesPage />} />
          <Route path="/alerts" element={<AlertsPage />} />
          <Route path="/rca" element={<RcaPage />} />
          <Route path="/settings" element={<SettingsPage />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Route>
      </Routes>
    </BrowserRouter>
  );
}
