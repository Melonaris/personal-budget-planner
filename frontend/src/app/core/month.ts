/** "2029-01-15" or "2029-01" as "01.2029". */
export function monthText(iso: string): string {
  return iso.slice(0, 7).split('-').reverse().join('.');
}
