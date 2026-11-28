import { Pipe, PipeTransform } from '@angular/core';

/** Cloudflare's codes that are not ISO 3166 regions. */
const SPECIAL: Record<string, string> = { T1: 'Tor network' };

const names = new Intl.DisplayNames(['en-GB'], { type: 'region' });

/**
 * A country's name from the two-letter code Cloudflare sends ("GB" → "United Kingdom"), or the code itself when it
 * names no known region.
 */
export function countryName(code: string): string {
  if (SPECIAL[code]) {
    return SPECIAL[code];
  }
  try {
    return names.of(code) ?? code;
  } catch {
    return code;
  }
}

@Pipe({ name: 'countryName' })
export class CountryNamePipe implements PipeTransform {
  transform(code: string): string {
    return countryName(code);
  }
}
