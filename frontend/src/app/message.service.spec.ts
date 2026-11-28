import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Message, MessageService } from './message.service';

describe('MessageService', () => {
  let service: MessageService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(MessageService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lists messages', () => {
    const messages: Message[] = [
      { id: 1, author: 'A', body: 'B', createdAt: '2026-11-25T00:00:00Z' },
    ];
    let result: Message[] | undefined;
    service.list().subscribe((m) => (result = m));
    const req = http.expectOne('/api/messages');
    expect(req.request.method).toBe('GET');
    req.flush(messages);
    expect(result).toEqual(messages);
  });

  it('creates a message', () => {
    let result: Message | undefined;
    service.create('A', 'B').subscribe((m) => (result = m));
    const req = http.expectOne('/api/messages');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ author: 'A', body: 'B', website: '' });
    req.flush({ id: 7, author: 'A', body: 'B', createdAt: '2026-11-25T00:00:00Z' });
    expect(result?.id).toBe(7);
  });

  it('asks for the page before a message id', () => {
    service.list(41).subscribe();
    const req = http.expectOne((r) => r.url === '/api/messages');
    expect(req.request.params.get('before')).toBe('41');
    req.flush([]);
  });
});
