import { TestBed } from '@angular/core/testing';
import { DOCUMENT } from '@angular/core';
import { OPT_OUT_COOKIE, VisitPreference } from './visit-preference';

/** A document whose cookie jar is a plain string, and a navigator that may send Global Privacy Control. */
function fakeDocument(cookie = '', gpc = false) {
  const doc = {
    cookie,
    location: { protocol: 'https:' },
    defaultView: { navigator: { globalPrivacyControl: gpc } },
  };
  const written: string[] = [];
  Object.defineProperty(doc, 'cookie', {
    get: () => cookie,
    set: (value: string) => {
      written.push(value);
      cookie = value.includes('Max-Age=0') ? '' : value.split(';')[0];
    },
  });
  return { doc, written };
}

function create(doc: object): VisitPreference {
  TestBed.configureTestingModule({ providers: [{ provide: DOCUMENT, useValue: doc }] });
  return TestBed.inject(VisitPreference);
}

describe('VisitPreference', () => {
  it('follows visits unless told not to', () => {
    expect(create(fakeDocument('theme=dark').doc).optedOut()).toBe(false);
  });

  it('remembers refusing in a cookie the server reads', () => {
    const { doc, written } = fakeDocument();
    const preference = create(doc);
    preference.setOptedOut(true);
    expect(preference.optedOut()).toBe(true);
    expect(written[0]).toBe(`${OPT_OUT_COOKIE}=1; Path=/; Max-Age=31536000; SameSite=Lax; Secure`);

    preference.setOptedOut(false);
    expect(preference.optedOut()).toBe(false);
    expect(written[1]).toContain('Max-Age=0');
  });

  it('reads an earlier refusal', () => {
    expect(create(fakeDocument(`a=1; ${OPT_OUT_COOKIE}=1`).doc).optedOut()).toBe(true);
  });

  it('honours Global Privacy Control', () => {
    const preference = create(fakeDocument('', true).doc);
    expect(preference.gpc).toBe(true);
    expect(preference.optedOut()).toBe(true);
  });
});
