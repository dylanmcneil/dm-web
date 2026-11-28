import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Journey } from '../admin.service';
import { Journeys } from './journeys';

const journey: Journey = {
  visit: 'abc',
  ip: '203.0.113.7',
  country: 'GB',
  requests: 12,
  pages: 4,
  start: '2026-11-27T10:00:00Z',
  end: '2026-11-27T10:03:05Z',
  username: null,
  userAgent: 'Firefox',
};

describe('Journeys', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Journeys],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  const call = () => http.expectOne((r) => r.url === '/api/admin/journeys');

  async function render(journeys: Journey[] = [journey]) {
    const fixture = TestBed.createComponent(Journeys);
    fixture.detectChanges();
    const req = call();
    expect(req.request.params.get('days')).toBe('7');
    req.flush(journeys);
    await fixture.whenStable();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('lists visits, each linking to its journey', async () => {
    const { el } = await render();
    const row = el.querySelector('tbody tr')!;
    expect(row.querySelector('a')?.getAttribute('href')).toBe('/admin/journeys/abc');
    expect(row.textContent).toContain('3 min 5 s');
    expect(row.textContent).toContain('United Kingdom');
    expect(row.textContent).toContain('Firefox');
  });

  it('says when there are none', async () => {
    const { el } = await render([]);
    expect(el.querySelector('tbody')?.textContent).toContain('No visits yet.');
  });

  it('changes the time span, and reports a failure', async () => {
    const { fixture, el } = await render();
    const select = el.querySelector<HTMLSelectElement>('select')!;
    select.value = '30';
    select.dispatchEvent(new Event('change'));
    const req = call();
    expect(req.request.params.get('days')).toBe('30');
    req.flush(null, { status: 500, statusText: 'x' });
    await fixture.whenStable();
    expect(el.querySelector('.error')?.textContent).toContain('Could not load');
  });
});
