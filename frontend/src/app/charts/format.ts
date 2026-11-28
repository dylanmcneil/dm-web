/** "3d 4h", "2h 5m", "4m 10s" or "12s". */
export function formatDuration(seconds: number | null): string {
  if (seconds === null) return '–';
  const s = Math.floor(seconds);
  const [d, h, m] = [
    Math.floor(s / 86400),
    Math.floor((s % 86400) / 3600),
    Math.floor((s % 3600) / 60),
  ];
  if (d) return `${d}d ${h}h`;
  if (h) return `${h}h ${m}m`;
  if (m) return `${m}m ${s % 60}s`;
  return `${s}s`;
}

/** Bytes as MB (or GB from 1024 MB). */
export function formatBytes(bytes: number): string {
  const mb = bytes / (1024 * 1024);
  return mb >= 1024 ? `${(mb / 1024).toFixed(1)} GB` : `${Math.round(mb)} MB`;
}

export function formatPercent(fraction: number | null): string {
  return fraction === null ? '–' : `${Math.round(fraction * 100)}%`;
}

/** "0.1 CPU", "1 CPU" or "4 CPUs". */
export function formatCpus(cpus: number | null): string {
  if (cpus === null) return '–';
  const n = +cpus.toFixed(2);
  return `${n} ${n > 1 ? 'CPUs' : 'CPU'}`;
}

export function formatMs(ms: number): string {
  return ms >= 1000 ? `${(ms / 1000).toFixed(1)} s` : `${Math.round(ms)} ms`;
}

/** How much a running total grew between each pair of samples; never negative. */
export function increases(totals: number[]): number[] {
  return totals.slice(1).map((t, i) => Math.max(0, t - totals[i]));
}
