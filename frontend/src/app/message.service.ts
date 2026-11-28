import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

export interface Message {
  id: number;
  author: string;
  body: string;
  createdAt: string;
}

/** Messages per page; must match MessageController.PAGE_SIZE. A shorter page means there are no more. */
export const PAGE_SIZE = 20;

@Injectable({ providedIn: 'root' })
export class MessageService {
  private readonly http = inject(HttpClient);

  /** Newest first. Pass the id of the oldest message you have to get the page after it. */
  list(before?: number): Observable<Message[]> {
    const params: Record<string, number> = before === undefined ? {} : { before };
    return this.http.get<Message[]>('/api/messages', { params });
  }

  /** `website` is the honeypot field, which only bots fill in. */
  create(author: string, body: string, website = ''): Observable<Message> {
    return this.http.post<Message>('/api/messages', { author, body, website });
  }

  /** Admin only. */
  delete(id: number): Observable<void> {
    return this.http.delete<void>(`/api/messages/${id}`);
  }
}
