import { expect, Page, Route, test } from "@playwright/test";
import { login } from "../support/login";

const down = (route: Route) =>
  route.fulfill({ status: 502, contentType: "text/html", body: "<html>Bad Gateway</html>" });

test("a server outage reads plainly, and trying again clears it", async ({ page }) => {
  await login(page, "attendee");
  await page.route("**/api/v1/tickets?**", down);
  await page.goto("/dashboard/tickets");
  await expect(page.getByText("We're having trouble right now.")).toBeVisible();
  await page.unroute("**/api/v1/tickets?**");
  await page.getByRole("button", { name: "Try again" }).click();
  await expect(page.getByRole("heading", { name: "Your Tickets" })).toBeVisible();
  await expect(page.getByText("We're having trouble right now.")).toBeHidden();
});

test("the organizer's event list also recovers", async ({ page }) => {
  await login(page, "organizer");
  await page.route("**/api/v1/events?**", down);
  await page.goto("/dashboard/events");
  await expect(page.getByText("We're having trouble right now.")).toBeVisible();
  await page.unroute("**/api/v1/events?**");
  await page.getByRole("button", { name: "Try again" }).click();
  await expect(page.getByRole("heading", { name: "Your Events" })).toBeVisible();
  await expect(page.getByText("We're having trouble right now.")).toBeHidden();
});

test("an ended session says so and returns to the same page", async ({ page }) => {
  await login(page, "attendee");
  await page.route("**/api/v1/tickets?**", (route) =>
    route.fulfill({ status: 401, json: { code: "UNAUTHENTICATED", message: "Please sign in." } }),
  );
  await page.goto("/dashboard/tickets");
  await expect(page.getByText("Your session ended.")).toBeVisible();
  await page.unroute("**/api/v1/tickets?**");
  await page.getByRole("button", { name: "Sign in again" }).click();
  // Keycloak still knows the user here, so it comes straight back
  await expect(page.getByRole("heading", { name: "Your Tickets" })).toBeVisible();
  await expect(page).toHaveURL(/\/dashboard\/tickets$/);
});

test("an account that is not set up is told why, not that the session ended", async ({ page }) => {
  await login(page, "attendee");
  const message = "Your account isn't set up here yet. Contact support.";
  await page.route("**/api/v1/tickets?**", (route) =>
    route.fulfill({ status: 401, json: { code: "ACCOUNT_NOT_SET_UP", message } }),
  );
  await page.goto("/dashboard/tickets");
  await expect(page.getByText(message)).toBeVisible();
  await expect(page.getByText("Your session ended.")).toHaveCount(0);
});

test("losing the connection shows an offline banner", async ({ page, context }) => {
  await login(page, "attendee");
  await page.goto("/dashboard/tickets");
  await expect(page.getByRole("heading", { name: "Your Tickets" })).toBeVisible();
  await context.setOffline(true);
  await expect(page.getByText("You're offline.")).toBeVisible();
  await context.setOffline(false);
  await expect(page.getByText("You're offline.")).toBeHidden();
});

test("the ticket page names the ticket type, lines up, and frees the QR image", async ({ page }) => {
  await page.addInitScript(() => {
    const revoke = URL.revokeObjectURL.bind(URL);
    URL.revokeObjectURL = (url) => {
      console.log("qr-freed");
      revoke(url);
    };
  });
  await login(page, "attendee");
  await page.goto("/dashboard/tickets");
  const card = page.locator('a[href^="/dashboard/tickets/"]').first();
  const typeName = await card.locator("p.font-medium").first().innerText();
  await card.click();
  await expect(page.getByTestId("ticket-type-name")).toHaveText(typeName);
  const type = await page.getByText("Ticket Type", { exact: true }).boundingBox();
  const price = await page.getByText("Price Paid", { exact: true }).boundingBox();
  expect(Math.abs(type!.x - price!.x)).toBeLessThan(1);
  await expect(page.getByAltText("QR Code for ticket entry")).toBeVisible();
  const freed = page.waitForEvent("console", { predicate: (m) => m.text() === "qr-freed", timeout: 5000 });
  await page.getByRole("button", { name: "Back to Tickets" }).click();
  await freed;
});

test("a ticket for an event with no date does not show 1970", async ({ page }) => {
  await login(page, "attendee");
  await page.route("**/api/v1/tickets/no-date", (route) =>
    route.fulfill({
      json: { id: "no-date", status: "PURCHASED", price: 1, description: "", ticketTypeName: "Entry",
        eventName: "Undated", eventVenue: "Hall", eventStart: null, eventEnd: null },
    }),
  );
  await page.route("**/api/v1/tickets/no-date/qr-codes", down);
  await page.goto("/dashboard/tickets/no-date");
  await expect(page.getByText("Date TBD")).toBeVisible();
  await expect(page.getByText("1970")).toHaveCount(0);
});

const ended = { status: 401, json: { code: "UNAUTHENTICATED", message: "Please sign in." } };

test("a session ending mid-form keeps what was typed", async ({ page }) => {
  await login(page, "organizer");
  await page.route("**/api/v1/events", (route) => route.fulfill(ended));
  await page.goto("/dashboard/events/create");
  const name = page.getByPlaceholder("Event Name");
  await name.fill("Half written");
  await page.locator("textarea").first().fill("Some hall");
  await page.getByRole("button", { name: "Submit" }).click();
  await expect(page.getByText("Your session ended.")).toBeVisible();
  await expect(name).toHaveValue("Half written");
});

test("sign in again says so when the sign-in server cannot be reached", async ({ page }) => {
  await login(page, "attendee");
  await page.route("**/.well-known/openid-configuration", (route) => route.abort());
  await page.route("**/api/v1/tickets?**", (route) => route.fulfill(ended));
  await page.goto("/dashboard/tickets");
  await page.getByRole("button", { name: "Sign in again" }).click();
  await expect(page.getByText("Couldn't reach sign-in.")).toBeVisible();
});

test("a broken reply that claims success still reads plainly", async ({ page }) => {
  await login(page, "attendee");
  await page.route("**/api/v1/tickets?**", (route) =>
    route.fulfill({ status: 200, contentType: "text/html", body: "<html>Sign in to this Wi-Fi</html>" }),
  );
  await page.goto("/dashboard/tickets");
  await expect(page.getByText("We're having trouble right now.")).toBeVisible();
});

test("a QR image arriving after leaving the page is not kept", async ({ page }) => {
  let made = 0;
  page.on("console", (message) => {
    if (message.text() === "qr-made") made++;
  });
  await page.addInitScript(() => {
    const create = URL.createObjectURL.bind(URL);
    URL.createObjectURL = (blob) => {
      console.log("qr-made");
      return create(blob);
    };
  });
  await login(page, "attendee");
  let release!: () => void;
  const held = new Promise<void>((resolve) => (release = resolve));
  await page.route("**/qr-codes", async (route) => {
    await held;
    await route.continue();
  });
  await page.goto("/dashboard/tickets");
  await page.locator('a[href^="/dashboard/tickets/"]').first().click();
  const asked = page.waitForRequest("**/qr-codes");
  await asked;
  await page.getByRole("button", { name: "Back to Tickets" }).click();
  await expect(page.getByRole("heading", { name: "Your Tickets" })).toBeVisible();
  const arrived = page.waitForResponse("**/qr-codes");
  release();
  await (await arrived).finished();
  await page.waitForTimeout(500); // long enough for the reply to be turned into an image
  expect(made).toBe(0);
});

const noSignInServer = (page: Page) => page.route("**/.well-known/openid-configuration", (route) => route.abort());

async function createForm(page: Page) {
  await page.goto("/dashboard/events/create");
  await page.getByPlaceholder("Event Name").fill("Half written");
  await page.locator("textarea").first().fill("Some hall");
}

test("typed text survives a sign-in that cannot be reached", async ({ page }) => {
  await login(page, "organizer");
  await noSignInServer(page);
  await page.route("**/api/v1/events", (route) => route.fulfill(ended));
  await createForm(page);
  await page.getByRole("button", { name: "Submit" }).click();
  await page.getByRole("button", { name: "Sign in again" }).click();
  await expect(page.getByText("Couldn't reach sign-in.")).toBeVisible();
  await page.waitForTimeout(500);
  await expect(page.getByPlaceholder("Event Name")).toHaveValue("Half written");
});

test("sign in again can be pressed while a pop-up window is open", async ({ page }) => {
  await login(page, "organizer");
  await noSignInServer(page);
  await createForm(page);
  await page.getByRole("button", { name: "Add Ticket Type" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByPlaceholder(/General Admission/).fill("Early bird");
  await refuse(page, await currentToken(page));
  // by text: the pop-up hides the rest of the page from role queries, though a mouse still reaches it
  await page.locator("button", { hasText: "Sign in again" }).click({ timeout: 3000 });
  await expect(page.getByText("Couldn't reach sign-in.")).toBeVisible();
  await page.waitForTimeout(500); // a closing pop-up stays on screen while it fades
  await expect(dialog.getByPlaceholder(/General Admission/)).toHaveValue("Early bird");
});

test("a save answered by some other web page is not a success", async ({ page }) => {
  await login(page, "organizer");
  await page.route("**/api/v1/events", (route) =>
    route.fulfill({ status: 200, contentType: "text/html", body: "<html>Sign in to this Wi-Fi</html>" }),
  );
  await createForm(page);
  await page.getByRole("button", { name: "Submit" }).click();
  await expect(page.getByText(unconfirmed)).toBeVisible();
  await expect(page).toHaveURL(/\/create$/);
});

test("the offline banner does not cover the end of the page", async ({ page, context }) => {
  await page.setViewportSize({ width: 360, height: 640 });
  await login(page, "attendee");
  await page.goto("/dashboard/tickets");
  const next = page.getByText(/Page \d+ of \d+/);
  await expect(next).toBeVisible();
  await context.setOffline(true);
  const banner = page.getByRole("status").filter({ hasText: "offline" });
  await expect(banner).toBeVisible();
  await page.evaluate(() => window.scrollTo(0, document.body.scrollHeight));
  const last = (await next.boundingBox())!;
  expect(last.y + last.height).toBeLessThanOrEqual((await banner.boundingBox())!.y);
});

const unconfirmed = "We couldn't confirm that this went through.";

const currentToken = (page: Page) =>
  page.evaluate(() => {
    const key = Object.keys(sessionStorage).find((k) => k.startsWith("oidc.user:"))!;
    return JSON.parse(sessionStorage.getItem(key)!).access_token as string;
  });

const refuse = (page: Page, token: string) =>
  page.evaluate((detail) => window.dispatchEvent(new CustomEvent("session-ended", { detail })), token);

test("a refusal of an older token does not say the session ended", async ({ page }) => {
  await login(page, "attendee");
  await page.goto("/dashboard/tickets");
  await expect(page.getByText(/Page \d+ of \d+/)).toBeVisible();
  const notice = page.getByRole("button", { name: "Sign in again" });
  await refuse(page, "a-token-since-renewed");
  await page.waitForTimeout(300);
  await expect(notice).toHaveCount(0);
  await refuse(page, await currentToken(page));
  await expect(notice).toBeVisible();
});

for (const [name, reply] of [
  ["the connection drops", (route: Route) => route.abort()],
  ["a proxy gives up", (route: Route) => route.fulfill({ status: 502, contentType: "text/html", body: "bad gateway" })],
  ["the reply is cut off", (route: Route) => route.fulfill({ status: 201, contentType: "application/json", body: "[{" })],
] as const) {
  test(`a purchase whose reply is lost because ${name} does not invite a blind retry`, async ({ page }) => {
    await login(page, "attendee");
    await page.route("**/api/v1/events/*/ticket-types/**", reply);
    await page.goto("/events/e1/purchase/t1");
    await page.getByRole("button", { name: /^Purchase \d/ }).click();
    await expect(page.getByText(unconfirmed)).toBeVisible();
  });
}

test("sign in again gives up on a sign-in server that never answers", async ({ page }) => {
  await login(page, "attendee");
  await page.route("**/.well-known/openid-configuration", () => {});
  await page.route("**/api/v1/tickets?**", (route) => route.fulfill(ended));
  await page.goto("/dashboard/tickets");
  await page.getByRole("button", { name: "Sign in again" }).click();
  await expect(page.getByText("Couldn't reach sign-in.")).toBeVisible({ timeout: 9000 });
});

test("the session notice goes once sign-in renews by itself", async ({ page }) => {
  await page.clock.install();
  await login(page, "attendee");
  await page.goto("/dashboard/tickets");
  await expect(page.getByText(/Page \d+ of \d+/)).toBeVisible();
  const before = await currentToken(page);
  await refuse(page, before);
  const notice = page.getByRole("button", { name: "Sign in again" });
  await expect(notice).toBeVisible();
  const { exp, iat } = JSON.parse(Buffer.from(before.split(".")[1], "base64url").toString());
  // sign-in renews itself a minute before the token runs out
  await page.clock.fastForward((exp - iat - 50) * 1000);
  await expect.poll(() => currentToken(page), { timeout: 15000 }).not.toBe(before);
  await expect(notice).toHaveCount(0);
});

test("a scan whose reply is lost tells door staff what to do, not to look in My Tickets", async ({ page }) => {
  await login(page, "staff");
  await page.route("**/api/v1/ticket-validations", (route) => route.abort());
  await page.goto("/dashboard/validate-qr");
  await page.getByRole("button", { name: /manual/i }).click();
  await page.getByRole("textbox").fill("11111111-1111-4111-8111-111111111111");
  await page.getByRole("button", { name: "Validate Ticket" }).click();
  await expect(page.getByText("We couldn't confirm this check-in.")).toBeVisible();
  await expect(page.getByText("My Tickets")).toHaveCount(0);
});
