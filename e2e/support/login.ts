import { Page } from "@playwright/test";
import { DEMO, DEMO_PASSWORD, DemoRole, WEB } from "./env";

export async function login(page: Page, role: DemoRole) {
  await page.goto("/login");
  await page.locator("#username").fill(DEMO.users[role].email);
  await page.locator("#password").fill(DEMO_PASSWORD());
  await page.locator("#kc-login").click();
  await page.waitForURL((url) => url.origin === new URL(WEB).origin && url.pathname !== "/callback");
}
