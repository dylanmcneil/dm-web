import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Meta, Title } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { AuthService } from '../auth.service';
import { Post } from '../post.service';
import { BlogList } from './blog-list';
import { BlogPost } from './blog-post';
import { renderMarkdown } from './markdown';

const post: Post = {
  id: 5,
  slug: 'hello-world',
  title: 'Hello world',
  summary: 'First post',
  body: '# Heading\n\nSome **bold** text.\n\n<script>alert(1)</script>',
  published: true,
  publishedAt: '2026-11-20T10:00:00Z',
  updatedAt: '2026-11-21T10:00:00Z',
};

describe('Blog', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [BlogList, BlogPost],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  describe('list', () => {
    it('lists published posts', async () => {
      const fixture = TestBed.createComponent(BlogList);
      fixture.detectChanges();
      const el: HTMLElement = fixture.nativeElement;
      expect(el.textContent).toContain('Loading');

      http.expectOne('/api/posts').flush([post, { ...post, id: 6, slug: 'two', summary: null }]);
      await fixture.whenStable();

      const links = el.querySelectorAll<HTMLAnchorElement>('.post-list a');
      expect(links.length).toBe(2);
      expect(links[0].getAttribute('href')).toBe('/blog/hello-world');
      expect(el.querySelectorAll('.post-list p').length).toBe(1);
    });

    it('shows empty and error states', async () => {
      const empty = TestBed.createComponent(BlogList);
      empty.detectChanges();
      http.expectOne('/api/posts').flush([]);
      await empty.whenStable();
      expect(empty.nativeElement.textContent).toContain('Nothing published yet');

      const failed = TestBed.createComponent(BlogList);
      failed.detectChanges();
      http.expectOne('/api/posts').flush('x', { status: 500, statusText: 'Server Error' });
      await failed.whenStable();
      expect(failed.nativeElement.querySelector('.error')?.textContent).toContain(
        'Could not load posts',
      );
    });
  });

  describe('post', () => {
    async function render(slug: string, admin = false) {
      if (admin) {
        TestBed.inject(AuthService).refresh().subscribe();
        http
          .expectOne('/api/auth/me')
          .flush({ authenticated: true, username: 'admin', admin: true });
      }
      const fixture = TestBed.createComponent(BlogPost);
      fixture.componentRef.setInput('slug', slug);
      fixture.detectChanges();
      return { fixture, el: fixture.nativeElement as HTMLElement };
    }

    it('renders Markdown, sets the title and strips scripts', async () => {
      const { fixture, el } = await render('hello-world');
      expect(el.textContent).toContain('Loading');
      http.expectOne('/api/posts/hello-world').flush(post);
      await fixture.whenStable();

      expect(el.querySelector('article h2')?.textContent).toBe('Hello world');
      expect(el.querySelector('.prose h1')?.textContent).toBe('Heading');
      expect(el.querySelector('.prose strong')?.textContent).toBe('bold');
      expect(el.querySelector('.prose script')).toBeNull();
      expect(el.querySelector('.byline time')).not.toBeNull();
      expect(el.querySelector('.byline a')).toBeNull();
      expect(TestBed.inject(Title).getTitle()).toBe('Hello world · Dylan McNeil');
    });

    it('describes the post for search results, and restores the site description after', async () => {
      const meta = TestBed.inject(Meta);
      const { fixture } = await render('hello-world');
      http.expectOne('/api/posts/hello-world').flush(post);
      await fixture.whenStable();
      expect(meta.getTag('name="description"')?.content).toBe('First post');

      fixture.destroy();
      expect(meta.getTag('name="description"')?.content).toContain('projects, notes');
    });

    it('falls back to the site description for a post without a summary', async () => {
      const { fixture } = await render('hello-world');
      http.expectOne('/api/posts/hello-world').flush({ ...post, summary: null });
      await fixture.whenStable();
      expect(TestBed.inject(Meta).getTag('name="description"')?.content).toContain(
        'projects, notes',
      );
    });

    it('marks drafts and offers the admin an edit link', async () => {
      const { fixture, el } = await render('hello-world', true);
      http
        .expectOne('/api/posts/hello-world')
        .flush({ ...post, published: false, publishedAt: null });
      await fixture.whenStable();
      expect(el.querySelector('.draft')?.textContent).toContain('Draft');
      expect(el.querySelector('.byline a')?.getAttribute('href')).toBe('/admin/posts/5');
    });

    it('says when a post does not exist', async () => {
      const { fixture, el } = await render('nope');
      http.expectOne('/api/posts/nope').flush(null, { status: 404, statusText: 'Not Found' });
      await fixture.whenStable();
      expect(el.textContent).toContain("That post doesn't exist");
    });

    it('reports other errors', async () => {
      const { fixture, el } = await render('broken');
      http.expectOne('/api/posts/broken').flush(null, { status: 500, statusText: 'Server Error' });
      await fixture.whenStable();
      expect(el.querySelector('.error')?.textContent).toContain('Could not load this post');
    });
  });

  it('renders GitHub-flavoured Markdown', () => {
    expect(renderMarkdown('- [x] done\n\n~~old~~')).toContain('<del>old</del>');
  });
});
