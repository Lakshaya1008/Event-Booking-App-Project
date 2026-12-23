import { expect, test } from "@playwright/test";
import { post, purchase } from "../support/api";
import { eventually, scalar } from "../support/db";
import { DEMO } from "../support/env";
import { demoToken } from "../support/keycloak";

test.describe.configure({ mode: "serial" });

test("25 buyers at once for 5 remaining tickets: exactly 5 are sold, the rest are refused, nothing is oversold", async ({ request }) => {
  const organizer = await demoToken(request, "organizer");
  const attendee = await demoToken(request, "attendee");

  const typeName = `E2E limited ${Date.now()}`;
  const created = await post(request, `/api/v1/events/${DEMO.event}/ticket-types`, organizer, {
    name: typeName, price: 10, totalAvailable: 5,
  });
  expect(created.status()).toBe(201);
  const typeId: string = (await created.json()).id;

  const results = await Promise.all(
    Array.from({ length: 25 }, () => purchase(request, attendee, DEMO.event, typeId, 1)),
  );
  const statuses = results.map((r) => r.status());
  const sold = statuses.filter((s) => s === 201).length;
  const refused = statuses.filter((s) => s >= 400 && s < 500).length;

  expect(sold).toBe(5);
  expect(refused).toBe(20);
  expect(scalar(`select count(*) from tickets where ticket_type_id = '${typeId}'`)).toBe("5");
  expect(scalar(`select count(*) from tickets where ticket_type_id = '${typeId}' and status <> 'CANCELLED'`)).toBe("5");

  // Audit entries are really persisted: one TICKET_PURCHASED row per successful purchase.
  const audited = await eventually(
    `select count(*) from audit_logs where action = 'TICKET_PURCHASED' and actor_id = '${DEMO.users.attendee.id}' and details like 'ticketType=${typeName},%'`,
    "5",
  );
  expect(audited).toBe("5");
});

test("a purchase with a bad quantity is refused with 400 and sells nothing", async ({ request }) => {
  const attendee = await demoToken(request, "attendee");
  const before = scalar(`select count(*) from tickets where ticket_type_id = '${DEMO.general}'`);
  for (const quantity of [0, 11, -1]) {
    expect((await purchase(request, attendee, DEMO.event, DEMO.general, quantity)).status(), `quantity ${quantity}`).toBe(400);
  }
  expect(scalar(`select count(*) from tickets where ticket_type_id = '${DEMO.general}'`)).toBe(before);
});

test("staff cannot buy tickets (role check) and the attendee's own list shows what was bought", async ({ request }) => {
  const staff = await demoToken(request, "staff");
  expect((await purchase(request, staff, DEMO.event, DEMO.general, 1)).status()).toBe(403);

  const attendee = await demoToken(request, "attendee");
  const bought = await purchase(request, attendee, DEMO.event, DEMO.general, 2);
  expect(bought.status()).toBe(201);
  const ids = (await bought.json()).map((t: any) => t.id);
  expect(ids).toHaveLength(2);
  const list = await request.get("http://localhost:8081/api/v1/tickets?size=50&sort=createdAt,desc", {
    headers: { Authorization: `Bearer ${attendee}` },
  });
  expect(list.status()).toBe(200);
  const listed = (await list.json()).content.map((t: any) => t.id);
  expect(listed).toEqual(expect.arrayContaining(ids));
});
