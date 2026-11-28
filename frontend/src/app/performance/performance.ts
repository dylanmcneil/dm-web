import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe, DOCUMENT } from '@angular/common';
import { HttpClient } from '@angular/common/http';
import { Subscription } from 'rxjs';
import { Sparkline } from '../charts/sparkline';
import { formatBytes, formatDuration, formatMs, formatPercent, formatCpus } from '../charts/format';
import {
  PerformanceHistory,
  historySpan,
  historyUrl,
  mergeHistory,
  trends,
} from '../charts/server-history';

/** How often the live figures update. The lines gain a point each minute, as the server samples. */
export const REFRESH_MS = 5_000;

/**
 * How hard the server behind the site is working, live. Public. The server samples its figures in
 * the background, so the charts show the last day as soon as the page opens.
 */
@Component({
  imports: [DatePipe, Sparkline],
  selector: 'app-performance',
  styleUrl: './performance.scss',
  templateUrl: './performance.html',
})
export class Performance implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly document = inject(DOCUMENT);

  private readonly history = signal<PerformanceHistory | null>(null);
  /** For the lines, oldest first. */
  protected readonly samples = computed(() => this.history()?.samples ?? []);
  /** For the figures. */
  protected readonly latest = computed(() => this.history()?.now ?? null);
  protected readonly error = signal(false);
  protected readonly live = signal(true);
  private pending: Subscription | null = null;

  protected readonly bytes = formatBytes;
  protected readonly percent = formatPercent;
  protected readonly cpus = formatCpus;
  protected readonly ms = formatMs;
  protected readonly count = (v: number) => String(Math.round(v));

  /** How far back the charts reach, e.g. "2h 30m". */
  protected readonly span = computed(() => formatDuration(historySpan(this.samples())));

  protected readonly trend = computed(() => trends(this.samples()));

  /** Pause time between the last two samples (a minute), or null before there are two. */
  protected readonly gcLatest = computed(() => this.trend().gcMs.at(-1) ?? null);

  constructor() {
    const timer = setInterval(() => {
      // Nobody is watching a hidden tab
      if (this.live() && !this.document.hidden) this.refresh();
    }, REFRESH_MS);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  ngOnInit(): void {
    this.refresh();
  }

  protected refresh(): void {
    if (this.pending && !this.pending.closed) return;
    this.pending = this.http.get<PerformanceHistory>(historyUrl(this.samples().at(-1))).subscribe({
      next: (h) => {
        this.history.update((current) => mergeHistory(current, h));
        this.error.set(false);
      },
      error: () => this.error.set(true),
    });
  }

  protected toggleLive(): void {
    this.live.update((v) => !v);
  }
}
