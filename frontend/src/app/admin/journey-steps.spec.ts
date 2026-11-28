import { AccessRequest } from '../admin.service';
import { duration, host, isPage, toSteps } from './journey-steps';

const at = (seconds: number) => new Date(Date.UTC(2026, 10, 27, 10, 0, seconds)).toISOString();
const request = (id: number, seconds: number, method: string, path: string): AccessRequest => ({
  id,
  at: at(seconds),
  requestId: `req-${id}`,
  method,
  path,
  status: 200,
  durationMs: 5,
  ip: '198.51.100.1',
  country: null,
  referer: null,
  userAgent: null,
  username: null,
  visit: 'v',
});

describe('journey steps', () => {
  it('tells pages from API calls', () => {
    expect(isPage(request(1, 0, 'GET', '/blog'))).toBe(true);
    expect(isPage(request(1, 0, 'VIEW', '/guestbook'))).toBe(true);
    expect(isPage(request(1, 0, 'GET', '/api/posts'))).toBe(false);
    expect(isPage(request(1, 0, 'POST', '/api/messages'))).toBe(false);
  });

  it('times each page until the next one', () => {
    const steps = toSteps([
      request(1, 0, 'GET', '/'),
      request(2, 1, 'GET', '/api/projects'),
      request(3, 40, 'VIEW', '/blog'),
      request(4, 41, 'GET', '/api/posts'),
      request(5, 100, 'VIEW', '/guestbook'),
      request(6, 130, 'POST', '/api/messages'),
    ]);
    expect(steps.map((s) => [s.page, s.offset, s.stay])).toEqual([
      [true, 0, 40_000],
      [false, 1_000, null],
      [true, 40_000, 60_000],
      [false, 41_000, null],
      [true, 100_000, null],
      [false, 130_000, null],
    ]);
    expect(toSteps([])).toEqual([]);
  });

  it('formats durations', () => {
    expect(duration(400)).toBe('0 s');
    expect(duration(45_000)).toBe('45 s');
    expect(duration(185_000)).toBe('3 min 5 s');
    expect(duration(120_000)).toBe('2 min');
    expect(duration(80 * 60_000)).toBe('1 h 20 min');
    expect(duration(120 * 60_000)).toBe('2 h');
  });

  it('shows the host of a referer', () => {
    expect(host('https://news.example/item?id=1')).toBe('news.example');
    expect(host('not a url')).toBe('not a url');
  });
});
