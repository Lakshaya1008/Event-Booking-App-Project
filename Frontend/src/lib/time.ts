// Events are in India until they carry their own time zone. India has no daylight saving.
export const INDIA_ZONE = "Asia/Kolkata";
const INDIA_OFFSET = "+05:30";
const INDIA_OFFSET_MINUTES = 330;

// The India clock reading of a moment, held in the UTC fields of a Date so the browser's zone plays no part.
const inIndia = (moment: Date | string): Date =>
  new Date(new Date(moment).getTime() + INDIA_OFFSET_MINUTES * 60_000);

/** The day in India, for date pickers. Noon, because every zone has a noon on every day. */
export const toIndiaDay = (moment: Date | string): Date => {
  const shifted = inIndia(moment);
  return new Date(shifted.getUTCFullYear(), shifted.getUTCMonth(), shifted.getUTCDate(), 12);
};

/** The time in India as "HH:mm", for time inputs. */
export const indiaTimeOfDay = (moment: Date | string): string =>
  inIndia(moment).toISOString().slice(11, 16);

/**
 * A Date whose own clock reads what a clock in India reads, for showing with date-fns only.
 * Do not read a time back from it: an hour the browser's zone skips would be moved.
 */
export const toIndiaClock = (moment: Date | string): Date => {
  const shifted = inIndia(moment);
  return new Date(
    shifted.getUTCFullYear(),
    shifted.getUTCMonth(),
    shifted.getUTCDate(),
    shifted.getUTCHours(),
    shifted.getUTCMinutes(),
  );
};

/** The moment at which a clock in India reads this day and this time ("HH:mm"). */
export const fromIndiaClock = (day: Date, time: string): Date => {
  const two = (n: number) => n.toString().padStart(2, "0");
  const date = `${day.getFullYear()}-${two(day.getMonth() + 1)}-${two(day.getDate())}`;
  return new Date(`${date}T${time}:00${INDIA_OFFSET}`);
};
