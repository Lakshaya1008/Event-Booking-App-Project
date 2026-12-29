import { Page } from "@playwright/test";
import { DEMO, DEMO_PASSWORD, DemoRole, WEB } from "./env";

// the access token is only in the app's memory, so tests read it off the sign-in server's replies
const tokens = new WeakMap<Page, string>();
export const currentToken = (page: Page) => tokens.get(page) ?? "";

/** Goes to a page inside the running app. page.goto reloads it, which signs in again. */
export const visit = (page: Page, path: string) =>
  page.evaluate((to) => {
    history.pushState(null, "", to);
    dispatchEvent(new PopStateEvent("popstate"));
  }, path);

export async function login(page: Page, role: DemoRole) {
  page.on("response", async (response) => {
    if (!response.url().endsWith("/protocol/openid-connect/token")) return;
    const body = await response.json().catch(() => undefined);
    if (body?.access_token) tokens.set(page, body.access_token);
  });
  await page.goto("/login");
  await page.locator("#username").fill(DEMO.users[role].email);
  await page.locator("#password").fill(DEMO_PASSWORD());
  await page.locator("#kc-login").click();
  await page.waitForURL((url) => url.origin === new URL(WEB).origin && url.pathname !== "/callback");
}
