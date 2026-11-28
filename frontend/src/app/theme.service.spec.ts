import { TestBed } from '@angular/core/testing';
import { ThemeService } from './theme.service';

describe('ThemeService', () => {
  const root = document.documentElement;

  beforeEach(() => {
    localStorage.clear();
    delete root.dataset['theme'];
  });

  afterEach(() => {
    localStorage.clear();
    delete root.dataset['theme'];
  });

  it('follows the system theme by default', () => {
    const service = TestBed.inject(ThemeService);
    expect(service.theme()).toBe('system');
    expect(root.dataset['theme']).toBeUndefined();
  });

  it('restores a stored choice', () => {
    localStorage.setItem('theme', 'dark');
    const service = TestBed.inject(ThemeService);
    expect(service.theme()).toBe('dark');
    expect(root.dataset['theme']).toBe('dark');
  });

  it('ignores an unknown stored value', () => {
    localStorage.setItem('theme', 'purple');
    expect(TestBed.inject(ThemeService).theme()).toBe('system');
  });

  it('cycles system, light, dark and back, remembering explicit choices', () => {
    const service = TestBed.inject(ThemeService);

    service.cycle();
    expect(service.theme()).toBe('light');
    expect(root.dataset['theme']).toBe('light');
    expect(localStorage.getItem('theme')).toBe('light');

    service.cycle();
    expect(service.theme()).toBe('dark');
    expect(root.dataset['theme']).toBe('dark');
    expect(localStorage.getItem('theme')).toBe('dark');

    service.cycle();
    expect(service.theme()).toBe('system');
    expect(root.dataset['theme']).toBeUndefined();
    expect(localStorage.getItem('theme')).toBeNull();
  });
});
