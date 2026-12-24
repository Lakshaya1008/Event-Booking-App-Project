import { expect, Route, test } from "@playwright/test";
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
