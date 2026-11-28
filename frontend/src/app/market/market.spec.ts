import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { domain, linePath, nearestIndex, xFor, yFor } from './chart';
import { Market } from './market';
import { EVENT_SOURCE, MarketSnapshot, Quote, Trade } from './market.service';

/** Stands in for the browser's EventSource, which jsdom lacks. */
class FakeEventSource {
  static last: FakeEventSource | null = null;
  onopen: (() => void) | null = null;
  onerror: (() => void) | null = null;
  closed = false;
  private readonly listeners: ((e: MessageEvent<string>) => void)[] = [];

  constructor(readonly url: string) {
    FakeEventSource.last = this;
  }

  addEventListener(type: string, listener: (e: MessageEvent<string>) => void): void {
    if (type === 'trade') this.listeners.push(listener);
  }

  emit(data: unknown): void {
    const event = new MessageEvent('trade', { data: JSON.stringify(data) });
    this.listeners.forEach((l) => l(event));
  }

  close(): void {
    this.closed = true;
  }
}

const quote = (symbol: string, name: string, last: number, open: number): Quote => ({
  symbol,
  name,
  sector: 'Technology',
  open,
  last,
  high: Math.max(last, open),
  low: Math.min(last, open),
  change: +(last - open).toFixed(2),
  changePercent: +(((last - open) / open) * 100).toFixed(2),
  volume: 1000,
  trades: 3,
  history: [open, (open + last) / 2, last],
});

const trade = (id: string, symbol: string, price: number, side: Trade['side'] = 'BUY'): Trade => ({
  id,
  symbol,
  side,
  quantity: 120,
  price,
  trader: 'Aster Capital',
  time: '2026-11-26T12:00:00Z',
});

const SNAPSHOT: MarketSnapshot = {
  quotes: [quote('NOVA', 'Nova Robotics', 190, 184.2), quote('QBIT', 'Qubit Labs', 60, 62.75)],
  trades: [trade('t1', 'NOVA', 190)],
};

describe('Market', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    FakeEventSource.last = null;
    await TestBed.configureTestingModule({
      imports: [Market],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: EVENT_SOURCE, useValue: (url: string) => new FakeEventSource(url) },
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function render(snapshot: MarketSnapshot = SNAPSHOT) {
    const fixture = TestBed.createComponent(Market);
    fixture.detectChanges();
    http.expectOne('/api/market').flush(snapshot);
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    return { fixture, el, source: FakeEventSource.last! };
  }

  const rows = (el: HTMLElement) =>
    Array.from(el.querySelectorAll('.quotes tbody tr')).map((r) =>
      Array.from(r.querySelectorAll('th, td')).map((c) =>
        c.textContent!.replace(/\s+/g, ' ').trim(),
      ),
    );

  it('shows the quotes, summary and latest trades from the snapshot', async () => {
    const { el } = await render();
    expect(rows(el)).toEqual([
      ['NOVA Nova Robotics', '190.00', '▲ +3.15%', '1,000', ''],
      ['QBIT Qubit Labs', '60.00', '▼ -4.38%', '1,000', ''],
    ]);
    expect(el.querySelector('.stats')?.textContent).toContain('1 / 1');
    expect(el.querySelectorAll('.feed li').length).toBe(1);
    expect(el.querySelector('.chart figcaption')?.textContent).toContain('NOVA');
  });

  it('follows the live stream and applies each trade', async () => {
    const { fixture, el, source } = await render();
    expect(source.url).toBe('/api/market/stream');
    expect(el.querySelector('.status')?.textContent).toContain('Connecting');

    source.onopen!();
    source.emit({
      trade: trade('t2', 'QBIT', 64, 'SELL'),
      quote: { ...quote('QBIT', 'Qubit Labs', 64, 62.75), volume: 1120, history: [] },
    });
    await fixture.whenStable();

    expect(el.querySelector('.status')?.textContent).toContain('Live');
    expect(rows(el)[1].slice(0, 4)).toEqual(['QBIT Qubit Labs', '64.00', '▲ +1.99%', '1,120']);
    expect(el.querySelector('.quotes tr.traded th')?.textContent).toContain('QBIT');
    const feed = el.querySelectorAll('.feed li');
    expect(feed.length).toBe(2);
    expect(feed[0].textContent).toContain('SELL');
    expect(feed[0].textContent).toContain('QBIT');

    source.onerror!();
    await fixture.whenStable();
    expect(el.querySelector('.status')?.textContent).toContain('Reconnecting');
  });

  it('charts the listing you pick and shows prices on hover', async () => {
    const { fixture, el } = await render();
    el.querySelectorAll<HTMLButtonElement>('button.symbol')[1].click();
    await fixture.whenStable();
    expect(el.querySelector('.chart figcaption')?.textContent).toContain('Qubit Labs');

    const svg = el.querySelector<SVGSVGElement>('.chart svg')!;
    svg.getBoundingClientRect = () => ({ left: 0, width: 300 }) as DOMRect;
    svg.dispatchEvent(Object.assign(new Event('pointermove'), { clientX: 0 }));
    await fixture.whenStable();
    expect(el.querySelector('.chart .price')?.textContent).toContain('62.75');
    expect(el.querySelector('.chart .price')?.textContent).toContain('2 trades ago');
    expect(el.querySelector('.chart .marker')).not.toBeNull();

    svg.dispatchEvent(new Event('pointerleave'));
    await fixture.whenStable();
    expect(el.querySelector('.chart .marker')).toBeNull();
  });

  it('closes the stream when you leave the page', async () => {
    const { fixture, source } = await render();
    fixture.destroy();
    expect(source.closed).toBe(true);
  });

  it('says the market is closed when the server has no Kafka', async () => {
    const fixture = TestBed.createComponent(Market);
    fixture.detectChanges();
    http.expectOne('/api/market').flush(null, { status: 404, statusText: 'Not Found' });
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.offline')?.textContent).toContain('closed');
    expect(FakeEventSource.last).toBeNull();
  });
});

describe('chart geometry', () => {
  it('pads the domain and never makes it zero-height', () => {
    expect(domain([10, 20], 0.1)).toEqual({ min: 9, max: 21 });
    expect(domain([5])).toEqual({ min: 4.95, max: 5.05 });
    expect(domain([])).toEqual({ min: 0, max: 1 });
  });

  it('maps values and indices to coordinates', () => {
    const d = { min: 0, max: 10 };
    expect(yFor(10, 100, d)).toBe(0);
    expect(yFor(0, 100, d)).toBe(100);
    expect(xFor(2, 3, 100)).toBe(100);
    expect(xFor(0, 1, 100)).toBe(50);
    expect(linePath([0, 10], 100, 100, d)).toBe('M0.0,100.0 L100.0,0.0');
  });

  it('finds the nearest point', () => {
    expect(nearestIndex(49, 3, 100)).toBe(1);
    expect(nearestIndex(-5, 3, 100)).toBe(0);
    expect(nearestIndex(500, 3, 100)).toBe(2);
    expect(nearestIndex(10, 1, 100)).toBe(0);
  });
});
