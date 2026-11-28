import { Component, computed, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { PostService } from '../post.service';

@Component({
  imports: [DatePipe, RouterLink],
  selector: 'app-blog-list',
  styleUrl: './blog.scss',
  template: `
    <section>
      <h2>Blog</h2>
      @let list = posts();
      @if (list === undefined) {
        <p class="muted">Loading…</p>
      } @else if (list === null) {
        <p class="error">Could not load posts.</p>
      } @else {
        <ul class="post-list">
          @for (p of list; track p.id) {
            <li>
              <a [routerLink]="['/blog', p.slug]">{{ p.title }}</a>
              <time>{{ p.publishedAt | date: 'd MMM y' }}</time>
              @if (p.summary) {
                <p>{{ p.summary }}</p>
              }
            </li>
          } @empty {
            <li class="muted">Nothing published yet.</li>
          }
        </ul>
      }
    </section>
  `,
})
export class BlogList {
  private readonly resource = inject(PostService).published();

  /** undefined while loading, null if it failed. */
  protected readonly posts = computed(() => (this.resource.error() ? null : this.resource.value()));
}
