import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { Subscription } from 'rxjs';
import { AdminService, LogLevel, LogLine } from '../admin.service';
import { AdminTabs } from './admin-tabs';

/** Most lines kept in the page; the server keeps 2000 too. */
export const MAX_LINES = 2000;
export const REFRESH_MS = 5000;

/** The application's recent log lines, newest at the top, refreshed every few seconds. */
@Component({
  imports: [AdminTabs, DatePipe],
  selector: 'app-logs',
  styleUrls: ['./admin.scss', './logs.scss'],
  templateUrl: './logs.html',
})
export class Logs implements OnInit {
  private readonly admin = inject(AdminService);

  protected readonly levels: LogLevel[] = ['TRACE', 'DEBUG', 'INFO', 'WARN', 'ERROR'];
  protected readonly level = signal<LogLevel>('INFO');
  protected readonly filter = signal('');
  protected readonly live = signal(true);
  protected readonly error = signal<string | null>(null);
  private readonly lines = signal<LogLine[]>([]);
  /** The newest line id fetched so far; the next poll asks only for lines after it. */
  private cursor = 0;
  /** The fetch in flight, if any. */
  private pending: Subscription | null = null;

  /** Newest first, narrowed by the text filter (message, logger, thread or request id). */
  protected readonly shown = computed(() => {
    const q = this.filter().trim().toLowerCase();
    const lines = [...this.lines()].reverse();
    if (!q) return lines;
    return lines.filter((l) =>
      [l.message, l.loggerName, l.thread, l.requestId ?? ''].some((v) =>
        v.toLowerCase().includes(q),
      ),
    );
  });
  protected readonly total = computed(() => this.lines().length);

  constructor() {
    const timer = setInterval(() => {
      if (this.live()) this.refresh();
    }, REFRESH_MS);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  ngOnInit(): void {
    this.refresh();
  }

  /** Fetches the lines logged since the newest one fetched. */
  protected refresh(): void {
    if (this.pending && !this.pending.closed) return;
    this.pending = this.admin.logs(this.cursor, this.level()).subscribe({
      next: (fresh) => {
        this.error.set(null);
        if (!fresh.length) return;
        this.cursor = fresh[fresh.length - 1].id;
        this.lines.update((l) => [...l, ...fresh].slice(-MAX_LINES));
      },
      error: () => {
        this.error.set('Could not load the logs.');
      },
    });
  }

  /** Shows the lines kept at the new level, from the start of the server's buffer. */
  protected setLevel(level: string): void {
    // A poll still in flight asked for the old level from the old cursor: its answer must not land here
    this.pending?.unsubscribe();
    this.level.set(level as LogLevel);
    this.lines.set([]);
    this.cursor = 0;
    this.refresh();
  }

  protected setFilter(value: string): void {
    this.filter.set(value);
  }

  protected toggleLive(): void {
    this.live.update((v) => !v);
  }

  /** Empties the page; only lines logged from now on will appear. */
  protected clear(): void {
    this.lines.set([]);
  }
}
