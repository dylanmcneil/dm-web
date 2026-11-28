import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Performance, REFRESH_MS } from './performance';
import { PerformanceHistory, PerformanceSnapshot, SAMPLE_MS } from '../charts/server-history';

const START = Date.parse('2026-11-27T12:00:00Z');
const STARTED_AT = '2026-11-27T11:00:00Z';

/** The sample taken `i` intervals after START. */
const snapshot = (i = 0, extra: Partial<PerformanceSnapshot['jvm']> = {}): PerformanceSnapshot => ({
  at: new Date(START + i * SAMPLE_MS).toISOString(),
  jvm: {
    heapUsed: 100 * 1024 * 1024,
    heapMax: 512 * 1024 * 1024,
    processCpu: 0.05,
    cpus: 0.1,
    threads: 40,
    gcPauses: 3,
    gcPauseMs: 12,
    ...extra,
  },
  database: { active: 1, idle: 4, pending: 0, max: 5 },
});

/** What the server answers: `now` is the newest sample unless given. */
const history = (
  samples: PerformanceSnapshot[],
  startedAt = STARTED_AT,
  now = samples.at(-1) ?? snapshot(),
): PerformanceHistory => ({ now, startedAt, samples });

const since = (s: PerformanceSnapshot) => `/api/performance?since=${encodeURIComponent(s.at)}`;

describe('Performance', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    await TestBed.configureTestingModule({
      imports: [Performance],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    vi.useRealTimers();
  });

  async function render(first: PerformanceHistory = history([snapshot()])) {
    const fixture = TestBed.createComponent(Performance);
    fixture.detectChanges();
    expect(el(fixture).textContent).toContain('Loading');
    http.expectOne('/api/performance').flush(first);
    await fixture.whenStable();
    return fixture;
  }

  const el = (fixture: { nativeElement: unknown }) => fixture.nativeElement as HTMLElement;
  const values = (e: HTMLElement) =>
    Array.from(e.querySelectorAll('.tile .value')).map((v) => v.textContent?.trim());
  const charts = (e: HTMLElement) =>
    Array.from(e.querySelectorAll('app-sparkline svg')).map((s) => s.getAttribute('aria-label'));

  it('shows the server figures without signing in', async () => {
    const e = el(await render());
    expect(e.querySelector('h2')?.textContent).toBe('Performance');
    expect(values(e)).toEqual(['100 MB', '5%', '40', '–', '1 of 5']);
    expect(e.textContent).toContain('of the 0.1 CPU the site may use');
    expect(e.textContent).toContain('Live');
    expect(e.textContent).not.toContain('The lines show');
  });

  it('charts what the server sampled before the page opened', async () => {
    const earlier = Array.from({ length: 61 }, (_, i) => snapshot(i, { threads: 40 + (i % 3) }));
    const e = el(await render(history(earlier)));
    expect(e.textContent).toContain('The lines show the last 1h 0m.');
    expect(charts(e)).toContain('Threads: low 40, high 42, now 40');
  });

  it('asks for only the newer samples, and charts the change', async () => {
    const fixture = await render();
    vi.advanceTimersByTime(REFRESH_MS);
    http
      .expectOne(since(snapshot()))
      .flush(history([snapshot(1, { threads: 44, gcPauses: 4, gcPauseMs: 20 })]));
    await fixture.whenStable();
    const e = el(fixture);
    expect(values(e)).toEqual(['100 MB', '5%', '44', '8 ms', '1 of 5']);
    expect(e.textContent).toContain('The lines show the last 1m 0s.');
    expect(charts(e)).toContain('Threads: low 40, high 44, now 44');

    // No new sample yet, but the figures still move
    vi.advanceTimersByTime(REFRESH_MS);
    http.expectOne(since(snapshot(1))).flush(history([], STARTED_AT, snapshot(1, { threads: 45 })));
    await fixture.whenStable();
    expect(values(e)[2]).toBe('45');
    expect(charts(e)).toContain('Threads: low 40, high 44, now 44');
  });

  it('starts over when the server restarts', async () => {
    const fixture = await render(history([snapshot(0), snapshot(1, { threads: 50 })]));
    vi.advanceTimersByTime(REFRESH_MS);
    http
      .expectOne(since(snapshot(1)))
      .flush(history([snapshot(9, { threads: 30, gcPauseMs: 0 })], '2026-11-27T12:00:40Z'));
    await fixture.whenStable();
    expect(el(fixture).textContent).not.toContain('The lines show');
    expect(charts(el(fixture))).toContain('Threads: low 30, high 30, now 30');
  });

  it('pauses, and skips hidden tabs', async () => {
    const fixture = await render();
    el(fixture).querySelector<HTMLButtonElement>('button[aria-pressed]')!.click();
    await fixture.whenStable();
    expect(el(fixture).textContent).toContain('Paused');
    vi.advanceTimersByTime(REFRESH_MS);
    http.expectNone(() => true);

    el(fixture).querySelector<HTMLButtonElement>('button[aria-pressed]')!.click();
    const hidden = vi.spyOn(document, 'hidden', 'get').mockReturnValue(true);
    vi.advanceTimersByTime(REFRESH_MS);
    http.expectNone(() => true);
    hidden.mockRestore();
  });

  it('says so when the figures cannot be loaded, and leaves out a missing database', async () => {
    const fixture = TestBed.createComponent(Performance);
    fixture.detectChanges();
    http.expectOne('/api/performance').flush(null, { status: 500, statusText: 'Error' });
    await fixture.whenStable();
    expect(el(fixture).querySelector('[role="alert"]')?.textContent).toContain('Could not load');
    expect(el(fixture).textContent).not.toContain('Loading');

    vi.advanceTimersByTime(REFRESH_MS);
    http.expectOne('/api/performance').flush(history([{ ...snapshot(), database: null }]));
    await fixture.whenStable();
    expect(el(fixture).querySelector('[role="alert"]')).toBeNull();
    expect(el(fixture).textContent).not.toContain('Database');
  });
});
