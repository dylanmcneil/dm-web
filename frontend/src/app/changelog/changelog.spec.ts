import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Release } from '../changelog.service';
import { Changelog } from './changelog';

const releases: Release[] = [
  {
    version: '1.2.0',
    publishedAt: '2026-11-26T00:46:44Z',
    changes: [
      { text: 'Home page and blog', pr: 10, updates: [] },
      {
        text: 'Update 2 frontend packages',
        pr: 11,
        updates: [
          { name: 'marked', from: '18.4.1', to: '18.4.2' },
          { name: 'eslint', from: '10.16.0', to: '10.17.0' },
        ],
      },
    ],
  },
  { version: '1.0.0', publishedAt: '2026-11-25T23:40:39Z', changes: [] },
];

describe('Changelog', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Changelog],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function render() {
    const fixture = TestBed.createComponent(Changelog);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('lists the releases from the API, newest first, with their changes', async () => {
    const { fixture, el } = render();
    expect(el.textContent).toContain('Loading');
    http.expectOne('/api/changelog').flush(releases);
    await fixture.whenStable();

    const items = el.querySelectorAll('.releases > li');
    expect(items.length).toBe(2);
    expect(items[0].id).toBe('v1.2.0');
    expect(items[0].querySelector('h3')?.textContent).toContain('v1.2.0');
    expect(items[0].querySelector('time')?.getAttribute('datetime')).toBe(releases[0].publishedAt);
    const changes = items[0].querySelectorAll('ul:not(.updates) > li');
    expect(changes.length).toBe(2);
    expect(changes[0].textContent.trim()).toBe('Home page and blog');
    expect(changes[0].querySelector('.updates')).toBeNull();
    expect(changes[1].textContent).toContain('Update 2 frontend packages');
    const updates = Array.from(changes[1].querySelectorAll('.updates li')).map(
      (li) => li.textContent,
    );
    expect(updates).toEqual(['marked 18.4.1 → 18.4.2', 'eslint 10.16.0 → 10.17.0']);
    expect(items[1].querySelector('ul')).toBeNull();
  });

  it('says so when there are no releases', async () => {
    const { fixture, el } = render();
    http.expectOne('/api/changelog').flush([]);
    await fixture.whenStable();
    expect(el.querySelector('.releases')?.textContent).toContain('No releases yet');
  });

  it('copes with an API failure', async () => {
    const { fixture, el } = render();
    http.expectOne('/api/changelog').flush('boom', { status: 500, statusText: 'Server Error' });
    await fixture.whenStable();
    expect(el.querySelector('.error')?.textContent).toContain('Could not load the changelog');
  });
});
