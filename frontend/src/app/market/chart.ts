/** Geometry for the market's SVG line charts. Pure functions, so they're easy to test. */

export interface Domain {
  min: number;
  max: number;
}

/** The values' range, padded a little so the line never touches the edges; never zero-height. */
export function domain(values: number[], pad = 0.08): Domain {
  if (values.length === 0) return { min: 0, max: 1 };
  let min = Math.min(...values);
  let max = Math.max(...values);
  if (max === min) {
    const half = Math.max(Math.abs(max) * 0.01, 0.01);
    return { min: min - half, max: max + half };
  }
  const extra = (max - min) * pad;
  min -= extra;
  max += extra;
  return { min, max };
}

/** Maps a value to a y coordinate in a box of the given height (SVG y grows downwards). */
export function yFor(value: number, height: number, d: Domain): number {
  return height - ((value - d.min) / (d.max - d.min)) * height;
}

/** x coordinate of point i of n, spread across width. A lone point sits in the middle. */
export function xFor(i: number, n: number, width: number): number {
  return n <= 1 ? width / 2 : (i / (n - 1)) * width;
}

/** SVG path data for a line through the values. */
export function linePath(
  values: number[],
  width: number,
  height: number,
  d = domain(values),
): string {
  return values
    .map((v, i) => {
      const x = xFor(i, values.length, width).toFixed(1);
      const y = yFor(v, height, d).toFixed(1);
      return `${i === 0 ? 'M' : 'L'}${x},${y}`;
    })
    .join(' ');
}

/** Index of the point nearest to x, for hover. */
export function nearestIndex(x: number, n: number, width: number): number {
  if (n <= 1) return 0;
  const i = Math.round((x / width) * (n - 1));
  return Math.min(n - 1, Math.max(0, i));
}
