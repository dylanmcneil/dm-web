import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { HttpClient } from '@angular/common/http';
import { Subscription } from 'rxjs';
import { AdminService, Health, Metrics as MetricsSnapshot } from '../admin.service';
import { AdminTabs } from './admin-tabs';
import { Sparkline } from '../charts/sparkline';
import { formatBytes, formatDuration, formatMs, formatPercent, formatCpus } from '../charts/format';
import {
  PerformanceHistory,
  historySpan,
  historyUrl,
  mergeHistory,
  trends,
} from '../charts/server-history';

export const REFRESH_MS = 10_000;

/** A counter broken down by tag, in a fixed order, with any other values the server sent after them. */
function breakdown(
  counts: Record<string, number>,
  order: string[],
): { key: string; count: number }[] {
  const keys = [...order, ...Object.keys(counts).filter((k) => !order.includes(k))];
  return keys.map((key) => ({ key: key.replaceAll('_', ' '), count: counts[key] ?? 0 }));
}

/** What the app has measured since it started, refreshed every few seconds. */
@Component({
  imports: [AdminTabs, DatePipe, Sparkline],
  selector: 'app-metrics',
  styleUrls: ['./admin.scss', './metrics.scss'],
  templateUrl: './metrics.html',
})
export class Metrics implements OnInit {
  private readonly admin = inject(AdminService);
  private readonly http = inject(HttpClient);

  protected readonly metrics = signal<MetricsSnapshot | null>(null);
  protected readonly health = signal<Health | null>(null);
  protected readonly error = signal<string | null>(null);
  /** The server's figures, sampled in the background whether or not this tab is open, for the sparklines. */
  private readonly history = signal<PerformanceHistory | null>(null);
  protected readonly live = signal(true);
  private pending: Subscription | null = null;
  private pendingHistory: Subscription | null = null;

  protected readonly duration = formatDuration;
  protected readonly bytes = formatBytes;
  protected readonly percent = formatPercent;
  protected readonly cpus = formatCpus;
  protected readonly ms = formatMs;

  private readonly samples = computed(() => this.history()?.samples ?? []);
  protected readonly trend = computed(() => trends(this.samples()));
  /** How far back the sparklines reach, in seconds. */
  protected readonly span = computed(() => historySpan(this.samples()));

  protected readonly components = computed(() =>
    Object.entries(this.health()?.components ?? {}).map(([name, c]) => ({
      name,
      status: c.status,
    })),
  );
  protected readonly logins = computed(() =>
    breakdown(this.metrics()?.site.logins ?? {}, ['success', 'failure', 'throttled']),
  );
  protected readonly guestbook = computed(() =>
    breakdown(this.metrics()?.site.guestbook ?? {}, ['saved', 'rate_limited', 'honeypot']),
  );
  protected readonly published = computed(() =>
    breakdown(this.metrics()?.market?.published ?? {}, ['ok', 'failed']),
  );
  protected readonly consumed = computed(() =>
    breakdown(this.metrics()?.market?.consumed ?? {}, [
      'applied',
      'restored',
      'unreadable',
      'unknown_symbol',
    ]),
  );

  constructor() {
    const timer = setInterval(() => {
      if (this.live()) this.refresh();
    }, REFRESH_MS);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  ngOnInit(): void {
    this.refresh();
  }

  protected refresh(): void {
    if (this.pending && !this.pending.closed) return;
    this.pending = this.admin.metrics().subscribe({
      next: (m) => {
        this.metrics.set(m);
        this.error.set(null);
      },
      error: () => this.error.set('Could not load the metrics.'),
    });
    if (!this.pendingHistory || this.pendingHistory.closed) {
      this.pendingHistory = this.http
        .get<PerformanceHistory>(historyUrl(this.samples().at(-1)))
        .subscribe({
          next: (h) => this.history.update((current) => mergeHistory(current, h)),
          // The lines are a bonus: without them the figures still show, and the next refresh retries
          error: () => undefined,
        });
    }
    this.admin.health().subscribe({
      next: (h) => this.health.set(h),
      // /actuator/health answers 503, with the same body, when something is DOWN
      error: (e: { error?: Health }) =>
        this.health.set(e.error?.status ? e.error : { status: 'DOWN' }),
    });
  }

  protected toggleLive(): void {
    this.live.update((v) => !v);
  }
}
