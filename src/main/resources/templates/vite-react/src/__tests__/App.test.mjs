import { describe, expect, it } from "vitest";
import { make as App } from "../App.res.mjs";
import { parseGreetForm } from "../Validation.res.mjs";

describe("App", () => {
  it("is a function component", () => {
    expect(typeof App).toBe("function");
  });
});

describe("selected validation library", () => {
  it("trims a valid name", () => {
    expect(parseGreetForm("  Ada  ")).toEqual({ TAG: "Ok", _0: { name: "Ada" } });
  });

  it("rejects whitespace-only input with a useful error", () => {
    const result = parseGreetForm(" \t ");
    expect(result.TAG).toBe("Error");
    expect(result._0).toMatch(/\S/);
  });

  it("accepts 80 characters and rejects 81", () => {
    expect(parseGreetForm("a".repeat(80)).TAG).toBe("Ok");
    expect(parseGreetForm("a".repeat(81)).TAG).toBe("Error");
  });
});
