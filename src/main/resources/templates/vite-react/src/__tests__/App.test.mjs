import { describe, expect, it } from "vitest";
import { parseGreetForm } from "../Validation.res.mjs";
import { make as App } from "../App.res.mjs";

describe("App", () => {
  it("is a function component", () => {
    expect(typeof App).toBe("function");
  });
});

describe("greet form validation", () => {
  it("trims the name before checking the length", () => {
    const name = "a".repeat(80);
    expect(parseGreetForm(`  ${name}  `)).toEqual({ TAG: "Ok", _0: { name } });
  });

  it.each(["", " \t ", "a".repeat(81)])("rejects invalid input %j", (input) => {
    const result = parseGreetForm(input);
    expect(result.TAG).toBe("Error");
    expect(result._0).toMatch(/\S/);
  });
});
