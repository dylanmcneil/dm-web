import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { SITE } from '../site-content';
import { VisitPreference } from '../visit-preference';

/** What the site records about visitors, why, for how long, and how to refuse or ask about it. */
@Component({
  imports: [RouterLink],
  selector: 'app-privacy',
  styleUrl: './privacy.scss',
  templateUrl: './privacy.html',
})
export class Privacy {
  protected readonly preference = inject(VisitPreference);
  protected readonly site = SITE;
  protected readonly github = SITE.links.find((l) => l.label === 'GitHub')!.url;

  protected toggle(event: Event): void {
    this.preference.setOptedOut(!(event.target as HTMLInputElement).checked);
  }
}
