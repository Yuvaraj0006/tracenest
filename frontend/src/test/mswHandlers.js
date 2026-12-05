import { http, HttpResponse } from 'msw';

export const NOW_ISO = '2026-12-05T13:30:00Z';

export const initialServices = [
  {
    id: 'svc-order',
    serviceName: 'order-service',
    serviceDescription: 'Handles customer checkout and order orchestration',
    serviceStatus: 'ACTIVE',
    serviceUrl: 'http://order-service:8081',
    healthCheckUrl: 'http://order-service:8081/actuator/health',
    healthStatus: 'UP',
    healthResponseTimeMs: 18,
    lastCheckedAt: NOW_ISO,
    lastHealthError: null,
    consecutiveFailures: 0,
    createdAt: NOW_ISO,
  },
  {
    id: 'svc-payment',
    serviceName: 'payment-service',
    serviceDescription: 'Processes payment intents and gateways',
    serviceStatus: 'DEGRADED',
    serviceUrl: 'http://payment-service:8082',
    healthCheckUrl: 'http://payment-service:8082/actuator/health',
    healthStatus: 'DOWN',
    healthResponseTimeMs: 420,
    lastCheckedAt: NOW_ISO,
    lastHealthError: 'HTTP 503 Service Unavailable',
    consecutiveFailures: 2,
    createdAt: NOW_ISO,
  },
];

export const sampleTraces = [
  {
    id: 'tr-1',
    traceId: 'trace-alpha-000111222333',
    serviceName: 'order-service',
    environment: 'production',
    endpoint: '/api/v1/orders',
    httpMethod: 'POST',
    statusCode: 201,
    durationMs: 145,
    timestamp: NOW_ISO,
    spanCount: 2,
    demo: false,
  },
  {
    id: 'tr-2',
    traceId: 'trace-beta-999888777666',
    serviceName: 'payment-service',
    environment: 'staging',
    endpoint: '/api/v1/payments/charge',
    httpMethod: 'POST',
    statusCode: 504,
    durationMs: 1210,
    timestamp: NOW_ISO,
    spanCount: 2,
    demo: true,
  },
];

export const sampleTraceDetails = {
  'trace-alpha-000111222333': {
    id: 'tr-1',
    traceId: 'trace-alpha-000111222333',
    serviceName: 'order-service',
    environment: 'production',
    endpoint: '/api/v1/orders',
    httpMethod: 'POST',
    statusCode: 201,
    durationMs: 145,
    timestamp: NOW_ISO,
    demo: false,
    spans: [
      {
        id: 'sp-1',
        spanId: 'span-root-1',
        parentSpanId: null,
        traceId: 'trace-alpha-000111222333',
        serviceName: 'order-service',
        operationName: 'POST /api/v1/orders',
        startTime: '2026-12-05T13:30:00.000Z',
        endTime: '2026-12-05T13:30:00.145Z',
        durationMs: 145,
        status: 'OK',
        error: false,
        statusCode: 201,
      },
      {
        id: 'sp-2',
        spanId: 'span-child-1',
        parentSpanId: 'span-root-1',
        traceId: 'trace-alpha-000111222333',
        serviceName: 'inventory-service',
        operationName: 'RESERVE /stock',
        startTime: '2026-12-05T13:30:00.020Z',
        endTime: '2026-12-05T13:30:00.120Z',
        durationMs: 100,
        status: 'OK',
        error: false,
      },
    ],
  },
  'trace-beta-999888777666': {
    id: 'tr-2',
    traceId: 'trace-beta-999888777666',
    serviceName: 'payment-service',
    environment: 'staging',
    endpoint: '/api/v1/payments/charge',
    httpMethod: 'POST',
    statusCode: 504,
    durationMs: 1210,
    timestamp: NOW_ISO,
    demo: true,
    spans: [
      {
        id: 'sp-3',
        spanId: 'span-root-2',
        parentSpanId: null,
        traceId: 'trace-beta-999888777666',
        serviceName: 'order-service',
        operationName: 'POST /checkout',
        startTime: '2026-12-05T13:30:00.000Z',
        endTime: '2026-12-05T13:30:01.210Z',
        durationMs: 1210,
        status: 'ERROR',
        error: true,
        statusCode: 504,
      },
      {
        id: 'sp-4',
        spanId: 'span-err-2',
        parentSpanId: 'span-root-2',
        traceId: 'trace-beta-999888777666',
        serviceName: 'payment-service',
        operationName: 'POST /charge-gateway',
        startTime: '2026-12-05T13:30:00.050Z',
        endTime: '2026-12-05T13:30:01.200Z',
        durationMs: 1150,
        status: 'ERROR',
        error: true,
        statusCode: 504,
        errorMessage: 'Payment gateway timeout after 1150ms',
      },
    ],
  },
};

export function createMockState() {
  return {
    services: initialServices.map((s) => ({ ...s })),
    traces: sampleTraces.map((t) => ({ ...t })),
    alerts: [
      {
        id: 'alert-1',
        ruleId: 'rule-1',
        ruleName: 'Payment Gateway Down',
        conditionType: 'SERVICE_DOWN',
        serviceName: 'payment-service',
        title: 'payment-service health check failed',
        message: 'Health check returned HTTP 503',
        severity: 'CRITICAL',
        status: 'ACTIVE',
        observedValue: 1,
        thresholdValue: 1,
        metricUnit: 'status',
        occurrenceCount: 2,
        createdAt: NOW_ISO,
        updatedAt: NOW_ISO,
        lastTriggeredAt: NOW_ISO,
      },
    ],
    rules: [
      {
        id: 'rule-1',
        ruleName: 'Payment Gateway Down',
        description: 'Fires when payment-service fails probes',
        conditionType: 'SERVICE_DOWN',
        targetServiceName: 'payment-service',
        thresholdValue: 1,
        evaluationIntervalSeconds: 60,
        cooldownSeconds: 300,
        severity: 'CRITICAL',
        enabled: true,
      },
    ],
    notifications: [
      {
        id: 'notif-1',
        alertId: 'alert-1',
        title: 'Critical Alert: payment-service',
        message: 'Health check returned HTTP 503',
        severity: 'CRITICAL',
        eventType: 'ALERT_TRIGGERED',
        read: false,
        createdAt: NOW_ISO,
      },
    ],
  };
}

export function createDefaultHandlers(state = createMockState()) {
  let nextServiceSeq = 100;
  const emptyPage = (items = []) => ({
    content: items,
    totalElements: items.length,
    totalPages: Math.max(1, Math.ceil(items.length / 20)),
    number: 0,
    size: 20,
    last: true,
  });

  return [
    http.get('*/api/v1/health', () =>
      HttpResponse.json({ application: 'TraceNest', status: 'UP', message: 'OK' }),
    ),
    http.get('*/api/actuator/health', () =>
      HttpResponse.json({
        status: 'UP',
        components: {
          db: { status: 'UP', details: { database: 'PostgreSQL' } },
          diskSpace: { status: 'UP' },
        },
      }),
    ),
    http.get('*/api/v1/health/services', () => HttpResponse.json(state.services)),
    http.post('*/api/v1/health/services/check-all', () => HttpResponse.json(state.services)),
    http.get('*/api/v1/health/summary', () =>
      HttpResponse.json({
        totalServices: state.services.length,
        upCount: state.services.filter((s) => s.healthStatus === 'UP').length,
        degradedCount: 0,
        downCount: state.services.filter((s) => s.healthStatus === 'DOWN').length,
        unknownCount: 0,
      }),
    ),
    http.get('*/api/v1/health/services/:id/history', ({ params }) =>
      HttpResponse.json([
        {
          id: 'hc-1',
          serviceId: params.id,
          status: 'UP',
          httpStatusCode: 200,
          responseTimeMs: 18,
          errorMessage: null,
          checkedAt: NOW_ISO,
        },
      ]),
    ),
    http.get('*/api/v1/services', () => HttpResponse.json(state.services)),
    http.get('*/api/v1/services/:id', ({ params }) => {
      const found = state.services.find((s) => s.id === params.id) || state.services[0];
      return found ? HttpResponse.json(found) : HttpResponse.json({ message: 'Not found' }, { status: 404 });
    }),
    http.post('*/api/v1/services', async ({ request }) => {
      const body = await request.json();
      const created = {
        id: `svc-${++nextServiceSeq}`,
        serviceName: body.serviceName,
        serviceDescription: body.serviceDescription || '',
        serviceStatus: body.serviceStatus || 'ACTIVE',
        serviceUrl: body.serviceUrl || '',
        healthCheckUrl: body.healthCheckUrl || '',
        healthStatus: 'UNKNOWN',
        healthResponseTimeMs: null,
        lastCheckedAt: null,
        lastHealthError: null,
        consecutiveFailures: 0,
        createdAt: NOW_ISO,
      };
      state.services.push(created);
      return HttpResponse.json(created, { status: 201 });
    }),
    http.delete('*/api/v1/services/:id', ({ params }) => {
      state.services = state.services.filter((s) => s.id !== params.id);
      return new HttpResponse(null, { status: 204 });
    }),
    http.get('*/api/v1/traces', ({ request }) => {
      const url = new URL(request.url);
      const service = url.searchParams.get('service');
      const status = url.searchParams.get('status');
      const environment = url.searchParams.get('environment');
      const traceId = url.searchParams.get('traceId');
      const q = url.searchParams.get('q');

      const filtered = state.traces.filter((t) => {
        if (service && t.serviceName !== service) return false;
        if (environment && t.environment !== environment) return false;
        if (traceId && !t.traceId.includes(traceId)) return false;
        if (status === 'ERROR' && t.statusCode < 400) return false;
        if (status === 'SUCCESS' && t.statusCode >= 400) return false;
        if (q) {
          const ql = q.toLowerCase();
          if (
            !t.serviceName.toLowerCase().includes(ql) &&
            !t.endpoint.toLowerCase().includes(ql) &&
            !t.traceId.toLowerCase().includes(ql)
          ) {
            return false;
          }
        }
        return true;
      });
      return HttpResponse.json(emptyPage(filtered));
    }),
    http.get('*/api/v1/traces/compare', ({ request }) => {
      const url = new URL(request.url);
      const traceA = url.searchParams.get('traceA');
      const traceB = url.searchParams.get('traceB');
      if (!traceA || !traceB) {
        return HttpResponse.json({ status: 400, message: 'Missing traceA or traceB' }, { status: 400 });
      }
      if (!sampleTraceDetails[traceA] || !sampleTraceDetails[traceB]) {
        return HttpResponse.json(
          { status: 404, message: `Trace with ID '${!sampleTraceDetails[traceA] ? traceA : traceB}' not found` },
          { status: 404 },
        );
      }
      return HttpResponse.json({
        traceIdA: traceA,
        traceIdB: traceB,
        attributionMetric: 'critical-path ms',
        parallelSpanNote:
          'Service total span time sums all span durations recorded per service; when child spans execute in parallel, summed span time can exceed end-to-end wall-clock duration.',
        traceA: {
          traceId: traceA,
          serviceName: 'order-service',
          endpoint: '/api/v1/orders',
          httpMethod: 'POST',
          statusCode: 201,
          environment: 'production',
          timestamp: NOW_ISO,
          totalDurationMs: 145,
          criticalPathDurationMs: 145,
          criticalPathRatioPct: 100.0,
          spanCount: 2,
          failedSpanCount: 0,
          slowestService: 'inventory-service',
          criticalSlowestOperation: 'RESERVE /stock',
          criticalBottleneckMs: 100,
          demo: false,
          traceComplete: true,
          serviceTotalSpanTimeMs: { 'order-service': 45, 'inventory-service': 100 },
          criticalPathSpans: [],
          failedSpans: [],
          errorMessages: [],
          warnings: [],
        },
        traceB: {
          traceId: traceB,
          serviceName: 'order-service',
          endpoint: '/api/v1/payments/charge',
          httpMethod: 'POST',
          statusCode: 504,
          environment: 'staging',
          timestamp: NOW_ISO,
          totalDurationMs: 1210,
          criticalPathDurationMs: 1210,
          criticalPathRatioPct: 100.0,
          spanCount: 2,
          failedSpanCount: 2,
          slowestService: 'payment-service',
          criticalSlowestOperation: 'POST /charge-gateway',
          criticalBottleneckMs: 1150,
          demo: true,
          traceComplete: true,
          serviceTotalSpanTimeMs: { 'order-service': 60, 'payment-service': 1150 },
          criticalPathSpans: [],
          failedSpans: [
            {
              spanId: 'span-err-2',
              serviceName: 'payment-service',
              operationName: 'POST /charge-gateway',
              durationMs: 1150,
              status: 'ERROR',
              errorMessage: 'Payment gateway timeout after 1150ms',
            },
          ],
          errorMessages: ['Payment gateway timeout after 1150ms'],
          warnings: [],
        },
        durationComparison: {
          traceAMs: 145,
          traceBMs: 1210,
          deltaMs: 1065,
          deltaPercentage: 734.5,
          verdict: 'REGRESSION',
        },
        spanCountComparison: {
          traceACount: 2,
          traceBCount: 2,
          delta: 0,
          verdict: 'UNCHANGED',
        },
        failedSpanComparison: {
          traceACount: 0,
          traceBCount: 2,
          delta: 2,
          verdict: 'REGRESSION',
        },
        criticalPathComparison: {
          traceADurationMs: 145,
          traceBDurationMs: 1210,
          deltaMs: 1065,
          deltaPercentage: 734.5,
          verdict: 'REGRESSION',
          traceABottleneckService: 'inventory-service',
          traceBBottleneckService: 'payment-service',
          traceABottleneckOperation: 'RESERVE /stock',
          traceBBottleneckOperation: 'POST /charge-gateway',
          bottleneckShifted: true,
          traceACriticalChain: ['inventory-service: RESERVE /stock (100 ms)'],
          traceBCriticalChain: ['payment-service: POST /charge-gateway (1150 ms)'],
        },
        serviceBreakdown: [
          {
            serviceName: 'payment-service',
            totalSpanTimeAMs: 0,
            totalSpanTimeBMs: 1150,
            totalSpanTimeDeltaMs: 1150,
            totalSpanTimeDeltaPct: null,
            criticalPathAMs: 0,
            criticalPathBMs: 1150,
            criticalPathDeltaMs: 1150,
            attributionMetric: 'critical-path ms',
            attributedAMs: 0,
            attributedBMs: 1150,
            attributedDeltaMs: 1150,
            attributionSharePct: 98.7,
            traceASpanCount: 0,
            traceBSpanCount: 1,
            traceAFailedCount: 0,
            traceBFailedCount: 1,
            verdict: 'ADDED',
          },
          {
            serviceName: 'order-service',
            totalSpanTimeAMs: 45,
            totalSpanTimeBMs: 60,
            totalSpanTimeDeltaMs: 15,
            totalSpanTimeDeltaPct: 33.3,
            criticalPathAMs: 45,
            criticalPathBMs: 60,
            criticalPathDeltaMs: 15,
            attributionMetric: 'critical-path ms',
            attributedAMs: 45,
            attributedBMs: 60,
            attributedDeltaMs: 15,
            attributionSharePct: 1.3,
            traceASpanCount: 1,
            traceBSpanCount: 1,
            traceAFailedCount: 0,
            traceBFailedCount: 1,
            verdict: 'REGRESSION',
          },
          {
            serviceName: 'inventory-service',
            totalSpanTimeAMs: 100,
            totalSpanTimeBMs: 0,
            totalSpanTimeDeltaMs: -100,
            totalSpanTimeDeltaPct: -100.0,
            criticalPathAMs: 100,
            criticalPathBMs: 0,
            criticalPathDeltaMs: -100,
            attributionMetric: 'critical-path ms',
            attributedAMs: 100,
            attributedBMs: 0,
            attributedDeltaMs: -100,
            attributionSharePct: 0.0,
            traceASpanCount: 1,
            traceBSpanCount: 0,
            traceAFailedCount: 0,
            traceBFailedCount: 0,
            verdict: 'REMOVED',
          },
        ],
        latencyRegressionContributors: [
          {
            serviceName: 'payment-service',
            totalSpanTimeAMs: 0,
            totalSpanTimeBMs: 1150,
            totalSpanTimeDeltaMs: 1150,
            totalSpanTimeDeltaPct: null,
            criticalPathAMs: 0,
            criticalPathBMs: 1150,
            criticalPathDeltaMs: 1150,
            attributionMetric: 'critical-path ms',
            attributedAMs: 0,
            attributedBMs: 1150,
            attributedDeltaMs: 1150,
            attributionSharePct: 98.7,
            traceASpanCount: 0,
            traceBSpanCount: 1,
            traceAFailedCount: 0,
            traceBFailedCount: 1,
            verdict: 'ADDED',
          },
        ],
        operationDiffs: [
          {
            serviceName: 'payment-service',
            operationName: 'POST /charge-gateway',
            traceAMs: 0,
            traceBMs: 1150,
            deltaMs: 1150,
            deltaPercentage: null,
            traceACount: 0,
            traceBCount: 1,
            traceAFailedCount: 0,
            traceBFailedCount: 1,
            verdict: 'ADDED',
          },
        ],
        errorComparison: {
          traceAErrorCount: 0,
          traceBErrorCount: 2,
          newErrorMessages: ['Payment gateway timeout after 1150ms'],
          resolvedErrorMessages: [],
          commonErrorMessages: [],
          traceAFailedSpans: [],
          traceBFailedSpans: [
            {
              spanId: 'span-err-2',
              serviceName: 'payment-service',
              operationName: 'POST /charge-gateway',
              durationMs: 1150,
              status: 'ERROR',
              errorMessage: 'Payment gateway timeout after 1150ms',
            },
          ],
        },
        insights: {
          verdict: 'REGRESSION',
          confidence: 'HIGH',
          headline: "Latency regression (+1065 ms) attributed primarily to 'payment-service' (+1150 critical-path ms)",
          summaryNarrative:
            "Trace B took 1065 ms longer (+734.5%). Using critical-path ms attribution, 'payment-service' added +1150 critical-path ms. Observed new failure evidence: Payment gateway timeout after 1150ms.",
          keyFindings: [
            'End-to-end duration regressed by +1065 ms from 145 ms (Trace A) to 1210 ms (Trace B).',
            "Largest regression contributor: 'payment-service' added +1150 critical-path ms (98.7% of positive service delta in critical-path ms).",
          ],
          evidenceItems: [
            {
              category: 'ERROR_SPAN',
              traceReference: 'payment-service',
              metric: 'POST /charge-gateway',
              observation: 'Failed with message: "Payment gateway timeout after 1150ms" (1150 ms).',
            },
          ],
          limitations: [],
        },
      });
    }),
    http.get('*/api/v1/traces/:traceId', ({ params }) => {
      const detail = sampleTraceDetails[params.traceId];
      if (!detail) {
        return HttpResponse.json({ message: 'Trace not found' }, { status: 404 });
      }
      return HttpResponse.json(detail);
    }),
    http.get('*/api/v1/analysis/traces/:traceId', ({ params }) => {
      const detail = sampleTraceDetails[params.traceId];
      if (!detail) {
        return HttpResponse.json({ message: 'Not found' }, { status: 404 });
      }
      return HttpResponse.json({
        traceId: detail.traceId,
        rootServiceName: detail.serviceName,
        totalDurationMs: detail.durationMs,
        spanCount: detail.spans.length,
        serviceBreakdown: [],
        errorSpans: detail.spans.filter((s) => s.error),
      });
    }),
    http.get('*/api/v1/analysis/traces/:traceId/critical-path', ({ params }) =>
      HttpResponse.json({
        traceId: params.traceId,
        totalTraceDurationMs: 1210,
        criticalPathDurationMs: 1210,
        criticalPathSpans: [
          {
            spanId: 'span-err-2',
            parentSpanId: 'span-root-2',
            serviceName: 'payment-service',
            operationName: 'POST /charge-gateway',
            totalSpanDurationMs: 1150,
            criticalContributionMs: 1150,
            contributionPercentage: 95.0,
            executionMode: 'SEQUENTIAL',
            depth: 1,
          },
        ],
        slowestService: 'payment-service',
        slowestOperation: 'POST /charge-gateway',
        bottleneckDurationMs: 1150,
        latencyContributionPercentage: 95.0,
        analysisWarnings: [],
        sequentialSpanIds: ['span-root-2', 'span-err-2'],
        parallelSpanIds: ['span-inv-parallel'],
        serviceLatencyContributionsMs: { 'payment-service': 1150, 'order-service': 60 },
      }),
    ),
    http.get('*/api/v1/analysis/traces/:traceId/bottlenecks', ({ params }) =>
      HttpResponse.json({
        traceId: params.traceId,
        parallelWorkShadowedMs: 42,
        serviceBottlenecks: [
          { serviceName: 'payment-service', criticalLatencyMs: 1150, contributionPercentage: 95.0 },
          { serviceName: 'order-service', criticalLatencyMs: 60, contributionPercentage: 5.0 },
        ],
        parallelSpans: [
          {
            spanId: 'span-inv-parallel',
            serviceName: 'inventory-service',
            operationName: 'CHECK /stock',
            durationMs: 42,
            onCriticalPath: false,
          },
        ],
      }),
    ),
    http.get('*/api/v1/analysis/services', () =>
      HttpResponse.json([
        { serviceName: 'order-service', totalRequests: 10, averageResponseTimeMs: 42, errorPercentage: 0 },
        { serviceName: 'payment-service', totalRequests: 5, averageResponseTimeMs: 410, errorPercentage: 20 },
      ]),
    ),
    http.get('*/api/v1/analysis/slow-spans', () => HttpResponse.json(emptyPage([]))),
    http.get('*/api/v1/analysis/errors', () => HttpResponse.json([])),
    http.get('*/api/v1/analytics/summary', () =>
      HttpResponse.json({
        totalRequests: state.traces.length,
        successfulRequests: state.traces.filter((t) => t.statusCode < 400).length,
        failedRequests: state.traces.filter((t) => t.statusCode >= 400).length,
        averageResponseTimeMs: 250,
        slowestServices: [{ serviceName: 'payment-service', averageResponseTimeMs: 410, totalRequests: 5 }],
        activeAnomalies: 1,
        openAlerts: state.alerts.filter((a) => a.status !== 'RESOLVED').length,
        healthyServices: 1,
        degradedServices: 0,
        downServices: 1,
      }),
    ),
    http.get('*/api/v1/analytics/latency', () =>
      HttpResponse.json({
        buckets: [{ timestamp: NOW_ISO, averageDurationMs: 120, requestCount: 4, errorCount: 1 }],
      }),
    ),
    http.get('*/api/v1/anomalies', () =>
      HttpResponse.json(
        emptyPage([
          {
            anomalyId: 'anom-1',
            serviceName: 'payment-service',
            operationName: 'POST /charge-gateway',
            anomalyType: 'LATENCY_SPIKE',
            severity: 'CRITICAL',
            observedValue: 1150,
            baselineValue: 110,
            deviationScore: 4.8,
            explanation: 'Observed p95 latency 1150 ms exceeded baseline 110 ms (Z=4.8).',
            detectedAt: NOW_ISO,
          },
        ]),
      ),
    ),
    http.get('*/api/v1/anomalies/summary', () =>
      HttpResponse.json({
        totalAnomalies: 1,
        criticalCount: 1,
        warningCount: 0,
        countsBySeverity: { CRITICAL: 1, HIGH: 0, MEDIUM: 0, LOW: 0 },
        latestDetectedAt: NOW_ISO,
      }),
    ),
    http.get('*/api/v1/rca/incidents', () =>
      HttpResponse.json(
        emptyPage([
          {
            incidentId: 'inc-1',
            status: 'OPEN',
            severity: 'CRITICAL',
            analysisTimestamp: NOW_ISO,
            conclusive: true,
            confidencePercentage: 84,
            confidenceLevel: 'HIGH',
            suspectedRootCause: 'Downstream payment-service timeout on POST /charge-gateway',
            affectedOperation: 'POST /charge-gateway',
            problemSummary: 'Checkout failure rate spiked after payment-service response exceeded 1.1s.',
            rootCauseRationale: 'Scored highest based on error span alignment and critical-path contribution.',
            affectedServices: ['payment-service', 'order-service'],
            examinedTraceIds: ['trace-beta-999888777666'],
            evidence: [
              'Observed span POST /charge-gateway in payment-service took 1150 ms (95.0% of critical path).',
              'Observed error message on payment-service span: Payment gateway timeout after 1150ms.',
            ],
            contributingFactors: ['Sustained latency above 1000 ms on downstream payment call'],
            recommendedInvestigation: ['Inspect payment gateway provider timeouts and connection pool limits'],
          },
        ]),
      ),
    ),
    http.get('*/api/v1/alerts', () => HttpResponse.json(emptyPage(state.alerts))),
    http.get('*/api/v1/alerts/summary', () =>
      HttpResponse.json({
        activeAlerts: state.alerts.filter((a) => a.status === 'ACTIVE').length,
        acknowledgedAlerts: state.alerts.filter((a) => a.status === 'ACKNOWLEDGED').length,
        resolvedAlerts: state.alerts.filter((a) => a.status === 'RESOLVED').length,
        criticalActiveAlerts: state.alerts.filter((a) => a.status === 'ACTIVE' && a.severity === 'CRITICAL').length,
        enabledRules: state.rules.filter((r) => r.enabled).length,
        unreadNotifications: state.notifications.filter((n) => !n.read).length,
      }),
    ),
    http.post('*/api/v1/alerts/:id/acknowledge', ({ params }) => {
      const target = state.alerts.find((a) => a.id === params.id);
      if (target) {
        target.status = 'ACKNOWLEDGED';
        target.acknowledgedAt = NOW_ISO;
        target.acknowledgedBy = 'sre-console';
      }
      return HttpResponse.json(target);
    }),
    http.get('*/api/v1/alerts/rules', () => HttpResponse.json(state.rules)),
    http.get('*/api/v1/notifications', () => HttpResponse.json(emptyPage(state.notifications))),
    http.get('*/api/v1/notifications/unread', () =>
      HttpResponse.json({ unreadCount: state.notifications.filter((n) => !n.read).length }),
    ),
    http.get('*/api/v1/demo/status', () =>
      HttpResponse.json({
        demoTraces: state.traces.filter((t) => t.demo).length,
        demoServices: state.services.filter((s) => s.demo).length,
      }),
    ),
    http.delete('*/api/v1/demo/data', () => {
      const beforeTraces = state.traces.length;
      state.traces = state.traces.filter((t) => !t.demo);
      const deletedTraces = beforeTraces - state.traces.length;

      const beforeServices = state.services.length;
      state.services = state.services.filter((s) => !s.demo);
      const deletedServices = beforeServices - state.services.length;

      return HttpResponse.json({
        deletedTraces,
        deletedSpans: deletedTraces * 3,
        deletedAnomalies: deletedTraces > 0 ? 1 : 0,
        deletedIncidents: 0,
        deletedAlerts: deletedTraces > 0 ? 1 : 0,
        deletedNotifications: 0,
        deletedDemoRules: deletedTraces > 0 ? 1 : 0,
        deletedServices,
        deletedHealthCheckRecords: deletedServices * 2,
      });
    }),
  ];
}
