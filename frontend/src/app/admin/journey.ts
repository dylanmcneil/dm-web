import { Component, computed, effect, inject, input, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { AdminService, AccessRequest } from '../admin.service';
import { AdminTabs } from './admin-tabs';
import { CountryNamePipe } from './country-name';
import { duration, host, toSteps } from './journey-steps';

/** One visit's path through the site: where they came from, each page and how long they stayed, and what they did. */
@Component({
  imports: [AdminTabs, CountryNamePipe, DatePipe, RouterLink],
  selector: 'app-journey',
  styleUrls: ['./admin.scss', './journey.scss'],
  templateUrl: './journey.html',
})
export class JourneyPage {
  private readonly admin = inject(AdminService);

  /** The visit id, from the route. */
  readonly visit = input.required<string>();

  protected readonly requests = signal<AccessRequest[] | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly showApi = signal(true);
  protected readonly duration = duration;
  protected readonly host = host;

  protected readonly steps = computed(() => toSteps(this.requests() ?? []));
  protected readonly shown = computed(() =>
    this.showApi() ? this.steps() : this.steps().filter((s) => s.page),
  );
  protected readonly first = computed(() => this.requests()?.[0] ?? null);
  protected readonly last = computed(() => this.requests()?.at(-1) ?? null);
  protected readonly pages = computed(() => this.steps().filter((s) => s.page).length);
  protected readonly failures = computed(
    () => this.steps().filter((s) => s.request.status >= 400).length,
  );
  /** The first signed-in user, if they signed in during the visit. */
  protected readonly username = computed(
    () => this.requests()?.find((r) => r.username)?.username ?? null,
  );

  constructor() {
    effect((onCleanup) => {
      const load = this.admin.journey(this.visit()).subscribe({
        next: (r) => {
          this.requests.set(r);
          this.error.set(null);
        },
        error: () => this.error.set('Could not load this visit.'),
      });
      onCleanup(() => load.unsubscribe());
    });
  }

  protected length(): number {
    const first = this.first();
    const last = this.last();
    return first && last ? Date.parse(last.at) - Date.parse(first.at) : 0;
  }
}
