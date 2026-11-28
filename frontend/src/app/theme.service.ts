import { DOCUMENT } from '@angular/common';
import { Injectable, inject, signal } from '@angular/core';

export type Theme = 'system' | 'light' | 'dark';

const STORAGE_KEY = 'theme';
const ORDER: readonly Theme[] = ['system', 'light', 'dark'];

/**
 * Light/dark theme. "system" (the default) follows prefers-color-scheme; light and dark override it
 * and are remembered in localStorage. The choice is applied as data-theme on <html>, which sets
 * color-scheme so the light-dark() colours in styles.scss resolve. index.html applies the stored
 * choice before Angular starts, so the page never flashes the wrong theme.
 */
@Injectable({ providedIn: 'root' })
export class ThemeService {
  private readonly root = inject(DOCUMENT).documentElement;
  readonly theme = signal<Theme>(readStored());

  constructor() {
    this.apply(this.theme());
  }

  set(theme: Theme): void {
    this.theme.set(theme);
    this.apply(theme);
    try {
      if (theme === 'system') {
        localStorage.removeItem(STORAGE_KEY);
      } else {
        localStorage.setItem(STORAGE_KEY, theme);
      }
    } catch {
      // Storage blocked (e.g. private mode): the choice still applies for this visit
    }
  }

  /** System → light → dark → system. */
  cycle(): void {
    this.set(ORDER[(ORDER.indexOf(this.theme()) + 1) % ORDER.length]);
  }

  private apply(theme: Theme): void {
    if (theme === 'system') {
      delete this.root.dataset['theme'];
    } else {
      this.root.dataset['theme'] = theme;
    }
  }
}

function readStored(): Theme {
  try {
    const stored = localStorage.getItem(STORAGE_KEY);
    return stored === 'light' || stored === 'dark' ? stored : 'system';
  } catch {
    return 'system';
  }
}
