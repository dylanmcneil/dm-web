import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { SiteFooter } from './site-footer';

describe('SiteFooter', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [SiteFooter],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function render(respond: (req: ReturnType<HttpTestingController['expectOne']>) => void) {
    const fixture = TestBed.createComponent(SiteFooter);
    fixture.detectChanges();
    respond(http.expectOne('/actuator/info'));
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the running version, short commit and build date', async () => {
    const commit = '3f2a9c1d4e5b6a7980123456789abcdef0123456';
    const el = await render((req) =>
      req.flush({ build: { version: '1.4.0', commit, time: '2026-11-25T12:00:00Z' } }),
    );

    expect(el.querySelector('.version')?.textContent).toBe('v1.4.0');
    const commitEl = el.querySelector('.commit');
    expect(commitEl?.textContent).toBe('3f2a9c1');
    expect(commitEl?.getAttribute('title')).toBe(commit);
    expect(el.querySelector('.built')?.textContent).toContain('2026');
  });

  it('leaves out the commit and date for a local build without them', async () => {
    const el = await render((req) =>
      req.flush({ build: { version: '0.0.0-SNAPSHOT', commit: 'local' } }),
    );

    expect(el.querySelector('.version')?.textContent).toBe('v0.0.0-SNAPSHOT');
    expect(el.querySelector('.commit')).toBeNull();
    expect(el.querySelector('.built')).toBeNull();
  });

  it('always links the privacy notice', async () => {
    const el = await render((req) => req.flush({ build: { version: '1.4.0' } }));
    expect(el.querySelector('a.privacy')?.getAttribute('href')).toBe('/privacy');
  });

  it('shows only the privacy link when there is no build info', async () => {
    const el = await render((req) => req.flush({}));
    expect(el.querySelector('footer')?.textContent?.trim()).toBe('Privacy');
  });

  it('shows only the privacy link when the request fails', async () => {
    const el = await render((req) =>
      req.flush(null, { status: 503, statusText: 'Service Unavailable' }),
    );
    expect(el.querySelector('.version')).toBeNull();
    expect(el.querySelector('a.privacy')).not.toBeNull();
  });
});
