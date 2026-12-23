import { expect, Page, test } from "@playwright/test";
import { post } from "../support/api";
import { scalar } from "../support/db";
import { DEMO, DEMO_PASSWORD } from "../support/env";
import { demoToken } from "../support/keycloak";

// The browser is deliberately far from India: what is typed and shown is India time wherever the organizer sits.
test.use({ timezoneId: "America/New_York" });

const utc = (column: string, id: string) =>
  scalar(`select to_char(${column} at time zone 'UTC', 'YYYY-MM-DD HH24:MI') from events where id = '${id}'`);

async function login(page: Page) {
  await page.goto("/login");
  await page.locator("#username").fill(DEMO.users.organizer.email);
  await page.locator("#password").fill(DEMO_PASSWORD());
  await page.locator("#kc-login").click();
  await page.waitForURL(/localhost:3000/);
}

const event = (name: string) => ({
  name, venue: "Time Hall", status: "DRAFT",
  start: "2027-03-10T10:00:00+05:30", end: "2027-03-10T13:00:00+05:30",
  ticketTypes: [{ name: "Entry", price: 10, totalAvailable: 5 }],
});

test("a time sent without a zone is refused", async ({ request }) => {
  const token = await demoToken(request, "organizer");
  const res = await post(request, "/api/v1/events", token, { ...event("No zone"), start: "2027-03-10T10:00:00" });
  expect(res.status()).toBe(400);
});

test("10:00 in India is stored as 04:30 UTC, and saving the form keeps the times that were not touched", async ({ page, request }) => {
  const token = await demoToken(request, "organizer");
  const name = `E2E times ${Date.now()}`;
  const created = await post(request, "/api/v1/events", token, event(name));
  expect(created.status()).toBe(201);
  const body = await created.json();
  expect(body.start).toBe("2027-03-10T04:30:00Z");
  expect(utc("event_start", body.id)).toBe("2027-03-10 04:30");

  await login(page);
  await page.goto(`/dashboard/events/update/${body.id}`);
  await expect(page.getByText("March 10th, 2027").first()).toBeVisible();
  await expect(page.locator('input[type="time"]').first()).toHaveValue("10:00");

  // change only the start time, through the form
  await page.locator('input[type="time"]').first().fill("11:15");
  const saved = page.waitForResponse((r) => r.request().method() === "PUT" && r.url().includes(body.id));
  await page.getByRole("button", { name: "Update", exact: true }).click();
  expect((await saved).status()).toBe(200);
  expect(utc("event_start", body.id)).toBe("2027-03-10 05:45");
  expect(utc("event_end", body.id)).toBe("2027-03-10 07:30");
});

test("a time that the browser's own zone skips is still shown as typed", async ({ page, request }) => {
  const token = await demoToken(request, "organizer");
  // 02:30 on 14 March 2027 does not exist on a New York clock
  const created = await post(request, "/api/v1/events", token, {
    ...event(`E2E skipped hour ${Date.now()}`),
    start: "2027-03-14T02:30:00+05:30", end: "2027-03-14T05:00:00+05:30",
  });
  expect(created.status()).toBe(201);

  await login(page);
  await page.goto(`/dashboard/events/update/${(await created.json()).id}`);
  await expect(page.locator('input[type="time"]').first()).toHaveValue("02:30");
});
