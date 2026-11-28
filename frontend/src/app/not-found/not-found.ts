import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';

/** Any URL the app has no route for. */
@Component({
  imports: [RouterLink],
  selector: 'app-not-found',
  template: `
    <h2>Page not found</h2>
    <p>There's nothing at this address. It may have moved, or the link may be mistyped.</p>
    <p><a routerLink="/">Go to the home page</a> or <a routerLink="/blog">read the blog</a>.</p>
  `,
})
export class NotFound {}
