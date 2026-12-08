# Admin API

**The admin API** (`basekt-admin-api`) is JSON only, for a panel to render itself from. It's installed after
`BaseKt`:

```kotlin
install(BaseKtAdmin) { path = "/admin/api" }           // basekt-admin-api
```

| Route under `/admin/api` | What it does |
|---|---|
| `GET /schema` | what the caller may see and do: `"version": 1`, the resources, fields, relations and allowed operations, and whether a resource is [read-only](admin-panel.md#live-read-only-resources) |
| `GET /resources/{name}/records` | a page with a `total`: the same filters, sort and cursor, plus `search`, and the [labels](admin-panel.md#naming-records) of its records and of the records they point to |
| `GET /resources/{name}/labels?id=…&id=…` | the labels of the named records the caller may read |
| `POST`, `GET`, `PATCH`, `DELETE /resources/{name}/records[/{id}]` | create, read, update and delete |
| `POST /resources/{name}/bulk-delete` | deletes several records and reports each one. `"permanent": true` deletes them for good |
| `POST /resources/{name}/records/{id}/restore`, `POST /resources/{name}/bulk-restore` | restore one or several [deleted records](deleted-records.md), reporting each one |
| `GET /resources/{name}/export.csv` | the list as CSV |

`search` finds the records whose text fields contain the text, ignoring case, and the record whose id is the text,
as typed or all in upper or lower case: a code such as `TG9CJ4` is found from `tg9cj4` too, but not from part of
it. `/schema` lists what it looks in as `searchable`: the text fields, then `id`.

On a resource that [keeps its deleted records](deleted-records.md), `/schema` names its `deletedField`, the list,
a record's read and the CSV export take `deleted=only` or `deleted=include`, and a `DELETE` takes `permanent=true`.

It also serves [aggregates](aggregates-reports.md#aggregates) at `GET /admin/api/resources/{name}/aggregate`, with
`search` too, and lists the [actions](actions-workflows.md) each caller may run.

## TypeScript types

Its wire format has TypeScript types in
[`admin/basekt-admin-api/typescript`](https://github.com/basekt/basekt/tree/main/admin/basekt-admin-api/typescript),
generated from the Kotlin classes and checked in CI. The schema contract is additive only within a version. See
[Building](building.md#admin-api-typescript-types) for regenerating them.
