import { describe, expect, it } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { delay, http, HttpResponse } from 'msw';
import App from '../App';
import HealthHistoryPanel from '../components/health/HealthHistoryPanel';
import AnomaliesPage from '../pages/AnomaliesPage';
import RcaPage from '../pages/RcaPage';
import CriticalPathPage from '../pages/CriticalPathPage';
import { server } from '../test/setupTests';

describe('Observability Panels, Pages & Theme Toggle', () => {
  it('renders HealthHistoryPanel loading, data, empty, and error states', async () => {
    // 1. Loading -> Data state
    server.use(
      http.get('*/api/v1/health/services/svc-order/history', async () => {
        await delay(50);
        return HttpResponse.json([
          {
            id: 'h1',
            serviceId: 'svc-order',
            status: 'UP',
            httpStatusCode: 200,
            responseTimeMs: 22,
            errorMessage: null,
            checkedAt: '2026-12-05T13:30:00Z',
          },
        ]);
      }),
    );

    const { rerender } = render(<HealthHistoryPanel serviceId="svc-order" serviceName="order-service" />);
    expect(screen.getByText(/loading health probe history/i)).toBeInTheDocument();
    expect(await screen.findByText(/status timeline \(last 1 probe\)/i)).toBeInTheDocument();

    // 2. Empty state
    server.use(http.get('*/api/v1/health/services/svc-empty/history', () => HttpResponse.json([])));
    rerender(<HealthHistoryPanel serviceId="svc-empty" serviceName="empty-service" />);
    expect(await screen.findByText(/no health check history recorded yet/i)).toBeInTheDocument();

    // 3. Error state
    server.use(
      http.get('*/api/v1/health/services/svc-err/history', () =>
        HttpResponse.json({ message: 'History query failed' }, { status: 500 }),
      ),
    );
    rerender(<HealthHistoryPanel serviceId="svc-err" serviceName="broken-service" />);
    expect(await screen.findByText(/health history unavailable/i)).toBeInTheDocument();
    expect(screen.getByText(/history query failed/i)).toBeInTheDocument();
  });

  it('renders AnomaliesPage summary and anomaly table rows', async () => {
    render(
      <MemoryRouter>
        <AnomaliesPage />
      </MemoryRouter>,
    );

    expect(await screen.findByRole('heading', { level: 1, name: /anomaly detection alerts/i })).toBeInTheDocument();
    expect(await screen.findByText('LATENCY_SPIKE')).toBeInTheDocument();
    expect(screen.getByText('payment-service')).toBeInTheDocument();
  });

  it('renders RcaPage with observed facts separated from suspected root cause', async () => {
    render(
      <MemoryRouter>
        <RcaPage />
      </MemoryRouter>,
    );

    const hypothesisHeading = await screen.findByText(/suspected root cause hypothesis/i);
    expect(hypothesisHeading).toBeInTheDocument();
    expect(screen.getAllByText(/downstream payment-service timeout on post \/charge-gateway/i).length).toBeGreaterThanOrEqual(1);

    const evidenceHeading = screen.getByText(/supporting evidence/i);
    expect(evidenceHeading).toBeInTheDocument();
    expect(hypothesisHeading.closest('div')).not.toBe(evidenceHeading.closest('div'));
    expect(screen.getByText(/observed span post \/charge-gateway in payment-service took 1150 ms/i)).toBeInTheDocument();
    expect(screen.getByText(/observed error message on payment-service span/i)).toBeInTheDocument();
  });

  it('renders CriticalPathPage calculation metrics, parallel shadowed work, and span evidence', async () => {
    render(
      <MemoryRouter initialEntries={['/critical-path/trace-beta-999888777666']}>
        <Routes>
          <Route path="/critical-path/:traceId" element={<CriticalPathPage />} />
        </Routes>
      </MemoryRouter>,
    );

    expect(await screen.findByText('Critical Path Duration')).toBeInTheDocument();
    expect(screen.getAllByText('1.21 s').length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText('42 ms')).toBeInTheDocument(); // Shadowed Work Saved
    expect(screen.getByText('Parallel Shadowed')).toBeInTheDocument();
    expect(screen.getByText('POST /charge-gateway')).toBeInTheDocument();
  });

  it('toggles between dark and light theme via Navbar and persists preference', async () => {
    const user = userEvent.setup();
    render(<App />);

    const toggleBtn = await screen.findByRole('button', { name: /switch to light theme/i });
    await user.click(toggleBtn);

    await waitFor(() => {
      expect(document.documentElement.getAttribute('data-theme')).toBe('light');
    });
    expect(JSON.parse(localStorage.getItem('tracenest_preferences') || '{}').theme).toBe('light');

    const backToDarkBtn = await screen.findByRole('button', { name: /switch to dark theme/i });
    await user.click(backToDarkBtn);

    await waitFor(() => {
      expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
    });
  });

  it('clears demo data on OverviewPage and displays deleted counts including services and health records', async () => {
    const user = userEvent.setup();
    render(<App />);

    const clearBtn = await screen.findByRole('button', { name: /clear demo data/i });
    await user.click(clearBtn);

    const feedback = await screen.findByTestId('demo-cleanup-feedback');
    expect(feedback).toHaveTextContent(/1 traces/i);
    expect(feedback).toHaveTextContent(/3 spans/i);
    expect(feedback).toHaveTextContent(/0 services/i);
    expect(feedback).toHaveTextContent(/0 health records/i);
  });

  it('displays deleted counts including services and health records when clearing demo data', async () => {
    server.use(
      http.get('*/api/v1/demo/status', () =>
        HttpResponse.json({ demoTraces: 12, demoServices: 3 }),
      ),
      http.delete('*/api/v1/demo/data', () =>
        HttpResponse.json({
          deletedTraces: 12,
          deletedSpans: 36,
          deletedAnomalies: 2,
          deletedIncidents: 1,
          deletedAlerts: 3,
          deletedNotifications: 2,
          deletedDemoRules: 3,
          deletedServices: 3,
          deletedHealthCheckRecords: 6,
        }),
      ),
    );
    const user = userEvent.setup();
    render(<App />);

    const clearBtn = await screen.findByRole('button', { name: /clear demo data/i });
    await user.click(clearBtn);

    const feedback = await screen.findByTestId('demo-cleanup-feedback');
    expect(feedback).toHaveTextContent(/12 traces/i);
    expect(feedback).toHaveTextContent(/36 spans/i);
    expect(feedback).toHaveTextContent(/3 services/i);
    expect(feedback).toHaveTextContent(/6 health records/i);
  });
});
