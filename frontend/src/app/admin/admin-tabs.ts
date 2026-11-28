import { Component } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';

/** The tabs at the top of each admin page. */
@Component({
  imports: [RouterLink, RouterLinkActive],
  selector: 'app-admin-tabs',
  styles: `
    nav {
      display: flex;
      gap: 1.25rem;
      margin: -0.5rem 0 1.5rem;
      border-bottom: 1px solid var(--divider);
    }

    a {
      padding: 0.4rem 0;
      color: var(--muted);
      text-decoration: none;
      border-bottom: 2px solid transparent;
      margin-bottom: -1px;

      &:hover {
        color: var(--text);
      }

      &.active {
        color: var(--text);
        border-bottom-color: var(--accent);
      }
    }
  `,
  template: `
    <nav aria-label="Admin">
      <a routerLink="/admin" routerLinkActive="active" [routerLinkActiveOptions]="{ exact: true }"
        >Overview</a
      >
      <a routerLink="/admin/logs" routerLinkActive="active">Logs</a>
      <a routerLink="/admin/visitors" routerLinkActive="active">Visitors</a>
      <a routerLink="/admin/journeys" routerLinkActive="active">Journeys</a>
      <a routerLink="/admin/metrics" routerLinkActive="active">Metrics</a>
    </nav>
  `,
})
export class AdminTabs {}
