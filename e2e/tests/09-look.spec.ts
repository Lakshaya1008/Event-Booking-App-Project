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

const pages: Record<DemoRole, string[]> = {
  attendee: ["/", "/dashboard/tickets"],
  organizer: ["/organizers", "/dashboard/events", "/dashboard/events/create"],
  staff: ["/dashboard/validate-qr"],
};

for (const [role, paths] of Object.entries(pages) as [DemoRole, string[]][]) {
  test(`no sideways scroll on a 360px phone: ${role}`, async ({ page }) => {
    await login(page, role);
    for (const path of paths) {
      await page.goto(path);
      await page.waitForLoadState("networkidle");
      const width = await page.evaluate(() => document.documentElement.scrollWidth);
      expect.soft(width, path).toBeLessThanOrEqual(360);
    }
  });
}
