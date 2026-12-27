import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { AdminLogin } from '../admin.service';
import { Message } from '../message.service';
import { Post } from '../post.service';
import { Dashboard, LOGINS_PAGE } from './dashboard';

const stats = { messages: 12, messagesLastWeek: 3, postsPublished: 2, postsDraft: 1 };
const msg = (id: number, author = 'Guest'): Message => ({
  id,
  author,
  body: `hello ${id}`,
  createdAt: '2026-11-24T12:00:00Z',
});
const post: Post = {
  id: 9,
  slug: 'a-post',
  title: 'A post',
  summary: null,
  body: 'Body',
  published: false,
  publishedAt: null,
  updatedAt: '2026-11-24T12:00:00Z',
};

const login: AdminLogin = {
  id: 4,
  at: '2026-12-26T09:00:00Z',
  username: 'admin',
  ip: '203.0.113.7',
  country: 'GB',
  userAgent: 'Firefox',
};

describe('Dashboard', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Dashboard],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    vi.restoreAllMocks();
  });

  async function render(
    messages: Message[] = [msg(1), msg(2, 'Spammer')],
    healthOk = true,
    logins = [login],
  ) {
    const fixture = TestBed.createComponent(Dashboard);
    fixture.detectChanges();
    http.expectOne('/api/admin/stats').flush(stats);
    if (healthOk) {
      http.expectOne('/actuator/health').flush({ status: 'UP' });
    } else {
      http.expectOne('/actuator/health').flush(null, { status: 503, statusText: 'Down' });
    }
    http.expectOne('/api/admin/posts').flush([post]);
    http.expectOne('/api/admin/logins').flush(logins);
    http.expectOne((r) => r.url === '/api/admin/messages').flush(messages);
    await fixture.whenStable();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  const values = (el: HTMLElement) =>
    Array.from(el.querySelectorAll('.stat .value')).map((v) => v.textContent?.trim());

  it('shows stats, health, posts and messages', async () => {
    const { el } = await render();
    expect(values(el)).toEqual(['12', '3', '2', '1', 'UP']);
    expect(el.querySelector('.health')?.classList).toContain('up');
    expect(el.querySelector('tbody td a')?.getAttribute('href')).toBe('/admin/posts/9');
    expect(el.querySelector('.badge')?.textContent).toContain('Draft');
    expect(el.querySelectorAll('.message-list li').length).toBe(2);
  });

  it('lists the latest admin logins', async () => {
    const { el } = await render([], true, [login, { ...login, id: 3, country: null }]);
    const rows = el.querySelectorAll('.logins tbody tr');
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('203.0.113.7');
    expect(rows[0].textContent).toContain('United Kingdom');
    expect(rows[0].textContent).toContain('Firefox');
    expect(rows[1].textContent).toContain('–');
  });

  it('loads older logins', async () => {
    const page = Array.from({ length: LOGINS_PAGE }, (_, i) => ({ ...login, id: 50 - i }));
    const { fixture, el } = await render([], true, page);
    const rows = () => el.querySelectorAll('.logins tbody tr').length;
    const loginsCall = () => http.expectOne((r) => r.url === '/api/admin/logins');
    el.querySelector<HTMLButtonElement>('.more')!.click();
    loginsCall().flush(null, { status: 500, statusText: 'x' });
    await fixture.whenStable();
    expect(rows()).toBe(LOGINS_PAGE);
    expect(el.querySelector('.error')?.textContent).toContain('Could not load logins');

    el.querySelector<HTMLButtonElement>('.more')!.click();
    const req = loginsCall();
    expect(req.request.params.get('before')).toBe('31');
    req.flush([{ ...login, id: 1 }]);
    await fixture.whenStable();
    expect(rows()).toBe(LOGINS_PAGE + 1);
    expect(el.querySelector('.error')).toBeNull();
    expect(el.querySelector('.more')).toBeNull();
  });

  it('says when no login has been recorded', async () => {
    const { el } = await render([], true, []);
    expect(el.querySelector('.logins')?.textContent).toContain('None recorded yet');
  });

  it('shows DOWN when health fails', async () => {
    const { el } = await render([], false);
    expect(values(el).at(-1)).toBe('DOWN');
    expect(el.querySelector('.message-list')?.textContent).toContain('No messages match');
  });

  it('searches messages', async () => {
    const { fixture, el } = await render();
    const input = el.querySelector<HTMLInputElement>('input[name="search.q"]')!;
    input.value = ' spam ';
    input.dispatchEvent(new Event('input'));
    el.querySelector<HTMLFormElement>('form.search')!.dispatchEvent(new Event('submit'));
    const req = http.expectOne((r) => r.url === '/api/admin/messages');
    expect(req.request.params.get('q')).toBe('spam');
    req.flush([msg(2, 'Spammer')]);
    await fixture.whenStable();
    expect(el.querySelectorAll('.message-list li').length).toBe(1);
  });

  it('bulk deletes the selected messages after confirming', async () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(true);
    const { fixture, el } = await render();
    const deleteButton = el.querySelector<HTMLButtonElement>('.bulk button')!;
    expect(deleteButton.disabled).toBe(true);

    const boxes = el.querySelectorAll<HTMLInputElement>('.message-list input[type=checkbox]');
    boxes[1].click();
    await fixture.whenStable();
    expect(deleteButton.textContent).toContain('(1)');

    deleteButton.click();
    expect(confirm).toHaveBeenCalledWith('Delete 1 message?');
    const req = http.expectOne('/api/admin/messages/delete');
    expect(req.request.body).toEqual({ ids: [2] });
    req.flush({ deleted: 1 });
    http.expectOne('/api/admin/stats').flush({ ...stats, messages: 11 });
    await fixture.whenStable();

    expect(el.querySelectorAll('.message-list li').length).toBe(1);
    expect(el.querySelector('.notice')?.textContent).toContain('Deleted 1 message.');
    expect(values(el)[0]).toBe('11');
  });

  it('selects all, unselects all, and does nothing if not confirmed', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(false);
    const { fixture, el } = await render();
    const all = el.querySelector<HTMLInputElement>('.bulk input[type=checkbox]')!;
    all.click();
    await fixture.whenStable();
    expect(el.querySelector('.bulk button')?.textContent).toContain('(2)');

    el.querySelector<HTMLButtonElement>('.bulk button')!.click();
    http.expectNone('/api/admin/messages/delete');

    all.click();
    await fixture.whenStable();
    expect(el.querySelector('.bulk button')?.textContent).toContain('(0)');

    // Toggling one on and off again
    const box = el.querySelector<HTMLInputElement>('.message-list input[type=checkbox]')!;
    box.click();
    box.click();
    await fixture.whenStable();
    expect(el.querySelector('.bulk button')?.textContent).toContain('(0)');
  });

  it('reports a failed bulk delete', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    const { fixture, el } = await render();
    el.querySelector<HTMLInputElement>('.bulk input[type=checkbox]')!.click();
    await fixture.whenStable();
    el.querySelector<HTMLButtonElement>('.bulk button')!.click();
    http.expectOne('/api/admin/messages/delete').flush(null, { status: 500, statusText: 'x' });
    await fixture.whenStable();
    expect(el.querySelector('.error')?.textContent).toContain('Could not delete messages');
  });

  it('deletes a post after confirming', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    const { fixture, el } = await render();
    el.querySelector<HTMLButtonElement>('.row-actions button')!.click();
    const req = http.expectOne('/api/admin/posts/9');
    expect(req.request.method).toBe('DELETE');
    req.flush(null, { status: 204, statusText: 'No Content' });
    http.expectOne('/api/admin/stats').flush(stats);
    await fixture.whenStable();
    expect(el.querySelector('tbody')?.textContent).toContain('No posts yet');
    expect(el.querySelector('.notice')?.textContent).toContain('Deleted "A post".');
  });

  it('keeps the post if deleting fails or is cancelled', async () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    const { fixture, el } = await render();
    const button = el.querySelector<HTMLButtonElement>('.row-actions button')!;
    button.click();
    http.expectNone('/api/admin/posts/9');

    confirm.mockReturnValue(true);
    button.click();
    http.expectOne('/api/admin/posts/9').flush(null, { status: 500, statusText: 'x' });
    await fixture.whenStable();
    expect(el.querySelector('.error')?.textContent).toContain('Could not delete the post');
    expect(el.querySelectorAll('tbody .row-actions').length).toBe(1);
  });

  it('reports load failures', async () => {
    const fixture = TestBed.createComponent(Dashboard);
    fixture.detectChanges();
    const fail = { status: 500, statusText: 'x' };
    http.expectOne('/api/admin/stats').flush(null, fail);
    http.expectOne('/actuator/health').flush({ status: 'UP' });
    http.expectOne('/api/admin/posts').flush(null, fail);
    http.expectOne('/api/admin/logins').flush(null, fail);
    http.expectOne((r) => r.url === '/api/admin/messages').flush(null, fail);
    await fixture.whenStable();
    expect(fixture.nativeElement.querySelector('.error')?.textContent).toContain('Could not');
    expect(fixture.nativeElement.textContent).toContain('Could not load logins');
    expect(fixture.nativeElement.textContent).not.toContain('None recorded yet');
  });
});
