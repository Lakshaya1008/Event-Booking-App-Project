import { execFileSync } from "node:child_process";
import { REPO_ROOT } from "./env";

/** Runs SQL in the real PostgreSQL container of the compose stack; returns rows as arrays of text. */
export function sql(query: string): string[][] {
  const out = execFileSync(
    "docker",
    ["compose", "exec", "-T", "db", "psql", "-U", "postgres", "-d", "Event_Booking_App_db",
      "-At", "-F", "|", "-v", "ON_ERROR_STOP=1", "-c", query],
    { cwd: REPO_ROOT, encoding: "utf8" },
  );
  return out.split("\n").filter((l) => l.length > 0).map((l) => l.split("|"));
}

export function scalar(query: string): string {
  const rows = sql(query);
  return rows.length ? rows[0][0] : "";
}

/** Polls until the query returns the expected scalar (audit rows are written asynchronously in some paths). */
export async function eventually(query: string, expected: string, timeoutMs = 10_000): Promise<string> {
  const deadline = Date.now() + timeoutMs;
  let last = scalar(query);
  while (last !== expected && Date.now() < deadline) {
    await new Promise((r) => setTimeout(r, 300));
    last = scalar(query);
  }
  return last;
}
