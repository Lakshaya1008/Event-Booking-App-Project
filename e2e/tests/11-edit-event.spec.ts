import { expect, Page, test } from "@playwright/test";
import { DEMO } from "../support/env";
import { login } from "../support/login";

const currentToken = (page: Page) =>
  page.evaluate(() => {
    const key = Object.keys(sessionStorage).find((k) => k.startsWith("oidc.user:"))!;
    return JSON.parse(sessionStorage.getItem(key)!).access_token as string;
  });

async function openDemoEvent(page: Page) {
  await login(page, "organizer");
  await page.goto(`/dashboard/events/update/${DEMO.event}`);
  const name = page.getByPlaceholder("Event Name");
  await expect(name).toHaveValue(DEMO.eventName);
  return name;
}

test("sign-in renewing itself does not wipe an event being edited", async ({ page }) => {
  await page.clock.install();
  const name = await openDemoEvent(page);
  await name.fill("Half edited");
  const before = await currentToken(page);
  const { exp, iat } = JSON.parse(Buffer.from(before.split(".")[1], "base64url").toString());
  // sign-in renews itself a minute before the token runs out
  await page.clock.fastForward((exp - iat - 50) * 1000);
  await expect.poll(() => currentToken(page), { timeout: 15000 }).not.toBe(before);
  await page.waitForTimeout(2000); // long enough for the event to load again
  await expect(name).toHaveValue("Half edited");
});

test("a new ticket type is created once, even if the event cannot be read again", async ({ page }) => {
  await openDemoEvent(page);
  let creates = 0;
  let reply!: () => void;
  const held = new Promise<void>((resolve) => (reply = resolve));
  await page.route(`**/api/v1/events/${DEMO.event}/ticket-types`, async (route) => {
    creates++;
    await held;
    await route.fulfill({
      status: 201,
      json: { id: "44444444-4444-4444-8444-000000000001", name: "Early bird", price: 5,
        description: null, totalAvailable: null },
    });
  });
  await page.route(`**/api/v1/events/${DEMO.event}`, (route) => route.abort());
  await page.getByRole("button", { name: "Add Ticket Type" }).click();
  const dialog = page.getByRole("dialog");
  const save = dialog.getByRole("button", { name: "Save" });
  await dialog.getByPlaceholder(/General Admission/).fill("Early bird");
  await save.click();
  await page.waitForTimeout(500);
  if (await save.isEnabled()) await save.click(); // an impatient second press
  reply();
  await page.waitForTimeout(1000);
  if (await save.isVisible()) await save.click(); // the pop-up stayed open, so the user tries again
  await expect(page.getByText("Early bird", { exact: true })).toBeVisible();
  expect(creates).toBe(1);
});

test("a server that never answers a purchase does not leave the page waiting for good", async ({ page }) => {
  await login(page, "attendee");
  await page.route("**/api/v1/events/*/ticket-types/**", () => {});
  await page.goto("/events/e1/purchase/t1");
  await page.getByRole("button", { name: /^Purchase \d/ }).click();
  // the limit is 30 seconds of real time
  await expect(page.getByText("We couldn't confirm that this went through.")).toBeVisible({ timeout: 40_000 });
});

test("Update does not overwrite an event changed since the form was loaded", async ({ page }) => {
  await openDemoEvent(page);
  let saves = 0;
  await page.route(`**/api/v1/events/${DEMO.event}`, async (route) => {
    if (route.request().method() === "PUT") {
      saves++;
      return route.fulfill({ status: 200, json: {} });
    }
    const response = await route.fetch();
    await route.fulfill({ response, json: { ...(await response.json()), venue: "Changed elsewhere" } });
  });
  await page.getByRole("button", { name: "Update" }).click();
  await expect(page.getByText("This event was changed after you opened it")).toBeVisible();
  expect(saves).toBe(0);
});
