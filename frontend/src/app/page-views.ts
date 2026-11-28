import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { NavigationEnd, Router } from '@angular/router';
import { filter, skip } from 'rxjs';

/**
 * Tells the server about each page the app moves to, which it would not otherwise see, so the admin Journeys tab
 * can show the path a visit took. The first page is skipped: the server recorded loading it.
 */
@Injectable({ providedIn: 'root' })
export class PageViews {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);

  start(): void {
    this.router.events
      .pipe(
        filter((e): e is NavigationEnd => e instanceof NavigationEnd),
        skip(1),
      )
      .subscribe((e) =>
        // Best effort: a lost page view is not worth troubling the visitor about
        this.http
          .post('/api/views', { path: e.urlAfterRedirects })
          .subscribe({ error: () => undefined }),
      );
  }
}
