import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { Location } from '@angular/common';
import { FormField, FormRoot, form, maxLength } from '@angular/forms/signals';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { renderMarkdown } from '../blog/markdown';
import { Post, PostDraft, PostService } from '../post.service';
import { notBlank } from '../validators';

@Component({
  imports: [FormField, FormRoot, RouterLink],
  selector: 'app-post-editor',
  styleUrl: './post-editor.scss',
  templateUrl: './post-editor.html',
})
export class PostEditor implements OnInit {
  private readonly posts = inject(PostService);
  private readonly location = inject(Location);

  /** From the route: a post id, or undefined on /admin/posts/new. */
  readonly id = input<string>();

  protected readonly saved = signal<Post | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly loading = signal(false);

  private readonly draft = signal<PostDraft>({
    title: '',
    summary: '',
    body: '',
    published: false,
  });
  protected readonly postForm = form(
    this.draft,
    (p) => {
      notBlank(p.title);
      maxLength(p.title, 200);
      maxLength(p.summary, 300);
      notBlank(p.body);
      maxLength(p.body, 50_000);
    },
    {
      // Fields are named post.title, post.summary, post.body and post.published
      name: 'post',
      submission: { action: () => this.save() },
    },
  );
  protected readonly preview = computed(() => renderMarkdown(this.draft().body));

  ngOnInit(): void {
    const id = Number(this.id());
    if (!id) return;
    this.loading.set(true);
    this.posts.getById(id).subscribe({
      next: (post) => {
        this.fill(post);
        this.loading.set(false);
      },
      error: () => {
        this.loading.set(false);
        this.error.set('Could not load the post.');
      },
    });
  }

  private fill(post: Post): void {
    this.saved.set(post);
    this.draft.set({
      title: post.title,
      summary: post.summary ?? '',
      body: post.body,
      published: post.published,
    });
  }

  /** Runs only when the form is valid; the Save button is disabled until it settles. */
  private async save(): Promise<undefined> {
    const existing = this.saved();
    const draft = this.draft();
    try {
      const post = await firstValueFrom(
        existing ? this.posts.update(existing.id, draft) : this.posts.create(draft),
      );
      this.fill(post);
      this.error.set(null);
      this.notice.set(post.published ? 'Saved and published.' : 'Saved as a draft.');
      if (!existing) {
        // So a refresh edits this post rather than starting another. Only the URL changes: navigating
        // would rebuild this component (it is a different route) and lose the notice.
        this.location.replaceState(`/admin/posts/${post.id}`);
      }
    } catch {
      this.notice.set(null);
      this.error.set('Could not save. Check the title and body, then try again.');
    }
    return undefined;
  }
}
