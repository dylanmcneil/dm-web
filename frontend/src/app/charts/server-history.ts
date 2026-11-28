import { increases } from './format';

/** How often the server samples its figures (monitoring.history.interval). */
export const SAMPLE_MS = 60_000;
/** Samples the server keeps, and so the charts show: a day (monitoring.history.window). */
export const HISTORY = (24 * 60 * 60 * 1000) / SAMPLE_MS;

/** One sample of the server's figures, from /api/performance. */
export interface PerformanceSnapshot {
  at: string;
  jvm: {
    heapUsed: number;
    heapMax: number;
    /** Share of `cpus` used over the last few seconds, 0 to 1 */
    processCpu: number | null;
    /** CPUs the app may use: its container's limit, e.g. 0.1 */
    cpus: number | null;
    threads: number | null;
    gcPauses: number;
    gcPauseMs: number;
  };
  database: {
    active: number | null;
    idle: number | null;
    pending: number | null;
    max: number;
  } | null;
}

/**
 * What /api/performance answers: the figures `now`, and the samples the server took in the
 * background, oldest first. A new `startedAt` means the app restarted.
 */
export interface PerformanceHistory {
  now: PerformanceSnapshot;
  startedAt: string;
  samples: PerformanceSnapshot[];
}

/** The URL for the whole history, or for only the samples newer than `latest`. */
export function historyUrl(latest: PerformanceSnapshot | undefined): string {
  return latest ? `/api/performance?since=${encodeURIComponent(latest.at)}` : '/api/performance';
}

/**
 * The history so far with `next` added: the new samples after the old, or only the new ones after a
 * restart (when the totals start again from zero), keeping the last {@link HISTORY}.
 */
export function mergeHistory(
  current: PerformanceHistory | null,
  next: PerformanceHistory,
): PerformanceHistory {
  const kept = current?.startedAt === next.startedAt ? current.samples : [];
  return { ...next, samples: [...kept, ...next.samples].slice(-HISTORY) };
}

/** How long the samples cover, in seconds. */
export function historySpan(samples: PerformanceSnapshot[]): number {
  if (samples.length < 2) return 0;
  return (Date.parse(samples.at(-1)!.at) - Date.parse(samples[0].at)) / 1000;
}

/** Each figure's line, oldest first. GC is the pause time between samples, as its total only grows. */
export function trends(samples: PerformanceSnapshot[]) {
  const jvm = samples.map((s) => s.jvm);
  return {
    heap: jvm.map((j) => j.heapUsed),
    cpu: jvm.map((j) => j.processCpu),
    threads: jvm.map((j) => j.threads),
    gcMs: increases(jvm.map((j) => j.gcPauseMs)),
    connections: samples.map((s) => s.database?.active ?? null),
  };
}
