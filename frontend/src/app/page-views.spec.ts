import { TestBed } from '@angular/core/testing';
import { Component } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { PageViews } from './page-views';
import { VisitPreference } from './visit-preference';

@Component({ template: '' })
class Page {}

describe('PageViews', () => {
  let http: HttpTestingController;
  let router: Router;
  let optedOut = false;

  beforeEach(() => {
    optedOut = false;
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([
          { path: '', component: Page },
          { path: 'blog', component: Page },
          { path: 'old', redirectTo: 'guestbook' },
          { path: 'guestbook', component: Page },
        ]),
        { provide: VisitPreference, useValue: { optedOut: () => optedOut } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    TestBed.inject(PageViews).start();
  });

  afterEach(() => http.verify());

  it('reports each page change after the first, where redirects led', async () => {
    await router.navigateByUrl('/');
    http.expectNone('/api/views');

    await router.navigateByUrl('/blog?tag=java');
    const blog = http.expectOne('/api/views');
    expect(blog.request.method).toBe('POST');
    expect(blog.request.body).toEqual({ path: '/blog?tag=java' });
    blog.flush(null, { status: 204, statusText: 'No Content' });

    // A failed report is ignored
    await router.navigateByUrl('/old');
    const guestbook = http.expectOne('/api/views');
    expect(guestbook.request.body).toEqual({ path: '/guestbook' });
    guestbook.flush(null, { status: 403, statusText: 'Forbidden' });
  });

  it('sends nothing while the visitor has opted out', async () => {
    await router.navigateByUrl('/');
    optedOut = true;
    await router.navigateByUrl('/blog');
    http.expectNone('/api/views');

    optedOut = false;
    await router.navigateByUrl('/guestbook');
    http.expectOne('/api/views').flush(null);
  });
});
