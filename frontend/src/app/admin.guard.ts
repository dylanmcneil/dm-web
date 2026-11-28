import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { catchError, map, of } from 'rxjs';
import { AuthService } from './auth.service';

/**
 * Admin pages need a signed-in admin; anyone else goes to the login page. It asks the server rather than
 * trusting the cached state, so it also works on a fresh page load. The server enforces this regardless.
 */
export const adminGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  const router = inject(Router);
  return auth.refresh().pipe(
    map((s) => (s.admin ? true : router.parseUrl('/login'))),
    catchError(() => of(router.parseUrl('/login'))),
  );
};
