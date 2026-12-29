import { scalar } from "./db";

// Shared rate limits live in the database, so an earlier run would still count against this one.
export default function globalSetup() {
  scalar("TRUNCATE rate_limit_buckets");
}
