import { useCallback, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { ArrowLeft, ArrowRightLeft, GitCompare, Play } from 'lucide-react';
import PageHeader from '../components/common/PageHeader';
import LoadingState from '../components/common/LoadingState';
import ErrorState from '../components/common/ErrorState';
import EmptyState from '../components/common/EmptyState';
import ComparisonSummaryCards from '../components/traces/comparison/ComparisonSummaryCards';
import ComparisonInsightsPanel from '../components/traces/comparison/ComparisonInsightsPanel';
import ServiceSpanTimeSection from '../components/traces/comparison/ServiceSpanTimeSection';
import OperationDiffTable from '../components/traces/comparison/OperationDiffTable';
import CriticalPathDiffPanel from '../components/traces/comparison/CriticalPathDiffPanel';
import ErrorsDiffPanel from '../components/traces/comparison/ErrorsDiffPanel';
import { tracesApi } from '../api/tracesApi';
import { isCanceledError } from '../api/client';
import { formatDurationMs } from '../utils/formatters';

export default function TraceComparisonPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const initialA = searchParams.get('a') || '';
  const initialB = searchParams.get('b') || '';

  const [traceList, setTraceList] = useState([]);
  const [listLoading, setListLoading] = useState(true);
  const [inputA, setInputA] = useState(initialA);
  const [inputB, setInputB] = useState(initialB);

  const [comparison, setComparison] = useState(null);
  const [comparing, setComparing] = useState(false);
  const [compareError, setCompareError] = useState(null);

  useEffect(() => {
    const controller = new AbortController();
    tracesApi
      .list({ page: 0, size: 30 }, controller.signal)
      .then((res) => {
        const rows = Array.isArray(res?.content) ? res.content : [];
        setTraceList(rows);
        if (!initialA && rows[0]?.traceId) {
          setInputA(rows[0].traceId);
        }
        if (!initialB && rows[1]?.traceId) {
          setInputB(rows[1].traceId);
        }
      })
      .catch((err) => {
        if (!isCanceledError(err)) {
          setTraceList([]);
        }
      })
      .finally(() => setListLoading(false));

    return () => controller.abort();
  }, [initialA, initialB]);

  const runCompare = useCallback(async (idA, idB, signal) => {
    const trimmedA = idA.trim();
    const trimmedB = idB.trim();
    if (!trimmedA || !trimmedB) {
      setCompareError('Select or enter both Trace A and Trace B IDs to compare.');
      return;
    }

    setComparing(true);
    setCompareError(null);
    try {
      const data = await tracesApi.compareTraces(trimmedA, trimmedB, signal);
      setComparison(data);
    } catch (err) {
      if (!isCanceledError(err)) {
        setCompareError(err.message || 'Failed to compare the requested traces.');
        setComparison(null);
      }
    } finally {
      setComparing(false);
    }
  }, []);

  useEffect(() => {
    const idA = searchParams.get('a');
    const idB = searchParams.get('b');
    if (idA && idB) {
      setInputA(idA);
      setInputB(idB);
      const controller = new AbortController();
      runCompare(idA, idB, controller.signal);
      return () => controller.abort();
    }
    return undefined;
  }, [searchParams, runCompare]);

  const handleSubmit = (e) => {
    e.preventDefault();
    if (!inputA.trim() || !inputB.trim()) {
      setCompareError('Please select or enter both Trace A and Trace B before comparing.');
      return;
    }
    setSearchParams({ a: inputA.trim(), b: inputB.trim() });
  };

  const handleSwap = () => {
    const nextA = inputB;
    const nextB = inputA;
    setInputA(nextA);
    setInputB(nextB);
    if (nextA.trim() && nextB.trim()) {
      setSearchParams({ a: nextA.trim(), b: nextB.trim() });
    }
  };

  const traceA = comparison?.traceA || null;
  const traceB = comparison?.traceB || null;
  const durationComp = comparison?.durationComparison || null;
  const spanComp = comparison?.spanCountComparison || null;
  const failedComp = comparison?.failedSpanComparison || null;
  const cpComp = comparison?.criticalPathComparison || null;
  const serviceBreakdown = comparison?.serviceBreakdown || [];
  const regressionContributors = comparison?.latencyRegressionContributors || [];
  const operationDiffs = comparison?.operationDiffs || [];
  const errorComparison = comparison?.errorComparison || null;
  const insights = comparison?.insights || null;
  const attributionMetric = comparison?.attributionMetric || 'total span time ms';
  const parallelSpanNote = comparison?.parallelSpanNote || '';

  return (
    <div>
      <div style={{ marginBottom: 12 }}>
        <Link to="/traces" style={{ display: 'inline-flex', alignItems: 'center', gap: 6, fontSize: 13 }}>
          <ArrowLeft size={14} /> Back to Traces
        </Link>
      </div>

      <PageHeader
        title="Trace Comparison"
        subtitle="Compare request duration, total span time per service, critical paths, span counts, errors, and inspect an evidence-based rule summary."
        actions={
          <button
            type="button"
            className="btn btn-secondary"
            onClick={handleSwap}
            disabled={!inputA || !inputB}
          >
            <ArrowRightLeft size={14} />
            Swap A / B
          </button>
        }
      />

      <div className="card card-padded" style={{ marginBottom: 18 }}>
        <form onSubmit={handleSubmit} className="filter-bar" style={{ marginBottom: 0 }}>
          <div style={{ flex: '1 1 260px', display: 'flex', flexDirection: 'column', gap: 6 }}>
            <label className="form-label" htmlFor="compare-trace-a">
              Trace A (Baseline)
            </label>
            <input
              id="compare-trace-a"
              type="text"
              className="input mono"
              placeholder="Select or enter Trace A ID..."
              value={inputA}
              onChange={(e) => setInputA(e.target.value)}
              list="recent-traces-list"
            />
          </div>

          <div style={{ flex: '1 1 260px', display: 'flex', flexDirection: 'column', gap: 6 }}>
            <label className="form-label" htmlFor="compare-trace-b">
              Trace B (Target)
            </label>
            <input
              id="compare-trace-b"
              type="text"
              className="input mono"
              placeholder="Select or enter Trace B ID..."
              value={inputB}
              onChange={(e) => setInputB(e.target.value)}
              list="recent-traces-list"
            />
          </div>

          <datalist id="recent-traces-list">
            {traceList.map((t) => (
              <option key={t.traceId} value={t.traceId}>
                {t.serviceName} · {t.httpMethod} {t.endpoint} ({formatDurationMs(t.durationMs)})
              </option>
            ))}
          </datalist>

          <div style={{ display: 'flex', alignItems: 'flex-end', gap: 8 }}>
            <button type="submit" className="btn btn-primary" disabled={comparing || listLoading}>
              <Play size={14} />
              Compare Traces
            </button>
          </div>
        </form>
      </div>

      {comparing ? (
        <LoadingState message="Analyzing traces, critical paths, service span deltas, and generating evidence summary…" />
      ) : compareError ? (
        <ErrorState
          title="Unable to Compare Traces"
          message={compareError}
          onRetry={() => runCompare(inputA, inputB)}
        />
      ) : !comparison || !traceA || !traceB ? (
        <EmptyState
          icon={GitCompare}
          title="Select Two Traces to Compare"
          message={
            traceList.length < 2
              ? 'At least two recorded traces are needed for comparison. Generate demo traces or send OTLP traces first.'
              : 'Pick Trace A and Trace B above and click Compare Traces to analyze latency regressions, critical paths, and errors.'
          }
        />
      ) : (
        <>
          <ComparisonSummaryCards
            traceA={traceA}
            traceB={traceB}
            attributionMetric={attributionMetric}
            durationComparison={durationComp}
            criticalPathComparison={cpComp}
            spanCountComparison={spanComp}
            failedSpanComparison={failedComp}
            regressionContributors={regressionContributors}
          />

          <ComparisonInsightsPanel insights={insights} />

          <ServiceSpanTimeSection
            traceAId={traceA.traceId}
            traceBId={traceB.traceId}
            attributionMetric={attributionMetric}
            parallelSpanNote={parallelSpanNote}
            serviceBreakdown={serviceBreakdown}
          />

          <OperationDiffTable operationDiffs={operationDiffs} />

          <CriticalPathDiffPanel
            traceAId={traceA.traceId}
            traceBId={traceB.traceId}
            criticalPathComparison={cpComp}
          />

          <ErrorsDiffPanel
            errorComparison={errorComparison}
            failedVerdict={failedComp?.verdict}
          />
        </>
      )}
    </div>
  );
}
