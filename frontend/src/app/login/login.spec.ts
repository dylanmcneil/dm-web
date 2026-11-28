import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { Login } from './login';

describe('Login', () => {
  let http: HttpTestingController;
  let router: Router;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Login],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
  });

  afterEach(() => http.verify());

  async function fillAndSubmit(username: string, password: string) {
    const fixture = TestBed.createComponent(Login);
    fixture.detectChanges();
    await fixture.whenStable();
    const el: HTMLElement = fixture.nativeElement;
    for (const [name, value] of [
      ['username', username],
      ['password', password],
    ]) {
      const input = el.querySelector<HTMLInputElement>(`input[name="login.${name}"]`)!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
    }
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    return fixture;
  }

  it('posts the credentials form-encoded, then refreshes the session and goes home', async () => {
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    const fixture = await fillAndSubmit(' admin ', 'a+b &=c');

    const req = http.expectOne('/api/auth/login');
    expect(req.request.method).toBe('POST');
    expect(req.request.headers.get('Content-Type')).toBe('application/x-www-form-urlencoded');
    expect(req.request.body).toBe('username=admin&password=a%2Bb+%26%3Dc');
    req.flush(null, { status: 204, statusText: 'No Content' });
    http.expectOne('/api/auth/me').flush({ authenticated: true, username: 'admin', admin: true });
    await fixture.whenStable();

    expect(navigate).toHaveBeenCalledWith('/admin');
  });

  it('shows an error for wrong credentials', async () => {
    const navigate = vi.spyOn(router, 'navigateByUrl');
    const fixture = await fillAndSubmit('admin', 'wrong');

    http.expectOne('/api/auth/login').flush(null, { status: 401, statusText: 'Unauthorized' });
    await fixture.whenStable();

    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('.error')?.textContent).toContain('Wrong username or password');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('explains when logins are throttled', async () => {
    const fixture = await fillAndSubmit('admin', 'guess');
    http.expectOne('/api/auth/login').flush(null, { status: 429, statusText: 'Too Many Requests' });
    await fixture.whenStable();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('.error')?.textContent).toContain('Too many failed attempts');
  });

  it('shows a generic error when the server fails', async () => {
    const fixture = await fillAndSubmit('admin', 'pw');
    http.expectOne('/api/auth/login').flush(null, { status: 500, statusText: 'Server Error' });
    await fixture.whenStable();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('.error')?.textContent).toContain('Could not log in');
  });
});
