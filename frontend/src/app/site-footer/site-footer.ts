import { Component, computed } from '@angular/core';
import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { RouterLink } from '@angular/router';

/** The build section of /actuator/info, from META-INF/build-info.properties baked into the jar. */
export interface BuildInfo {
  version: string;
  commit?: string;
  time?: string;
}

/**
 * Links the privacy notice, and shows which release is running (e.g. "v1.4.0 · 3f2a9c1 · built 25 Nov 2026"). It asks the server
 * rather than embedding the version in the bundle, so it always describes the artifact that is deployed.
 */
@Component({
  imports: [DatePipe, RouterLink],
  selector: 'app-site-footer',
  styleUrl: './site-footer.scss',
  templateUrl: './site-footer.html',
})
export class SiteFooter {
  private readonly info = httpResource<{ build?: BuildInfo }>(() => '/actuator/info');

  /** null while loading, if the request failed, or if the server has no build info. */
  protected readonly build = computed(() =>
    this.info.error() ? null : (this.info.value()?.build ?? null),
  );

  /** Short commit hash, or null for local builds (commit "local"). */
  protected readonly commit = computed(() => {
    const commit = this.build()?.commit;
    return commit && commit !== 'local' ? commit.slice(0, 7) : null;
  });
}
