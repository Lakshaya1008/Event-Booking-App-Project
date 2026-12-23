// Events are in India until they carry their own time zone. India has no daylight saving.
export const INDIA_ZONE = "Asia/Kolkata";
const INDIA_OFFSET = "+05:30";
const INDIA_OFFSET_MINUTES = 330;

/** A Date whose own clock reads what a clock in India reads at that moment, for date pickers and date-fns. */
export const toIndiaClock = (moment: Date | string): Date => {
  const shifted = new Date(new Date(moment).getTime() + INDIA_OFFSET_MINUTES * 60_000);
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
