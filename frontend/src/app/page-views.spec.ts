import { TestBed } from '@angular/core/testing';
import { Component } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { PageViews } from './page-views';

@Component({ template: '' })
class Page {}

describe('PageViews', () => {
  let http: HttpTestingController;
  let router: Router;

  beforeEach(() => {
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
});
