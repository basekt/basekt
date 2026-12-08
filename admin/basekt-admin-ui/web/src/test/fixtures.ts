import type { AdminPage, AdminResource, AdminSchema, ApiError, JsonObject } from "@wire"
import type { PanelConfig } from "@/config"

// Two made-up schemas that use the panel differently: a lending library with references and decimals, and a help
// desk with enums, instants and a read-only role. Authors have ids the librarian chooses, such as `ursula-le-guin`.

export const books: AdminResource = {
  name: "books",
  fields: [
    { name: "title", type: "string", required: true, values: null, target: null, rules: [{ kind: "length", min: 1, max: 200 }], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
    { name: "pages", type: "int", required: false, values: null, target: null, rules: [{ kind: "min", value: "1" }], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
    { name: "fee", type: "decimal", required: true, values: null, target: null, rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
    { name: "lendable", type: "bool", required: false, values: null, target: null, rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
    { name: "authorId", type: "reference", required: false, values: null, target: "authors", rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
  ],
  relations: [{ name: "author", kind: "belongsTo", target: "authors", field: "authorId" }],
  operations: ["read", "create", "update", "delete"],
  searchable: ["title", "id"],
  sortable: ["id", "title", "pages", "fee", "lendable", "authorId"],
  group: null,
  links: [],
  id: { source: "generated", rules: [], key: [], format: null },
  actions: [],
  reports: [],
  readOnly: false,
  deletedField: null,
  filters: null,
  view: null,
}

export const authors: AdminResource = {
  name: "authors",
  fields: [{ name: "name", type: "string", required: true, values: null, target: null, rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false }],
  relations: [{ name: "books", kind: "hasMany", target: "books", field: "authorId" }],
  operations: ["read", "create", "update", "delete"],
  searchable: ["name", "id"],
  sortable: ["id", "name"],
  group: null,
  links: [],
  id: { source: "natural", rules: [{ kind: "pattern", regex: "[a-z][a-z-]*", message: "Use lowercase letters and dashes." }], key: [], format: null },
  actions: [],
  reports: [],
  readOnly: false,
  deletedField: null,
  filters: null,
  view: null,
}

export const librarySchema: AdminSchema = { version: 1, caller: { id: "librarian", roles: ["staff"] }, resources: [books, authors] }

export const tickets: AdminResource = {
  name: "tickets",
  fields: [
    { name: "subject", type: "string", required: true, values: null, target: null, rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
    { name: "state", type: "enum", required: true, values: ["open", "waiting", "closed"], target: null, rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
    { name: "openedAt", type: "instant", required: false, values: null, target: null, rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
    { name: "views", type: "long", required: false, values: null, target: null, rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
    { name: "screenshot", type: "file", required: false, values: null, target: null, rules: [], bucket: "screens", scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
  ],
  relations: [],
  operations: ["read"],
  searchable: ["subject", "state", "id"],
  sortable: ["id", "subject", "state", "openedAt", "views", "screenshot"],
  group: null,
  links: [],
  id: { source: "generated", rules: [], key: [], format: null },
  actions: [],
  reports: [
    { name: "ticketsByState", chart: "pie", groupBy: "state", function: "count", field: null, measure: "count", order: "valueDesc", limit: 12, bucket: null, timeZone: null, filters: [], range: null, compare: null },
    { name: "totalViews", chart: "number", groupBy: null, function: "sum", field: "views", measure: "sum_views", order: "valueDesc", limit: 12, bucket: null, timeZone: null, filters: [], range: null, compare: null },
  ],
  readOnly: false,
  deletedField: null,
  filters: null,
  view: null,
}

// The callers waiting on a phone line right now: a read-only resource served by the application's own code, which
// filters by line only, searches names and sorts by how long a caller has waited.
export const callers: AdminResource = {
  name: "callers",
  fields: [
    { name: "name", type: "string", required: true, values: null, target: null, rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
    { name: "line", type: "enum", required: false, values: ["sales", "support"], target: null, rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
    { name: "waitedSeconds", type: "int", required: false, values: null, target: null, rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
  ],
  relations: [],
  operations: ["read"],
  searchable: ["name"],
  sortable: ["waitedSeconds"],
  group: null,
  links: [],
  id: { source: "generated", rules: [], key: [], format: null },
  actions: [{ name: "pickUp", target: "record", input: [], confirm: null, stateField: null, from: null }],
  reports: [],
  readOnly: true,
  deletedField: null,
  filters: [
    { field: "name", operators: ["contains"] },
    { field: "line", operators: ["eq", "in"] },
  ],
  view: null,
}

export const posters: AdminResource = {
  name: "posters",
  fields: [
    { name: "title", type: "string", required: true, values: null, target: null, rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
    { name: "artist", type: "string", required: false, values: null, target: null, rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
    { name: "era", type: "enum", required: false, values: ["deco", "modern", "minimal"], target: null, rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
    { name: "imageUrl", type: "string", required: false, values: null, target: null, rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
  ],
  relations: [],
  operations: ["read", "create", "update", "delete"],
  searchable: ["title", "artist", "id"],
  sortable: ["id", "title", "era"],
  group: "Archive",
  links: [],
  id: { source: "generated", rules: [], key: [], format: null },
  actions: [],
  reports: [],
  readOnly: false,
  deletedField: null,
  filters: null,
  view: {
    cards: { media: "imageUrl", title: "title", subtitle: "artist", badge: "era" },
    detailLayout: "split",
    orderField: null,
    label: null,
    aside: [],
    folded: [],
    listStyles: {},
    icon: null,
  },
}

export const chapters: AdminResource = {
  name: "chapters",
  fields: [
    { name: "heading", type: "string", required: true, values: null, target: null, rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
    { name: "position", type: "int", required: true, values: null, target: null, rules: [], bucket: null, scopedValues: null, auto: null, list: false, markdown: null, fields: null, itemIds: false },
  ],
  relations: [],
  operations: ["read", "create", "update", "delete"],
  searchable: ["heading", "id"],
  sortable: ["id", "heading", "position"],
  group: "Archive",
  links: [],
  id: { source: "generated", rules: [], key: [], format: null },
  actions: [],
  reports: [],
  readOnly: false,
  deletedField: null,
  filters: null,
  view: {
    cards: null,
    detailLayout: "sheet",
    orderField: "position",
    label: null,
    aside: [],
    folded: [],
    listStyles: {},
    icon: null,
  },
}

export const gallerySchema: AdminSchema = { version: 1, caller: { id: "curator", roles: ["curator"] }, resources: [posters, chapters] }

export const helpDeskSchema: AdminSchema = { version: 1, caller: { id: "viewer", roles: ["observer"] }, resources: [tickets] }

export const switchboardSchema: AdminSchema = { version: 1, caller: { id: "agent", roles: ["agent"] }, resources: [tickets, callers] }

export const config: PanelConfig = { path: "/admin", apiPath: "/admin/api", filesPath: "/files", brand: { name: "Test", logo: null }, defaultMode: "light", login: null, provider: null, siteLink: null }

export function page(
  items: JsonObject[],
  total: number | null = items.length,
  nextCursor: string | null = null,
  labels: AdminPage["labels"] = {},
): AdminPage {
  return { items, nextCursor, hasNext: nextCursor != null, total, labels }
}

export function apiError(error: ApiError["error"], message: string, fields: ApiError["fields"] = []): ApiError {
  return { error, message, fields, requestId: null }
}

/** A recorded request. */
export interface Call {
  method: string
  url: URL
  headers: Record<string, string>
  body: unknown
}

type Handler = (call: Call) => { status?: number; body?: unknown } | undefined

/**
 * A fetch that answers from [handler] and records each call. Unhandled calls answer 404 with an ApiError, so a test
 * sees a missing route as a failure.
 */
export function fakeFetch(handler: Handler): typeof fetch & { calls: Call[] } {
  const calls: Call[] = []
  const impl = async (input: RequestInfo | URL, init?: RequestInit) => {
    const call: Call = {
      method: init?.method ?? "GET",
      url: new URL(String(input), "http://panel.test"),
      headers: (init?.headers ?? {}) as Record<string, string>,
      body: typeof init?.body === "string" ? JSON.parse(init.body) : undefined,
    }
    calls.push(call)
    const answer = handler(call) ?? { status: 404, body: apiError("not_found", `No fake for ${call.method} ${call.url.pathname}`) }
    const status = answer.status ?? 200
    return new Response(status === 204 ? null : JSON.stringify(answer.body ?? null), { status, headers: { "Content-Type": "application/json" } })
  }
  return Object.assign(impl as typeof fetch, { calls })
}
