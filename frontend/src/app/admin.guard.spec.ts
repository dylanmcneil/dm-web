import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import {
  ActivatedRouteSnapshot,
  RouterStateSnapshot,
  UrlTree,
  provideRouter,
} from '@angular/router';
import { Observable } from 'rxjs';
import { adminGuard } from './admin.guard';

describe('adminGuard', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function run(): Observable<boolean | UrlTree> {
    return TestBed.runInInjectionContext(
      () =>
        adminGuard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot) as Observable<
          boolean | UrlTree
        >,
    );
  }

  it('lets the admin in', () => {
    let result: boolean | UrlTree | undefined;
    run().subscribe((r) => (result = r));
    http.expectOne('/api/auth/me').flush({ authenticated: true, username: 'admin', admin: true });
    expect(result).toBe(true);
  });

  it('sends everyone else to the login page', () => {
    let result: boolean | UrlTree | undefined;
    run().subscribe((r) => (result = r));
    http.expectOne('/api/auth/me').flush({ authenticated: false, username: null, admin: false });
    expect(result?.toString()).toBe('/login');
  });

  it('sends people to the login page if the check fails', () => {
    let result: boolean | UrlTree | undefined;
    run().subscribe((r) => (result = r));
    http.expectOne('/api/auth/me').flush(null, { status: 500, statusText: 'Server Error' });
    expect(result?.toString()).toBe('/login');
  });
});
