#!/usr/bin/env node
/**
 * TraceNest Real End-to-End Flow Verification Script
 *
 * Verifies the live telemetry loop:
 *   1. POST OTLP/HTTP trace payload -> POST /api/v1/traces
 *   2. Query trace list              -> GET  /api/v1/traces?traceId=...
 *   3. Query flat spans list         -> GET  /api/v1/traces/{traceId}/spans
 *   4. Query analytics dashboard     -> GET  /api/v1/analytics/summary
 *
 * Usage:
 *   node demo/verify-e2e.mjs
 *   node demo/verify-e2e.mjs --base-url http://localhost:3000/api
 */

import crypto from 'node:crypto';

const args = process.argv.slice(2);
const getArg = (name, fallback) => {
  const idx = args.indexOf(name);
  return idx !== -1 && args[idx + 1] ? args[idx + 1] : fallback;
};

const BASE_URL = getArg('--base-url', process.env.TRACENEST_API_URL || 'http://localhost:8080/api').replace(/\/+$/, '');
const OTLP_API_KEY = getArg('--api-key', process.env.OTLP_API_KEY || '');

const traceId = crypto.randomBytes(16).toString('hex');
const rootSpanId = crypto.randomBytes(8).toString('hex');
const childSpanId = crypto.randomBytes(8).toString('hex');
const nowMs = Date.now();
const ns = (ms) => (BigInt(ms) * 1_000_000n).toString();

const payload = {
  resourceSpans: [
    {
      resource: {
        attributes: [
          { key: 'service.name', value: { stringValue: 'order-service' } },
          { key: 'deployment.environment', value: { stringValue: 'production' } },
          { key: 'demo', value: { stringValue: 'true' } },
        ],
      },
      scopeSpans: [
        {
          scope: { name: 'tracenest-e2e-verify', version: '1.0.0' },
          spans: [
            {
              traceId,
              spanId: rootSpanId,
              name: 'POST /api/v1/orders',
              kind: 2,
              startTimeUnixNano: ns(nowMs - 200),
              endTimeUnixNano: ns(nowMs),
              attributes: [
                { key: 'http.request.method', value: { stringValue: 'POST' } },
                { key: 'url.path', value: { stringValue: '/api/v1/orders' } },
                { key: 'http.response.status_code', value: { intValue: '201' } },
              ],
              status: { code: 1 },
            },
          ],
        },
      ],
    },
    {
      resource: {
        attributes: [
          { key: 'service.name', value: { stringValue: 'payment-service' } },
          { key: 'deployment.environment', value: { stringValue: 'production' } },
          { key: 'demo', value: { stringValue: 'true' } },
        ],
      },
      scopeSpans: [
        {
          scope: { name: 'tracenest-e2e-verify', version: '1.0.0' },
          spans: [
            {
              traceId,
              spanId: childSpanId,
              parentSpanId: rootSpanId,
              name: 'POST /payments/authorize',
              kind: 3,
              startTimeUnixNano: ns(nowMs - 170),
              endTimeUnixNano: ns(nowMs - 30),
              attributes: [
                { key: 'http.request.method', value: { stringValue: 'POST' } },
                { key: 'url.path', value: { stringValue: '/payments/authorize' } },
                { key: 'http.response.status_code', value: { intValue: '200' } },
              ],
              status: { code: 1 },
            },
          ],
        },
      ],
    },
  ],
};

async function assertFetch(path, options = {}) {
  const res = await fetch(`${BASE_URL}${path}`, options);
  const text = await res.text();
  if (!res.ok) {
    throw new Error(`${options.method || 'GET'} ${BASE_URL}${path} failed (${res.status}): ${text}`);
  }
  return text ? JSON.parse(text) : null;
}

async function main() {
  const otlpHeaders = { 'Content-Type': 'application/json' };
  if (OTLP_API_KEY) otlpHeaders['x-tracenest-api-key'] = OTLP_API_KEY;

  await assertFetch('/v1/traces', {
    method: 'POST',
    headers: otlpHeaders,
    body: JSON.stringify(payload),
  });

  const list = await assertFetch(`/v1/traces?traceId=${encodeURIComponent(traceId)}`);
  if (!list?.content?.some((item) => item.traceId === traceId)) {
    throw new Error(`Trace ${traceId} not found in GET /v1/traces`);
  }

  const spans = await assertFetch(`/v1/traces/${encodeURIComponent(traceId)}/spans`);
  if (!Array.isArray(spans) || spans.length < 2) {
    throw new Error(`Expected >= 2 spans in GET /v1/traces/${traceId}/spans`);
  }

  const summary = await assertFetch('/v1/analytics/summary');
  if (typeof summary?.totalRequests !== 'number' || summary.totalRequests < 1) {
    throw new Error(`Expected totalRequests >= 1 in analytics summary, got ${JSON.stringify(summary)}`);
  }

  console.log(
    JSON.stringify({
      ok: true,
      baseUrl: BASE_URL,
      traceId,
      retrievedSpans: spans.length,
      totalRequests: summary.totalRequests,
    }),
  );
}

main().catch((err) => {
  console.error('E2E verification failed:', err.message);
  process.exit(1);
});
