import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

/** A GitHub release, as /api/changelog returns it (fetched and cached by the server). */
export interface Release {
  /** Semantic version, without the "v". */
  version: string;
  publishedAt: string;
  /** The PRs merged into the release, by title. */
  changes: { text: string; pr: number }[];
}

@Injectable({ providedIn: 'root' })
export class ChangelogService {
  private readonly http = inject(HttpClient);

  list(): Observable<Release[]> {
    return this.http.get<Release[]>('/api/changelog');
  }
}
