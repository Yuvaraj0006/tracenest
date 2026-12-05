import apiClient from '../api/client.js';

function randomHex(byteLength) {
  const bytes = new Uint8Array(byteLength);
  if (typeof globalThis !== 'undefined' && globalThis.crypto?.getRandomValues) {
    globalThis.crypto.getRandomValues(bytes);
  } else {
    for (let i = 0; i < byteLength; i += 1) {
      bytes[i] = Math.floor(Math.random() * 256);
    }
  }
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
}

const msToNanosString = (ms) => (BigInt(Math.round(ms)) * 1_000_000n).toString();
const strAttr = (key, value) => ({ key, value: { stringValue: String(value) } });
const intAttr = (key, value) => ({ key, value: { intValue: String(Math.round(value)) } });

function buildResourceSpan(serviceName, environment, span) {
  return {
    resource: {
      attributes: [
        strAttr('service.name', serviceName),
        strAttr('deployment.environment', environment),
        strAttr('demo', 'true'),
      ],
    },
    scopeSpans: [
      {
        scope: { name: 'tracenest-ui-demo-generator', version: '1.0.0' },
        spans: [span],
      },
    ],
  };
}

function createOrderFlowTrace({ startMs, totalDurationMs, paymentDurationMs, inventoryDurationMs, failedPayment = false, scenarioLabel }) {
  const traceId = randomHex(16);
  const orderSpanId = randomHex(8);
  const paymentSpanId = randomHex(8);
  const inventorySpanId = randomHex(8);
  const env = 'demo';

  const orderStatus = failedPayment ? 504 : 201;
  const orderSpan = {
    traceId,
    spanId: orderSpanId,
    name: 'POST /api/v1/orders',
    startTimeUnixNano: msToNanosString(startMs),
    endTimeUnixNano: msToNanosString(startMs + totalDurationMs),
    attributes: [
      strAttr('demo', 'true'),
      strAttr('demo.scenario', scenarioLabel),
      strAttr('http.request.method', 'POST'),
      strAttr('url.path', '/api/v1/orders'),
      intAttr('http.response.status_code', orderStatus),
      strAttr('deployment.environment', env),
    ],
    status: failedPayment
      ? { code: 'STATUS_CODE_ERROR', message: 'Order checkout failed: upstream payment timeout' }
      : { code: 'STATUS_CODE_OK' },
  };

  const paymentStartMs = startMs + 14;
  const paymentSpan = {
    traceId,
    spanId: paymentSpanId,
    parentSpanId: orderSpanId,
    name: 'POST /payments/authorize',
    startTimeUnixNano: msToNanosString(paymentStartMs),
    endTimeUnixNano: msToNanosString(paymentStartMs + paymentDurationMs),
    attributes: [
      strAttr('demo', 'true'),
      strAttr('demo.scenario', scenarioLabel),
      strAttr('http.request.method', 'POST'),
      strAttr('url.path', '/payments/authorize'),
      intAttr('http.response.status_code', failedPayment ? 504 : 200),
      strAttr('payment.provider', 'stripe-sandbox'),
      ...(paymentDurationMs > 500
        ? [strAttr('db.statement', 'SELECT * FROM payment_ledger FOR UPDATE')]
        : []),
    ],
    status: failedPayment
      ? { code: 'STATUS_CODE_ERROR', message: 'Payment gateway timeout after 1200ms' }
      : { code: 'STATUS_CODE_OK' },
    ...(failedPayment
      ? {
          events: [
            {
              name: 'exception',
              timeUnixNano: msToNanosString(paymentStartMs + paymentDurationMs),
              attributes: [
                strAttr('exception.type', 'java.net.SocketTimeoutException'),
                strAttr('exception.message', 'Payment gateway timeout after 1200ms'),
              ],
            },
          ],
        }
      : {}),
  };

  const inventoryStartMs = startMs + 16;
  const inventorySpan = {
    traceId,
    spanId: inventorySpanId,
    parentSpanId: orderSpanId,
    name: 'POST /inventory/reserve',
    startTimeUnixNano: msToNanosString(inventoryStartMs),
    endTimeUnixNano: msToNanosString(inventoryStartMs + inventoryDurationMs),
    attributes: [
      strAttr('demo', 'true'),
      strAttr('demo.scenario', scenarioLabel),
      strAttr('http.request.method', 'POST'),
      strAttr('url.path', '/inventory/reserve'),
      intAttr('http.response.status_code', 200),
      strAttr('inventory.warehouse', 'us-east-1'),
    ],
    status: { code: 'STATUS_CODE_OK' },
  };

  return {
    traceId,
    scenarioLabel,
    resourceSpans: [
      buildResourceSpan('order-service', env, orderSpan),
      buildResourceSpan('payment-service', env, paymentSpan),
      buildResourceSpan('inventory-service', env, inventorySpan),
    ],
  };
}

export async function generateDemoScenarioViaOtlp() {
  const nowMs = Date.now();
  const traces = [];

  [42, 37, 32, 27, 22, 18, 14, 10].forEach((minsAgo, idx) => {
    const paymentMs = 34 + (idx % 4) * 5;
    const inventoryMs = 26 + (idx % 3) * 4;
    traces.push(
      createOrderFlowTrace({
        startMs: nowMs - minsAgo * 60_000,
        totalDurationMs: Math.max(paymentMs, inventoryMs) + 22,
        paymentDurationMs: paymentMs,
        inventoryDurationMs: inventoryMs,
        failedPayment: false,
        scenarioLabel: 'baseline-success-parallel',
      }),
    );
  });

  traces.push(
    createOrderFlowTrace({
      startMs: nowMs - 95_000,
      totalDurationMs: 68,
      paymentDurationMs: 44,
      inventoryDurationMs: 31,
      failedPayment: false,
      scenarioLabel: 'recent-success-parallel',
    }),
  );

  traces.push(
    createOrderFlowTrace({
      startMs: nowMs - 60_000,
      totalDurationMs: 980,
      paymentDurationMs: 940,
      inventoryDurationMs: 42,
      failedPayment: false,
      scenarioLabel: 'slow-payment-parallel',
    }),
  );

  traces.push(
    createOrderFlowTrace({
      startMs: nowMs - 35_000,
      totalDurationMs: 1260,
      paymentDurationMs: 1220,
      inventoryDurationMs: 38,
      failedPayment: true,
      scenarioLabel: 'failed-payment-timeout',
    }),
  );

  traces.push(
    createOrderFlowTrace({
      startMs: nowMs - 20_000,
      totalDurationMs: 1310,
      paymentDurationMs: 1270,
      inventoryDurationMs: 36,
      failedPayment: true,
      scenarioLabel: 'failed-payment-timeout',
    }),
  );

  const otlpPayload = {
    resourceSpans: traces.flatMap((t) => t.resourceSpans),
  };

  // 1. Send all generated spans exclusively through the real OTLP/HTTP receiver
  await apiClient.post('/v1/traces', otlpPayload);

  // 2. Ensure demo alert rules exist cleanly before evaluating anomalies & alerts
  const { data: existingRules } = await apiClient.get('/v1/alerts/rules');
  const existingNames = new Set((existingRules || []).map((r) => r.ruleName));

  const demoRules = [
    {
      ruleName: '[DEMO] High Error Rate > 10%',
      description: 'Demo rule triggered when observed trace HTTP error rate exceeds 10%.',
      conditionType: 'HIGH_ERROR_RATE',
      thresholdValue: 10.0,
      evaluationIntervalSeconds: 30,
      cooldownSeconds: 60,
      severity: 'HIGH',
      enabled: true,
    },
    {
      ruleName: '[DEMO] High Request Latency > 400ms',
      description: 'Demo rule triggered when average service response time exceeds 400 ms.',
      conditionType: 'HIGH_REQUEST_LATENCY',
      thresholdValue: 400.0,
      evaluationIntervalSeconds: 30,
      cooldownSeconds: 60,
      severity: 'HIGH',
      enabled: true,
    },
    {
      ruleName: '[DEMO] Critical Anomaly Detected',
      description: 'Demo rule triggered when statistical anomaly detection reports a CRITICAL anomaly.',
      conditionType: 'CRITICAL_ANOMALY',
      thresholdValue: 1.0,
      evaluationIntervalSeconds: 30,
      cooldownSeconds: 60,
      severity: 'CRITICAL',
      enabled: true,
    },
  ];

  for (const rule of demoRules) {
    if (!existingNames.has(rule.ruleName)) {
      await apiClient.post('/v1/alerts/rules', rule);
    }
  }

  // 3. Run real anomaly detection and alert evaluation engines
  const { data: detection } = await apiClient.post('/v1/anomalies/detect');
  const { data: evaluation } = await apiClient.post('/v1/alerts/evaluate');

  return {
    tracesSent: traces.length,
    spansSent: traces.length * 3,
    detection,
    evaluation,
  };
}

export const DEMO_SERVICE_DEFINITIONS = [
  {
    serviceName: 'order-service',
    serviceDescription: 'Customer checkout orchestration (demo)',
    serviceStatus: 'ACTIVE',
    serviceUrl: 'http://order-service:8081',
    healthCheckUrl: 'http://order-service:8081/actuator/health',
    demo: true,
  },
  {
    serviceName: 'payment-service',
    serviceDescription: 'Payment gateway authorization service (demo)',
    serviceStatus: 'ACTIVE',
    serviceUrl: 'http://payment-service:8082',
    healthCheckUrl: 'http://payment-service:8082/actuator/health',
    demo: true,
  },
  {
    serviceName: 'inventory-service',
    serviceDescription: 'Stock reservation & fulfillment service (demo)',
    serviceStatus: 'ACTIVE',
    serviceUrl: 'http://inventory-service:8083',
    healthCheckUrl: 'http://inventory-service:8083/actuator/health',
    demo: true,
  },
];

export async function registerDemoServices() {
  const { data: existing } = await apiClient.get('/v1/services');
  const existingNames = new Set((Array.isArray(existing) ? existing : []).map((s) => s.serviceName));

  let created = 0;
  for (const def of DEMO_SERVICE_DEFINITIONS) {
    if (!existingNames.has(def.serviceName)) {
      await apiClient.post('/v1/services', def);
      created += 1;
    }
  }

  let probed = [];
  try {
    const { data } = await apiClient.post('/v1/health/services/check-all');
    probed = Array.isArray(data) ? data : [];
  } catch {
    probed = [];
  }

  return {
    created,
    totalDemoServices: DEMO_SERVICE_DEFINITIONS.length,
    probedCount: probed.length,
  };
}

export async function clearOnlyDemoData() {
  const { data } = await apiClient.delete('/v1/demo/data');
  return data;
}

export async function getDemoDataStatus() {
  const { data } = await apiClient.get('/v1/demo/status');
  return data;
}
