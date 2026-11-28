import { Component, OnInit, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { FormField, FormRoot, form, maxLength } from '@angular/forms/signals';
import { firstValueFrom } from 'rxjs';
import { AuthService } from '../auth.service';
import { Message, MessageService, PAGE_SIZE } from '../message.service';
import { notBlank } from '../validators';

@Component({
  imports: [DatePipe, FormField, FormRoot],
  selector: 'app-guestbook',
  styleUrl: './guestbook.scss',
  templateUrl: './guestbook.html',
})
export class Guestbook implements OnInit {
  private readonly messages = inject(MessageService);
  protected readonly auth = inject(AuthService);

  protected readonly items = signal<Message[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly loaded = signal(false);
  protected readonly hasMore = signal(false);
  protected readonly loadingMore = signal(false);

  /** `website` is the honeypot (see the template). */
  protected readonly draft = signal({ author: '', body: '', website: '' });
  protected readonly messageForm = form(
    this.draft,
    (m) => {
      notBlank(m.author);
      maxLength(m.author, 80);
      notBlank(m.body);
      maxLength(m.body, 500);
    },
    {
      // Fields are named guestbook.author, guestbook.body and guestbook.website
      name: 'guestbook',
      submission: { action: () => this.post() },
    },
  );

  ngOnInit(): void {
    this.messages.list().subscribe({
      next: (page) => {
        this.items.set(page);
        this.hasMore.set(page.length === PAGE_SIZE);
        this.loaded.set(true);
      },
      error: () => this.error.set('Could not load messages.'),
    });
  }

  protected loadMore(): void {
    const oldest = this.items().at(-1);
    if (!oldest || this.loadingMore()) return;
    this.loadingMore.set(true);
    this.messages.list(oldest.id).subscribe({
      next: (page) => {
        this.items.update((list) => [...list, ...page]);
        this.hasMore.set(page.length === PAGE_SIZE);
        this.loadingMore.set(false);
      },
      error: () => {
        this.loadingMore.set(false);
        this.error.set('Could not load more messages.');
      },
    });
  }

  /** Runs only when the form is valid; the Post button is disabled until it settles. */
  private async post(): Promise<undefined> {
    const { author, body, website } = this.draft();
    try {
      const m = await firstValueFrom(this.messages.create(author, body, website));
      this.items.update((list) => [m, ...list]);
      this.messageForm.body().reset('');
      this.error.set(null);
    } catch (e) {
      this.error.set(
        (e as HttpErrorResponse).status === 429
          ? "You've posted a lot just now. Please wait a few minutes and try again."
          : 'Could not post message.',
      );
    }
    return undefined;
  }

  protected remove(message: Message): void {
    this.messages.delete(message.id).subscribe({
      next: () => {
        this.items.update((list) => list.filter((m) => m.id !== message.id));
        this.error.set(null);
      },
      error: (e: HttpErrorResponse) => {
        if (e.status === 401 || e.status === 403) {
          this.error.set('Your session has expired. Please log in again.');
          this.auth.refresh().subscribe();
        } else {
          this.error.set('Could not delete message.');
        }
      },
    });
  }
}
