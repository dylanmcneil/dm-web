import { Component, OnInit, computed, inject } from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { AuthService } from './auth.service';
import { SITE } from './site-content';
import { SiteFooter } from './site-footer/site-footer';
import { ThemeService } from './theme.service';

@Component({
  imports: [RouterLink, RouterLinkActive, RouterOutlet, SiteFooter],
  selector: 'app-root',
  styleUrl: './app.scss',
  templateUrl: './app.html',
})
export class App implements OnInit {
  private readonly router = inject(Router);
  protected readonly auth = inject(AuthService);
  protected readonly theme = inject(ThemeService);
  protected readonly site = SITE;
  protected readonly themeLabel = computed(
    () => ({ system: '◐ System', light: '☀ Light', dark: '☾ Dark' })[this.theme.theme()],
  );

  ngOnInit(): void {
    // Learns who is signed in, and gets the XSRF-TOKEN cookie that later POSTs need
    this.auth.refresh().subscribe({ error: () => undefined });
  }

  protected logout(): void {
    this.auth.logout().subscribe({
      next: () => this.router.navigateByUrl('/'),
      error: () => this.auth.refresh().subscribe({ error: () => undefined }),
    });
  }
}
