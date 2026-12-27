import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { Message } from './message.service';

export interface Stats {
  messages: number;
  messagesLastWeek: number;
  postsPublished: number;
  postsDraft: number;
}

export interface Health {
  status: string;
  /** Each check (db, diskSpace, ping, ...): only the signed-in admin gets these. */
  components?: Record<string, { status: string }>;
}

/** One endpoint's requests, merged across status codes. */
export interface EndpointMetrics {
  /** Method and URI template, e.g. "GET /api/posts/{slug}". */
  name: string;
  count: number;
  serverErrors: number;
  clientErrors: number;
  meanMs: number;
  /** The slowest in the last couple of minutes. */
  maxMs: number;
}

export interface HttpMetrics {
  requests: number;
  serverErrors: number;
  clientErrors: number;
  /** The busiest few, busiest first. */
  endpoints: EndpointMetrics[];
}

/**
 * The app's in-memory metrics, counted since it last started (`uptimeSeconds` ago).
 * A null gauge has no value yet.
 */
export interface Metrics {
  at: string;
  uptimeSeconds: number | null;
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
  /** Requests the site served. */
  server: HttpMetrics;
  /** Requests it made (GitHub). */
  client: HttpMetrics;
  database: {
    active: number | null;
    idle: number | null;
    pending: number | null;
    max: number;
  } | null;
  site: {
    logWarnings: number;
    logErrors: number;
    /** By outcome: success, failure, throttled. */
    logins: Record<string, number>;
    /** By outcome: saved, rate_limited, honeypot. */
    guestbook: Record<string, number>;
    accessLogQueued: number | null;
    accessLogDropped: number;
    accessLogSaveFailures: number;
  };
  /** Null when the market is off. */
  market: {
    /** By result: ok, failed. */
    published: Record<string, number>;
    /** By outcome: applied, restored, unreadable, unknown_symbol. */
    consumed: Record<string, number>;
    subscribers: number | null;
    rejectedStreams: number;
    lastTradeAgeSeconds: number | null;
  } | null;
}

export type LogLevel = 'TRACE' | 'DEBUG' | 'INFO' | 'WARN' | 'ERROR';

/** One application log line, from the server's in-memory buffer. */
export interface LogLine {
  id: number;
  at: string;
  level: LogLevel;
  /** Simple class name; loggerName is the full one. */
  logger: string;
  loggerName: string;
  thread: string;
  message: string;
  /** The request being handled when it was logged (the X-Request-Id header), if any. */
  requestId: string | null;
  stackTrace: string | null;
}

export interface Visitor {
  ip: string;
  country: string | null;
  requests: number;
  firstSeen: string;
  lastSeen: string;
  username: string | null;
  userAgent: string | null;
}

export interface Count {
  key: string;
  count: number;
}

export interface VisitorSummary {
  days: number;
  requests: number;
  visitors: number;
  topVisitors: Visitor[];
  topPaths: Count[];
  topReferers: Count[];
  topCountries: Count[];
}

/** One request someone made to the site. */
export interface AccessRequest {
  id: number;
  at: string;
  requestId: string;
  method: string;
  path: string;
  status: number;
  durationMs: number;
  ip: string;
  country: string | null;
  referer: string | null;
  userAgent: string | null;
  username: string | null;
  /** The visit (browser session) it belongs to, if the client keeps cookies. */
  visit: string | null;
}

/** One successful admin login. */
export interface AdminLogin {
  id: number;
  at: string;
  username: string;
  ip: string;
  country: string | null;
  userAgent: string | null;
}

/** One visit: a browser session, until 30 minutes after its last request. */
export interface Journey {
  visit: string;
  ip: string | null;
  country: string | null;
  requests: number;
  /** Page loads and page changes in the app. */
  pages: number;
  start: string;
  end: string;
  username: string | null;
  userAgent: string | null;
}

export interface RequestFilter {
  ip?: string;
  path?: string;
  /** Keyset paging: the last id already shown. */
  before?: number;
}

/** The admin dashboard's API (all admin only). */
@Injectable({ providedIn: 'root' })
export class AdminService {
  private readonly http = inject(HttpClient);

  stats(): Observable<Stats> {
    return this.http.get<Stats>('/api/admin/stats');
  }

  health(): Observable<Health> {
    return this.http.get<Health>('/actuator/health');
  }

  /** Up to 20 admin logins, newest first; `before` is the last id already shown. */
  logins(before?: number): Observable<AdminLogin[]> {
    const params: Record<string, number> = before === undefined ? {} : { before };
    return this.http.get<AdminLogin[]>('/api/admin/logins', { params });
  }

  metrics(): Observable<Metrics> {
    return this.http.get<Metrics>('/api/admin/metrics');
  }

  /** Up to 100 messages whose author or body contains `q`, newest first. */
  searchMessages(q: string): Observable<Message[]> {
    return this.http.get<Message[]>('/api/admin/messages', { params: { q } });
  }

  deleteMessages(ids: number[]): Observable<{ deleted: number }> {
    return this.http.post<{ deleted: number }>('/api/admin/messages/delete', { ids });
  }

  /** Log lines newer than `after` at `level` or above, oldest first. */
  logs(after: number, level: LogLevel): Observable<LogLine[]> {
    return this.http.get<LogLine[]>('/api/admin/logs', { params: { after, level } });
  }

  visitors(days: number): Observable<VisitorSummary> {
    return this.http.get<VisitorSummary>('/api/admin/visitors', { params: { days } });
  }

  /** Up to 100 requests, newest first. */
  requests(filter: RequestFilter): Observable<AccessRequest[]> {
    const params: Record<string, string | number> = {};
    if (filter.ip) params['ip'] = filter.ip;
    if (filter.path) params['path'] = filter.path;
    if (filter.before !== undefined) params['before'] = filter.before;
    return this.http.get<AccessRequest[]>('/api/admin/requests', { params });
  }

  /** Visits of more than one request in the last `days` days, most recently active first. */
  journeys(days: number): Observable<Journey[]> {
    return this.http.get<Journey[]>('/api/admin/journeys', { params: { days } });
  }

  /** Every request one visit made, oldest first. */
  journey(visit: string): Observable<AccessRequest[]> {
    return this.http.get<AccessRequest[]>(`/api/admin/journeys/${encodeURIComponent(visit)}`);
  }
}
