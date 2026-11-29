import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signal } from '@angular/core';
import { VisitPreference } from '../visit-preference';
import { Privacy } from './privacy';

describe('Privacy', () => {
  const refused = signal(false);
  let gpc = false;
  const preference = {
    get gpc() {
      return gpc;
    },
    optedOut: () => gpc || refused(),
    setOptedOut: (value: boolean) => refused.set(value),
  };

  beforeEach(async () => {
    refused.set(false);
    gpc = false;
    await TestBed.configureTestingModule({
      imports: [Privacy],
      providers: [provideRouter([]), { provide: VisitPreference, useValue: preference }],
    }).compileComponents();
  });

  async function render() {
    const fixture = TestBed.createComponent(Privacy);
    fixture.detectChanges();
    await fixture.whenStable();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('says what is recorded, for how long, and how to ask about it', async () => {
    const { el } = await render();
    expect(el.textContent).toContain('IP address');
    expect(el.textContent).toContain('deleted after 30 days');
    expect(el.querySelector('a[href="https://github.com/dylanmcneil"]')).not.toBeNull();
    expect(el.querySelector('a[href="/privacy#choice"]')).not.toBeNull();
    expect(el.querySelector('a[href="https://ico.org.uk/make-a-complaint/"]')).not.toBeNull();
    expect(Array.from(el.querySelectorAll('tbody code')).map((c) => c.textContent)).toContain(
      'visit',
    );
  });

  it('lets the visitor turn following their visit off and on', async () => {
    const { fixture, el } = await render();
    const box = el.querySelector<HTMLInputElement>('.choice input')!;
    expect(box.checked).toBe(true);

    box.checked = false;
    box.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    expect(refused()).toBe(true);
    expect(el.querySelector('.note')?.textContent).toContain('without a visit id');

    box.checked = true;
    box.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    expect(refused()).toBe(false);
    expect(el.querySelector('.note')).toBeNull();
  });

  it('explains when Global Privacy Control has turned it off', async () => {
    gpc = true;
    const { el } = await render();
    const box = el.querySelector<HTMLInputElement>('.choice input')!;
    expect(box.checked).toBe(false);
    expect(box.disabled).toBe(true);
    expect(el.querySelector('.note')?.textContent).toContain('Global Privacy Control');
  });
});
