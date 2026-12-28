import path from "node:path";

// The compose stack's addresses, unless the environment names another stack.
export const WEB = process.env.E2E_WEB_URL || "http://localhost:3000";
export const API = process.env.E2E_API_URL || "http://localhost:8081";
export const KEYCLOAK = process.env.E2E_KEYCLOAK_URL || "http://localhost:9090";
export const REALM = "event-ticket-platform";
export const CLIENT_ID = "event-ticket-platform-app";
export const REPO_ROOT = path.resolve(__dirname, "..", "..");

function required(name: string): string {
  const v = process.env[name];
  if (!v) throw new Error(`${name} must be set (same values as the .env used for docker compose)`);
  return v;
}
export const DEMO_PASSWORD = () => required("DEMO_PASSWORD");
export const KEYCLOAK_ADMIN_PASSWORD = () => required("KEYCLOAK_ADMIN_PASSWORD");

export const DEMO = {
  event: "22222222-2222-4222-8222-000000000001",
  eventName: "Open Air Jazz Night",
  general: "33333333-3333-4333-8333-000000000001",
  front: "33333333-3333-4333-8333-000000000002",
  users: {
    admin: { id: "11111111-1111-4111-8111-000000000001", email: "admin@demo.example" },
    organizer: { id: "11111111-1111-4111-8111-000000000002", email: "organizer@demo.example" },
    staff: { id: "11111111-1111-4111-8111-000000000003", email: "staff@demo.example" },
    attendee: { id: "11111111-1111-4111-8111-000000000004", email: "attendee@demo.example" },
  },
} as const;
export type DemoRole = keyof typeof DEMO.users;
export const PROOF: number = "not a number";
