import { Component, computed, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { PostService } from '../post.service';
import { ProjectService } from '../project.service';
import { SITE } from '../site-content';

/** How many recent posts the home page lists. */
const RECENT_POSTS = 3;

/** GitHub's colours for the languages likely to show up; anything else gets the accent. */
const LANGUAGE_COLOURS: Record<string, string> = {
  Java: '#b07219',
  TypeScript: '#3178c6',
  JavaScript: '#f1e05a',
  Python: '#3572a5',
  Kotlin: '#a97bff',
  Go: '#00add8',
  Rust: '#dea584',
  'C#': '#178600',
  HTML: '#e34c26',
  CSS: '#663399',
  SCSS: '#c6538c',
  Shell: '#89e051',
};

@Component({
  imports: [DatePipe, RouterLink],
  selector: 'app-home',
  styleUrl: './home.scss',
  templateUrl: './home.html',
})
export class Home {
  protected readonly site = SITE;

  private readonly projectsResource = inject(ProjectService).list();
  private readonly postsResource = inject(PostService).published();

  /** undefined while loading, null if it failed. */
  protected readonly projects = computed(() =>
    this.projectsResource.error() ? null : this.projectsResource.value(),
  );

  protected languageColour(language: string): string {
    return LANGUAGE_COLOURS[language] ?? 'var(--accent)';
  }

  protected readonly posts = computed(() =>
    this.postsResource.error() ? null : this.postsResource.value()?.slice(0, RECENT_POSTS),
  );
}
