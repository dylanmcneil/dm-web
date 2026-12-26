import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormField, FormRoot, form } from '@angular/forms/signals';
import { RouterLink } from '@angular/router';
import { AdminLogin, AdminService, Health, Stats } from '../admin.service';
import { Message } from '../message.service';
import { Post, PostService } from '../post.service';
import { AdminTabs } from './admin-tabs';
import { CountryNamePipe } from './country-name';

/** Logins the server lists at a time. */
export const LOGINS_PAGE = 20;

@Component({
  imports: [AdminTabs, CountryNamePipe, DatePipe, FormField, FormRoot, RouterLink],
  selector: 'app-dashboard',
  styleUrl: './admin.scss',
  templateUrl: './dashboard.html',
})
export class Dashboard implements OnInit {
  private readonly admin = inject(AdminService);
  private readonly postService = inject(PostService);

  protected readonly stats = signal<Stats | null>(null);
  protected readonly health = signal<Health | null>(null);
  protected readonly posts = signal<Post[]>([]);
  /** Null until loaded, so that "none recorded" is only said when it is true. */
  protected readonly logins = signal<AdminLogin[] | null>(null);
  protected readonly loginsFailed = signal(false);
  protected readonly loginsBusy = signal(false);
  protected readonly moreLogins = signal(false);
  protected readonly messages = signal<Message[]>([]);
  protected readonly selected = signal<ReadonlySet<number>>(new Set());
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);

  private readonly query = signal({ q: '' });
  /** The message search box. Its field is named search.q. */
  protected readonly searchForm = form(this.query, {
    name: 'search',
    submission: {
      action: async () => {
        this.search();
        return undefined;
      },
    },
  });

  protected readonly allSelected = computed(
    () => this.messages().length > 0 && this.selected().size === this.messages().length,
  );

  ngOnInit(): void {
    this.loadStats();
    this.admin.health().subscribe({
      next: (h) => this.health.set(h),
      // /actuator/health answers 503 with a body when the app is DOWN
      error: () => this.health.set({ status: 'DOWN' }),
    });
    this.postService.listAll().subscribe({
      next: (p) => this.posts.set(p),
      error: () => this.error.set('Could not load posts.'),
    });
    this.loadLogins();
    this.search();
  }

  private loadStats(): void {
    this.admin.stats().subscribe({
      next: (s) => this.stats.set(s),
      error: () => this.error.set('Could not load stats.'),
    });
  }

  /** Loads the latest logins, or the next page after those shown. */
  protected loadLogins(): void {
    this.loginsBusy.set(true);
    this.admin.logins(this.logins()?.at(-1)?.id).subscribe({
      next: (page) => {
        this.logins.update((shown) => [...(shown ?? []), ...page]);
        this.moreLogins.set(page.length === LOGINS_PAGE);
        this.loginsFailed.set(false);
        this.loginsBusy.set(false);
      },
      error: () => {
        this.loginsFailed.set(true);
        this.loginsBusy.set(false);
      },
    });
  }

  private search(): void {
    this.admin.searchMessages(this.query().q.trim()).subscribe({
      next: (m) => {
        this.messages.set(m);
        this.selected.set(new Set());
      },
      error: () => this.error.set('Could not search messages.'),
    });
  }

  protected toggle(id: number): void {
    this.selected.update((s) => {
      const next = new Set(s);
      if (!next.delete(id)) next.add(id);
      return next;
    });
  }

  protected toggleAll(): void {
    this.selected.set(this.allSelected() ? new Set() : new Set(this.messages().map((m) => m.id)));
  }

  protected deleteSelected(): void {
    const ids = [...this.selected()];
    if (!ids.length || !confirm(`Delete ${ids.length} message${ids.length === 1 ? '' : 's'}?`)) {
      return;
    }
    this.admin.deleteMessages(ids).subscribe({
      next: ({ deleted }) => {
        this.messages.update((list) => list.filter((m) => !ids.includes(m.id)));
        this.selected.set(new Set());
        this.notice.set(`Deleted ${deleted} message${deleted === 1 ? '' : 's'}.`);
        this.error.set(null);
        this.loadStats();
      },
      error: () => this.error.set('Could not delete messages.'),
    });
  }

  protected deletePost(post: Post): void {
    if (!confirm(`Delete "${post.title}"? This cannot be undone.`)) return;
    this.postService.delete(post.id).subscribe({
      next: () => {
        this.posts.update((list) => list.filter((p) => p.id !== post.id));
        this.notice.set(`Deleted "${post.title}".`);
        this.error.set(null);
        this.loadStats();
      },
      error: () => this.error.set('Could not delete the post.'),
    });
  }
}
