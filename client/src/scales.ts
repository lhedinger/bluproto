// The coloured ranges a scale meter (bh-meter--scale) draws, one place for the viewer's tile card
// and the design system's page. Each is hard-stopped bands, not a smooth
// blend: Bulkhead draws in flat plates, and a band boundary is a reading
// ("past this it is hot") where a blend is only a hue.
//
// Temperature runs 0 to 80 °C: the coolant run near 6, the meadow and the
// cave at 16-17, a vent's mouth about 41, magma near 77. The bands follow
// what the world does there: blue cold (under 10 °C), teal cool (10-15), green
// the air the founders are built for (15-25), amber warm (25-40), red the heat
// a vent gives (40-62), pale white-hot magma above.
// The cold blue, the hot red and humidity's blue are the climate overlay's own
// (climatePixels in fx.ts), so the card and the map wear the same colours.

export interface ScaleRange { css: string; lo: string; hi: string; min: number; max: number; }

export const SCALES: Record<'temperature' | 'humidity' | 'light', ScaleRange> = {
  temperature: {
    css: 'linear-gradient(90deg,#3b6fd6 0 12.5%,#63becd 12.5% 18.75%,#5f9850 18.75% 31.25%,#d8b028 31.25% 50%,#e8442a 50% 77.5%,#ffd9c0 77.5%)',
    lo: '0 °C', hi: '80 °C', min: 0, max: 80,
  },
  humidity: {
    css: 'linear-gradient(90deg,#c9a86a 0 25%,#9aa27a 25% 50%,#63becd 50% 75%,#2f8fd6 75%)',
    lo: 'dry', hi: 'wet', min: 0, max: 1,
  },
  light: {
    css: 'linear-gradient(90deg,#3a3f4a 0 25%,#6e7583 25% 50%,#9aa2b1 50% 75%,#D0ECFF 75%)',
    lo: 'dark', hi: 'full sun', min: 0, max: 1,
  },
};

/** Where a value sits on a range, 0..1, clamped. */
export function scaleAt(r: ScaleRange, v: number): number {
  return Math.max(0, Math.min(1, (v - r.min) / (r.max - r.min)));
}
