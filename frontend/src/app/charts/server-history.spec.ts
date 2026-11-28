import {
  HISTORY,
  PerformanceSnapshot,
  historySpan,
  historyUrl,
  mergeHistory,
} from './server-history';

const sample = (at: string): PerformanceSnapshot => ({
  at,
  jvm: {
    heapUsed: 1,
    heapMax: 2,
    processCpu: 0,
    cpus: 1,
    threads: 1,
    gcPauses: 0,
    gcPauseMs: 0,
  },
  database: null,
});

describe('server history', () => {
  const a = sample('2026-11-27T12:00:00Z');
  const b = sample('2026-11-27T12:00:05.123456Z');

  it('asks for everything, then for what is newer than the latest sample', () => {
    expect(historyUrl(undefined)).toBe('/api/performance');
    expect(historyUrl(b)).toBe('/api/performance?since=2026-11-27T12%3A00%3A05.123456Z');
  });

  it('adds new samples, and drops the old ones after a restart', () => {
    const first = mergeHistory(null, { now: a, startedAt: 's1', samples: [a] });
    expect(mergeHistory(first, { now: b, startedAt: 's1', samples: [b] }).samples).toEqual([a, b]);
    expect(mergeHistory(first, { now: b, startedAt: 's2', samples: [b] })).toEqual({
      now: b,
      startedAt: 's2',
      samples: [b],
    });
  });

  it('keeps no more than the server does', () => {
    const many = Array.from({ length: HISTORY + 3 }, () => a);
    expect(mergeHistory(null, { now: a, startedAt: 's', samples: many }).samples).toHaveLength(
      HISTORY,
    );
  });

  it('measures how far back the samples reach', () => {
    expect(historySpan([])).toBe(0);
    expect(historySpan([a])).toBe(0);
    expect(historySpan([a, b])).toBeCloseTo(5.123);
  });
});
