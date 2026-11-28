import { HttpClient } from '@angular/common/http';
import { Injectable, InjectionToken, inject } from '@angular/core';
import { Observable } from 'rxjs';

/** One executed trade, as published to the Kafka trades topic. Prices are decimals (2 places). */
export interface Trade {
  id: string;
  symbol: string;
  side: 'BUY' | 'SELL';
  quantity: number;
  price: number;
  trader: string;
  time: string;
}

/** A listing's prices since the open. `history` holds its recent trade prices, oldest first. */
export interface Quote {
  symbol: string;
  name: string;
  sector: string;
  open: number;
  last: number;
  high: number;
  low: number;
  change: number;
  changePercent: number;
  volume: number;
  trades: number;
  history: number[];
}

export interface MarketSnapshot {
  quotes: Quote[];
  /** Newest first. */
  trades: Trade[];
}

/** A `trade` stream event: the trade and its listing's quote after it (history left out). */
export interface TradeEvent {
  trade: Trade;
  quote: Quote;
}

/** Opens a Server-Sent Events connection; swapped for a fake in tests (jsdom has no EventSource). */
export const EVENT_SOURCE = new InjectionToken<(url: string) => EventSource>('EVENT_SOURCE', {
  providedIn: 'root',
  factory: () => (url) => new EventSource(url),
});

export type StreamStatus = 'connecting' | 'live' | 'reconnecting';

/** EventSource.CLOSED: the browser has given up on the stream and will not retry it. */
const CLOSED = 2;

/** Waits before reopening a stream the browser gave up on: doubling from `first` up to `max`. */
export const RETRY_MS = { first: 2_000, max: 60_000 };

@Injectable({ providedIn: 'root' })
export class MarketService {
  private readonly http = inject(HttpClient);
  private readonly openEventSource = inject(EVENT_SOURCE);

  /** 404 when the server runs without Kafka (market.enabled=false). */
  snapshot(): Observable<MarketSnapshot> {
    return this.http.get<MarketSnapshot>('/api/market');
  }

  /**
   * Live trades; unsubscribing closes the connection. The browser reconnects by itself after a
   * network drop, but gives up for good when the server answers with an HTTP error (a 503 when too
   * many streams are open, or a 502 from the proxy while the app restarts). Then this opens a new
   * stream itself, waiting longer after each failure (see {@link RETRY_MS}).
   */
  trades(onStatus: (status: StreamStatus) => void): Observable<TradeEvent> {
    return new Observable<TradeEvent>((subscriber) => {
      let source: EventSource | null = null;
      let retry: ReturnType<typeof setTimeout> | undefined;
      let delay = RETRY_MS.first;

      const open = () => {
        const current = this.openEventSource('/api/market/stream');
        source = current;
        current.onopen = () => {
          delay = RETRY_MS.first;
          onStatus('live');
        };
        current.onerror = () => {
          onStatus('reconnecting');
          if (current.readyState !== CLOSED) return; // the browser is retrying
          current.close();
          retry = setTimeout(open, delay);
          delay = Math.min(delay * 2, RETRY_MS.max);
        };
        current.addEventListener('trade', (e) => {
          subscriber.next(JSON.parse((e as MessageEvent<string>).data) as TradeEvent);
        });
      };

      onStatus('connecting');
      open();
      return () => {
        clearTimeout(retry);
        source?.close();
      };
    });
  }
}
