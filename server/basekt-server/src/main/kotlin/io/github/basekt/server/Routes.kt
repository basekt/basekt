package io.github.basekt.server

import io.github.basekt.data.AggregatePage
import io.github.basekt.data.Page
import io.github.basekt.data.Query
import io.github.basekt.schema.Record
import io.github.basekt.schema.Relation
import io.github.basekt.schema.Resource
import io.github.basekt.schema.encodeRecord
import io.github.basekt.schema.toJson
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.util.toMap
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal fun Route.baseKtRoutes(runtime: BaseKtRuntime, defaultPageSize: Int, maxPageSize: Int) {
    val service = runtime.service
    val schemaJson = runtime.schema.toJson()
    fun RoutingCall.query(resource: Resource) =
        parseQuery(resource, request.queryParameters.toMap(), defaultPageSize, maxPageSize)

    /** The list query, without the `deleted` parameter of a resource that keeps deleted records, and its choice. */
    fun RoutingCall.listQuery(resource: Resource): Pair<Query, DeletedRecords> {
        val parameters = request.queryParameters.toMap()
        if (resource.deletedField == null) return parseQuery(resource, parameters, defaultPageSize, maxPageSize) to DeletedRecords.EXCLUDE
        val deleted = DeletedRecords.parse(parameters[Resource.DELETED_PARAMETER]?.lastOrNull())
        return parseQuery(resource, parameters - Resource.DELETED_PARAMETER, defaultPageSize, maxPageSize) to deleted
    }

    route(runtime.basePath) {
        get(SCHEMA_PATH) { call.respondText(schemaJson, ContentType.Application.Json) }
        get("$AGGREGATE_PATH/{resource}") {
            handle(runtime) { caller ->
                val resource = service.resource(call.parameters["resource"]!!)
                val query = parseAggregateQuery(resource, call.request.queryParameters.toMap(), runtime.maxAggregateGroups)
                respondJson(service.aggregate(resource, caller, query).toJson())
            }
        }

        for (resource in runtime.schema.resources) {
            route(resource.name) {
                post("actions/{action}") {
                    handle(runtime) { caller -> respondAnswer(service.run(resource, call.parameters["action"]!!, caller, null, optionalBody())) }
                }
                get {
                    handle(runtime) { caller ->
                        val (query, deleted) = call.listQuery(resource)
                        respondPage(resource, service.list(resource, caller, query, deleted))
                    }
                }
                post {
                    handle(runtime) { caller ->
                        val created = service.create(resource, caller, body())
                        call.response.header(HttpHeaders.Location, "${runtime.basePath}/${resource.name}/${created.idOf()}")
                        respondJson(resource.encodeRecord(created), HttpStatusCode.Created)
                    }
                }
                route("{id}") {
                    get {
                        handle(runtime) { caller -> respondJson(resource.encodeRecord(service.get(resource, caller, id(), deleted(resource)))) }
                    }
                    patch {
                        handle(runtime) { caller ->
                            respondJson(resource.encodeRecord(service.update(resource, caller, id(), body())))
                        }
                    }
                    delete {
                        handle(runtime) { caller ->
                            service.delete(resource, caller, id(), permanent())
                            call.respond(HttpStatusCode.NoContent)
                        }
                    }
                    if (resource.deletedField != null) {
                        post(RESTORE_PATH) {
                            handle(runtime) { caller -> respondJson(resource.encodeRecord(service.restore(resource, caller, id()))) }
                        }
                    }
                    post("actions/{action}") {
                        handle(runtime) { caller -> respondAnswer(service.run(resource, call.parameters["action"]!!, caller, id(), optionalBody())) }
                    }
                    for (relation in resource.relations) {
                        val target = runtime.schema.resource(relation.target)!!
                        get(relation.name) {
                            handle(runtime) { caller ->
                                when (relation) {
                                    is Relation.BelongsTo ->
                                        respondJson(target.encodeRecord(service.parent(resource, caller, id(), relation)))
                                    is Relation.HasMany ->
                                        respondPage(target, service.children(resource, caller, id(), relation, call.query(target)))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Resolves the caller, runs [block], and answers its failures as [ApiError]s; see [answeringErrors]. */
private suspend fun RoutingContext.handle(runtime: BaseKtRuntime, block: suspend RoutingContext.(Identity?) -> Unit) {
    call.answeringErrors { block(runtime.identities.resolve(call)) }
}

private fun RoutingContext.id(): String = call.parameters["id"]!!

/** The route under a record that restores it, on a resource that keeps deleted records. */
public const val RESTORE_PATH: String = "restore"

/** The query parameter that deletes a record for good, on a resource that keeps deleted records. */
public const val PERMANENT_PARAMETER: String = "permanent"

/** Reads a record route's `deleted` parameter, on a resource that keeps deleted records; others ignore it. */
internal fun RoutingContext.deleted(resource: Resource): DeletedRecords =
    if (resource.deletedField == null) DeletedRecords.EXCLUDE
    else DeletedRecords.parse(call.request.queryParameters[Resource.DELETED_PARAMETER])

/** Reads a delete's `permanent` parameter: `true` deletes for good. */
internal fun RoutingContext.permanent(): Boolean {
    val value = call.request.queryParameters[PERMANENT_PARAMETER] ?: return false
    return value.toBooleanStrictOrNull() ?: throw ApiException(ErrorCode.BAD_REQUEST, "$PERMANENT_PARAMETER takes true or false.")
}

private suspend fun RoutingContext.body(): JsonObject {
    val text = call.receiveText()
    return runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject
        ?: throw ApiException(ErrorCode.BAD_REQUEST, "The request body must be a JSON object.")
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
    if (answer == null) call.respond(HttpStatusCode.NoContent) else respondJson(answer)
}

private suspend fun RoutingContext.respondJson(json: JsonElement, status: HttpStatusCode = HttpStatusCode.OK) {
    call.respondText(json.toString(), ContentType.Application.Json, status)
}

private suspend fun RoutingContext.respondPage(resource: Resource, page: Page) {
    respondJson(
        JsonObject(
            mapOf(
                "items" to JsonArray(page.items.map(resource::encodeRecord)),
                "nextCursor" to (page.nextCursor?.let(::JsonPrimitive) ?: JsonNull),
                "hasNext" to JsonPrimitive(page.hasNext),
            ),
        ),
    )
}

/** Encodes an aggregate's groups as `{"groups": [{"key": …, "values": …}], "hasMore": …}`. */
public fun AggregatePage.toJson(): JsonObject = JsonObject(
    mapOf(
        "groups" to JsonArray(
            groups.map { group ->
                JsonObject(
                    mapOf(
                        "key" to JsonObject(group.key.mapValues { (_, value) -> value?.toJson() ?: JsonNull }),
                        "values" to JsonObject(group.values.mapValues { (_, value) -> value?.toJson() ?: JsonNull }),
                    ),
                )
            },
        ),
        "hasMore" to JsonPrimitive(hasMore),
    ),
)

private fun Record.idOf(): String = this[Resource.ID].toString()
