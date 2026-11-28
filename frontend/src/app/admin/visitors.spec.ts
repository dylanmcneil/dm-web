import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { AccessRequest, VisitorSummary } from '../admin.service';
import { PAGE_SIZE, Visitors } from './visitors';

const summary: VisitorSummary = {
  days: 7,
  requests: 42,
  visitors: 5,
  topVisitors: [
    {
      ip: '203.0.113.7',
      country: 'GB',
      requests: 30,
      firstSeen: '2026-11-20T10:00:00Z',
      lastSeen: '2026-11-27T10:00:00Z',
      username: 'admin',
      userAgent: 'Firefox',
    },
  ],
  topPaths: [{ key: '/api/posts', count: 20 }],
  topReferers: [{ key: 'https://news.example/item', count: 4 }],
  topCountries: [{ key: 'GB', count: 3 }],
};
const request = (id: number, extra: Partial<AccessRequest> = {}): AccessRequest => ({
  id,
  at: '2026-11-27T10:00:00Z',
  requestId: `req-${id}`,
  method: 'GET',
  path: '/blog',
  status: 200,
  durationMs: 12,
  ip: '198.51.100.1',
  country: null,
  referer: 'https://search.example/q',
  userAgent: 'Chrome',
  username: null,
  visit: 'visit-1',
  ...extra,
});

describe('Visitors', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Visitors],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  const requestsCall = () => http.expectOne((r) => r.url === '/api/admin/requests');

  async function render(requests: AccessRequest[] = [request(2), request(1, { status: 404 })]) {
    const fixture = TestBed.createComponent(Visitors);
    fixture.detectChanges();
    const s = http.expectOne((r) => r.url === '/api/admin/visitors');
    expect(s.request.params.get('days')).toBe('7');
    s.flush(summary);
    const r = requestsCall();
    expect(r.request.params.keys()).toEqual([]);
    r.flush(requests);
    await fixture.whenStable();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('shows totals, top lists, visitors and requests', async () => {
    const { el } = await render();
    expect(Array.from(el.querySelectorAll('.stat .value')).map((v) => v.textContent)).toEqual([
      '5',
      '42',
    ]);
    expect(el.querySelector('.tops')?.textContent).toContain('https://news.example/item');
    expect(el.querySelector('.tops')?.textContent).toContain('/api/posts');
    expect(el.querySelector('.tops')?.textContent).toContain('United Kingdom');
    expect(el.querySelector('tbody td[title="GB"]')?.textContent).toBe('United Kingdom');
    expect(el.querySelector('tbody')?.textContent).toContain('203.0.113.7');
    const rows = el.querySelectorAll('table.requests tbody tr');
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('search.example');
    expect(rows[1].classList).toContain('failed');
    expect(el.querySelector('.more')).toBeNull();
  });

  it('links each request to the journey of its visit', async () => {
    const { el } = await render([request(2), request(1, { visit: null })]);
    const rows = el.querySelectorAll('table.requests tbody tr');
    expect(rows[0].querySelector('a')?.getAttribute('href')).toBe('/admin/journeys/visit-1');
    expect(rows[1].querySelector('a')).toBeNull();
  });

  it('follows one visitor by IP, then clears the filter', async () => {
    const { fixture, el } = await render();
    el.querySelector<HTMLButtonElement>(
      'button[aria-label="Show requests from 203.0.113.7"]',
    )!.click();
    const req = requestsCall();
    expect(req.request.params.get('ip')).toBe('203.0.113.7');
    req.flush([request(5, { ip: '203.0.113.7' })]);
    await fixture.whenStable();
    expect(el.querySelectorAll('table.requests tbody tr').length).toBe(1);

    const clear = Array.from(el.querySelectorAll<HTMLButtonElement>('.filters button')).find((b) =>
      b.textContent?.includes('Clear'),
    )!;
    clear.click();
    expect(requestsCall().request.params.keys()).toEqual([]);
  });

  it('searches by IP and path', async () => {
    const { el } = await render();
    const [ip, path] = Array.from(el.querySelectorAll<HTMLInputElement>('.filters input'));
    ip.value = ' 198.51.100.1 ';
    path.value = 'blog';
    el.querySelector<HTMLFormElement>('form.filters')!.dispatchEvent(new Event('submit'));
    const req = requestsCall();
    expect(req.request.params.get('ip')).toBe('198.51.100.1');
    expect(req.request.params.get('path')).toBe('blog');
    req.flush([]);
  });

  it('loads older requests', async () => {
    const page = Array.from({ length: PAGE_SIZE }, (_, i) => request(PAGE_SIZE + 10 - i));
    const { fixture, el } = await render(page);
    el.querySelector<HTMLButtonElement>('.more')!.click();
    const req = requestsCall();
    expect(req.request.params.get('before')).toBe('11');
    req.flush([request(3, { referer: 'not a url' })]);
    await fixture.whenStable();
    expect(el.querySelectorAll('table.requests tbody tr').length).toBe(PAGE_SIZE + 1);
    expect(el.querySelector('table.requests tbody tr:last-child')?.textContent).toContain(
      'not a url',
    );
    expect(el.querySelector('.more')).toBeNull();
  });

  it('drops an older page still loading when the filter changes', async () => {
    const page = Array.from({ length: PAGE_SIZE }, (_, i) => request(PAGE_SIZE + 10 - i));
    const { fixture, el } = await render(page);
    el.querySelector<HTMLButtonElement>('.more')!.click();
    const older = requestsCall();

    el.querySelector<HTMLButtonElement>(
      'button[aria-label="Show requests from 203.0.113.7"]',
    )!.click();
    expect(older.cancelled).toBe(true);
    requestsCall().flush([request(5, { ip: '203.0.113.7' })]);
    await fixture.whenStable();
    const rows = el.querySelectorAll('table.requests tbody tr');
    expect(rows.length).toBe(1);
    expect(rows[0].textContent).toContain('203.0.113.7');
  });

  it('changes the time span', async () => {
    const { el } = await render();
    const select = el.querySelector<HTMLSelectElement>('select')!;
    select.value = '30';
    select.dispatchEvent(new Event('change'));
    const req = http.expectOne((r) => r.url === '/api/admin/visitors');
    expect(req.request.params.get('days')).toBe('30');
    req.flush({ ...summary, topVisitors: [], topPaths: [], topReferers: [], topCountries: [] });
  });

  it('reports load failures', async () => {
    const fixture = TestBed.createComponent(Visitors);
    fixture.detectChanges();
    http
      .expectOne((r) => r.url === '/api/admin/visitors')
      .flush(null, { status: 500, statusText: 'x' });
    requestsCall().flush(null, { status: 500, statusText: 'x' });
    await fixture.whenStable();
    expect(fixture.nativeElement.querySelector('.error')?.textContent).toContain('Could not load');
  });
});
