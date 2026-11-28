import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AuthService } from '../auth.service';
import { Message, PAGE_SIZE } from '../message.service';
import { Guestbook } from './guestbook';

const hello: Message = { id: 1, author: 'Dylan', body: 'Hello', createdAt: '2026-11-24T12:00:00Z' };
const spam: Message = {
  id: 2,
  author: 'Spammer',
  body: 'Buy now',
  createdAt: '2026-11-24T13:00:00Z',
};

describe('Guestbook', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Guestbook],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function render(initial: Message[] = [], { admin = false } = {}) {
    if (admin) {
      TestBed.inject(AuthService).refresh().subscribe();
      http.expectOne('/api/auth/me').flush({ authenticated: true, username: 'admin', admin: true });
    }
    const fixture = TestBed.createComponent(Guestbook);
    fixture.detectChanges();
    http.expectOne('/api/messages').flush(initial);
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    return { fixture, el };
  }

  async function fillAndSubmit(fixture: ComponentFixture<Guestbook>, author: string, body: string) {
    const el = fixture.nativeElement as HTMLElement;
    const authorInput = el.querySelector<HTMLInputElement>('input[name="guestbook.author"]')!;
    const bodyInput = el.querySelector<HTMLTextAreaElement>('textarea[name="guestbook.body"]')!;
    authorInput.value = author;
    authorInput.dispatchEvent(new Event('input'));
    bodyInput.value = body;
    bodyInput.dispatchEvent(new Event('input'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
  }

  const authors = (el: HTMLElement) =>
    Array.from(el.querySelectorAll('.messages li strong')).map((s) => s.textContent);

  describe('for visitors', () => {
    it('shows an empty state when there are no messages', async () => {
      const { el } = await render();
      expect(el.querySelector('.messages .empty')?.textContent).toContain('No messages yet');
    });

    it('lists messages from the API', async () => {
      const { el } = await render([hello, spam]);
      expect(authors(el)).toEqual(['Dylan', 'Spammer']);
    });

    it('shows an error when messages cannot be loaded', async () => {
      const fixture = TestBed.createComponent(Guestbook);
      fixture.detectChanges();
      http.expectOne('/api/messages').flush('boom', { status: 500, statusText: 'Server Error' });
      await fixture.whenStable();
      const el = fixture.nativeElement as HTMLElement;
      expect(el.querySelector('.error')?.textContent).toContain('Could not load messages.');
    });

    it('posts a message, prepends it and clears the body', async () => {
      const { fixture, el } = await render([hello]);
      await fillAndSubmit(fixture, 'Ada', 'Hi there');

      const req = http.expectOne('/api/messages');
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({ author: 'Ada', body: 'Hi there', website: '' });
      req.flush({ id: 3, author: 'Ada', body: 'Hi there', createdAt: '2026-11-25T12:00:00Z' });
      await fixture.whenStable();
      fixture.detectChanges();

      expect(authors(el)).toEqual(['Ada', 'Dylan']);
      expect(el.querySelector<HTMLTextAreaElement>('textarea[name="guestbook.body"]')!.value).toBe(
        '',
      );
      expect(el.querySelector('.error')).toBeNull();
    });

    it('does not post when author or body is blank', async () => {
      const { fixture } = await render();
      await fillAndSubmit(fixture, '   ', 'Hi');
      await fillAndSubmit(fixture, 'Ada', '   ');
      http.expectNone({ method: 'POST', url: '/api/messages' });
    });

    it('shows an error when posting fails', async () => {
      const { fixture, el } = await render();
      await fillAndSubmit(fixture, 'Ada', 'Hi');
      http.expectOne('/api/messages').flush('nope', { status: 400, statusText: 'Bad Request' });
      await fixture.whenStable();
      fixture.detectChanges();
      expect(el.querySelector('.error')?.textContent).toContain('Could not post message.');
    });

    it('hides delete buttons', async () => {
      const { el } = await render([hello, spam]);
      expect(el.querySelector('button.delete')).toBeNull();
    });
  });

  describe('for the admin', () => {
    it('deletes a message', async () => {
      const { fixture, el } = await render([hello, spam], { admin: true });
      const buttons = el.querySelectorAll<HTMLButtonElement>('button.delete');
      expect(buttons.length).toBe(2);

      buttons[1].click();
      const req = http.expectOne('/api/messages/2');
      expect(req.request.method).toBe('DELETE');
      req.flush(null, { status: 204, statusText: 'No Content' });
      await fixture.whenStable();

      expect(authors(el)).toEqual(['Dylan']);
    });

    it('asks to log in again when the session has expired', async () => {
      const { fixture, el } = await render([hello, spam], { admin: true });

      el.querySelector<HTMLButtonElement>('button.delete')!.click();
      http.expectOne('/api/messages/1').flush(null, { status: 401, statusText: 'Unauthorized' });
      http.expectOne('/api/auth/me').flush({ authenticated: false, username: null, admin: false });
      await fixture.whenStable();

      expect(el.querySelector('.error')?.textContent).toContain('log in again');
      expect(el.querySelector('button.delete')).toBeNull();
      expect(authors(el)).toEqual(['Dylan', 'Spammer']);
    });

    it('keeps the message and reports other delete failures', async () => {
      const { fixture, el } = await render([hello], { admin: true });

      el.querySelector<HTMLButtonElement>('button.delete')!.click();
      http.expectOne('/api/messages/1').flush('boom', { status: 500, statusText: 'Server Error' });
      await fixture.whenStable();

      expect(el.querySelector('.error')?.textContent).toContain('Could not delete message.');
      expect(authors(el)).toEqual(['Dylan']);
    });
  });

  describe('paging and spam protection', () => {
    const page = (start: number, count: number): Message[] =>
      Array.from({ length: count }, (_, i) => ({
        id: start - i,
        author: `Guest ${start - i}`,
        body: 'hi',
        createdAt: '2026-11-24T12:00:00Z',
      }));

    it('loads older messages until a short page comes back', async () => {
      const { fixture, el } = await render(page(100, PAGE_SIZE));
      const more = () => el.querySelector<HTMLButtonElement>('button.more');
      expect(more()).not.toBeNull();

      more()!.click();
      const req = http.expectOne(
        (r) => r.url === '/api/messages' && r.params.get('before') === '81',
      );
      req.flush(page(80, 3));
      await fixture.whenStable();

      expect(el.querySelectorAll('.messages li').length).toBe(PAGE_SIZE + 3);
      expect(more()).toBeNull();
    });

    it('reports a failed "load more" and keeps what it has', async () => {
      const { fixture, el } = await render(page(100, PAGE_SIZE));
      el.querySelector<HTMLButtonElement>('button.more')!.click();
      http
        .expectOne((r) => r.params.has('before'))
        .flush('boom', { status: 500, statusText: 'Server Error' });
      await fixture.whenStable();
      expect(el.querySelector('.error')?.textContent).toContain('Could not load more');
      expect(el.querySelectorAll('.messages li').length).toBe(PAGE_SIZE);
    });

    it('hides "load more" when the first page is short', async () => {
      const { el } = await render([hello]);
      expect(el.querySelector('button.more')).toBeNull();
    });

    it('explains the post limit', async () => {
      const { fixture, el } = await render();
      await fillAndSubmit(fixture, 'Ada', 'Hi');
      http.expectOne('/api/messages').flush(null, { status: 429, statusText: 'Too Many Requests' });
      await fixture.whenStable();
      fixture.detectChanges();
      expect(el.querySelector('.error')?.textContent).toContain('wait a few minutes');
    });

    it('sends the honeypot field and disables Post while sending', async () => {
      const { fixture, el } = await render();
      const hp = el.querySelector<HTMLInputElement>('input[name="guestbook.website"]')!;
      hp.value = 'http://spam.example';
      hp.dispatchEvent(new Event('input'));
      await fillAndSubmit(fixture, 'Bot', 'Spam');
      await fixture.whenStable();
      expect(el.querySelector<HTMLButtonElement>('button[type=submit]')!.disabled).toBe(true);

      const req = http.expectOne('/api/messages');
      expect(req.request.body.website).toBe('http://spam.example');
      req.flush({ id: null, author: 'Bot', body: 'Spam', createdAt: '2026-11-25T12:00:00Z' });
    });

    it('counts characters', async () => {
      const { fixture, el } = await render();
      const body = el.querySelector<HTMLTextAreaElement>('textarea[name="guestbook.body"]')!;
      body.value = 'x'.repeat(460);
      body.dispatchEvent(new Event('input'));
      await fixture.whenStable();
      fixture.detectChanges();
      // Signal Forms puts the schema's maxLength() on the elements, so browsers stop typing there
      expect(body.maxLength).toBe(500);
      expect(el.querySelector<HTMLInputElement>('input[name="guestbook.author"]')!.maxLength).toBe(
        80,
      );
      const count = el.querySelector('.count')!;
      expect(count.textContent).toContain('460/500');
      expect(count.classList).toContain('near');
    });
  });
});
