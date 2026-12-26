import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { NavigationEnd, Router } from '@angular/router';
import { filter, skip } from 'rxjs';
import { VisitPreference } from './visit-preference';

/**
 * Tells the server about each page the app moves to, which it would not otherwise see, so the admin Journeys tab
 * can show the path a visit took. The first page is skipped: the server recorded loading it. Nothing is sent while
 * the visitor has opted out (see the privacy page).
 */
@Injectable({ providedIn: 'root' })
export class PageViews {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly preference = inject(VisitPreference);

  start(): void {
    this.router.events
      .pipe(
        filter((e): e is NavigationEnd => e instanceof NavigationEnd),
        skip(1),
        filter(() => !this.preference.optedOut()),
      )
      .subscribe((e) =>
        // Best effort: a lost page view is not worth troubling the visitor about
        this.http
          .post('/api/views', { path: e.urlAfterRedirects })
          .subscribe({ error: () => undefined }),
      );
  }
}
