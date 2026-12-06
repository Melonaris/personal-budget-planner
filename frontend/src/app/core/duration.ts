/** A rough duration as a translation key with its numbers: "less than a minute", "about 38 minutes", "about 2 h 5 min". */
export interface ApproxDuration {
  key: string;
  params: Record<string, number>;
}

export function approxDuration(seconds: number): ApproxDuration {
  const s = Math.max(0, seconds);
  if (s < 60) { return { key: 'duration.underMinute', params: {} }; }
  const minutes = Math.round(s / 60);
  if (minutes < 60) { return { key: minutes === 1 ? 'duration.oneMinute' : 'duration.minutes', params: { n: minutes } }; }
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  return { key: rest === 0 ? 'duration.hours' : 'duration.hoursMinutes', params: { h: hours, m: rest } };
}
