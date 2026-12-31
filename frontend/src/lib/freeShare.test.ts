import { describe, expect, it } from "vitest";
import { isFreeShare } from "./freeShare";

describe("isFreeShare", () => {
  it.each([
    [0, true],
    [1, false],
    [1000, false],
    [null, false],
    [undefined, false],
  ] as const)("%s → %s", (price, expected) => {
    expect(isFreeShare(price)).toBe(expected);
  });
});
