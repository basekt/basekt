# Deleted records

A resource can **keep its deleted records**, so a delete can be undone. Give it `softDelete()`:

```kotlin
resource("articles") {
    string("title") { required() }
    softDelete()                       // an instant field, "deletedAt", that the server sets
    permissions { read(public); write("editor"); delete("editor") }
}
```

New in 0.19.0.

A `DELETE` then sets the record's `deletedAt` to the time instead of removing it. Lists, reads, relations,
aggregates, the CSV export and the [storefront](storefront.md) leave the deleted records out, and a write to one is
`404 not_found`, as if it were gone. The field is [automatic](automatic-fields.md), so a client that sends it gets
`read_only`. `softDelete("removedAt")` names it, `instant("removedAt") { deletedAt() }` declares it in full, and the
typed builder takes `softDelete(Article::deletedAt)`. A resource has at most one, and it can't be required.

## The REST API

| Route | What it does |
|---|---|
| `GET /api/{resource}?deleted=only` | the deleted records. `deleted=include` lists them with the live ones, and `exclude` is the default |
| `GET /api/{resource}/{id}?deleted=include` | reads a record, deleted or not |
| `POST /api/{resource}/{id}/restore` | brings a deleted record back, and answers it |
| `DELETE /api/{resource}/{id}?permanent=true` | deletes a record for good, deleted or not |

Only a caller who may delete a resource's records sees the deleted ones, and restores them: `deleted` from anyone else
is `403 forbidden`, or `401 unauthorized` without credentials. Since `deleted` is a query parameter, a resource that
keeps deleted records can't have a field of that name.

## Delete rules

The [delete rules](schema.md#deleting-records) apply as they do to any delete, with these differences:

| `onDelete` | When the target is deleted and kept | When it's deleted for good |
|---|---|---|
| `RESTRICT` | refused while a live record points to it | refused while any record points to it, deleted or not, naming the deleted ones to delete for good first |
| `CASCADE` | the live records that belong to it are deleted and kept too, with the same time | they're deleted for good, the deleted ones included |
| `SET_NULL` | the reference stays, so a restore finds it | cleared |

A cascade from a resource that keeps its deleted records only reaches resources that keep theirs: the schema check
refuses `CASCADE` into one that doesn't, since it would delete those records for good and a restore couldn't bring
them back.

A restore brings back the record and the records its delete cascaded to, which are the ones with the same deletion
time; a record deleted on its own before stays deleted. A restore is refused with `409 conflict` while the record
points to a deleted record, which it names, so restore that one first. A new or changed record can't point to a
deleted one either: that's `missing_reference`.

Deleted records keep their `unique()` values and [keys](schema.md#keys-of-several-fields), so a new record can't
take them while the old one could still come back. Delete it for good to free them.

## Hooks, audit and files

A delete that keeps the record runs the before- and after-delete [hooks](hooks.md), so a hook can still veto it. A
later delete for good doesn't run them again, and a restore runs none.

To a [write extension](extending.md), a delete that keeps the record, and a restore, are updates of its deletion
time. So [files](files.md) stay in storage until the record is deleted for good, and the [audit](audit.md) log
records the first as a `delete` and the restore as an `update`, with the time's `from` and `to`.

## In actions

In an [action](actions-workflows.md), `delete(resource, id)` and `deleteWhere(resource, filter)` keep the records,
and `permanent = true` deletes them for good. `deleteWhere` skips the records already deleted, unless it deletes for
good. `restore(resource, id)` brings one back, and answers it.

## In the admin

The [admin panel](admin-panel.md#deleted-records) shows a **Live** and **Deleted** switch over the list of a resource
that keeps its deleted records, to callers who may delete them. The [admin API](admin-api.md) takes the same `deleted`
and `permanent` parameters.

## Adapters

Leaving the deleted records out is a filter on whether the field is null, which every adapter runs. Firestore can't
ask for the documents a field is missing from, so it leaves them out after reading them: there, a resource with many
deleted records costs more reads.
