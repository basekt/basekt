import { describe, expect, it } from "vitest"
import { labelOf } from "@/forms/reference-picker"
import { authors } from "@/test/fixtures"

describe("labelOf", () => {
  it("names a record by its first searchable text field, and never by its id", () => {
    expect(labelOf(authors, { id: "ursula-le-guin", name: "Ursula K. Le Guin" })).toBe("Ursula K. Le Guin")
    expect(labelOf({ ...authors, fields: [], searchable: ["id"] }, { id: "ursula-le-guin" })).toBeNull()
  })
})
