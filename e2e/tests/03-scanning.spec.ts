import { expect, test } from "@playwright/test";
import { get, post, purchase } from "../support/api";
import { eventually, scalar } from "../support/db";
import { DEMO } from "../support/env";
import { demoToken } from "../support/keycloak";

test.describe.configure({ mode: "serial" });

async function newTicket(request: any): Promise<string> {
  const attendee = await demoToken(request, "attendee");
  const res = await purchase(request, attendee, DEMO.event, DEMO.general, 1);
  expect(res.status()).toBe(201);
  return (await res.json())[0].id;
}
const scan = (request: any, token: string, id: string) =>
  post(request, "/api/v1/ticket-validations", token, { id, method: "MANUAL" });

test("a ticket scanned twice counts as ONE valid scan: second scan is refused, one VALID row", async ({ request }) => {
  const staff = await demoToken(request, "staff");
  const ticket = await newTicket(request);

  const first = await scan(request, staff, ticket);
  expect(first.status()).toBe(200);
  expect((await first.json()).status).toBe("VALID");

  const second = await scan(request, staff, ticket);
  expect(second.status()).toBe(409);

  expect(scalar(`select count(*) from ticket_validations where ticket_id = '${ticket}' and status = 'VALID'`)).toBe("1");
  expect(scalar(`select status from tickets where id = '${ticket}'`)).toBe("VALIDATED");

  // the scan was audited
  const audited = await eventually(
    `select count(*) from audit_logs where action = 'TICKET_VALIDATED' and actor_id = '${DEMO.users.staff.id}' and resource_id = '${ticket}'`,
    "1",
  );
  expect(audited).toBe("1");
});

test("6 scans of the same ticket at the same moment: exactly one is accepted, the database has one VALID row", async ({ request }) => {
  const staff = await demoToken(request, "staff");
  const ticket = await newTicket(request);

  const statuses = (await Promise.all(Array.from({ length: 6 }, () => scan(request, staff, ticket)))).map((r) => r.status());

  expect(statuses.filter((s) => s === 200)).toHaveLength(1);
  expect(statuses.filter((s) => s === 409)).toHaveLength(5);
  expect(scalar(`select count(*) from ticket_validations where ticket_id = '${ticket}' and status = 'VALID'`)).toBe("1");
});

test("an attendee cannot scan, and an unknown ticket is a 404 with no validation row", async ({ request }) => {
  const attendee = await demoToken(request, "attendee");
  const staff = await demoToken(request, "staff");
  const ticket = await newTicket(request);

  expect((await scan(request, attendee, ticket)).status()).toBe(403);
  expect(scalar(`select count(*) from ticket_validations where ticket_id = '${ticket}'`)).toBe("0");

  expect((await scan(request, staff, "00000000-0000-4000-8000-00000000dead")).status()).toBe(404);

  const history = await get(request, `/api/v1/ticket-validations/events/${DEMO.event}`, staff);
  expect(history.status()).toBe(200);
});
