import { DOCUMENT, Injectable, inject, signal } from '@angular/core';

/** Read by the server's AccessLogFilter: while it is set, no visit cookie is given and page views are not sent. */
export const OPT_OUT_COOKIE = 'no-visit';
const ONE_YEAR = 365 * 24 * 60 * 60;

/**
 * Whether the visitor lets the site follow their visit from page to page (see the privacy page). They can refuse
 * there, which is remembered for a year in a cookie, or with Global Privacy Control in their browser.
 */
@Injectable({ providedIn: 'root' })
export class VisitPreference {
  private readonly document = inject(DOCUMENT);

  /** The browser sends Global Privacy Control, which the server honours too. */
  readonly gpc =
    (this.document.defaultView?.navigator as { globalPrivacyControl?: boolean } | undefined)
      ?.globalPrivacyControl === true;
  private readonly refused = signal(this.hasCookie());
  /** True if the visit is not followed, for either reason. */
  readonly optedOut = () => this.gpc || this.refused();

  setOptedOut(optedOut: boolean): void {
    const secure = this.document.location.protocol === 'https:' ? '; Secure' : '';
    this.document.cookie = optedOut
      ? `${OPT_OUT_COOKIE}=1; Path=/; Max-Age=${ONE_YEAR}; SameSite=Lax${secure}`
      : `${OPT_OUT_COOKIE}=; Path=/; Max-Age=0; SameSite=Lax${secure}`;
    this.refused.set(optedOut);
  }

  private hasCookie(): boolean {
    return this.document.cookie.split(';').some((c) => c.trim().startsWith(`${OPT_OUT_COOKIE}=`));
  }
}
