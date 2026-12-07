import { screen, waitFor, within } from "@testing-library/react"
import userEvent from "@testing-library/user-event"
import { describe, expect, it, vi } from "vitest"
import { apiError, authors, books, fakeFetch, gallerySchema, helpDeskSchema, librarySchema, page, switchboardSchema } from "@/test/fixtures"
import { renderPanel } from "@/test/render"
import { shortId } from "@/components/list-view"

const library = [
  { id: "b1", title: "Dune", pages: 412, fee: "1.50", lendable: true, authorId: "a1" },
  { id: "b2", title: "Emma", pages: 320, fee: "0.75", lendable: false, authorId: null },
]

describe("the list view", () => {
  it("renders columns, rows and the total from the schema", async () => {
    const fetch = fakeFetch(({ url }) => {
      if (url.pathname === "/admin/api/schema") return { body: librarySchema }
      if (url.pathname === "/admin/api/resources/books/records") return { body: page(library, 7, "next-1") }
    })
    renderPanel("/admin/r/books", fetch)

    const table = await screen.findByRole("table")
    const headers = within(table).getAllByRole("columnheader").map((h) => h.textContent)
    expect(headers).toEqual(["", "ID", "Title", "Pages", "Fee", "Lendable", "Author"])
    expect(await within(table).findByText("Dune")).toBeInTheDocument()
    expect(within(table).getByRole("link", { name: "a1" })).toHaveAttribute("href", "/admin/r/authors/a1")
    expect(within(table).getByText("No")).toBeInTheDocument()
    expect(screen.getByText("1–2 of 7")).toBeInTheDocument()
    expect(screen.getByRole("link", { name: /new/i })).toHaveAttribute("href", "/admin/r/books/new")
    expect(screen.getByRole("navigation", { name: "Resources" })).toHaveTextContent("BooksAuthors")
  })

  it("shortens the ids of a declared format, badges the column, and shows other ids whole", async () => {
    expect(shortId("67b47e9f26f61a5a182eccc1", "objectId")).toBe("…182eccc1")
    expect(shortId("3f1c9a2e-77b0-4c1d-9e8a-5b6c7d8e9f01", "uuid")).toBe("…7d8e9f01")
    expect(shortId("67b47e9f26f61a5a182eccc1", null)).toBe("67b47e9f26f61a5a182eccc1")
    expect(shortId("course-weights:let-prof-ed", undefined)).toBe("course-weights:let-prof-ed")
    // A record written around the API keeps an id of another shape: it shows whole.
    expect(shortId("let-prof-ed", "objectId")).toBe("let-prof-ed")
    const long = "67b47e9f26f61a5a182eccc1"
    const schema = { ...librarySchema, resources: librarySchema.resources.map((r) => (r.name === "books" ? { ...r, id: { ...r.id, format: "objectId" as const } } : r)) }
    const fetch = fakeFetch(({ url }) => {
      if (url.pathname === "/admin/api/schema") return { body: schema }
      if (url.pathname === "/admin/api/resources/books/records") return { body: page([{ ...library[0]!, id: long }], 1, null) }
    })
    renderPanel("/admin/r/books", fetch)

    const table = await screen.findByRole("table")
    expect(within(table).getAllByRole("columnheader")[1]).toHaveTextContent("IDObjectId")
    const link = await within(table).findByRole("link", { name: long })
    expect(link).toHaveTextContent("…182eccc1")
    await userEvent.hover(link)
    expect(await screen.findByRole("tooltip")).toHaveTextContent(long)
  })

  it("names a referenced record by the label the page sent, and keeps its id as the link's title", async () => {
    const fetch = fakeFetch(({ url }) => {
      if (url.pathname === "/admin/api/schema") return { body: librarySchema }
      if (url.pathname === "/admin/api/resources/books/records") {
        return { body: page(library, 2, null, { authors: { a1: "Herbert, Frank" } }) }
      }
    })
    renderPanel("/admin/r/books", fetch)

    const table = await screen.findByRole("table")
    const author = await within(table).findByRole("link", { name: "Herbert, Frank" })
    expect(author).toHaveAttribute("href", "/admin/r/authors/a1")
    expect(author).toHaveAttribute("title", "a1")
  })

  it("names a record's references on its own page, asking the labels route", async () => {
    const fetch = fakeFetch(({ url }) => {
      if (url.pathname === "/admin/api/schema") return { body: librarySchema }
      if (url.pathname === "/admin/api/resources/books/records/b1") return { body: library[0] }
      if (url.pathname === "/admin/api/resources/authors/labels") return { body: { labels: { a1: "Herbert, Frank" } } }
    })
    renderPanel("/admin/r/books/b1", fetch)

    expect(await screen.findByText(/Herbert, Frank/)).toBeInTheDocument()
    expect(fetch.calls.some((call) => call.url.pathname === "/admin/api/resources/authors/labels" && call.url.searchParams.getAll("id").includes("a1"))).toBe(true)
  })

  it("pages with the cursor, and searches, sorts and filters through the URL", async () => {
    const user = userEvent.setup()
    const fetch = fakeFetch(({ url }) => {
      if (url.pathname === "/admin/api/schema") return { body: librarySchema }
      if (url.pathname !== "/admin/api/resources/books/records") return undefined
      return url.searchParams.get("cursor") === "next-1" ? { body: page([library[1]], 3) } : { body: page([library[0]], 3, "next-1") }
    })
    renderPanel("/admin/r/books", fetch)

    await user.click(await screen.findByRole("button", { name: /next/i }))
    expect(await screen.findByText("2–2 of 3")).toBeInTheDocument()
    expect(fetch.calls.at(-1)!.url.searchParams.get("cursor")).toBe("next-1")

    await user.type(screen.getByRole("searchbox", { name: "Search" }), "dune{Enter}")
    await waitFor(() => expect(fetch.calls.at(-1)!.url.searchParams.get("search")).toBe("dune"))
    expect(fetch.calls.at(-1)!.url.searchParams.has("cursor")).toBe(false)
    expect(location.search).toBe("?search=dune")

    await user.click(screen.getByRole("button", { name: "Fee" }))
    await waitFor(() => expect(fetch.calls.at(-1)!.url.searchParams.get("sort")).toBe("fee"))
    await user.click(screen.getByRole("button", { name: "Fee" }))
    await waitFor(() => expect(fetch.calls.at(-1)!.url.searchParams.get("sort")).toBe("-fee"))
    expect(screen.getByRole("columnheader", { name: "Fee" })).toHaveAttribute("aria-sort", "descending")
  })

  it("leaves out create for a read-only caller, and shows enums and instants", async () => {
    const fetch = fakeFetch(({ url }) => {
      if (url.pathname === "/admin/api/schema") return { body: helpDeskSchema }
      if (url.pathname === "/admin/api/resources/tickets/records") {
        return { body: page([{ id: "t1", subject: "Printer jam", state: "waiting", openedAt: "2026-03-01T09:30:00Z", views: 3 }], null) }
      }
    })
    renderPanel("/admin/r/tickets", fetch)

    expect(await screen.findByText("Printer jam")).toBeInTheDocument()
    expect(screen.getByText("waiting")).toHaveAttribute("data-slot", "badge")
    expect(screen.queryByRole("link", { name: /new/i })).not.toBeInTheDocument()
    expect(screen.getByText("1–1")).toBeInTheDocument()
  })

  it("explains a forbidden list and an invalid query", async () => {
    let answer = { status: 403, body: apiError("forbidden", "Your roles can't read 'books'.") }
    const fetch = fakeFetch(({ url }) => {
      if (url.pathname === "/admin/api/schema") return { body: librarySchema }
      if (url.pathname === "/admin/api/resources/books/records") return answer
    })
    renderPanel("/admin/r/books", fetch)
    expect(await screen.findByText("You don't have access")).toBeInTheDocument()
    expect(screen.getByText("Your roles can't read 'books'.")).toBeInTheDocument()

    answer = { status: 400, body: apiError("invalid_query", "Unknown field 'colour'.") }
    await userEvent.click(screen.getByRole("link", { name: "Authors" }))
    await userEvent.click(screen.getByRole("link", { name: "Books" }))
    expect(await screen.findByText("Unknown field 'colour'.")).toBeInTheDocument()
  })

  it("bulk deletes the selection and lists what the API refused", async () => {
    const user = userEvent.setup()
    let rows = library
    const fetch = fakeFetch(({ url, body }) => {
      if (url.pathname === "/admin/api/schema") return { body: librarySchema }
      if (url.pathname === "/admin/api/resources/books/records") return { body: page(rows) }
      if (url.pathname === "/admin/api/resources/books/bulk-delete") {
        rows = rows.filter((r) => r.id !== "b1")
        expect(body).toEqual({ ids: ["b1", "b2"] })
        return { body: { deleted: ["b1"], failed: [{ id: "b2", error: apiError("rejected", "Emma is on loan.") }] } }
      }
    })
    renderPanel("/admin/r/books", fetch)

    await user.click(await screen.findByRole("checkbox", { name: "Select all on this page" }))
    expect(screen.getByRole("toolbar", { name: "Selected records" })).toHaveTextContent("2 selected")
    await user.click(within(screen.getByRole("toolbar")).getByRole("button", { name: /delete/i }))
    await user.click(await screen.findByRole("button", { name: "Delete" }))

    expect(await screen.findByText("1 not deleted")).toBeInTheDocument()
    expect(screen.getByText(/Emma is on loan\./)).toBeInTheDocument()
    await waitFor(() => expect(screen.queryByText("Dune")).not.toBeInTheDocument())
    expect(screen.getByRole("checkbox", { name: "Select b2" })).toBeChecked()
  })

  it("keeps deleted records apart: restores them, or deletes them for good", async () => {
    const user = userEvent.setup()
    const deletedAt = { name: "deletedAt", type: "instant" as const, required: false, values: null, target: null, rules: [], bucket: null, scopedValues: null, auto: { kind: "deletedAt" as const }, list: false, markdown: null, fields: null, itemIds: false }
    const kept = { ...books, deletedField: "deletedAt", fields: [...books.fields, deletedAt] }
    let live = [library[1]!]
    let gone = [{ ...library[0]!, deletedAt: "2026-12-01T08:00:00Z" }]
    const fetch = fakeFetch(({ url, body }) => {
      if (url.pathname === "/admin/api/schema") return { body: { ...librarySchema, resources: [kept, authors] } }
      if (url.pathname === "/admin/api/resources/books/records") return { body: page(url.searchParams.get("deleted") === "only" ? gone : live) }
      if (url.pathname === "/admin/api/resources/books/bulk-delete") {
        if ((body as { permanent?: boolean }).permanent) gone = []
        else [live, gone] = [[], [...gone, { ...library[1]!, deletedAt: "2026-12-02T08:00:00Z" }]]
        return { body: { deleted: ["b2"], failed: [] } }
      }
      if (url.pathname === "/admin/api/resources/books/bulk-restore") {
        expect(body).toEqual({ ids: ["b1", "b2"] })
        ;[live, gone] = [[library[0]!], gone.filter((r) => r.id === "b2")]
        return { body: { restored: ["b1"], failed: [{ id: "b2", error: apiError("conflict", "Restore 'authors/a9' first.") }] } }
      }
    })
    renderPanel("/admin/r/books", fetch)

    // The live records leave out the deletion time, which none of them has.
    const table = await screen.findByRole("table")
    expect(within(table).getAllByRole("columnheader").map((h) => h.textContent)).not.toContain("Deleted at")
    await user.click(await within(table).findByRole("checkbox", { name: "Select b2" }))
    await user.click(within(screen.getByRole("toolbar")).getByRole("button", { name: /delete/i }))
    expect(await screen.findByText(/moves them to the deleted books, where they can be restored/)).toBeInTheDocument()
    await user.click(screen.getByRole("button", { name: "Delete" }))
    await waitFor(() => expect(screen.queryByText("Emma")).not.toBeInTheDocument())

    await user.click(screen.getByRole("button", { name: "Deleted" }))
    expect(await screen.findByText("Dune")).toBeInTheDocument()
    expect(fetch.calls.some((call) => call.url.searchParams.get("deleted") === "only")).toBe(true)
    expect(within(screen.getByRole("table")).getAllByRole("columnheader").map((h) => h.textContent)).toContain("Deleted at")
    // A deleted record has no page, and the deleted records take no new one.
    expect(screen.queryByRole("link", { name: "b1" })).not.toBeInTheDocument()
    expect(screen.queryByRole("link", { name: /new/i })).not.toBeInTheDocument()

    await user.click(screen.getByRole("checkbox", { name: "Select all on this page" }))
    await user.click(within(screen.getByRole("toolbar")).getByRole("button", { name: "Restore" }))
    expect(await screen.findByText("1 not restored")).toBeInTheDocument()
    expect(screen.getByText(/Restore 'authors\/a9' first\./)).toBeInTheDocument()
    await waitFor(() => expect(screen.queryByText("Dune")).not.toBeInTheDocument())

    await user.click(within(screen.getByRole("toolbar")).getByRole("button", { name: "Delete forever" }))
    expect(await screen.findByText(/removes them from books for good/)).toBeInTheDocument()
    await user.click(screen.getByRole("button", { name: "Delete forever" }))
    expect(await screen.findByText("No deleted records.")).toBeInTheDocument()
    expect(fetch.calls.filter((call) => call.url.pathname.endsWith("/bulk-delete")).map((call) => call.body)).toEqual([
      { ids: ["b2"] },
      { ids: ["b2"], permanent: true },
    ])
  })

  it("shows no deleted records to a caller who may not delete", async () => {
    const kept = { ...books, deletedField: "deletedAt", operations: ["read" as const] }
    const fetch = fakeFetch(({ url }) => {
      if (url.pathname === "/admin/api/schema") return { body: { ...librarySchema, resources: [kept, authors] } }
      if (url.pathname === "/admin/api/resources/books/records") return { body: page(library) }
    })
    renderPanel("/admin/r/books?deleted=only", fetch)

    expect(await screen.findByText("Dune")).toBeInTheDocument()
    expect(screen.queryByRole("group", { name: "Records shown" })).not.toBeInTheDocument()
  })

  it("lists a read-only resource with no edit controls, and offers only the filters and sorts it takes", async () => {
    const user = userEvent.setup()
    const fetch = fakeFetch(({ url }) => {
      if (url.pathname === "/admin/api/schema") return { body: switchboardSchema }
      if (url.pathname === "/admin/api/resources/callers/records") return { body: page([{ id: "c1", name: "Ana", line: "sales", waitedSeconds: 40 }], null) }
    })
    renderPanel("/admin/r/callers", fetch)

    expect(await screen.findByText("Ana")).toBeInTheDocument()
    expect(screen.getByText("Read-only")).toHaveAttribute("data-slot", "badge")
    expect(screen.queryByRole("link", { name: /new/i })).not.toBeInTheDocument()
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument()
    expect(screen.getByRole("button", { name: "Waited seconds" })).toBeInTheDocument()
    expect(screen.queryByRole("button", { name: "Name" })).not.toBeInTheDocument()
    expect(screen.getByRole("searchbox", { name: "Search" })).toBeInTheDocument()

    await user.click(screen.getByRole("button", { name: /filter/i }))
    const form = screen.getByRole("form", { name: "New filter" })
    expect(within(form).getByRole("combobox", { name: "Field" })).toHaveTextContent("Name")
    expect(within(form).getByRole("combobox", { name: "Operator" })).toHaveTextContent("contains")
  })

  it("exports CSV with the list's parameters, and offers no selection without delete", async () => {
    const fetch = fakeFetch(({ url }) => {
      if (url.pathname === "/admin/api/schema") return { body: helpDeskSchema }
      if (url.pathname === "/admin/api/resources/tickets/records") return { body: page([{ id: "t1", subject: "Printer jam", state: "open", openedAt: null, views: 1 }]) }
      if (url.pathname === "/admin/api/resources/tickets/export.csv") return { body: "id,subject" }
    })
    URL.createObjectURL = vi.fn(() => "blob:csv")
    URL.revokeObjectURL = vi.fn()
    renderPanel("/admin/r/tickets?state=open&sort=-openedAt", fetch)

    expect(await screen.findByText("Printer jam")).toBeInTheDocument()
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole("button", { name: /export csv/i }))
    await waitFor(() => expect(URL.createObjectURL).toHaveBeenCalled())
    const exported = fetch.calls.find((c) => c.url.pathname.endsWith("export.csv"))!
    expect([...exported.url.searchParams]).toEqual([["state", "open"], ["sort", "-openedAt"]])
  })

  it("renders cards with a Grid/Table toggle and opens a split inspector without sending UI params to the API", async () => {
    const user = userEvent.setup()
    let rows = [
      { id: "p1", title: "Metropolis", artist: "Schulz-Neudamm", era: "deco", imageUrl: "/media/p1.png" },
      { id: "p2", title: "Bauhaus", artist: "Schmidt", era: "modern", imageUrl: "javascript:alert(1)" },
    ]
    const fetch = fakeFetch(({ method, url, body }) => {
      if (url.pathname === "/admin/api/schema") return { body: gallerySchema }
      if (url.pathname === "/admin/api/resources/posters/records") {
        expect(url.searchParams.has("_view")).toBe(false)
        expect(url.searchParams.has("_inspect")).toBe(false)
        return { body: page(rows) }
      }
      if (url.pathname === "/admin/api/resources/posters/records/p1" && method === "GET") {
        return { body: rows[0] }
      }
      if (url.pathname === "/admin/api/resources/posters/records/p1" && method === "PATCH") {
        rows = [{ ...rows[0], ...(body as object) }, rows[1]]
        return { body: rows[0] }
      }
    })
    renderPanel("/admin/r/posters", fetch)

    const cards = await screen.findByRole("list", { name: "Posters cards" })
    expect(within(cards).getByText("Metropolis")).toBeInTheDocument()
    expect(within(cards).getByText("Schulz-Neudamm")).toBeInTheDocument()
    expect(within(cards).getByText("deco")).toHaveAttribute("data-slot", "badge")
    expect(cards.querySelectorAll("img")).toHaveLength(1)
    expect(cards.querySelector("img")).toHaveAttribute("src", "/media/p1.png")

    await user.click(within(cards).getByRole("button", { name: "Metropolis" }))
    const inspector = await screen.findByRole("complementary", { name: "Record inspector" })
    const titleInput = await within(inspector).findByLabelText(/title/i)
    await user.clear(titleInput)
    await user.type(titleInput, "Metropolis Restored")
    await user.click(within(inspector).getByRole("button", { name: /save/i }))
    expect(await within(cards).findByText("Metropolis Restored")).toBeInTheDocument()

    await user.click(within(inspector).getByRole("button", { name: "Close inspector" }))
    expect(screen.queryByRole("complementary", { name: "Record inspector" })).not.toBeInTheDocument()

    const modeGroup = screen.getByRole("group", { name: "View mode" })
    await user.click(within(modeGroup).getByRole("button", { name: "Table" }))
    expect(await screen.findByRole("table")).toBeInTheDocument()
  })

  it("reorders records on orderField and opens a slide-over sheet inspector when detailLayout is sheet", async () => {
    const user = userEvent.setup()
    let rows = [
      { id: "c1", heading: "Preface", position: 1 },
      { id: "c2", heading: "Foundations", position: 2 },
    ]
    const fetch = fakeFetch(({ method, url, body }) => {
      if (url.pathname === "/admin/api/schema") return { body: gallerySchema }
      if (url.pathname === "/admin/api/resources/chapters/records") {
        return { body: page([...rows].sort((a, b) => a.position - b.position)) }
      }
      const match = /^\/admin\/api\/resources\/chapters\/records\/(c\d+)$/.exec(url.pathname)
      if (match && method === "GET") return { body: rows.find((r) => r.id === match[1]) }
      if (match && method === "PATCH") {
        rows = rows.map((r) => (r.id === match[1] ? { ...r, ...(body as object) } : r))
        return { body: rows.find((r) => r.id === match[1]) }
      }
    })
    renderPanel("/admin/r/chapters", fetch)

    const table = await screen.findByRole("table")
    expect(within(table).getByRole("button", { name: "Move c1 up" })).toBeDisabled()
    await user.click(within(table).getByRole("button", { name: "Move c2 up" }))

    await waitFor(() => {
      const patches = fetch.calls.filter((c) => c.method === "PATCH")
      expect(patches).toHaveLength(2)
    })
    await waitFor(() => {
      const dataRows = within(screen.getByRole("table")).getAllByRole("row").slice(1)
      expect(dataRows[0]).toHaveTextContent("Foundations")
      expect(dataRows[1]).toHaveTextContent("Preface")
    })

    await user.click(within(screen.getByRole("table")).getByRole("button", { name: "c2" }))
    const dialog = await screen.findByRole("dialog", { name: "Inspect c2" })
    expect(await within(dialog).findByDisplayValue("Foundations")).toBeInTheDocument()
    await user.click(within(dialog).getByRole("button", { name: "Close inspector" }))
    expect(screen.queryByRole("dialog", { name: "Inspect c2" })).not.toBeInTheDocument()
  })
})
