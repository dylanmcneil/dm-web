import { Component, OnInit, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { AccessRequest, AdminService, VisitorSummary } from '../admin.service';
import { AdminTabs } from './admin-tabs';
import { CountryNamePipe } from './country-name';
import { host } from './journey-steps';

export const PAGE_SIZE = 100;

/** Who has been using the site, where they came from, and each request they made. */
@Component({
  imports: [AdminTabs, CountryNamePipe, DatePipe, RouterLink],
  selector: 'app-visitors',
  styleUrls: ['./admin.scss', './visitors.scss'],
  templateUrl: './visitors.html',
})
export class Visitors implements OnInit {
  private readonly admin = inject(AdminService);

  protected readonly spans = [1, 7, 30, 90];
  protected readonly days = signal(7);
  protected readonly summary = signal<VisitorSummary | null>(null);
  protected readonly requests = signal<AccessRequest[]>([]);
  protected readonly ip = signal('');
  protected readonly path = signal('');
  protected readonly more = signal(false);
  protected readonly error = signal<string | null>(null);
  /** The loads in flight. A newer load cancels an older one, so a late answer cannot overwrite it. */
  private summaryLoad: Subscription | null = null;
  private requestsLoad: Subscription | null = null;

  ngOnInit(): void {
    this.loadSummary();
    this.loadRequests();
  }

  protected setDays(days: string): void {
    this.days.set(Number(days));
    this.loadSummary();
  }

  protected loadSummary(): void {
    this.summaryLoad?.unsubscribe();
    this.summaryLoad = this.admin.visitors(this.days()).subscribe({
      next: (s) => this.summary.set(s),
      error: () => this.error.set('Could not load visitors.'),
    });
  }

  /** Follows one visitor: shows only the requests from their IP. */
  protected trace(ip: string): void {
    this.ip.set(ip);
    this.loadRequests();
  }

  protected search(ip: string, path: string): void {
    this.ip.set(ip.trim());
    this.path.set(path.trim());
    this.loadRequests();
  }

  protected clearFilters(): void {
    this.search('', '');
  }

  /** Loads the newest requests, or with `older` the next page after those shown. */
  protected loadRequests(older = false): void {
    const before = older ? this.requests().at(-1)?.id : undefined;
    this.requestsLoad?.unsubscribe();
    this.requestsLoad = this.admin
      .requests({ ip: this.ip(), path: this.path(), before })
      .subscribe({
        next: (page) => {
          this.requests.update((r) => (older ? [...r, ...page] : page));
          this.more.set(page.length === PAGE_SIZE);
          this.error.set(null);
        },
        error: () => this.error.set('Could not load requests.'),
      });
  }

  /** The host a referer URL points at, or the raw value if it is not a URL. */
  protected readonly host = host;
}
