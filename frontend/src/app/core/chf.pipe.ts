import { Pipe, PipeTransform } from '@angular/core';

const money = new Intl.NumberFormat('de-CH', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const plain = new Intl.NumberFormat('de-CH', { maximumFractionDigits: 2 });

/** 1234.5 -> "1’234.50". Empty for null/undefined. */
@Pipe({ name: 'chf' })
export class ChfPipe implements PipeTransform {
  transform(value: number | null | undefined, digits = 2): string {
    if (value === null || value === undefined) { return ''; }
    return digits === 2 ? money.format(value) : new Intl.NumberFormat('de-CH', { minimumFractionDigits: digits, maximumFractionDigits: digits }).format(value);
  }
}

/** Percent from a fraction: 0.053 -> "5.3 %". */
@Pipe({ name: 'pct' })
export class PctPipe implements PipeTransform {
  transform(value: number | null | undefined, digits = 2): string {
    if (value === null || value === undefined) { return ''; }
    return new Intl.NumberFormat('de-CH', { maximumFractionDigits: digits }).format(value * 100) + ' %';
  }
}

export function formatNumber(value: number): string {
  return plain.format(value);
}
