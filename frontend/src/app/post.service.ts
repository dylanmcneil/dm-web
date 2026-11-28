import { HttpClient, httpResource } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

export interface PostSummary {
  id: number;
  slug: string;
  title: string;
  summary: string | null;
  publishedAt: string | null;
}

export interface Post extends PostSummary {
  body: string;
  published: boolean;
  updatedAt: string;
}

export interface PostDraft {
  title: string;
  summary: string;
  body: string;
  published: boolean;
}

@Injectable({ providedIn: 'root' })
export class PostService {
  private readonly http = inject(HttpClient);

  // The reads below are resources (signals that fetch), so call them from an injection context,
  // such as a component field initializer. They are cleaned up with the component.

  /** Published posts, newest first. */
  published() {
    return httpResource<PostSummary[]>(() => '/api/posts');
  }

  /** The post with the URL slug `slug()`, refetched whenever it changes. Drafts are 404 except for the admin. */
  bySlug(slug: () => string) {
    return httpResource<Post>(() => `/api/posts/${encodeURIComponent(slug())}`);
  }

  // Admin only, from here on

  /** Every post, drafts first. */
  listAll(): Observable<Post[]> {
    return this.http.get<Post[]>('/api/admin/posts');
  }

  getById(id: number): Observable<Post> {
    return this.http.get<Post>(`/api/admin/posts/${id}`);
  }

  create(draft: PostDraft): Observable<Post> {
    return this.http.post<Post>('/api/admin/posts', draft);
  }

  update(id: number, draft: PostDraft): Observable<Post> {
    return this.http.put<Post>(`/api/admin/posts/${id}`, draft);
  }

  delete(id: number): Observable<void> {
    return this.http.delete<void>(`/api/admin/posts/${id}`);
  }
}
