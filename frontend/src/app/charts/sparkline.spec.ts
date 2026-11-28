import { TestBed } from '@angular/core/testing';
import { Sparkline, sparkPath } from './sparkline';

describe('sparkPath', () => {
  it('draws nothing without values', () => {
    expect(sparkPath([])).toEqual({ d: '', end: null });
    expect(sparkPath([null, null])).toEqual({ d: '', end: null });
  });

  it('spans the box, lowest at the bottom and highest at the top', () => {
    const { d, end } = sparkPath([1, 3, 2], false, 10, 10);
    expect(d).toBe('M2.5 7.5L5 2.5L7.5 5');
    expect(end).toEqual({ x: 7.5, y: 5 });
  });

  it('scales from zero when asked, with all zeros on the floor', () => {
    expect(sparkPath([2, 4], true, 10, 10).d).toBe('M2.5 5L7.5 2.5');
    expect(sparkPath([0, 0], true, 10, 10).d).toBe('M2.5 7.5L7.5 7.5');
  });

  it('draws a flat series mid-height and breaks the line at a gap', () => {
    expect(sparkPath([5, null, 5], false, 10, 10).d).toBe('M2.5 5M7.5 5');
  });
});

describe('Sparkline', () => {
  it('names the range and the latest value', async () => {
    const fixture = TestBed.createComponent(Sparkline);
    fixture.componentRef.setInput('values', [3, null, 1, 2]);
    fixture.componentRef.setInput('label', 'Threads');
    fixture.componentRef.setInput('format', (v: number) => `${v}t`);
    await fixture.whenStable();
    const svg = (fixture.nativeElement as HTMLElement).querySelector('svg');
    expect(svg?.getAttribute('aria-label')).toBe('Threads: low 1t, high 3t, now 2t');
    expect(svg?.querySelector('path.end')?.getAttribute('d')).toMatch(/h0$/);
    expect(svg?.getAttribute('preserveAspectRatio')).toBeNull();
  });

  it('stretches to fill its container when asked', async () => {
    const fixture = TestBed.createComponent(Sparkline);
    fixture.componentRef.setInput('values', [1, 2]);
    fixture.componentRef.setInput('label', 'Heap');
    fixture.componentRef.setInput('stretch', true);
    await fixture.whenStable();
    const svg = (fixture.nativeElement as HTMLElement).querySelector('svg');
    expect(svg?.getAttribute('width')).toBe('100%');
    expect(svg?.getAttribute('preserveAspectRatio')).toBe('none');
  });

  it('renders nothing before there is a value', async () => {
    const fixture = TestBed.createComponent(Sparkline);
    fixture.componentRef.setInput('values', [null]);
    fixture.componentRef.setInput('label', 'Connections');
    await fixture.whenStable();
    expect((fixture.nativeElement as HTMLElement).querySelector('svg')).toBeNull();
  });
});
