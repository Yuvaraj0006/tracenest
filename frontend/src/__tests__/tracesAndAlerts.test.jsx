import { useState } from 'react';
import { describe, expect, it } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import TracesPage from '../pages/TracesPage';
import TraceDetailPage from '../pages/TraceDetailPage';
import AlertsPage from '../pages/AlertsPage';
import TraceWaterfall from '../components/traces/TraceWaterfall';
import SpanDetailsPanel from '../components/traces/SpanDetailsPanel';
import { buildSpanTree } from '../utils/traceTree';
import { createDefaultHandlers, createMockState, sampleTraceDetails } from '../test/mswHandlers';
import { server } from '../test/setupTests';

describe('TracesPage, TraceWaterfall & AlertsPage', () => {
  it('filters traces and opens TraceDetailPage when clicking a trace row', async () => {
    const user = userEvent.setup();

    render(
      <MemoryRouter initialEntries={['/traces']}>
        <Routes>
          <Route path="/traces" element={<TracesPage />} />
          <Route path="/traces/:traceId" element={<TraceDetailPage />} />
        </Routes>
      </MemoryRouter>,
    );

    expect(await screen.findByText(/trace-alpha-0001/i)).toBeInTheDocument();
    expect(screen.getByText(/trace-beta-99988/i)).toBeInTheDocument();

    // Filter by status ERROR -> hides successful alpha trace
    await user.selectOptions(screen.getByLabelText(/filter by http status/i), 'ERROR');
    await waitFor(() => {
      expect(screen.queryByText(/trace-alpha-0001/i)).not.toBeInTheDocument();
    });
    expect(screen.getByText(/trace-beta-99988/i)).toBeInTheDocument();

    // Click Explore button on trace row -> navigates to TraceDetailPage
    await user.click(screen.getByRole('button', { name: /^explore$/i }));
    expect(await screen.findByRole('heading', { name: /trace waterfall/i })).toBeInTheDocument();
    expect(await screen.findByText('POST /charge-gateway')).toBeInTheDocument();
  });

  it('renders TraceWaterfall with error span styling and opens SpanDetailsPanel on click', async () => {
    const user = userEvent.setup();
    const detail = sampleTraceDetails['trace-beta-999888777666'];
    const treeData = buildSpanTree(detail, null, null);

    function Harness() {
      const [selected, setSelected] = useState(null);
      return (
        <div>
          <TraceWaterfall
            treeData={treeData}
            selectedSpanId={selected?.spanId}
            onSelectSpan={(span) => setSelected(span)}
            highlightCriticalPath={false}
            onToggleCriticalPath={() => {}}
            hasCriticalPathData={false}
          />
          <SpanDetailsPanel span={selected} totalTimelineMs={treeData.totalTimelineMs} />
        </div>
      );
    }

    const { container } = render(<Harness />);

    expect(screen.getByText('POST /checkout')).toBeInTheDocument();
    expect(screen.getByText('POST /charge-gateway')).toBeInTheDocument();

    // Verify error span bar uses critical error CSS color token
    const errorBar = container.querySelector('.waterfall-bar-lg[title*="POST /charge-gateway"]');
    expect(errorBar).not.toBeNull();
    expect(errorBar.style.backgroundColor).toBe('var(--status-critical)');

    // Click child error span -> SpanDetailsPanel populates with error info & spanId
    const spanRow = screen.getByText('POST /charge-gateway').closest('[role="button"]');
    await user.click(spanRow);

    const panel = screen.getByTestId('span-details-panel');
    expect(panel).toHaveTextContent('span-err-2');
    expect(panel).toHaveTextContent('Payment gateway timeout after 1150ms');
  });

  it('acknowledges an active alert in AlertsPage', async () => {
    const state = createMockState();
    server.use(...createDefaultHandlers(state));
    const user = userEvent.setup();

    render(
      <MemoryRouter>
        <AlertsPage />
      </MemoryRouter>,
    );

    const titleCell = await screen.findByText('payment-service health check failed');
    const row = titleCell.closest('tr');
    expect(row).not.toBeNull();
    expect(row).toHaveTextContent('ACTIVE');

    await user.click(screen.getByRole('button', { name: /ack/i }));

    await waitFor(async () => {
      const updatedTitle = await screen.findByText('payment-service health check failed');
      expect(updatedTitle.closest('tr')).toHaveTextContent('ACKNOWLEDGED');
    });
  });
});
