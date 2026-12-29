import { expect, Page, test } from "@playwright/test";
import { purchase } from "../support/api";
import { scalar } from "../support/db";
import { DEMO, DEMO_PASSWORD, DemoRole, WEB } from "../support/env";
import { demoToken } from "../support/keycloak";

test.describe.configure({ mode: "serial" });

/** Real browser login through the real Keycloak login page. */
async function login(page: Page, role: DemoRole) {
  await page.goto("/login");
  await page.locator("#username").fill(DEMO.users[role].email);
  await page.locator("#password").fill(DEMO_PASSWORD());
  await page.locator("#kc-login").click();
  await page.waitForURL(`${WEB}/**`);
}

test("attendee logs in and sees their tickets page, but is turned away from organizer pages", async ({ page }) => {
  await login(page, "attendee");
  await page.goto("/dashboard/tickets");
  await expect(page.getByRole("heading", { name: "Your Tickets" })).toBeVisible();
  await page.goto("/dashboard/events");
  await expect(page).not.toHaveURL(/dashboard\/events/);
  await expect(page.getByRole("heading", { name: "Your Events" })).toHaveCount(0);
});

test("organizer logs in and sees their events list including the seeded event", async ({ page }) => {
  await login(page, "organizer");
  await page.goto("/dashboard/events");
  await expect(page.getByRole("heading", { name: "Your Events" })).toBeVisible();
  await expect(page.getByText(DEMO.eventName).first()).toBeVisible();
});

test("staff logs in and gets the ticket validation page, but not the organizer list", async ({ page }) => {
  await login(page, "staff");
  await page.goto("/dashboard/validate-qr");
  await expect(page.getByRole("button", { name: "Switch to Manual Entry" })).toBeVisible();
  await page.goto("/dashboard/events");
  await expect(page.getByRole("heading", { name: "Your Events" })).toHaveCount(0);
});

test("admin logs in through Keycloak but the web app has no page for the ADMIN role", async ({ page }) => {
  await login(page, "admin");
  await page.goto("/dashboard/tickets");
  await expect(page.getByRole("heading", { name: "Your Tickets" })).toHaveCount(0);
  await expect(page).not.toHaveURL(/dashboard\//);
});

test("attendee buys a ticket in the browser: confirmation shown and the ticket exists in the database", async ({ page }) => {
  const before = Number(scalar(`select count(*) from tickets where purchaser_id = '${DEMO.users.attendee.id}'`));
  await login(page, "attendee");
  await page.goto(`/events/${DEMO.event}`);
  await expect(page.getByRole("heading", { name: DEMO.eventName })).toBeVisible();
  await page.getByRole("heading", { name: "General admission" }).first().click();
  await page.getByRole("button", { name: "Purchase Ticket" }).click();
  await expect(page.getByRole("heading", { name: "Purchase Tickets" })).toBeVisible();
  await page.getByRole("button", { name: /^Purchase 1 Ticket$/ }).click();
  await expect(page.getByText("Thank you!")).toBeVisible();
  await expect(page.getByText("1 ticket purchased")).toBeVisible();

  expect(Number(scalar(`select count(*) from tickets where purchaser_id = '${DEMO.users.attendee.id}'`))).toBe(before + 1);
});

test("an event whose sales are closed offers no purchase", async ({ page }) => {
  await page.route(`**/api/v1/published-events/${DEMO.event}`, async (route) => {
    const response = await route.fetch();
    await route.fulfill({ response, json: { ...(await response.json()), salesOpen: false } });
  });
  await page.goto(`/events/${DEMO.event}`);
  await expect(page.getByRole("button", { name: "Sales have closed" })).toBeDisabled();
  await expect(page.getByRole("button", { name: "Purchase Ticket" })).toHaveCount(0);
});

test("staff scans a ticket in the browser: page says VALID TICKET and the database has one VALID scan", async ({ page, request }) => {
  const attendee = await demoToken(request, "attendee");
  const bought = await purchase(request, attendee, DEMO.event, DEMO.general, 1);
  expect(bought.status()).toBe(201);
  const ticketId: string = (await bought.json())[0].id;

  await login(page, "staff");
  await page.goto("/dashboard/validate-qr");
  await page.getByRole("button", { name: "Switch to Manual Entry" }).click();
  await page.getByPlaceholder("Enter ticket UUID for manual validation").fill(ticketId);
  await page.getByRole("button", { name: "Validate Ticket" }).click();
  await expect(page.getByText("VALID TICKET")).toBeVisible();

  expect(scalar(`select count(*) from ticket_validations where ticket_id = '${ticketId}' and status = 'VALID'`)).toBe("1");
  expect(scalar(`select status from tickets where id = '${ticketId}'`)).toBe("VALIDATED");
});
