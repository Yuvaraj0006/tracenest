import { describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { http, HttpResponse } from 'msw';
import ServicesPage from '../pages/ServicesPage';
import SettingsPage from '../pages/SettingsPage';
import { createDefaultHandlers, createMockState } from '../test/mswHandlers';
import { server } from '../test/setupTests';

describe('ServicesPage & SettingsPage Interactions', () => {
  it('lists services, validates create form, and requires confirmation before delete', async () => {
    const state = createMockState();
    server.use(...createDefaultHandlers(state));
    const user = userEvent.setup();

    render(
      <MemoryRouter>
        <ServicesPage />
      </MemoryRouter>,
    );

    expect(await screen.findByText('order-service')).toBeInTheDocument();
    expect(screen.getByText('payment-service')).toBeInTheDocument();

    // Open create modal and submit blank name -> validation error blocks request
    await user.click(screen.getByRole('button', { name: /^register service$/i }));
    await user.click(screen.getByRole('button', { name: /create service/i }));
    expect(await screen.findByText(/service name is required\./i)).toBeInTheDocument();

    // Fill valid service details and submit
    await user.type(screen.getByLabelText(/service name/i), 'inventory-service');
    await user.type(screen.getByLabelText(/health-check endpoint url/i), 'http://inventory-service:8083/actuator/health');
    await user.click(screen.getByRole('button', { name: /create service/i }));
    expect(await screen.findByText('inventory-service')).toBeInTheDocument();

    // Cancelling confirmation keeps the service intact
    const confirmSpy = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true);
    await user.click(screen.getByRole('button', { name: /delete payment-service/i }));
    expect(confirmSpy).toHaveBeenCalledTimes(1);
    expect(screen.getByText('payment-service')).toBeInTheDocument();

    // Confirming deletes the service
    await user.click(screen.getByRole('button', { name: /delete payment-service/i }));
    await waitFor(() => {
      expect(screen.queryByText('payment-service')).not.toBeInTheDocument();
    });
    confirmSpy.mockRestore();

    // Register Demo Services registers missing services (order, payment, inventory) and triggers health probe
    await user.click(screen.getByRole('button', { name: /register demo services/i }));
    expect(await screen.findByText(/registered \d+ demo service/i)).toBeInTheDocument();
    expect(screen.getByText('payment-service')).toBeInTheDocument();
  });

  it('blocks saving invalid polling interval or invalid URL in SettingsPage', async () => {
    const user = userEvent.setup();

    render(
      <MemoryRouter>
        <SettingsPage />
      </MemoryRouter>,
    );

    const apiInput = await screen.findByLabelText(/backend api base url/i);
    const healthPollInput = screen.getByLabelText(/health polling interval/i);

    await user.clear(apiInput);
    await user.type(apiInput, 'ftp://invalid-host');
    await user.clear(healthPollInput);
    await user.type(healthPollInput, '2');

    await user.click(screen.getByRole('button', { name: /save preferences/i }));

    const alerts = await screen.findAllByRole('alert');
    expect(alerts.length).toBeGreaterThanOrEqual(2);
    expect(screen.getByText(/between 5 and 3600 seconds/i)).toBeInTheDocument();
    expect(screen.getByText(/must use http:\/\//i)).toBeInTheDocument();
    expect(screen.queryByText(/preferences saved/i)).not.toBeInTheDocument();
    expect(localStorage.getItem('tracenest_preferences')).toBeNull();
  });

  it('displays backend allowlist error directly next to Health-Check Endpoint URL field', async () => {
    const state = createMockState();
    server.use(...createDefaultHandlers(state));
    server.use(
      http.post('*/api/v1/services', () =>
        HttpResponse.json(
          {
            status: 400,
            message:
              "Host 'custom-service.internal' is not allowed by the allowlist policy. Ask an admin to add it to HEALTH_MONITOR_ALLOWED_HOSTS",
          },
          { status: 400 },
        ),
      ),
    );
    const user = userEvent.setup();

    render(
      <MemoryRouter>
        <ServicesPage />
      </MemoryRouter>,
    );

    expect(await screen.findByText('order-service')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /^register service$/i }));
    await user.type(screen.getByLabelText(/service name/i), 'custom-service');
    const healthInput = screen.getByLabelText(/health-check endpoint url/i);
    await user.type(healthInput, 'http://custom-service.internal:8080/health');
    await user.click(screen.getByRole('button', { name: /create service/i }));

    const fieldError = await screen.findByTestId('health-url-field-error');
    expect(fieldError).toHaveTextContent(/Host 'custom-service\.internal' is not allowed/i);
    expect(fieldError).toHaveTextContent(/HEALTH_MONITOR_ALLOWED_HOSTS/i);
    expect(healthInput).toHaveAttribute('aria-invalid', 'true');
    expect(healthInput).toHaveAttribute('aria-describedby', 'svc-health-url-error');
  });
});
