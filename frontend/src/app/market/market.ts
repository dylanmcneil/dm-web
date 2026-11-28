import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe, DecimalPipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { domain, linePath, nearestIndex, xFor, yFor } from './chart';
import { MarketService, Quote, StreamStatus, Trade, TradeEvent } from './market.service';

/** Prices kept per listing for its charts (matches the server's market.history-size). */
const HISTORY = 120;
/** Trades shown in the feed. */
const FEED = 25;

/** Main chart size, in SVG units. */
const CHART = { width: 600, height: 200 };
const SPARK = { width: 96, height: 28 };

@Component({
  imports: [DatePipe, DecimalPipe],
  selector: 'app-market',
  styleUrl: './market.scss',
  templateUrl: './market.html',
})
export class Market implements OnInit {
  private readonly market = inject(MarketService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly chartSize = CHART;
  protected readonly sparkSize = SPARK;

  /** offline: the server has no Kafka (404) or could not be reached. */
  protected readonly state = signal<'loading' | 'offline' | 'ready'>('loading');
  protected readonly status = signal<StreamStatus>('connecting');
  protected readonly quotes = signal<Quote[]>([]);
  protected readonly trades = signal<Trade[]>([]);
  /** The symbol most recently traded, briefly highlighted in the table. */
  protected readonly lastTraded = signal<string | null>(null);
  private readonly chosen = signal<string | null>(null);
  /** Index into the selected chart's history under the pointer. */
  protected readonly hover = signal<number | null>(null);

  protected readonly selected = computed(() => {
    const list = this.quotes();
    return list.find((q) => q.symbol === this.chosen()) ?? list[0];
  });

  protected readonly summary = computed(() => {
    const list = this.quotes();
    const n = list.length || 1;
    return {
      averageChange: list.reduce((sum, q) => sum + q.changePercent, 0) / n,
      volume: list.reduce((sum, q) => sum + q.volume, 0),
      trades: list.reduce((sum, q) => sum + q.trades, 0),
      advancing: list.filter((q) => q.change > 0).length,
      declining: list.filter((q) => q.change < 0).length,
    };
  });

  protected readonly chart = computed(() => {
    const q = this.selected();
    if (!q) return null;
    const { width, height } = CHART;
    const d = domain([...q.history, q.open]);
    const n = q.history.length;
    const hover = this.hover();
    const point =
      hover === null || hover >= n
        ? null
        : {
            x: xFor(hover, n, width),
            y: yFor(q.history[hover], height, d),
            price: q.history[hover],
            ago: n - 1 - hover,
          };
    return {
      path: linePath(q.history, width, height, d),
      openY: yFor(q.open, height, d),
      top: d.max,
      bottom: d.min,
      lastY: yFor(q.last, height, d),
      point,
    };
  });

  ngOnInit(): void {
    this.market.snapshot().subscribe({
      next: (snapshot) => {
        this.quotes.set(snapshot.quotes);
        this.trades.set(snapshot.trades.slice(0, FEED));
        this.state.set('ready');
        this.follow();
      },
      error: () => this.state.set('offline'),
    });
  }

  private follow(): void {
    this.market
      .trades((status) => this.status.set(status))
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((event) => this.apply(event));
  }

  private apply({ trade, quote }: TradeEvent): void {
    this.quotes.update((list) =>
      list.map((q) =>
        q.symbol === quote.symbol
          ? { ...quote, history: [...q.history, trade.price].slice(-HISTORY) }
          : q,
      ),
    );
    this.trades.update((list) => [trade, ...list].slice(0, FEED));
    this.lastTraded.set(trade.symbol);
  }

  protected select(symbol: string): void {
    this.chosen.set(symbol);
    this.hover.set(null);
  }

  protected spark(q: Quote): string {
    return linePath(q.history, SPARK.width, SPARK.height);
  }

  protected onPointer(event: PointerEvent): void {
    const n = this.selected()?.history.length ?? 0;
    const svg = event.currentTarget as SVGSVGElement;
    const box = svg.getBoundingClientRect();
    if (!n || box.width === 0) return;
    const x = ((event.clientX - box.left) / box.width) * CHART.width;
    this.hover.set(nearestIndex(x, n, CHART.width));
  }

  protected direction(value: number): 'up' | 'down' | 'flat' {
    return value > 0 ? 'up' : value < 0 ? 'down' : 'flat';
  }
}
