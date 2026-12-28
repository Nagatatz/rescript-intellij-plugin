import { describe, expect, it } from "vitest";
import { parseCreateUserInput } from "../Validation.res.mjs";
import { app } from "../Server.res.mjs";

describe("Hono server", () => {
  it("GET /health returns 200 with a JSON status", async () => {
    const res = await app.request("/health");
    expect(res.status).toBe(200);
    const body = await res.json();
    expect(body).toEqual({ status: "ok" });
  });

  it("returns an error when the schema rejects a missing email", () => {
    const result = parseCreateUserInput({ name: "Ada" });
    expect(result.TAG).toBe("Error");
    expect(result._0).toMatch(/\S/);
  });
});
