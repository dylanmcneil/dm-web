import {
  ChangeDetectionStrategy,
  Component,
  booleanAttribute,
  computed,
  input,
} from '@angular/core';

const WIDTH = 72;
const HEIGHT = 20;
/** Room for the end dot and the stroke, so neither is clipped at the edges. */
const PAD = 2.5;

/**
 * An SVG path through the values, scaled to fill the box: the lowest at the bottom, the highest at
 * the top (or from 0 when {@link fromZero}). A null breaks the line; a flat series sits mid-height, or at the
 * bottom when it is all zeros on a scale from 0.
 */
export function sparkPath(
  values: (number | null)[],
  fromZero = false,
  width = WIDTH,
  height = HEIGHT,
): { d: string; end: { x: number; y: number } | null } {
  const known = values.filter((v): v is number => v !== null);
  if (!known.length) return { d: '', end: null };
  const lo = fromZero ? Math.min(0, ...known) : Math.min(...known);
  const hi = Math.max(...known);
  const step = values.length > 1 ? (width - 2 * PAD) / (values.length - 1) : 0;
  // A flat line sits mid-height, unless it is flat at 0 on a scale from 0
  const flat = fromZero && hi === 0 ? height - PAD : height / 2;
  const y = (v: number) =>
    hi === lo ? flat : height - PAD - ((v - lo) / (hi - lo)) * (height - 2 * PAD);

  let d = '';
  let end: { x: number; y: number } | null = null;
  let drawing = false;
  values.forEach((v, i) => {
    if (v === null) {
      drawing = false;
      return;
    }
    const point = { x: +(PAD + i * step).toFixed(1), y: +y(v).toFixed(1) };
    d += `${drawing ? 'L' : 'M'}${point.x} ${point.y}`;
    drawing = true;
    end = point;
  });
  return { d, end };
}

/** A small line chart of a metric's recent values, for beside its current value. */
@Component({
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class.stretch]': 'stretch()' },
  selector: 'app-sparkline',
  styles: `
    :host {
      display: inline-flex;
      vertical-align: middle;
    }
    :host(.stretch) {
      display: flex;
    }
    svg {
      overflow: visible;
    }
    path {
      fill: none;
      stroke: var(--accent);
      stroke-width: 1.5;
      stroke-linejoin: round;
      stroke-linecap: round;
      /* Keeps the line and dot round when a stretched chart scales the drawing unevenly */
      vector-effect: non-scaling-stroke;
    }
    .end {
      stroke-width: 4;
    }
  `,
  template: `
    @if (shape().d) {
      <svg
        role="img"
        [attr.aria-label]="summary()"
        [attr.width]="stretch() ? '100%' : width()"
        [attr.height]="height()"
        [attr.viewBox]="'0 0 ' + width() + ' ' + height()"
        [attr.preserveAspectRatio]="stretch() ? 'none' : null"
      >
        <title>{{ summary() }}</title>
        <path [attr.d]="shape().d" />
        @if (shape().end; as end) {
          <!-- A zero-length line with round caps: a dot that stays round when stretched -->
          <path class="end" [attr.d]="'M' + end.x + ' ' + end.y + 'h0'" />
        }
      </svg>
    }
  `,
})
export class Sparkline {
  /** Oldest first. */
  readonly values = input.required<(number | null)[]>();
  /** What the values are, for the accessible name and tooltip. */
  readonly label = input.required<string>();
  readonly format = input<(v: number) => string>(String);
  /** Scale from 0, for measures where the distance from nothing matters (CPU, connections). */
  readonly fromZero = input(false, { transform: booleanAttribute });

  readonly width = input(WIDTH);
  readonly height = input(HEIGHT);
  /** Fill the container's width, drawing the line across {@link width} units of it. */
  readonly stretch = input(false, { transform: booleanAttribute });

  protected readonly shape = computed(() =>
    sparkPath(this.values(), this.fromZero(), this.width(), this.height()),
  );

  protected readonly summary = computed(() => {
    const known = this.values().filter((v): v is number => v !== null);
    if (!known.length) return '';
    const f = this.format();
    return (
      `${this.label()}: low ${f(Math.min(...known))}, high ${f(Math.max(...known))}, ` +
      `now ${f(known[known.length - 1])}`
    );
  });
}
