import { describe, expect, it } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { http, HttpResponse } from 'msw';
import OverviewPage from '../pages/OverviewPage';
import TraceComparisonPage from '../pages/TraceComparisonPage';
import ComparisonInsightsPanel from '../components/traces/comparison/ComparisonInsightsPanel';
import { server } from '../test/setupTests';

describe('Trace Comparison', () => {
  it('lets users select two traces from Overview dashboard and opens TraceComparisonPage', async () => {
    const user = userEvent.setup();

    render(
      <MemoryRouter initialEntries={['/']}>
        <Routes>
          <Route path="/" element={<OverviewPage />} />
          <Route path="/traces/compare" element={<TraceComparisonPage />} />
        </Routes>
      </MemoryRouter>,
    );

    const checkboxA = await screen.findByLabelText(/select trace trace-alpha-000111222333/i);
    const checkboxB = screen.getByLabelText(/select trace trace-beta-999888777666/i);

    await user.click(checkboxA);
    await user.click(checkboxB);

    await user.click(screen.getByRole('button', { name: /compare selected \(2\)/i }));

    expect(await screen.findByRole('heading', { level: 1, name: /^trace comparison$/i })).toBeInTheDocument();
    const insightsPanel = await screen.findByTestId('comparison-insights-panel');
    expect(insightsPanel).toHaveTextContent(/Evidence-based summary \(rule-based\)/i);
    expect(insightsPanel).toHaveTextContent(/attributed primarily to 'payment-service'/i);
    expect(insightsPanel).toHaveTextContent(/Payment gateway timeout after 1150ms/i);
    expect(screen.getByText(/Services Causing Additional Latency/i)).toBeInTheDocument();
    expect(screen.getByText(/Parallel Execution Note:/i)).toBeInTheDocument();
    expect(screen.getByText(/overlapping parallel spans|execute in parallel/i)).toBeInTheDocument();
    expect(screen.getByText(/Per-Service Total Span Time Breakdown/i)).toBeInTheDocument();
    expect(screen.getAllByText(/critical-path ms/i).length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText(/Critical Path Comparison/i)).toBeInTheDocument();
  });

  it('displays helpful error state when one of the trace IDs is missing/not found', async () => {
    const user = userEvent.setup();

    render(
      <MemoryRouter initialEntries={['/traces/compare?a=trace-alpha-000111222333&b=does-not-exist']}>
        <Routes>
          <Route path="/traces/compare" element={<TraceComparisonPage />} />
        </Routes>
      </MemoryRouter>,
    );

    expect(await screen.findByText(/unable to compare traces/i)).toBeInTheDocument();
    expect(screen.getByText(/does-not-exist/i)).toBeInTheDocument();

    // Swap button & manual form submission should still stay functional
    const inputB = screen.getByLabelText(/trace b \(target\)/i);
    await user.clear(inputB);
    await user.type(inputB, 'trace-beta-999888777666');
    await user.click(screen.getByRole('button', { name: /compare traces/i }));

    expect(await screen.findByTestId('comparison-insights-panel')).toBeInTheDocument();
  });

  it('shows helpful empty guidance when fewer than two traces exist in system', async () => {
    server.use(
      http.get('*/api/v1/traces', () =>
        HttpResponse.json({ content: [], totalElements: 0, totalPages: 1, number: 0, size: 30, last: true }),
      ),
    );

    render(
      <MemoryRouter initialEntries={['/traces/compare']}>
        <Routes>
          <Route path="/traces/compare" element={<TraceComparisonPage />} />
        </Routes>
      </MemoryRouter>,
    );

    expect(await screen.findByText(/select two traces to compare/i)).toBeInTheDocument();
    expect(await screen.findByText(/at least two recorded traces are needed/i)).toBeInTheDocument();
  });

  it('renders observed facts and evidence limitations in ComparisonInsightsPanel', () => {
    render(
      <ComparisonInsightsPanel
        insights={{
          verdict: 'REGRESSION',
          confidence: 'LIMITED',
          headline: "Latency regression (+200 ms) attributed primarily to 'payment-service' (+200 total span time ms)",
          summaryNarrative:
            'Trace B took 200 ms longer (+100.0%). Using total span time ms attribution, payment-service added +200 total span time ms.',
          keyFindings: ['End-to-end duration regressed by +200 ms from 200 ms (Trace A) to 400 ms (Trace B).'],
          evidenceItems: [
            {
              category: 'SERVICE_DELTA',
              traceReference: 'payment-service',
              metric: 'total span time ms',
              observation: 'Added +200 total span time ms compared with Trace A.',
            },
          ],
          limitations: ['Trace B is marked incomplete; missing spans may hide downstream delays.'],
        }}
      />,
    );

    const panel = screen.getByTestId('comparison-insights-panel');
    expect(panel).toHaveTextContent(/Evidence-based summary \(rule-based\)/i);
    expect(panel).toHaveTextContent(/Observed Telemetry Evidence \(1\)/i);
    expect(panel).toHaveTextContent(/Added \+200 total span time ms compared with Trace A\./i);
    expect(panel).toHaveTextContent(/Evidence Limitations:/i);
    expect(panel).toHaveTextContent(/Trace B is marked incomplete/i);
  });
});
