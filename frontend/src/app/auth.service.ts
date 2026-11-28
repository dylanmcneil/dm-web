import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Observable, switchMap, tap } from 'rxjs';

export interface AuthStatus {
  authenticated: boolean;
  username: string | null;
  admin: boolean;
}

const ANONYMOUS: AuthStatus = { authenticated: false, username: null, admin: false };

/**
 * Session login against Spring Security. CSRF is automatic: the backend sets an XSRF-TOKEN cookie
 * and HttpClient sends it back as X-XSRF-TOKEN on POST/DELETE. Login and logout clear that cookie,
 * so both re-read /api/auth/me, which updates the signed-in state and fetches a fresh token.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly state = signal<AuthStatus>(ANONYMOUS);

  readonly status = this.state.asReadonly();
  readonly isAdmin = computed(() => this.state().admin);

  refresh(): Observable<AuthStatus> {
    return this.http.get<AuthStatus>('/api/auth/me').pipe(tap((s) => this.state.set(s)));
  }

  login(username: string, password: string): Observable<AuthStatus> {
    // Spring's form login reads form parameters. URLSearchParams rather than HttpParams, because
    // HttpParams leaves '+' unescaped and the server would read it as a space.
    const form = new URLSearchParams({ username, password }).toString();
    return this.http
      .post<void>('/api/auth/login', form, {
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      })
      .pipe(switchMap(() => this.refresh()));
  }

  logout(): Observable<AuthStatus> {
    return this.http.post<void>('/api/auth/logout', null).pipe(switchMap(() => this.refresh()));
  }
}
