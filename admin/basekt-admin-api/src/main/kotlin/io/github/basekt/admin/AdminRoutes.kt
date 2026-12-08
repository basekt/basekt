package io.github.basekt.admin

import io.github.basekt.data.Comparison
import io.github.basekt.data.Counting
import io.github.basekt.data.Filter
import io.github.basekt.data.InvalidQueryException
import io.github.basekt.data.Page
import io.github.basekt.data.Query
import io.github.basekt.schema.Field
import io.github.basekt.schema.FieldType
import io.github.basekt.schema.Operation
import io.github.basekt.schema.Relation
import io.github.basekt.schema.Report
import io.github.basekt.schema.Resource
import io.github.basekt.schema.Value
import io.github.basekt.schema.encodeRecord
import io.github.basekt.schema.isStructured
import io.github.basekt.schema.toJson
import io.github.basekt.server.ApiError
import io.github.basekt.server.ApiException
import io.github.basekt.server.BaseKtRuntime
import io.github.basekt.server.DeletedRecords
import io.github.basekt.server.ErrorCode
import io.github.basekt.server.FilterOperator
import io.github.basekt.server.RecordProvider
import io.github.basekt.server.Identity
import io.github.basekt.server.answeringErrors
import io.github.basekt.server.parseAggregateQuery
import io.github.basekt.server.parseQuery
import io.github.basekt.server.toJson
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.response.respondTextWriter
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.util.toMap
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

internal fun Route.adminRoutes(runtime: BaseKtRuntime, settings: AdminSettings, labels: Labels) {
    val service = runtime.service
    route(settings.path) {
        get("schema") {
            handle(runtime) { caller -> respondJson(AdminSchema.serializer(), adminSchema(runtime, caller)) }
        }
        route("resources/{resource}") {
            route("records") {
                get {
                    handle(runtime) { caller ->
                        val resource = resource(runtime)
                        val query = query(runtime, resource, settings.defaultPageSize, settings.maxPageSize)
                        val deleted = deleted(resource)
                        val page = service.list(resource, caller, query, deleted)
                        val scope = service.scopeFilter(resource, Operation.READ, caller)
                        val counted = listOfNotNull(query.filter, scope, service.deletedFilter(resource, deleted)).let { if (it.size > 1) Filter.And(it) else it.firstOrNull() }
                        val named = labels.forPage(resource, page.items, caller)
                        respondJson(AdminPage.serializer(), page.toAdmin(resource, count(runtime, resource, counted), named))
                    }
                }
                post {
                    handle(runtime) { caller ->
                        val resource = resource(runtime)
                        respondRecord(resource, service.create(resource, caller, body()), HttpStatusCode.Created)
                    }
                }
                route("{id}") {
                    get {
                        handle(runtime) { caller ->
                            val resource = resource(runtime)
                            respondRecord(resource, service.get(resource, caller, id(), deleted(resource)))
                        }
                    }
                    patch {
                        handle(runtime) { caller ->
                            val resource = resource(runtime)
                            respondRecord(resource, service.update(resource, caller, id(), body()))
                        }
                    }
                    delete {
                        handle(runtime) { caller ->
                            service.delete(resource(runtime), caller, id(), permanent())
                            call.respond(HttpStatusCode.NoContent)
                        }
                    }
                    post("restore") {
                        handle(runtime) { caller ->
                            val resource = resource(runtime)
                            respondRecord(resource, service.restore(resource, caller, id()))
                        }
                    }
                    post("actions/{action}") {
                        handle(runtime) { caller ->
                            respondAnswer(service.run(resource(runtime), call.parameters["action"]!!, caller, id(), optionalBody()))
                        }
                    }
                }
            }
            post("actions/{action}") {
                handle(runtime) { caller ->
                    respondAnswer(service.run(resource(runtime), call.parameters["action"]!!, caller, null, optionalBody()))
                }
            }
            get("labels") {
                handle(runtime) { caller ->
                    val resource = resource(runtime)
                    val ids = call.request.queryParameters.getAll("id").orEmpty().filter { it.isNotEmpty() }.distinct()
                    if (ids.size > settings.maxPageSize) {
                        throw ApiException(ErrorCode.BAD_REQUEST, "Ask for at most ${settings.maxPageSize} labels at once.")
                    }
                    respondJson(AdminLabels.serializer(), AdminLabels(labels.read(resource.name, ids, caller)))
                }
            }
            post("bulk-delete") {
                handle(runtime) { caller ->
                    val resource = resource(runtime)
                    val request = body(BulkDeleteRequest.serializer())
                    val ids = request.ids.distinct()
                    if (ids.isEmpty() || ids.size > settings.maxBulkDelete) {
                        throw ApiException(ErrorCode.BAD_REQUEST, "A bulk delete names from 1 to ${settings.maxBulkDelete} ids.")
                    }
                    val deleted = mutableListOf<String>()
                    val failed = mutableListOf<BulkFailure>()
                    for (id in ids) {
                        try {
                            service.delete(resource, caller, id, request.permanent)
                            deleted += id
                        } catch (e: ApiException) {
                            // Permissions are per resource: if the first id is refused, every id would be.
                            if (e.error.error in perResource) throw e
                            failed += BulkFailure(id, e.error)
                        }
                    }
                    respondJson(BulkDeleteResult.serializer(), BulkDeleteResult(deleted, failed))
                }
            }
            post("bulk-restore") {
                handle(runtime) { caller ->
                    val resource = resource(runtime)
                    val ids = body(BulkRestoreRequest.serializer()).ids.distinct()
                    if (ids.isEmpty() || ids.size > settings.maxBulkDelete) {
                        throw ApiException(ErrorCode.BAD_REQUEST, "A bulk restore names from 1 to ${settings.maxBulkDelete} ids.")
                    }
                    val restored = mutableListOf<String>()
                    val failed = mutableListOf<BulkFailure>()
                    for (id in ids) {
                        try {
                            service.restore(resource, caller, id)
                            restored += id
                        } catch (e: ApiException) {
                            if (e.error.error in perResource) throw e
                            failed += BulkFailure(id, e.error)
                        }
                    }
                    respondJson(BulkRestoreResult.serializer(), BulkRestoreResult(restored, failed))
                }
            }
            get("aggregate") {
                handle(runtime) { caller ->
                    val resource = resource(runtime)
                    val parameters = call.request.queryParameters.toMap()
                    var query = parseAggregateQuery(resource, parameters - SEARCH, runtime.maxAggregateGroups)
                    search(resource, service.provider(resource), parameters)?.let { search -> query = query.copy(filter = query.filter?.let { Filter.And(listOf(it, search)) } ?: search) }
                    val page = service.aggregate(resource, caller, query)
                    val groups = page.groups.map { group ->
                        AdminAggregateGroup(
                            JsonObject(group.key.mapValues { (_, value) -> value?.toJson() ?: JsonNull }),
                            JsonObject(group.values.mapValues { (_, value) -> value?.toJson() ?: JsonNull }),
                        )
                    }
                    respondJson(AdminAggregatePage.serializer(), AdminAggregatePage(groups, page.hasMore))
                }
            }
            get("export.csv") {
                handle(runtime) { caller -> exportCsv(runtime, settings, caller) }
            }
        }
    }
}

/** Builds the [AdminSchema] that [caller] may see. */
internal fun adminSchema(runtime: BaseKtRuntime, caller: Identity?): AdminSchema {
    val roles = caller?.roles
    val readable = runtime.schema.resources.filter { it.permissions.read.allows(roles) }.map { it.name }.toSet()
    val resources = runtime.schema.resources.mapNotNull { resource ->
        val operations = Operation.entries.filter { resource.permissions.of(it).allows(roles) }
        val actions = resource.runnableActions.filter { it.access.allows(roles) }
        if (operations.isEmpty() && actions.isEmpty()) return@mapNotNull null
        val scoped = runtime.service.scopedValues(resource, Operation.CREATE, caller)
        val provider = runtime.service.provider(resource)
        AdminResource(
            name = resource.name,
            fields = resource.visibleFields().map { it.toAdmin(scoped[it.name]) },
            relations = resource.relations.filter { it.target in readable }.map { relation ->
                when (relation) {
                    is Relation.BelongsTo -> AdminRelation(relation.name, RelationKind.BELONGS_TO, relation.target, relation.field)
                    is Relation.HasMany -> AdminRelation(relation.name, RelationKind.HAS_MANY, relation.target, relation.foreignField)
                }
            },
            operations = operations,
            searchable = resource.searchable(provider),
            sortable = (listOf(Resource.ID) + resource.visibleFields().filterNot { it.isStructured }.map { it.name }).filter { provider == null || it in provider.sorts },
            group = resource.group,
            reports = if (Operation.READ in operations) resource.reports.map { it.toAdmin() } else emptyList(),
            links = if (Operation.READ in operations) resource.adminLinks else emptyList(),
            id = AdminId(resource.id.source, resource.id.rules, resource.id.key, resource.id.format),
            actions = actions.map { action ->
                val transition = resource.transition(action.name)
                AdminAction(
                    action.name, action.target, action.input.map { it.toAdmin(null) }, action.confirm,
                    stateField = transition?.let { resource.workflow!!.field }, from = transition?.from,
                )
            },
            readOnly = resource.provided,
            filters = provider?.let { declared ->
                (listOf(Resource.ID) + resource.visibleFields().map { it.name }).mapNotNull { field ->
                    declared.filters[field]?.takeIf { it.isNotEmpty() }?.let { AdminFilter(field, it.sorted()) }
                }
            },
            view = if (Operation.READ in operations) resource.adminView else null,
            deletedField = resource.deletedField?.takeUnless { it.hidden }?.name,
        )
    }
    return AdminSchema(caller = caller?.let { AdminCaller(it.id, it.roles.sorted()) }, resources = resources)
}

private fun Report.toAdmin(): AdminReport = AdminReport(
    name, chart, groupBy, function, field,
    measure = function.name.lowercase() + (field?.let { "_$it" } ?: ""),
    order = orderOrDefault,
    limit = limit,
    bucket = bucket,
    timeZone = timeZone,
    filters = filters,
    range = range,
    compare = compare,
)

private fun Field.toAdmin(scopedValues: Set<String>?): AdminField =
    AdminField(name, type, required, values, target, rules, bucket, scopedValues?.sorted(), auto, list, markdown, fields?.map { it.toAdmin(null) }, itemIds)

/** The fields a panel may show: the ones that aren't [Field.hidden]. */
private fun Resource.visibleFields(): List<Field> = fields.filterNot { it.hidden }

/**
 * What `search` looks in: the text fields, then the id. For a provided resource, the text fields its [provider] can
 * search, and the id when it filters ids by equality.
 */
private fun Resource.searchable(provider: RecordProvider?): List<String> {
    val text = visibleFields().filter { !it.isStructured && (it.type == FieldType.STRING || it.type == FieldType.ENUM) }.map { it.name }
        .filter { provider == null || FilterOperator.CONTAINS in provider.filters[it].orEmpty() }
    val ids = provider == null || provider.filters[Resource.ID].orEmpty().any { it == FilterOperator.EQ || it == FilterOperator.IN }
    return if (ids) text + Resource.ID else text
}

/** Parses the list parameters: BaseKt's filters, sort, limit and cursor, plus `search` over the searchable fields. */
private fun RoutingContext.query(runtime: BaseKtRuntime, resource: Resource, defaultLimit: Int, maxLimit: Int): Query {
    val parameters = call.request.queryParameters.toMap()
    val own = if (resource.deletedField == null) setOf(SEARCH) else setOf(SEARCH, Resource.DELETED_PARAMETER)
    val query = parseQuery(resource, parameters - own, defaultLimit, maxLimit)
    val search = search(resource, runtime.service.provider(resource), parameters) ?: return query
    return query.copy(filter = query.filter?.let { Filter.And(listOf(it, search)) } ?: search)
}

private suspend fun count(runtime: BaseKtRuntime, resource: Resource, filter: Filter?): Long? {
    // A provider pages its records but doesn't count them.
    if (resource.provided) return null
    val counting = runtime.dataSource as? Counting ?: return null
    return try {
        counting.count(resource, filter)
    } catch (e: InvalidQueryException) {
        throw ApiException(ErrorCode.INVALID_QUERY, e.message!!)
    }
}

private suspend fun RoutingContext.exportCsv(runtime: BaseKtRuntime, settings: AdminSettings, caller: Identity?) {
    val resource = resource(runtime)
    val first = query(runtime, resource, settings.maxPageSize, settings.maxPageSize).copy(limit = settings.maxPageSize, cursor = null)
    // The export holds the records the list shows, the deleted ones included when it shows them.
    val deleted = deleted(resource)
    // Read the first page before answering, so a refused or invalid export is an error, not a broken file.
    val firstPage = runtime.service.list(resource, caller, first, deleted)
    val total = count(runtime, resource, listOfNotNull(first.filter, runtime.service.deletedFilter(resource, deleted)).let { if (it.size > 1) Filter.And(it) else it.firstOrNull() })
    if (total != null && total > settings.maxExportRows) {
        throw ApiException(
            ErrorCode.INVALID_QUERY,
            "The export would have $total rows, more than the limit of ${settings.maxExportRows}. Narrow it with filters.",
        )
    }
    call.response.header(
        HttpHeaders.ContentDisposition,
        ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, "${resource.name}.csv").toString(),
    )
    call.respondTextWriter(ContentType.Text.CSV.withParameter("charset", "utf-8")) {
        val csv = CsvWriter(this, resource)
        csv.header()
        var page = firstPage
        var rows = 0
        while (true) {
            for (record in page.items) {
                if (rows == settings.maxExportRows) return@respondTextWriter
                csv.row(record)
                rows++
            }
            val cursor = page.nextCursor ?: break
            page = runtime.service.list(resource, caller, first.copy(cursor = cursor), deleted)
        }
    }
}

private fun Page.toAdmin(resource: Resource, total: Long?, labels: Map<String, Map<String, String>>): AdminPage =
    AdminPage(items.map(resource::encodeRecord), nextCursor, hasNext, total, labels)

/** Resolves the caller, runs [block], and answers any [ApiException] with its [ApiError]. */
private suspend fun RoutingContext.handle(runtime: BaseKtRuntime, block: suspend RoutingContext.(Identity?) -> Unit) {
    call.answeringErrors { block(runtime.identities.resolve(call)) }
}

private fun RoutingContext.resource(runtime: BaseKtRuntime): Resource = runtime.service.resource(call.parameters["resource"]!!)

private fun RoutingContext.id(): String = call.parameters["id"]!!

/** Reads the `deleted` parameter of a resource that keeps deleted records; others ignore it. */
private fun RoutingContext.deleted(resource: Resource): DeletedRecords =
    if (resource.deletedField == null) DeletedRecords.EXCLUDE
    else DeletedRecords.parse(call.request.queryParameters[Resource.DELETED_PARAMETER])

/** Reads a delete's `permanent` parameter: `true` deletes for good. */
private fun RoutingContext.permanent(): Boolean {
    val value = call.request.queryParameters["permanent"] ?: return false
    return value.toBooleanStrictOrNull() ?: throw ApiException(ErrorCode.BAD_REQUEST, "permanent takes true or false.")
}

/** Reads the body as a JSON object, or an empty one when there is no body. */
private suspend fun RoutingContext.optionalBody(): JsonObject {
    val text = call.receiveText()
    if (text.isBlank()) return JsonObject(emptyMap())
    return runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject
        ?: throw ApiException(ErrorCode.BAD_REQUEST, "The request body must be a JSON object.")
}

/** Answers with an action's [answer], or no content. */
private suspend fun RoutingContext.respondAnswer(answer: JsonObject?) {
    if (answer == null) call.respond(HttpStatusCode.NoContent) else call.respondText(answer.toString(), ContentType.Application.Json)
}

private suspend fun RoutingContext.body(): JsonObject {
    val text = call.receiveText()
    return runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject
        ?: throw ApiException(ErrorCode.BAD_REQUEST, "The request body must be a JSON object.")
}

private suspend fun <T> RoutingContext.body(serializer: KSerializer<T>): T = try {
    AdminJson.decodeFromString(serializer, call.receiveText())
} catch (e: SerializationException) {
    throw ApiException(ErrorCode.BAD_REQUEST, "The request body doesn't match the expected JSON: ${e.message}")
} catch (e: IllegalArgumentException) {
    throw ApiException(ErrorCode.BAD_REQUEST, "The request body doesn't match the expected JSON: ${e.message}")
}

private suspend fun RoutingContext.respondRecord(resource: Resource, record: io.github.basekt.schema.Record, status: HttpStatusCode = HttpStatusCode.OK) {
    call.respondText(resource.encodeRecord(record).toString(), ContentType.Application.Json, status)
}

private suspend fun <T> RoutingContext.respondJson(serializer: KSerializer<T>, value: T) {
    call.respondText(AdminJson.encodeToString(serializer, value), ContentType.Application.Json)
}

private const val SEARCH = "search"

/** The errors a bulk delete answers for all its ids at once: they hold for the resource, not one record. */
private val perResource = setOf(ErrorCode.UNAUTHORIZED, ErrorCode.FORBIDDEN, ErrorCode.READ_ONLY)

/**
 * The condition the `search` parameter makes, or `null` without one: a searchable text field contains the text, in any
 * case, or the record's id is the text.
 */
private fun search(resource: Resource, provider: RecordProvider?, parameters: Map<String, List<String>>): Filter? {
    val text = parameters[SEARCH]?.lastOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val fields = resource.searchable(provider)
    if (fields.isEmpty()) throw ApiException(ErrorCode.INVALID_QUERY, "'${resource.name}' has no fields to search.")
    return Filter.Or(fields.map { if (it == Resource.ID) idSearch(text, provider) else Filter.Contains(it, text) })
}

/**
 * The record whose id is [text] as typed, or all in upper or lower case: search ignores case, and ids such as codes are
 * usually all one case, but an id can't be matched in any case without reading every one. A [provider] that filters
 * ids by equality but not `in` gets one equality per spelling.
 */
private fun idSearch(text: String, provider: RecordProvider?): Filter {
    val ids = listOf(text, text.uppercase(), text.lowercase()).distinct().map { Value.Text(it) }
    return if (provider == null || FilterOperator.IN in provider.filters[Resource.ID].orEmpty()) Filter.In(Resource.ID, ids)
    else Filter.Or(ids.map { Filter.Compare(Resource.ID, Comparison.EQ, it) })
}
