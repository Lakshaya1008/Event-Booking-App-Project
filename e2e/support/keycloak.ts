import { APIRequestContext } from "@playwright/test";
import { CLIENT_ID, DEMO, DEMO_PASSWORD, DemoRole, KEYCLOAK, KEYCLOAK_ADMIN_PASSWORD, REALM } from "./env";

/** Real login against the real Keycloak (password grant of the demo client). Returns the access token. */
export async function tokenFor(request: APIRequestContext, email: string, password: string): Promise<string> {
  const res = await request.post(`${KEYCLOAK}/realms/${REALM}/protocol/openid-connect/token`, {
    form: { grant_type: "password", client_id: CLIENT_ID, username: email, password, scope: "openid email profile" },
  });
  if (res.status() !== 200) throw new Error(`login failed for ${email}: ${res.status()} ${await res.text()}`);
  return (await res.json()).access_token;
}

export const demoToken = (request: APIRequestContext, role: DemoRole) =>
  tokenFor(request, DEMO.users[role].email, DEMO_PASSWORD());

export function claims(token: string): Record<string, any> {
  return JSON.parse(Buffer.from(token.split(".")[1], "base64url").toString("utf8"));
}

async function adminToken(request: APIRequestContext): Promise<string> {
  const res = await request.post(`${KEYCLOAK}/realms/master/protocol/openid-connect/token`, {
    form: { grant_type: "password", client_id: "admin-cli", username: "admin", password: KEYCLOAK_ADMIN_PASSWORD() },
  });
  if (res.status() !== 200) throw new Error(`Keycloak admin login failed: ${res.status()}`);
  return (await res.json()).access_token;
}

/**
 * Creates an account directly in Keycloak (as if made in the admin console), bypassing the application,
 * so it has no row in the application's database. Returns its id.
 */
export async function createKeycloakOnlyUser(
  request: APIRequestContext, email: string, password: string, realmRole = "ATTENDEE",
): Promise<string> {
  const headers = { Authorization: `Bearer ${await adminToken(request)}` };
  const create = await request.post(`${KEYCLOAK}/admin/realms/${REALM}/users`, {
    headers,
    data: {
      username: email, email, firstName: "Console", lastName: "Created", enabled: true, emailVerified: true,
      credentials: [{ type: "password", value: password, temporary: false }],
    },
  });
  if (create.status() !== 201) throw new Error(`could not create Keycloak user: ${create.status()} ${await create.text()}`);
  const id = create.headers()["location"].split("/").pop()!;
  const role = await (await request.get(`${KEYCLOAK}/admin/realms/${REALM}/roles/${realmRole}`, { headers })).json();
  const map = await request.post(`${KEYCLOAK}/admin/realms/${REALM}/users/${id}/role-mappings/realm`, { headers, data: [role] });
  if (map.status() !== 204) throw new Error(`could not map role: ${map.status()} ${await map.text()}`);
  return id;
}
