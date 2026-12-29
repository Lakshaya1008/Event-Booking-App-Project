import { expect, test } from "@playwright/test";
import { purchase } from "../support/api";
import { scalar } from "../support/db";
import { DEMO, DEMO_PASSWORD } from "../support/env";
import { demoToken } from "../support/keycloak";
import { currentToken, login, visit } from "../support/login";

test.describe.configure({ mode: "serial" });

test("attendee logs in and sees their tickets page, but is turned away from organizer pages", async ({ page }) => {
  await login(page, "attendee");
  await visit(page, "/dashboard/tickets");
  await expect(page.getByRole("heading", { name: "Your Tickets" })).toBeVisible();
  await visit(page, "/dashboard/events");
  await expect(page.getByRole("heading", { name: "Not allowed" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Your Events" })).toHaveCount(0);
});

test("organizer logs in and sees their events list including the seeded event", async ({ page }) => {
  await login(page, "organizer");
  await visit(page, "/dashboard/events");
  await expect(page.getByRole("heading", { name: "Your Events" })).toBeVisible();
  await expect(page.getByText(DEMO.eventName).first()).toBeVisible();
});

test("staff logs in and gets the ticket validation page, but not the organizer list", async ({ page }) => {
  await login(page, "staff");
  await visit(page, "/dashboard/validate-qr");
  await expect(page.getByRole("button", { name: "Switch to Manual Entry" })).toBeVisible();
  await visit(page, "/dashboard/events");
  await expect(page.getByRole("heading", { name: "Not allowed" })).toBeVisible();
});

test("admin logs in through Keycloak but the web app has no page for the ADMIN role", async ({ page }) => {
  await login(page, "admin");
  await visit(page, "/dashboard/tickets");
  await expect(page.getByRole("heading", { name: "Not allowed" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Your Tickets" })).toHaveCount(0);
});

test("attendee buys a ticket in the browser: confirmation shown and the ticket exists in the database", async ({ page }) => {
  const before = Number(scalar(`select count(*) from tickets where purchaser_id = '${DEMO.users.attendee.id}'`));
  await login(page, "attendee");
  await visit(page, `/events/${DEMO.event}`);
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
  await visit(page, "/dashboard/validate-qr");
  await page.getByRole("button", { name: "Switch to Manual Entry" }).click();
  await page.getByPlaceholder("Enter ticket UUID for manual validation").fill(ticketId);
  await page.getByRole("button", { name: "Validate Ticket" }).click();
  await expect(page.getByText("VALID TICKET")).toBeVisible();

  expect(scalar(`select count(*) from ticket_validations where ticket_id = '${ticketId}' and status = 'VALID'`)).toBe("1");
  expect(scalar(`select status from tickets where id = '${ticketId}'`)).toBe("VALIDATED");
});

test("no token is left in the browser's storage, and a reload comes back to the same page", async ({ page }) => {
  await login(page, "attendee");
  await visit(page, "/dashboard/tickets");
  await expect(page.getByRole("heading", { name: "Your Tickets" })).toBeVisible();
  const stored = await page.evaluate(() => JSON.stringify([{ ...localStorage }, { ...sessionStorage }]));
  expect(currentToken(page)).not.toBe("");
  expect(stored).not.toContain(currentToken(page));
  expect(stored).not.toContain("refresh_token");
  await page.reload();
  await expect(page.getByRole("heading", { name: "Your Tickets" })).toBeVisible();
  await expect(page).toHaveURL(/\/dashboard\/tickets$/);
});

test("Log in on an event page comes back to that event", async ({ page }) => {
  await page.goto(`/events/${DEMO.event}`);
  await page.getByRole("button", { name: "Log in" }).click();
  await page.locator("#username").fill(DEMO.users.attendee.email);
  await page.locator("#password").fill(DEMO_PASSWORD());
  await page.locator("#kc-login").click();
  await expect(page.getByRole("button", { name: "Dashboard" })).toBeVisible();
  await expect(page).toHaveURL(new RegExp(`/events/${DEMO.event}$`));
});

test("an address with no page says so", async ({ page }) => {
  await page.goto("/no-such-page");
  await expect(page.getByRole("heading", { name: "Not found" })).toBeVisible();
});

test("a page that breaks keeps the header and shows no error text", async ({ page }) => {
  await page.route(`**/api/v1/published-events/${DEMO.event}`, (route) =>
    route.fulfill({ json: { name: "Broken", venue: "Hall", ticketTypes: 5 } }),
  );
  await page.goto(`/events/${DEMO.event}`);
  await expect(page.getByRole("heading", { name: "Something went wrong" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Calvori" })).toBeVisible();
  await expect(page.getByText("is not a function")).toHaveCount(0);
});
