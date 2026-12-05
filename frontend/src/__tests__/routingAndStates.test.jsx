import { describe, expect, it } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { http, HttpResponse } from 'msw';
import App from '../App';
import ServicesPage from '../pages/ServicesPage';
import { server } from '../test/setupTests';

describe('Sidebar Routing & Empty / Error States', () => {
  it('navigates across all primary sidebar routes', async () => {
    const user = userEvent.setup();
    render(<App />);

    const nav = screen.getByRole('complementary', { name: /primary navigation/i });
    const routeChecks = [
      { link: /^services$/i, heading: /monitored microservices/i },
      { link: /^service health$/i, heading: /service health monitoring/i },
      { link: /^traces$/i, heading: /distributed traces/i },
      { link: /^trace comparison$/i, heading: /^trace comparison$/i },
      { link: /^critical path$/i, heading: /critical path & bottleneck analysis/i },
      { link: /^anomalies$/i, heading: /anomaly detection alerts/i },
      { link: /^alerts & rules$/i, heading: /alerts & notifications/i },
      { link: /^root cause analysis$/i, heading: /root cause analysis & incidents/i },
      { link: /^settings$/i, heading: /platform settings & diagnostics/i },
      { link: /^overview$/i, heading: /platform overview/i },
    ];

    for (const check of routeChecks) {
      await user.click(within(nav).getByRole('link', { name: check.link }));
      expect(await screen.findByRole('heading', { level: 1, name: check.heading })).toBeInTheDocument();
    }
  });

  it('renders empty state when no services are registered', async () => {
    server.use(http.get('*/api/v1/services', () => HttpResponse.json([])));

    render(
      <MemoryRouter>
        <ServicesPage />
      </MemoryRouter>,
    );

    expect(await screen.findByText(/no services registered/i)).toBeInTheDocument();
  });

  it('renders error state with retry when services API fails', async () => {
    server.use(
      http.get('*/api/v1/services', () =>
        HttpResponse.json({ message: 'Database connection unavailable' }, { status: 500 }),
      ),
    );

    render(
      <MemoryRouter>
        <ServicesPage />
      </MemoryRouter>,
    );

    expect(await screen.findByText(/could not load services/i)).toBeInTheDocument();
    expect(screen.getByText(/database connection unavailable/i)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /retry/i })).toBeInTheDocument();
  });
});
