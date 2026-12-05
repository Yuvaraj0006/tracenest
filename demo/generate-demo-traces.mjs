#!/usr/bin/env node
/**
 * TraceNest Standalone Demo Trace Generator (OTLP/HTTP)
 *
 * Generates realistic multi-service traces across `order-service`, `payment-service`,
 * and `inventory-service` (successful parallel requests, slow requests, and failed
 * payment timeout requests) and sends them exclusively via the real OTLP/HTTP endpoint
 * (`POST /api/v1/traces`). All telemetry is tagged with `demo=true`.
 *
 * Usage:
 *   node demo/generate-demo-traces.mjs
 *   node demo/generate-demo-traces.mjs --traces-only
 *   node demo/generate-demo-traces.mjs --cleanup
 *   node demo/generate-demo-traces.mjs --base-url http://localhost:8080/api
 */

import crypto from 'node:crypto';

const args = process.argv.slice(2);
const hasFlag = (name) => args.includes(name);
const getArg = (name, fallback) => {
  const idx = args.indexOf(name);
  if (idx !== -1 && args[idx + 1]) {
    return args[idx + 1];
  }
  return fallback;
};

const rawBaseUrl = getArg('--base-url', process.env.TRACENEST_API_URL || 'http://localhost:8080/api');
const BASE_URL = rawBaseUrl.replace(/\/+$/, '');
const OTLP_API_KEY = getArg('--api-key', process.env.OTLP_API_KEY || '');
const ADMIN_API_KEY = getArg('--admin-key', process.env.TRACENEST_ADMIN_API_KEY || '');
const CLEANUP_ONLY = hasFlag('--cleanup');
const TRACES_ONLY = hasFlag('--traces-only');
const REGISTER_SERVICES = hasFlag('--register-services');

const randomHex = (bytes) => crypto.randomBytes(bytes).toString('hex');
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
        scope: { name: 'tracenest-demo-generator', version: '1.0.0' },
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

  // Payment and Inventory execute concurrently (+14ms and +16ms offsets from order start)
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

function buildDemoTraceBatch(nowMs = Date.now()) {
  const traces = [];

  // 8 fast baseline traces across [now - 42m .. now - 10m] for Anomaly baseline statistics
  const baselineOffsetsMin = [42, 37, 32, 27, 22, 18, 14, 10];
  baselineOffsetsMin.forEach((minsAgo, idx) => {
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

  // 1 recent healthy parallel request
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

  // 1 slow parallel request (payment-service slow DB lock vs fast inventory-service)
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

  // 2 failed payment timeout requests (triggers error-rate + latency anomalies)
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

  return traces;
}

async function apiFetch(path, options = {}) {
  const isOtlpEndpoint = path === '/v1/traces' && options.method === 'POST';
  const headers = {
    'Content-Type': 'application/json',
    Accept: 'application/json',
    ...(ADMIN_API_KEY && !isOtlpEndpoint && options.method && options.method !== 'GET'
      ? { 'x-tracenest-admin-key': ADMIN_API_KEY }
      : {}),
    ...(options.headers || {}),
  };
  const response = await fetch(`${BASE_URL}${path}`, { ...options, headers });
  const text = await response.text();
  let json = null;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    json = text;
  }
  if (!response.ok) {
    throw new Error(`HTTP ${response.status} on ${path}: ${text}`);
  }
  return json;
}

async function registerDemoServices() {
  const existing = await apiFetch('/v1/services');
  const existingNames = new Set((existing || []).map((s) => s.serviceName));
  const definitions = [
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

  let created = 0;
  for (const def of definitions) {
    if (!existingNames.has(def.serviceName)) {
      await apiFetch('/v1/services', {
        method: 'POST',
        body: JSON.stringify(def),
      });
      created += 1;
    }
  }

  let probed = [];
  try {
    probed = await apiFetch('/v1/health/services/check-all', { method: 'POST' });
  } catch {
    probed = [];
  }
  console.log(
    `[TraceNest Demo] Demo service registration: created=${created}, totalMonitored=${Array.isArray(probed) ? probed.length : 0} (offline demo services report honest DOWN/UNKNOWN status).`,
  );
}

async function ensureDemoAlertRules() {
  const existingRules = await apiFetch('/v1/alerts/rules');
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

  let created = 0;
  for (const rule of demoRules) {
    if (!existingNames.has(rule.ruleName)) {
      await apiFetch('/v1/alerts/rules', {
        method: 'POST',
        body: JSON.stringify(rule),
      });
      created++;
    }
  }
  return created;
}

async function main() {
  if (CLEANUP_ONLY) {
    console.log(`[TraceNest Demo] Clearing demo=true data via DELETE ${BASE_URL}/v1/demo/data ...`);
    const summary = await apiFetch('/v1/demo/data', { method: 'DELETE' });
    console.log('[TraceNest Demo] Cleanup complete:', JSON.stringify(summary));
    return;
  }

  if (REGISTER_SERVICES) {
    await registerDemoServices();
  }

  const traces = buildDemoTraceBatch();
  const otlpHeaders = OTLP_API_KEY ? { 'x-tracenest-api-key': OTLP_API_KEY } : {};

  console.log(`[TraceNest Demo] Exporting ${traces.length} multi-service traces via OTLP (${BASE_URL}/v1/traces)...`);
  const payload = {
    resourceSpans: traces.flatMap((t) => t.resourceSpans),
  };

  await apiFetch('/v1/traces', {
    method: 'POST',
    headers: otlpHeaders,
    body: JSON.stringify(payload),
  });

  const sampleSlow = traces.find((t) => t.scenarioLabel === 'slow-payment-parallel');
  const sampleFailed = traces.find((t) => t.scenarioLabel === 'failed-payment-timeout');
  console.log(`[TraceNest Demo] Sent ${traces.length} OTLP traces (${traces.length * 3} spans across order-service, payment-service, inventory-service).`);
  console.log(`[TraceNest Demo] Sample slow traceId:   ${sampleSlow?.traceId}`);
  console.log(`[TraceNest Demo] Sample failed traceId: ${sampleFailed?.traceId}`);

  if (TRACES_ONLY) {
    return;
  }

  const rulesCreated = await ensureDemoAlertRules();
  const detection = await apiFetch('/v1/anomalies/detect', { method: 'POST' });
  const evaluation = await apiFetch('/v1/alerts/evaluate', { method: 'POST' });

  console.log(`[TraceNest Demo] Pipeline evaluated: demoRulesCreated=${rulesCreated}, anomaliesCreated=${detection.newAnomaliesCreated}, anomaliesUpdated=${detection.existingAnomaliesUpdated}, alertsCreated=${evaluation.alertsCreated}, notificationsCreated=${evaluation.notificationsCreated}`);
}

main().catch((err) => {
  console.error('[TraceNest Demo] Error:', err.message);
  process.exit(1);
});
