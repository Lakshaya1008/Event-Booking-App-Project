import { expect, Page, test } from "@playwright/test";
import { DEMO, DEMO_PASSWORD, DemoRole } from "../support/env";

test.use({ viewport: { width: 360, height: 740 } });

async function login(page: Page, role: DemoRole) {
  await page.goto("/login");
  await page.locator("#username").fill(DEMO.users[role].email);
  await page.locator("#password").fill(DEMO_PASSWORD());
  await page.locator("#kc-login").click();
  await page.waitForURL(/localhost:3000/);
}

const pages: Partial<Record<DemoRole, string[]>> = {
  attendee: ["/", `/events/${DEMO.event}`, `/events/${DEMO.event}/purchase/${DEMO.general}`, "/dashboard/tickets"],
  organizer: ["/organizers", "/dashboard/events", "/dashboard/events/create"],
  staff: ["/dashboard/validate-qr"],
};

for (const [role, paths] of Object.entries(pages) as [DemoRole, string[]][]) {
  test(`no sideways scroll on a 360px phone: ${role}`, async ({ page }) => {
    await login(page, role);
    for (const path of paths) {
      await page.goto(path);
      await page.waitForLoadState("networkidle");
      // a redirect or a blank screen would also fit 360px, so make sure this page is the one measured
      expect(new URL(page.url()).pathname).toBe(path);
      await expect(page.getByRole("button").first(), path).toBeVisible();
      const width = await page.evaluate(() => document.documentElement.scrollWidth);
      expect.soft(width, path).toBeLessThanOrEqual(360);
    }
  });
}

test("form fields and switches can be tapped: at least 44px", async ({ page }) => {
  await login(page, "organizer");
  await page.goto("/dashboard/events/create");
  const field = await page.locator('[data-slot="input"]').first().boundingBox();
  expect(field?.height).toBeGreaterThanOrEqual(44);
  // the switch is drawn small; what counts is the invisible area around it that takes the tap
  const target = await page.getByRole("switch").first().evaluate((el) => {
    const area = getComputedStyle(el, "::after");
    return [parseFloat(area.width), parseFloat(area.height)];
  });
  expect(Math.min(...target), `tap area ${target}`).toBeGreaterThanOrEqual(44);
});

test("Log Out is not highlighted until it is pointed at", async ({ page }) => {
  await login(page, "organizer");
  await page.goto("/dashboard/events");
  await page.locator('[data-slot="dropdown-menu-trigger"]').click();
  await expect(page.getByRole("menuitem", { name: "Log Out" })).toHaveCSS("background-color", "rgba(0, 0, 0, 0)");
});

test("a ticket type can be chosen with the keyboard", async ({ page }) => {
  await page.goto(`/events/${DEMO.event}`);
  const types = page.locator('[data-slot="card"][role="button"]');
  await expect(types.nth(1)).toBeVisible();
  for (const [index, key] of [[1, "Enter"], [0, "Space"]] as const) {
    await types.nth(index).focus();
    await page.keyboard.press(key);
    await expect(types.nth(index)).toHaveAttribute("aria-pressed", "true");
  }
});

test("Add Ticket Type stays readable under the pointer", async ({ page }) => {
  await login(page, "organizer");
  await page.goto("/dashboard/events/create");
  const add = page.getByRole("button", { name: "Add Ticket Type" });
  await add.hover();
  await expect(add).toHaveCSS("background-color", "rgb(230, 234, 245)");
});

for (const [role, home] of [
  ["organizer", "/dashboard/events"],
  ["staff", "/dashboard/validate-qr"],
  ["attendee", "/dashboard/tickets"],
] as const) {
  test(`/dashboard takes ${role} to their own page`, async ({ page }) => {
    await login(page, role);
    await page.goto("/dashboard");
    await expect(page).toHaveURL(new RegExp(`${home}$`));
  });
}
