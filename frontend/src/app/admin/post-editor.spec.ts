import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Location } from '@angular/common';
import { provideRouter } from '@angular/router';
import { Post } from '../post.service';
import { PostEditor } from './post-editor';

const saved: Post = {
  id: 4,
  slug: 'my-post',
  title: 'My post',
  summary: 'Short',
  body: '## Hello',
  published: false,
  publishedAt: null,
  updatedAt: '2026-11-24T12:00:00Z',
};

describe('PostEditor', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PostEditor],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function render(id?: string) {
    const fixture = TestBed.createComponent(PostEditor);
    if (id) fixture.componentRef.setInput('id', id);
    fixture.detectChanges();
    await fixture.whenStable();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  function type(el: HTMLElement, selector: string, value: string) {
    const input = el.querySelector<HTMLInputElement | HTMLTextAreaElement>(selector)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  it('creates a post, previews the Markdown and moves to its edit URL', async () => {
    const replaceState = vi.spyOn(TestBed.inject(Location), 'replaceState');
    const { fixture, el } = await render();
    expect(el.querySelector('h2')?.textContent).toBe('New post');

    type(el, 'input[name="post.title"]', 'My post');
    type(el, 'textarea[name="post.body"]', '## Hello');
    el.querySelector<HTMLInputElement>('input[name="post.published"]')!.click();
    await fixture.whenStable();
    expect(el.querySelector('.preview h2')?.textContent).toBe('Hello');

    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/admin/posts');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      title: 'My post',
      summary: '',
      body: '## Hello',
      published: true,
    });
    req.flush({ ...saved, published: true, publishedAt: '2026-11-24T12:00:00Z' });
    await fixture.whenStable();

    expect(replaceState).toHaveBeenCalledWith('/admin/posts/4');
    expect(el.querySelector('.notice')?.textContent).toContain('Saved and published');
    expect(el.querySelector('.actions a')?.textContent).toContain('View post');
  });

  it('loads and updates an existing post', async () => {
    const { fixture, el } = await render('4');
    expect(el.textContent).toContain('Loading');
    http.expectOne('/api/admin/posts/4').flush(saved);
    await fixture.whenStable();

    expect(el.querySelector('h2')?.textContent).toBe('Edit post');
    expect(el.querySelector<HTMLInputElement>('input[name="post.title"]')!.value).toBe('My post');
    expect(el.querySelector('.actions a')?.textContent).toContain('Preview draft');

    type(el, 'input[name="post.summary"]', 'Shorter');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/admin/posts/4');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body.summary).toBe('Shorter');
    req.flush({ ...saved, summary: 'Shorter' });
    await fixture.whenStable();
    expect(el.querySelector('.notice')?.textContent).toContain('Saved as a draft');
  });

  it('does not save without a title and body', async () => {
    const { el } = await render();
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectNone('/api/admin/posts');
  });

  it('reports load and save failures', async () => {
    const { fixture, el } = await render('4');
    http.expectOne('/api/admin/posts/4').flush(null, { status: 404, statusText: 'Not Found' });
    await fixture.whenStable();
    expect(el.querySelector('.error')?.textContent).toContain('Could not load the post');

    type(el, 'input[name="post.title"]', 'T');
    type(el, 'textarea[name="post.body"]', 'B');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectOne('/api/admin/posts').flush(null, { status: 400, statusText: 'Bad Request' });
    await fixture.whenStable();
    expect(el.querySelector('.error')?.textContent).toContain('Could not save');
  });
});
