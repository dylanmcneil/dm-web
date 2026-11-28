import { CountryNamePipe, countryName } from './country-name';

describe('countryName', () => {
  it('names a country from its code', () => {
    expect(countryName('GB')).toBe('United Kingdom');
    expect(countryName('SE')).toBe('Sweden');
    expect(countryName('US')).toBe('United States');
  });

  it("names Cloudflare's Tor code", () => {
    expect(countryName('T1')).toBe('Tor network');
  });

  it('keeps a code it cannot name', () => {
    expect(countryName('QQ')).toBe('QQ');
    expect(countryName('A1')).toBe('A1');
  });

  it('is available as a pipe', () => {
    expect(new CountryNamePipe().transform('AU')).toBe('Australia');
  });
});
