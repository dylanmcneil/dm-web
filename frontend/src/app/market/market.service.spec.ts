import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { EVENT_SOURCE, MarketService, RETRY_MS, StreamStatus, TradeEvent } from './market.service';

/** An EventSource whose state the test drives. readyState 0 connecting, 1 open, 2 closed. */
class FakeSource {
  readyState = 0;
  onopen: (() => void) | null = null;
  onerror: (() => void) | null = null;
  closed = false;
  private readonly listeners: ((e: MessageEvent<string>) => void)[] = [];

  addEventListener(type: string, listener: (e: MessageEvent<string>) => void): void {
    if (type === 'trade') this.listeners.push(listener);
  }

  open(): void {
    this.readyState = 1;
    this.onopen?.();
  }

  /** A network drop: the browser keeps the source and retries by itself. */
  drop(): void {
    this.readyState = 0;
    this.onerror?.();
  }

  /** An HTTP error answer (e.g. 503): the browser closes the source and never retries. */
  refuse(): void {
    this.readyState = 2;
    this.onerror?.();
  }

  emit(data: unknown): void {
    const event = new MessageEvent('trade', { data: JSON.stringify(data) });
    this.listeners.forEach((l) => l(event));
  }

  close(): void {
    this.closed = true;
    this.readyState = 2;
  }
}

describe('MarketService stream', () => {
  let sources: FakeSource[];
  let statuses: StreamStatus[];
  let events: TradeEvent[];

  beforeEach(() => {
    vi.useFakeTimers();
    sources = [];
    statuses = [];
    events = [];
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: EVENT_SOURCE,
          useValue: () => {
            const source = new FakeSource();
            sources.push(source);
            return source;
          },
        },
      ],
    });
  });

  afterEach(() => vi.useRealTimers());

  function follow() {
    return TestBed.inject(MarketService)
      .trades((s) => statuses.push(s))
      .subscribe((e) => events.push(e));
  }

  it('leaves reconnecting after a network drop to the browser', () => {
    const sub = follow();
    sources[0].open();
    sources[0].drop();
    vi.advanceTimersByTime(RETRY_MS.max);

    expect(sources.length).toBe(1);
    expect(sources[0].closed).toBe(false);
    expect(statuses).toEqual(['connecting', 'live', 'reconnecting']);
    sub.unsubscribe();
  });

  it('opens a new stream, backing off, when the browser gives up on one', () => {
    const sub = follow();
    sources[0].refuse();
    expect(sources[0].closed).toBe(true);
    expect(statuses.at(-1)).toBe('reconnecting');

    vi.advanceTimersByTime(RETRY_MS.first - 1);
    expect(sources.length).toBe(1);
    vi.advanceTimersByTime(1);
    expect(sources.length).toBe(2);

    // Refused again: waits twice as long
    sources[1].refuse();
    vi.advanceTimersByTime(RETRY_MS.first * 2 - 1);
    expect(sources.length).toBe(2);
    vi.advanceTimersByTime(1);
    expect(sources.length).toBe(3);

    // Back up: trades flow again, and the next failure starts from the shortest wait
    sources[2].open();
    expect(statuses.at(-1)).toBe('live');
    sources[2].emit({ trade: { id: 't1' }, quote: { symbol: 'NOVA' } });
    expect(events.length).toBe(1);
    sources[2].refuse();
    vi.advanceTimersByTime(RETRY_MS.first);
    expect(sources.length).toBe(4);
    sub.unsubscribe();
  });

  it('never waits longer than the maximum', () => {
    const sub = follow();
    for (let i = 0; i < 10; i++) {
      sources.at(-1)!.refuse();
      vi.advanceTimersByTime(RETRY_MS.max);
    }
    expect(sources.length).toBe(11);
    sub.unsubscribe();
  });

  it('stops retrying once unsubscribed', () => {
    const sub = follow();
    sources[0].refuse();
    sub.unsubscribe();
    vi.advanceTimersByTime(RETRY_MS.max);
    expect(sources.length).toBe(1);
  });

  it('closes the open stream when unsubscribed', () => {
    const sub = follow();
    sources[0].refuse();
    vi.advanceTimersByTime(RETRY_MS.first);
    sub.unsubscribe();
    expect(sources[1].closed).toBe(true);
  });
});
