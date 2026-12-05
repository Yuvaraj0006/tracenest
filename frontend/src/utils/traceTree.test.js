import test from 'node:test';
import assert from 'node:assert/strict';
import {
  buildSpanTree,
  collectParentIds,
  flattenVisibleNodes,
  getServiceColor,
} from './traceTree.js';

test('getServiceColor returns deterministic color per service name', () => {
  const c1 = getServiceColor('order-service');
  const c2 = getServiceColor('order-service');
  assert.equal(c1, c2);
  assert.ok(c1.startsWith('#'));
});

test('buildSpanTree reconstructs multi-service hierarchy, promotes missing-parent orphans, and merges backend critical path', () => {
  const traceDetail = {
    traceId: 'trace-e2e-1',
    durationMs: 320,
    spans: [
      {
        spanId: 'span-root',
        parentSpanId: null,
        traceId: 'trace-e2e-1',
        serviceName: 'order-service',
        operationName: 'POST /orders',
        startTime: '2026-12-05T10:00:00.000Z',
        endTime: '2026-12-05T10:00:00.320Z',
        durationMs: 320,
      },
      {
        spanId: 'span-pay',
        parentSpanId: 'span-root',
        traceId: 'trace-e2e-1',
        serviceName: 'payment-service',
        operationName: 'authorizePayment',
        startTime: '2026-12-05T10:00:00.020Z',
        endTime: '2026-12-05T10:00:00.280Z',
        durationMs: 260,
      },
      {
        spanId: 'span-inv-parallel',
        parentSpanId: 'span-root',
        traceId: 'trace-e2e-1',
        serviceName: 'inventory-service',
        operationName: 'checkCache',
        startTime: '2026-12-05T10:00:00.030Z',
        endTime: '2026-12-05T10:00:00.090Z',
        durationMs: 60,
      },
      {
        spanId: 'span-orphan',
        parentSpanId: 'non-existent-parent',
        traceId: 'trace-e2e-1',
        serviceName: 'inventory-service',
        operationName: 'orphanOp',
        startTime: '2026-12-05T10:00:00.100Z',
        endTime: '2026-12-05T10:00:00.150Z',
        durationMs: 50,
      },
    ],
  };

  const analysis = {
    missingParentSpanIds: ['non-existent-parent'],
    orphanedSpanIds: ['span-orphan'],
    spans: [{ spanId: 'span-pay', error: true }],
  };

  const criticalPath = {
    criticalPathDurationMs: 280,
    criticalPathSpans: [
      { spanId: 'span-root', executionMode: 'SEQUENTIAL', criticalContributionMs: 60, contributionPercentage: 21.4 },
      { spanId: 'span-pay', executionMode: 'SEQUENTIAL', criticalContributionMs: 220, contributionPercentage: 78.6 },
    ],
    parallelSpanIds: ['span-inv-parallel'],
    sequentialSpanIds: ['span-root', 'span-pay'],
  };

  const tree = buildSpanTree(traceDetail, analysis, criticalPath);

  assert.equal(tree.roots.length, 2); // root + safely promoted orphan
  assert.equal(tree.roots[0].spanId, 'span-root');
  assert.equal(tree.roots[0].children.length, 2);
  assert.equal(tree.roots[1].spanId, 'span-orphan');
  assert.equal(tree.roots[1].orphan, true);

  const payNode = tree.nodeMap.get('span-pay');
  assert.equal(payNode.depth, 1);
  assert.equal(payNode.isError, true);
  assert.equal(payNode.isCritical, true);
  assert.equal(payNode.startOffsetMs, 20);
  assert.equal(payNode.overlapsSibling, true);

  assert.deepEqual(tree.serviceFlow.services, ['order-service', 'payment-service', 'inventory-service']);
  assert.equal(tree.serviceFlow.hops.length, 2);

  const parents = collectParentIds(tree.roots);
  assert.equal(parents.has('span-root'), true);
  assert.equal(flattenVisibleNodes(tree.roots, new Set()).length, 2);
  assert.equal(flattenVisibleNodes(tree.roots, parents).length, 4);
  assert.equal(flattenVisibleNodes(tree.roots, new Set(), 'authorize').length, 2);
});
