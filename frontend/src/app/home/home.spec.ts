import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { PostSummary } from '../post.service';
import { Project } from '../project.service';
import { Home } from './home';

const post = (id: number): PostSummary => ({
  id,
  slug: `post-${id}`,
  title: `Post ${id}`,
  summary: id === 1 ? 'The first one' : null,
  publishedAt: '2026-11-20T10:00:00Z',
});

const project: Project = {
  name: 'dylanmcneil-web',
  description: 'This site',
  url: 'https://github.com/dylanmcneil/dylanmcneil-web',
  language: 'Java',
  stars: 2,
  pushedAt: '2026-11-25T10:00:00Z',
};

describe('Home', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Home],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function render() {
    const fixture = TestBed.createComponent(Home);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('shows the intro and loading states', () => {
    const { el } = render();
    expect(el.querySelector('.intro')?.textContent).toContain("Hi, I'm Dylan");
    expect(el.querySelector('.intro a[href="https://github.com/dylanmcneil"]')).not.toBeNull();
    expect(el.querySelector('.posts')?.textContent).toContain('Loading');
    expect(el.querySelector('.projects')?.textContent).toContain('Loading');
    http.expectOne('/api/projects').flush([]);
    http.expectOne('/api/posts').flush([]);
  });

  it('lists the three newest posts and the projects', async () => {
    const { fixture, el } = render();
    http.expectOne('/api/posts').flush([post(1), post(2), post(3), post(4)]);
    http
      .expectOne('/api/projects')
      .flush([
        project,
        { ...project, url: 'x', description: null, language: null, stars: 0, pushedAt: null },
      ]);
    await fixture.whenStable();

    const titles = Array.from(el.querySelectorAll('.posts li a')).map((a) => a.textContent);
    expect(titles).toEqual(['Post 1', 'Post 2', 'Post 3']);
    expect(el.querySelector('.posts li p')?.textContent).toBe('The first one');
    expect(el.querySelector('.posts a[href="/blog"]')).not.toBeNull();

    const cards = el.querySelectorAll('.cards li');
    expect(cards.length).toBe(2);
    expect(cards[0].querySelector('a.name')?.getAttribute('href')).toBe(project.url);
    expect(cards[0].textContent).toContain('Java');
    expect(cards[0].textContent).toContain('★ 2');
    expect(cards[1].querySelector('.meta')?.textContent?.trim()).toBe('');
  });

  it('says so when nothing is published and falls back to a GitHub link', async () => {
    const { fixture, el } = render();
    http.expectOne('/api/posts').flush([]);
    http.expectOne('/api/projects').flush([]);
    await fixture.whenStable();
    expect(el.querySelector('.posts')?.textContent).toContain('Nothing published yet');
    expect(el.querySelector('.posts a[href="/blog"]')).toBeNull();
    expect(el.querySelector('.projects a')?.getAttribute('href')).toBe(
      'https://github.com/dylanmcneil',
    );
  });

  it('copes with API failures', async () => {
    const { fixture, el } = render();
    http.expectOne('/api/posts').flush('boom', { status: 500, statusText: 'Server Error' });
    http.expectOne('/api/projects').flush('boom', { status: 500, statusText: 'Server Error' });
    await fixture.whenStable();
    expect(el.querySelector('.posts')?.textContent).toContain('Could not load posts');
    expect(el.querySelector('.projects')?.textContent).toContain('GitHub');
  });
});
