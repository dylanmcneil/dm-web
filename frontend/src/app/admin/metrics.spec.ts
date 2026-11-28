import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Metrics as MetricsSnapshot } from '../admin.service';
import { Metrics, REFRESH_MS } from './metrics';
import {
  formatBytes,
  formatCpus,
  formatDuration,
  formatMs,
  formatPercent,
  increases,
} from '../charts/format';
import { PerformanceHistory } from '../charts/server-history';

const snapshot = (extra: Partial<MetricsSnapshot> = {}): MetricsSnapshot => ({
  at: '2026-11-27T12:00:00Z',
  uptimeSeconds: 3725,
  jvm: {
    heapUsed: 100 * 1024 * 1024,
    heapMax: 512 * 1024 * 1024,
    processCpu: 0.05,
    cpus: 0.1,
    threads: 40,
    gcPauses: 3,
    gcPauseMs: 12,
  },
  server: {
    requests: 12,
    serverErrors: 1,
    clientErrors: 2,
    endpoints: [
      {
        name: 'GET /api/posts',
        count: 9,
        serverErrors: 1,
        clientErrors: 0,
        meanMs: 12.4,
        maxMs: 1500,
      },
      {
        name: 'GET /api/posts/{slug}',
        count: 3,
        serverErrors: 0,
        clientErrors: 2,
        meanMs: 3,
        maxMs: 4,
      },
    ],
  },
  client: {
    requests: 1,
    serverErrors: 0,
    clientErrors: 0,
    endpoints: [
      {
        name: 'GET api.github.com/users/{user}/repos',
        count: 1,
        serverErrors: 0,
        clientErrors: 0,
        meanMs: 210,
        maxMs: 210,
      },
    ],
  },
  database: { active: 1, idle: 4, pending: 0, max: 5 },
  site: {
    logWarnings: 2,
    logErrors: 0,
    logins: { success: 1, failure: 3 },
    guestbook: { saved: 4, honeypot: 1, odd_one: 2 },
    accessLogQueued: 0,
    accessLogDropped: 0,
    accessLogSaveFailures: 0,
  },
  market: null,
  ...extra,
});

describe('Metrics', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    await TestBed.configureTestingModule({
      imports: [Metrics],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    vi.useRealTimers();
  });

  /** The server's sampled figures: `threads[i]` and `gcPauseMs[i]` a minute apart. */
  const sampled = (
    threads: number[],
    gcPauseMs: number[],
    startedAt = 's1',
  ): PerformanceHistory => {
    const samples = threads.map((t, i) => ({
      at: new Date(Date.parse('2026-11-27T12:00:00Z') + i * 60_000).toISOString(),
      jvm: { ...snapshot().jvm, threads: t, gcPauseMs: gcPauseMs[i] },
      database: snapshot().database,
    }));
    return { now: samples.at(-1)!, startedAt, samples };
  };

  function flush(
    metrics: MetricsSnapshot = snapshot(),
    health: object = healthUp,
    history: PerformanceHistory = sampled([40], [12]),
  ) {
    http.expectOne('/api/admin/metrics').flush(metrics);
    http.expectOne('/actuator/health').flush(health);
    http.expectOne((r) => r.url.startsWith('/api/performance')).flush(history);
  }

  const healthUp = {
    status: 'UP',
    components: { db: { status: 'UP' }, diskSpace: { status: 'UP' } },
  };

  async function render(metrics?: MetricsSnapshot, health?: object, history?: PerformanceHistory) {
    const fixture = TestBed.createComponent(Metrics);
    fixture.detectChanges();
    flush(metrics, health, history);
    await fixture.whenStable();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  const text = (el: HTMLElement, selector: string) =>
    Array.from(el.querySelectorAll(selector)).map((e) => e.textContent?.trim());

  it('shows the totals, health and the busiest endpoints', async () => {
    const { el } = await render();
    expect(el.querySelector('nav a[href="/admin/metrics"]')?.textContent).toContain('Metrics');
    expect(text(el, '.stat .value')).toEqual(['UP', '1h 2m', '12', '1', '0', '2']);
    expect(text(el, 'table[aria-label="Requests served"] tbody td.name')).toEqual([
      'GET /api/posts',
      'GET /api/posts/{slug}',
    ]);
    expect(el.querySelector('table[aria-label="Requests served"] td.bad')?.textContent).toBe('1');
    expect(el.querySelector('table[aria-label="Calls to GitHub"] td.name')?.textContent).toContain(
      'api.github.com',
    );
    expect(el.textContent).toContain('100 MB of 512 MB');
    expect(el.textContent).toContain('5% of 0.1 CPU');
    expect(el.textContent).toContain('1 in use of 5, 0 waiting');
    expect(text(el, 'dd.health')).toEqual(['UP', 'UP']);
    expect(el.textContent).toContain('Logins: throttled');
    expect(el.textContent).toContain('Guestbook: rate limited');
    expect(el.textContent).toContain('Guestbook: odd one');
    expect(el.textContent).not.toContain('Market');
  });

  it('shows the market when it is on', async () => {
    const market = {
      published: { ok: 50, failed: 1 },
      consumed: { applied: 49 },
      subscribers: 2,
      rejectedStreams: 0,
      lastTradeAgeSeconds: 0.4,
    };
    const { el } = await render(snapshot({ market }));
    expect(el.textContent).toContain('Published: failed');
    expect(el.textContent).toContain('Consumed: unknown symbol');
    expect(el.textContent).toContain('0s ago');
    expect(el.textContent).toContain('2 / 0');
  });

  it('flags a market with no trades', async () => {
    const market = {
      published: {},
      consumed: {},
      subscribers: null,
      rejectedStreams: 0,
      lastTradeAgeSeconds: null,
    };
    const { el } = await render(snapshot({ market, database: null }));
    expect(el.querySelector('dd.bad')?.textContent).toContain('none yet');
    expect(el.textContent).not.toContain('Database connections');
  });

  it('shows empty tables before any requests', async () => {
    const empty = { requests: 0, serverErrors: 0, clientErrors: 0, endpoints: [] };
    const { el } = await render(snapshot({ server: empty, client: empty }));
    expect(el.textContent).toContain('No requests yet.');
    expect(el.textContent).toContain('None yet');
    expect(el.querySelector('.hint')?.textContent).toContain('updated');
  });

  it('reads a DOWN health from the 503 body', async () => {
    const fixture = TestBed.createComponent(Metrics);
    fixture.detectChanges();
    http.expectOne('/api/admin/metrics').flush(snapshot());
    http
      .expectOne('/actuator/health')
      .flush(
        { status: 'DOWN', components: { db: { status: 'DOWN' } } },
        { status: 503, statusText: 'Service Unavailable' },
      );
    http.expectOne('/api/performance').flush(sampled([40], [12]));
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    expect(text(el, '.stat .value')[0]).toBe('DOWN');
    expect(text(el, 'dd.health')).toEqual(['DOWN']);
  });

  it('says so when the metrics or health cannot be loaded', async () => {
    const fixture = TestBed.createComponent(Metrics);
    fixture.detectChanges();
    http.expectOne('/api/admin/metrics').flush(null, { status: 500, statusText: 'Error' });
    http.expectOne('/actuator/health').error(new ProgressEvent('error'));
    http.expectOne('/api/performance').error(new ProgressEvent('error'));
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[role="alert"]')?.textContent).toContain(
      'Could not load the metrics.',
    );
    expect(text(el, '.stat .value')[0]).toBe('DOWN');
    expect(el.querySelector('table')).toBeNull();
  });

  it('says when no health checks are reported', async () => {
    const { el } = await render(snapshot(), { status: 'UP' });
    expect(el.textContent).toContain('None reported');
  });

  it('refreshes every few seconds until paused', async () => {
    const { fixture, el } = await render();
    vi.advanceTimersByTime(REFRESH_MS);
    flush(snapshot({ uptimeSeconds: 59 }));
    await fixture.whenStable();
    expect(text(el, '.stat .value')[1]).toBe('59s');

    el.querySelector<HTMLButtonElement>('button[aria-pressed]')!.click();
    await fixture.whenStable();
    expect(el.querySelector('button[aria-pressed]')?.textContent).toContain('Resume');
    vi.advanceTimersByTime(REFRESH_MS);
    http.expectNone('/api/admin/metrics');
  });

  it('charts what the server sampled before the tab opened, and starts over after a restart', async () => {
    const { fixture, el } = await render(snapshot(), healthUp, sampled([40, 41, 46], [12, 12, 40]));
    const labels = () =>
      Array.from(el.querySelectorAll('app-sparkline svg')).map((s) => s.getAttribute('aria-label'));
    expect(el.textContent).toContain('Lines show the last 2m 0s.');
    expect(labels()).toContain('Threads: low 40, high 46, now 46');
    expect(labels()).toContain('GC pause time per minute: low 0 ms, high 28 ms, now 28 ms');

    vi.advanceTimersByTime(REFRESH_MS);
    http.expectOne('/api/admin/metrics').flush(snapshot());
    http.expectOne('/actuator/health').flush(healthUp);
    http
      .expectOne(`/api/performance?since=${encodeURIComponent('2026-11-27T12:02:00.000Z')}`)
      .flush(sampled([30], [0], 's2'));
    await fixture.whenStable();
    expect(el.textContent).not.toContain('Lines show');
    expect(labels()).toContain('Threads: low 30, high 30, now 30');
  });

  it('measures how much a total grew between samples', () => {
    expect(increases([])).toEqual([]);
    expect(increases([5])).toEqual([]);
    expect(increases([5, 9, 9, 2])).toEqual([4, 0, 0]);
  });

  it('skips a refresh while one is still loading', async () => {
    const fixture = TestBed.createComponent(Metrics);
    fixture.detectChanges();
    vi.advanceTimersByTime(REFRESH_MS);
    // Only the first metrics and history requests; health is fetched on each tick
    http.expectOne('/api/admin/metrics').flush(snapshot());
    http.expectOne('/api/performance').flush(sampled([40], [12]));
    http.match('/actuator/health').forEach((r) => r.flush(healthUp));
    await fixture.whenStable();
  });

  it('formats durations, sizes and percentages', () => {
    expect(formatDuration(null)).toBe('–');
    expect(formatDuration(3 * 86400 + 4 * 3600 + 5)).toBe('3d 4h');
    expect(formatDuration(250)).toBe('4m 10s');
    expect(formatBytes(3 * 1024 * 1024 * 1024)).toBe('3.0 GB');
    expect(formatPercent(null)).toBe('–');
    expect(formatPercent(0.123)).toBe('12%');
    expect(formatCpus(null)).toBe('–');
    expect(formatCpus(0.1)).toBe('0.1 CPU');
    expect(formatCpus(1)).toBe('1 CPU');
    expect(formatCpus(4)).toBe('4 CPUs');
    expect(formatMs(2500)).toBe('2.5 s');
    expect(formatMs(12.6)).toBe('13 ms');
  });
});
