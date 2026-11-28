import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { App } from './app';
import { AuthStatus } from './auth.service';

const ANONYMOUS: AuthStatus = { authenticated: false, username: null, admin: false };
const ADMIN: AuthStatus = { authenticated: true, username: 'admin', admin: true };

describe('App', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function render(status: AuthStatus) {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    http.expectOne('/api/auth/me').flush(status);
    http.expectOne('/actuator/info').flush({ build: { version: '1.4.0', commit: 'local' } });
    await fixture.whenStable();
    return fixture;
  }

  it('renders the heading', async () => {
    const el: HTMLElement = (await render(ANONYMOUS)).nativeElement;
    expect(el.querySelector('h1')?.textContent).toContain('Dylan McNeil');
  });

  it('shows the running version in the footer', async () => {
    const el: HTMLElement = (await render(ANONYMOUS)).nativeElement;
    expect(el.querySelector('app-site-footer .version')?.textContent).toBe('v1.4.0');
  });

  it('offers the admin login when signed out', async () => {
    const el: HTMLElement = (await render(ANONYMOUS)).nativeElement;
    const link = el.querySelector<HTMLAnchorElement>('.account a.login');
    expect(link?.textContent).toContain('Admin login');
    expect(link?.getAttribute('href')).toBe('/login');
    expect(el.querySelector('.account button.logout')).toBeNull();
  });

  it('links the site sections, adding Admin only for the admin', async () => {
    const navLinks = (el: HTMLElement) =>
      Array.from(el.querySelectorAll('nav a')).map((a) => a.textContent?.trim());
    expect(navLinks((await render(ANONYMOUS)).nativeElement)).toEqual([
      'Home',
      'Blog',
      'Market',
      'Guestbook',
      'Changelog',
      'Performance',
    ]);
  });

  it('shows the Admin link to the admin', async () => {
    const el: HTMLElement = (await render(ADMIN)).nativeElement;
    const admin = el.querySelector<HTMLAnchorElement>('nav a[href="/admin"]');
    expect(admin?.textContent).toContain('Admin');
  });

  it('shows who is signed in and logs out', async () => {
    const fixture = await render(ADMIN);
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('.account .who')?.textContent).toContain('admin');

    el.querySelector<HTMLButtonElement>('.account button.logout')!.click();
    const logout = http.expectOne('/api/auth/logout');
    expect(logout.request.method).toBe('POST');
    logout.flush(null, { status: 204, statusText: 'No Content' });
    http.expectOne('/api/auth/me').flush(ANONYMOUS);
    await fixture.whenStable();

    expect(el.querySelector('.account a.login')?.textContent).toContain('Admin login');
  });

  it('switches theme from the nav, starting from the system theme', async () => {
    localStorage.removeItem('theme');
    const fixture = await render(ANONYMOUS);
    const el: HTMLElement = fixture.nativeElement;
    const button = el.querySelector<HTMLButtonElement>('.account button.theme')!;
    expect(button.textContent).toContain('System');

    button.click();
    await fixture.whenStable();
    expect(button.textContent).toContain('Light');
    expect(document.documentElement.dataset['theme']).toBe('light');

    button.click();
    await fixture.whenStable();
    expect(button.textContent).toContain('Dark');
    expect(document.documentElement.dataset['theme']).toBe('dark');

    button.click();
    await fixture.whenStable();
    expect(document.documentElement.dataset['theme']).toBeUndefined();
  });
});
