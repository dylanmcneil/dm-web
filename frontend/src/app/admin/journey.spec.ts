import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { AccessRequest } from '../admin.service';
import { JourneyPage } from './journey';

const at = (seconds: number) => new Date(Date.UTC(2026, 10, 27, 10, 0, seconds)).toISOString();
const request = (
  id: number,
  seconds: number,
  method: string,
  path: string,
  extra: Partial<AccessRequest> = {},
): AccessRequest => ({
  id,
  at: at(seconds),
  requestId: `req-${id}`,
  method,
  path,
  status: 200,
  durationMs: 5,
  ip: '203.0.113.7',
  country: 'GB',
  referer: null,
  userAgent: 'Firefox',
  username: null,
  visit: 'abc',
  ...extra,
});

const visit = [
  request(1, 0, 'GET', '/', { referer: 'https://search.example/q?x=1' }),
  request(2, 1, 'GET', '/api/projects'),
  request(3, 40, 'VIEW', '/guestbook'),
  request(4, 100, 'POST', '/api/messages', { status: 429 }),
];

describe('JourneyPage', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [JourneyPage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function render(requests: AccessRequest[] | null = visit) {
    const fixture = TestBed.createComponent(JourneyPage);
    fixture.componentRef.setInput('visit', 'abc');
    fixture.detectChanges();
    const req = http.expectOne('/api/admin/journeys/abc');
    if (requests) {
      req.flush(requests);
    } else {
      req.flush(null, { status: 500, statusText: 'x' });
    }
    await fixture.whenStable();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('shows where the visitor came from and each step they took', async () => {
    const { el } = await render();
    expect(
      Array.from(el.querySelectorAll('.stat .value')).map((v) => v.textContent?.trim()),
    ).toEqual(['2', '1 min 40 s', '4', '1']);
    expect(el.querySelector('.who')?.textContent).toContain('search.example');
    expect(el.querySelector('.who')?.textContent).toContain('United Kingdom');

    const steps = Array.from(el.querySelectorAll('.timeline li'));
    expect(steps.length).toBe(4);
    expect(steps[0].classList).toContain('page');
    expect(steps[0].textContent).toContain('40 s on the page');
    expect(steps[1].textContent).toContain('GET /api/projects');
    expect(steps[2].textContent).toContain('/guestbook');
    expect(steps[2].textContent).toContain('in the app');
    expect(steps[2].textContent).toContain('last page');
    expect(steps[3].classList).toContain('failed');
    expect(steps[3].textContent).toContain('+1 min 40 s');
  });

  it('can hide API calls', async () => {
    const { fixture, el } = await render();
    const toggle = el.querySelector<HTMLInputElement>('.toggle input')!;
    toggle.checked = false;
    toggle.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    expect(el.querySelectorAll('.timeline li').length).toBe(2);
  });

  it('says when nothing was recorded', async () => {
    const { el } = await render([]);
    expect(el.textContent).toContain('Nothing recorded for this visit.');
    expect(el.querySelector('.timeline')).toBeNull();
  });

  it('reports a load failure', async () => {
    const { el } = await render(null);
    expect(el.querySelector('.error')?.textContent).toContain('Could not load');
  });
});
