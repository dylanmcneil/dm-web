import { Component, computed, effect, inject, input, OnDestroy } from '@angular/core';
import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Meta, Title } from '@angular/platform-browser';
import { RouterLink } from '@angular/router';
import { AuthService } from '../auth.service';
import { Post, PostService } from '../post.service';
import { renderMarkdown } from './markdown';

/** The site-wide description in index.html, restored when leaving a post. */
const DEFAULT_DESCRIPTION =
  "Dylan McNeil: projects, notes on what I'm working on, and a guestbook.";

type State = { status: 'loading' } | { status: 'missing' | 'error' } | { status: 'ok'; post: Post };

@Component({
  imports: [DatePipe, RouterLink],
  selector: 'app-blog-post',
  styleUrl: './blog.scss',
  template: `
    @let s = state();
    @if (s.status === 'ok') {
      <article>
        <h2>{{ s.post.title }}</h2>
        <p class="byline">
          @if (s.post.published) {
            <time>{{ s.post.publishedAt | date: 'd MMMM y' }}</time>
          } @else {
            <span class="draft">Draft: only you can see this</span>
          }
          @if (auth.isAdmin()) {
            <a [routerLink]="['/admin/posts', s.post.id]">Edit</a>
          }
        </p>
        <div class="prose" [innerHTML]="html()"></div>
      </article>
      <p><a routerLink="/blog">← All posts</a></p>
    } @else if (s.status === 'missing') {
      <p>That post doesn't exist. <a routerLink="/blog">See all posts</a></p>
    } @else if (s.status === 'error') {
      <p class="error">Could not load this post.</p>
    } @else {
      <p class="muted">Loading…</p>
    }
  `,
})
export class BlogPost implements OnDestroy {
  private readonly posts = inject(PostService);
  private readonly title = inject(Title);
  private readonly meta = inject(Meta);
  protected readonly auth = inject(AuthService);

  /** From the route (:slug), via withComponentInputBinding. */
  readonly slug = input.required<string>();

  private readonly post = this.posts.bySlug(this.slug);

  protected readonly state = computed((): State => {
    const error = this.post.error();
    if (error) {
      return {
        status: error instanceof HttpErrorResponse && error.status === 404 ? 'missing' : 'error',
      };
    }
    const post = this.post.value();
    return post ? { status: 'ok', post } : { status: 'loading' };
  });

  protected readonly html = computed(() => {
    const s = this.state();
    return s.status === 'ok' ? renderMarkdown(s.post.body) : '';
  });

  constructor() {
    effect(() => {
      const s = this.state();
      if (s.status === 'ok') {
        this.title.setTitle(`${s.post.title} · Dylan McNeil`);
        this.setDescription(s.post.summary ?? DEFAULT_DESCRIPTION);
      }
    });
  }

  ngOnDestroy(): void {
    this.setDescription(DEFAULT_DESCRIPTION);
  }

  /** What search results and link previews show under the title. */
  private setDescription(content: string): void {
    this.meta.updateTag({ name: 'description', content });
  }
}
