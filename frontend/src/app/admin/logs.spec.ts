import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { LogLine } from '../admin.service';
import { Logs, MAX_LINES, REFRESH_MS } from './logs';

const line = (id: number, extra: Partial<LogLine> = {}): LogLine => ({
  id,
  at: '2026-11-27T12:00:00Z',
  level: 'INFO',
  logger: 'Thing',
  loggerName: 'com.example.Thing',
  thread: 'main',
  message: `line ${id}`,
  requestId: null,
  stackTrace: null,
  ...extra,
});

describe('Logs', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    // Only the poll timer: whenStable needs real timeouts
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    await TestBed.configureTestingModule({
      imports: [Logs],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    vi.useRealTimers();
  });

  const logsRequest = () => http.expectOne((r) => r.url === '/api/admin/logs');

  async function render(lines: LogLine[] = [line(1), line(2)]) {
    const fixture = TestBed.createComponent(Logs);
    fixture.detectChanges();
    const req = logsRequest();
    expect(req.request.params.get('after')).toBe('0');
    expect(req.request.params.get('level')).toBe('INFO');
    req.flush(lines);
    await fixture.whenStable();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  const messages = (el: HTMLElement) =>
    Array.from(el.querySelectorAll('.log .message')).map((m) => m.textContent);

  it('shows the newest line first, with the admin tabs', async () => {
    const { el } = await render();
    expect(messages(el)).toEqual(['line 2', 'line 1']);
    expect(el.querySelector('nav a[href="/admin/logs"]')?.textContent).toContain('Logs');
    expect(el.querySelector('.hint')?.textContent).toContain('2 of 2 lines');
  });

  it('polls for lines after the newest one, until paused', async () => {
    const { fixture, el } = await render();
    vi.advanceTimersByTime(REFRESH_MS);
    const req = logsRequest();
    expect(req.request.params.get('after')).toBe('2');
    req.flush([line(3, { level: 'ERROR', stackTrace: 'java.lang.Boom' })]);
    await fixture.whenStable();
    expect(messages(el)[0]).toBe('line 3');
    expect(el.querySelector('li.level-error pre')?.textContent).toContain('java.lang.Boom');

    // An empty poll changes nothing
    vi.advanceTimersByTime(REFRESH_MS);
    logsRequest().flush([]);
    await fixture.whenStable();
    expect(messages(el).length).toBe(3);

    el.querySelector<HTMLButtonElement>('button[aria-pressed]')!.click();
    await fixture.whenStable();
    expect(el.querySelector('button[aria-pressed]')?.textContent).toContain('Resume');
    vi.advanceTimersByTime(REFRESH_MS * 2);
    http.expectNone((r) => r.url === '/api/admin/logs');
  });

  it('refreshes by hand and does not overlap requests', async () => {
    const { el } = await render();
    const refresh = Array.from(el.querySelectorAll<HTMLButtonElement>('.toolbar button')).find(
      (b) => b.textContent?.includes('Refresh'),
    )!;
    refresh.click();
    refresh.click();
    logsRequest().flush([]);
  });

  it('refetches from the start when the level changes', async () => {
    const { fixture, el } = await render();
    const select = el.querySelector<HTMLSelectElement>('select')!;
    select.value = 'WARN';
    select.dispatchEvent(new Event('change'));
    const req = logsRequest();
    expect(req.request.params.get('after')).toBe('0');
    expect(req.request.params.get('level')).toBe('WARN');
    req.flush([line(7, { level: 'WARN', message: 'careful' })]);
    await fixture.whenStable();
    expect(messages(el)).toEqual(['careful']);
  });

  it('drops a poll still in flight when the level changes', async () => {
    const { fixture, el } = await render();
    vi.advanceTimersByTime(REFRESH_MS);
    const stale = logsRequest();
    expect(stale.request.params.get('level')).toBe('INFO');

    const select = el.querySelector<HTMLSelectElement>('select')!;
    select.value = 'WARN';
    select.dispatchEvent(new Event('change'));
    expect(stale.cancelled).toBe(true);
    const req = logsRequest();
    expect(req.request.params.get('after')).toBe('0');
    expect(req.request.params.get('level')).toBe('WARN');
    req.flush([line(1, { level: 'WARN', message: 'careful' })]);
    await fixture.whenStable();
    expect(messages(el)).toEqual(['careful']);
  });

  it('filters by text and by request id', async () => {
    const { fixture, el } = await render([
      line(1),
      line(2, { requestId: 'abcdef12-0000-0000-0000-000000000000', message: 'in a request' }),
    ]);
    const input = el.querySelector<HTMLInputElement>('input[type=search]')!;
    input.value = 'LINE 1';
    input.dispatchEvent(new Event('input'));
    await fixture.whenStable();
    expect(messages(el)).toEqual(['line 1']);

    input.value = 'nothing';
    input.dispatchEvent(new Event('input'));
    await fixture.whenStable();
    expect(el.querySelector('.log')?.textContent).toContain('No log lines match');

    input.value = '';
    input.dispatchEvent(new Event('input'));
    await fixture.whenStable();
    el.querySelector<HTMLButtonElement>('.log .request')!.click();
    await fixture.whenStable();
    expect(messages(el)).toEqual(['in a request']);
  });

  it('clears the page but keeps polling from the newest line', async () => {
    const { fixture, el } = await render();
    const clear = Array.from(el.querySelectorAll<HTMLButtonElement>('.toolbar button')).find((b) =>
      b.textContent?.includes('Clear'),
    )!;
    clear.click();
    await fixture.whenStable();
    expect(el.querySelector('.log')?.textContent).toContain('No log lines yet');
    vi.advanceTimersByTime(REFRESH_MS);
    expect(logsRequest().request.params.get('after')).toBe('2');
  });

  it(`keeps at most ${MAX_LINES} lines`, async () => {
    const many = Array.from({ length: MAX_LINES + 10 }, (_, i) => line(i + 1));
    const { el } = await render(many);
    expect(el.querySelector('.hint')?.textContent).toContain(`${MAX_LINES} of ${MAX_LINES} lines`);
  });

  it('reports a failed load', async () => {
    const fixture = TestBed.createComponent(Logs);
    fixture.detectChanges();
    logsRequest().flush(null, { status: 500, statusText: 'x' });
    await fixture.whenStable();
    expect(fixture.nativeElement.querySelector('.error')?.textContent).toContain(
      'Could not load the logs',
    );
  });
});
