/** Formats the values of the Control Plane for display. */

const DATE_TIME = new Intl.DateTimeFormat(undefined, {
  dateStyle: 'medium',
  timeStyle: 'medium',
});

const TIME = new Intl.DateTimeFormat(undefined, { hour: '2-digit', minute: '2-digit' });

/** An instant in the time zone of the browser; '-' when there is none. */
export function dateTime(value: string | null | undefined): string {
  if (!value) {
    return '-';
  }
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? value : DATE_TIME.format(date);
}

export function clockTime(value: Date): string {
  return TIME.format(value);
}

/** Millicores as cores, for example 2500 as "2.5 cores". */
export function cores(millicores: number): string {
  const value = millicores / 1000;
  return `${Number.isInteger(value) ? value : value.toFixed(1)} ${value === 1 ? 'core' : 'cores'}`;
}

/** MiB as MiB or GiB, for example 3072 as "3 GiB". */
export function mebibytes(value: number): string {
  if (value >= 1024) {
    const gib = value / 1024;
    return `${Number.isInteger(gib) ? gib : gib.toFixed(1)} GiB`;
  }
  return `${value} MiB`;
}

/** A part of a whole in whole percent, 0 when the whole is 0. */
export function percentOf(part: number, whole: number): number {
  return whole > 0 ? Math.round((part / whole) * 100) : 0;
}

/** SCREAMING_SNAKE_CASE as a sentence, for example NODE_SUSPECT as "Node suspect". */
export function words(value: string): string {
  const text = value.toLowerCase().replaceAll('_', ' ');
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/** Bytes in binary units, for example 67108864 as "64 MiB". */
export function bytes(value: number): string {
  const units = ['B', 'KiB', 'MiB', 'GiB', 'TiB'];
  let amount = value;
  let unit = 0;
  while (amount >= 1024 && unit < units.length - 1) {
    amount /= 1024;
    unit += 1;
  }
  const text = Number.isInteger(amount) ? String(amount) : amount.toFixed(1);
  return `${text} ${units[unit]}`;
}
