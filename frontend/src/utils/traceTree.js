const SERVICE_PALETTE = [
  '#38bdf8',
  '#818cf8',
  '#2dd4bf',
  '#a78bfa',
  '#60a5fa',
  '#34d399',
  '#f472b6',
  '#fbbf24',
];

export function getServiceColor(serviceName) {
  if (!serviceName) return SERVICE_PALETTE[0];
  let hash = 0;
  for (let i = 0; i < serviceName.length; i += 1) {
    hash = (hash * 31 + serviceName.charCodeAt(i)) >>> 0;
  }
  return SERVICE_PALETTE[hash % SERVICE_PALETTE.length];
}

function toEpochMs(isoOrMs) {
  if (isoOrMs == null) return null;
  if (typeof isoOrMs === 'number' && Number.isFinite(isoOrMs)) return isoOrMs;
  const parsed = Date.parse(String(isoOrMs));
  return Number.isFinite(parsed) ? parsed : null;
}

function getSafeSpanDuration(span, startMs, endMs) {
  if (typeof span?.durationMs === 'number' && Number.isFinite(span.durationMs) && span.durationMs >= 0) {
    return span.durationMs;
  }
  if (startMs != null && endMs != null && endMs >= startMs) {
    return endMs - startMs;
  }
  return 0;
}

function computeParentExecutionRelationship(children) {
  // Classify sibling spans purely for visualization cues (parallel overlap vs sequential order).
  // Does NOT compute critical path; critical path comes strictly from backend CriticalPathResponse.
  if (!children || children.length <= 1) return;
  const sorted = [...children].sort((a, b) => a.startOffsetMs - b.startOffsetMs);
  for (let i = 0; i < sorted.length; i += 1) {
    const current = sorted[i];
    const currentEnd = current.startOffsetMs + current.durationMs;
    for (let j = i + 1; j < sorted.length; j += 1) {
      const other = sorted[j];
      if (other.startOffsetMs < currentEnd) {
        current.overlapsSibling = true;
        other.overlapsSibling = true;
      } else {
        break;
      }
    }
  }
}

/**
 * Reconstructs span hierarchy, relative timeline offsets, service flow hops, and
 * merges backend-provided critical path & analysis metadata without duplicating
 * critical path algorithms in the frontend.
 */
export function buildSpanTree(traceDetail, traceAnalysis, criticalPath) {
  const detailSpans = Array.isArray(traceDetail?.spans) ? traceDetail.spans : [];
  const analysisSpans = Array.isArray(traceAnalysis?.spans) ? traceAnalysis.spans : [];
  const rawSpans = detailSpans.length > 0 ? detailSpans : analysisSpans;

  const analysisBySpanId = new Map();
  analysisSpans.forEach((s) => {
    if (s?.spanId) analysisBySpanId.set(s.spanId, s);
  });

  const cpList = Array.isArray(criticalPath?.criticalPathSpans) ? criticalPath.criticalPathSpans : [];
  const cpBySpanId = new Map();
  cpList.forEach((cpSpan) => {
    if (cpSpan?.spanId) cpBySpanId.set(cpSpan.spanId, cpSpan);
  });

  const parallelIdSet = new Set(Array.isArray(criticalPath?.parallelSpanIds) ? criticalPath.parallelSpanIds : []);
  const sequentialIdSet = new Set(Array.isArray(criticalPath?.sequentialSpanIds) ? criticalPath.sequentialSpanIds : []);
  const missingParentSet = new Set(Array.isArray(traceAnalysis?.missingParentSpanIds) ? traceAnalysis.missingParentSpanIds : []);
  const orphanedIdSet = new Set(Array.isArray(traceAnalysis?.orphanedSpanIds) ? traceAnalysis.orphanedSpanIds : []);

  if (rawSpans.length === 0) {
    return {
      roots: [],
      allNodes: [],
      nodeMap: new Map(),
      traceStartMs: 0,
      totalTimelineMs: traceDetail?.durationMs || traceAnalysis?.totalDurationMs || 1,
      serviceFlow: { services: [], hops: [] },
    };
  }

  let minStartMs = Infinity;
  let maxEndMs = -Infinity;

  const normalized = rawSpans.map((raw, index) => {
    const analysisExtra = analysisBySpanId.get(raw.spanId) || {};
    const cpExtra = cpBySpanId.get(raw.spanId) || null;
    const startMs = toEpochMs(raw.startTime ?? analysisExtra.startTime ?? cpExtra?.startTime);
    const endMs = toEpochMs(raw.endTime ?? analysisExtra.endTime ?? cpExtra?.endTime);
    const durationMs = getSafeSpanDuration(raw, startMs, endMs);

    if (startMs != null && startMs < minStartMs) minStartMs = startMs;
    const effectiveEnd = endMs != null ? endMs : startMs != null ? startMs + durationMs : null;
    if (effectiveEnd != null && effectiveEnd > maxEndMs) maxEndMs = effectiveEnd;

    const statusCode = raw.statusCode ?? analysisExtra.statusCode ?? null;
    const httpMethod = raw.httpMethod ?? analysisExtra.httpMethod ?? null;
    const isError =
      String(raw.status).toUpperCase() === 'ERROR' ||
      Boolean(analysisExtra.error) ||
      Boolean(analysisExtra.failed) ||
      (typeof statusCode === 'number' && statusCode >= 400);

    const isCritical = Boolean(cpExtra);
    const backendMode = cpExtra?.executionMode || (parallelIdSet.has(raw.spanId) ? 'PARALLEL' : sequentialIdSet.has(raw.spanId) ? 'SEQUENTIAL' : null);

    return {
      key: raw.spanId || `span-${index}`,
      spanId: raw.spanId || `span-${index}`,
      parentSpanId: raw.parentSpanId || null,
      traceId: raw.traceId || traceDetail?.traceId || traceAnalysis?.traceId || '',
      serviceName: raw.serviceName || analysisExtra.serviceName || cpExtra?.serviceName || 'unknown-service',
      operationName: raw.operationName || analysisExtra.operationName || cpExtra?.operationName || 'unknown-operation',
      startTime: raw.startTime ?? analysisExtra.startTime ?? cpExtra?.startTime ?? null,
      endTime: raw.endTime ?? analysisExtra.endTime ?? cpExtra?.endTime ?? null,
      startMs,
      endMs: effectiveEnd,
      durationMs,
      startOffsetMs: 0,
      statusCode,
      httpMethod,
      isError,
      isCritical,
      demo: Boolean(raw.demo || raw.attributes?.demo === 'true' || traceDetail?.demo),
      errorMessage: raw.errorMessage || null,
      attributes: raw.attributes || null,
      criticalContributionMs: cpExtra?.criticalContributionMs ?? null,
      contributionPercentage: cpExtra?.contributionPercentage ?? null,
      executionMode: backendMode,
      parallelWithSpanIds: Array.isArray(cpExtra?.parallelWithSpanIds) ? cpExtra.parallelWithSpanIds : [],
      orphan:
        Boolean(cpExtra?.orphan) ||
        orphanedIdSet.has(raw.spanId) ||
        (Boolean(raw.parentSpanId) && missingParentSet.has(raw.parentSpanId)),
      overlapsSibling: false,
      depth: 0,
      children: [],
    };
  });

  const traceStartMs = Number.isFinite(minStartMs) ? minStartMs : 0;
  const computedTotalMs =
    Number.isFinite(minStartMs) && Number.isFinite(maxEndMs) && maxEndMs > minStartMs
      ? maxEndMs - minStartMs
      : Math.max(
          traceDetail?.durationMs || 0,
          traceAnalysis?.totalDurationMs || 0,
          criticalPath?.totalTraceDurationMs || 0,
          1,
        );
  const totalTimelineMs = Math.max(
    computedTotalMs,
    traceDetail?.durationMs || 0,
    traceAnalysis?.totalDurationMs || 0,
    1,
  );

  const nodeMap = new Map();
  normalized.forEach((node) => {
    node.startOffsetMs =
      node.startMs != null && Number.isFinite(minStartMs) ? Math.max(0, node.startMs - minStartMs) : 0;
    if (!nodeMap.has(node.spanId)) {
      nodeMap.set(node.spanId, node);
    }
  });

  // Reconstruct hierarchy safely handling missing parents and potential cycles
  const roots = [];
  normalized.forEach((node) => {
    if (node.parentSpanId && node.parentSpanId !== node.spanId && nodeMap.has(node.parentSpanId)) {
      const parent = nodeMap.get(node.parentSpanId);
      parent.children.push(node);
    } else {
      if (node.parentSpanId && !nodeMap.has(node.parentSpanId)) {
        node.orphan = true;
      }
      roots.push(node);
    }
  });

  // Sort children by start time and detect cycles using visited tracking
  const visited = new Set();
  const sortAndAssignDepth = (nodes, depth) => {
    nodes.sort((a, b) => a.startOffsetMs - b.startOffsetMs || b.durationMs - a.durationMs);
    computeParentExecutionRelationship(nodes);
    nodes.forEach((node) => {
      if (visited.has(node.spanId)) return;
      visited.add(node.spanId);
      node.depth = depth;
      if (node.children.length > 0) {
        sortAndAssignDepth(node.children, depth + 1);
      }
    });
  };

  sortAndAssignDepth(roots, 0);

  // Recover any disconnected cyclic components safely
  normalized.forEach((node) => {
    if (!visited.has(node.spanId)) {
      node.orphan = true;
      roots.push(node);
      sortAndAssignDepth([node], 0);
    }
  });

  // Build unique service list + caller -> callee hops
  const seenServices = [];
  const serviceSet = new Set();
  const hops = [];
  const hopSet = new Set();

  const sortedByStart = [...normalized].sort((a, b) => a.startOffsetMs - b.startOffsetMs);
  sortedByStart.forEach((node) => {
    if (!serviceSet.has(node.serviceName)) {
      serviceSet.add(node.serviceName);
      seenServices.push(node.serviceName);
    }
    if (node.parentSpanId && nodeMap.has(node.parentSpanId)) {
      const parent = nodeMap.get(node.parentSpanId);
      if (parent.serviceName !== node.serviceName) {
        const hopKey = `${parent.serviceName}->${node.serviceName}`;
        if (!hopSet.has(hopKey)) {
          hopSet.add(hopKey);
          hops.push({
            from: parent.serviceName,
            to: node.serviceName,
            operationName: node.operationName,
            hasError: node.isError,
            isCritical: node.isCritical,
          });
        }
      }
    }
  });

  return {
    roots,
    allNodes: sortedByStart,
    nodeMap,
    traceStartMs,
    totalTimelineMs,
    serviceFlow: {
      services: seenServices,
      hops,
    },
  };
}

export function collectParentIds(roots) {
  const ids = new Set();
  const stack = [...(roots || [])];
  const seen = new Set();
  while (stack.length > 0) {
    const current = stack.pop();
    if (!current || seen.has(current.spanId)) continue;
    seen.add(current.spanId);
    if (current.children && current.children.length > 0) {
      ids.add(current.spanId);
      current.children.forEach((child) => stack.push(child));
    }
  }
  return ids;
}

export function flattenVisibleNodes(roots, expandedIds, spanFilterText = '') {
  const q = spanFilterText.trim().toLowerCase();
  const result = [];
  const seen = new Set();

  const nodeOrDescendantMatches = (node) => {
    if (!q) return true;
    const selfMatch =
      node.serviceName.toLowerCase().includes(q) ||
      node.operationName.toLowerCase().includes(q) ||
      node.spanId.toLowerCase().includes(q);
    if (selfMatch) return true;
    return node.children.some((child) => nodeOrDescendantMatches(child));
  };

  const walk = (nodes) => {
    nodes.forEach((node) => {
      if (seen.has(node.spanId)) return;
      if (!nodeOrDescendantMatches(node)) return;
      seen.add(node.spanId);
      result.push(node);
      const isExpanded = q ? true : expandedIds.has(node.spanId);
      if (isExpanded && node.children.length > 0) {
        walk(node.children);
      }
    });
  };

  walk(roots || []);
  return result;
}
