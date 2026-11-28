import { AccessRequest } from '../admin.service';

/** One request in a visit, placed in time. */
export interface Step {
  request: AccessRequest;
  /** A page load or a page change in the app, rather than an API call. */
  page: boolean;
  /** Milliseconds since the visit's first request. */
  offset: number;
  /** For a page: milliseconds until the next page, or null for the last page (when they left is not known). */
  stay: number | null;
}

/** Whether a request was a page the visitor saw: a page change in the app, or loading anything outside /api. */
export function isPage(r: AccessRequest): boolean {
  return r.method === 'VIEW' || (r.method === 'GET' && !r.path.startsWith('/api/'));
}

/** A visit's requests (oldest first) as steps. */
export function toSteps(requests: AccessRequest[]): Step[] {
  if (requests.length === 0) return [];
  const start = Date.parse(requests[0].at);
  const steps: Step[] = requests.map((request) => ({
    request,
    page: isPage(request),
    offset: Date.parse(request.at) - start,
    stay: null,
  }));
  let next: Step | null = null;
  for (let i = steps.length - 1; i >= 0; i--) {
    if (steps[i].page) {
      steps[i].stay = next ? next.offset - steps[i].offset : null;
      next = steps[i];
    }
  }
  return steps;
}

/** A length of time, roughly: "45 s", "3 min 5 s", "1 h 20 min". */
export function duration(ms: number): string {
  const s = Math.max(0, Math.round(ms / 1000));
  if (s < 60) return `${s} s`;
  const m = Math.floor(s / 60);
  if (m < 60) return s % 60 ? `${m} min ${s % 60} s` : `${m} min`;
  return m % 60 ? `${Math.floor(m / 60)} h ${m % 60} min` : `${Math.floor(m / 60)} h`;
}

/** The host a referer URL points at, or the raw value if it is not a URL. */
export function host(referer: string): string {
  try {
    return new URL(referer).host;
  } catch {
    return referer;
  }
}
