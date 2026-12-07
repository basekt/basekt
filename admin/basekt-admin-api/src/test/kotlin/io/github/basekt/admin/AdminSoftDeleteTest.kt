package io.github.basekt.admin

import io.github.basekt.schema.schema
import io.github.basekt.server.ErrorCode
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class AdminSoftDeleteTest {
    /** A made-up seed library that keeps what librarians delete. */
    private val seedSchema = schema {
        resource("packets") {
            string("variety") { required() }
            softDelete()
            permissions { read(authenticated); create("volunteer"); update("volunteer"); delete("librarian") }
        }
    }

    private val base = "/admin/api/resources/packets"

    private suspend fun ApplicationTestBuilder.seed() {
        for ((id, variety) in listOf("p1" to "Kale", "p2" to "Chard", "p3" to "Okra")) {
            assertEquals(HttpStatusCode.Created, client.postJson("$base/records", """{"id": "$id", "variety": "$variety"}""", "volunteer").status)
        }
    }

    private suspend fun ApplicationTestBuilder.page(query: String, vararg roles: String): Pair<List<String>, Long?> {
        val response = client.get("$base/records?sort=id$query") { asUser(*roles) }
        assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
        val body = response.json()
        return body["items"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content } to body["total"]?.takeUnless { it == JsonNull }?.jsonPrimitive?.long
    }

    /** The varieties of the CSV export with [query]. */
    private suspend fun ApplicationTestBuilder.exported(query: String, vararg roles: String): List<String> {
        val response = client.get("$base/export.csv$query") { asUser(*roles) }
        assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
        return response.bodyAsText().lines().drop(1).filter { it.isNotBlank() }.map { it.split(',')[1] }.sorted()
    }

    @Test
    fun `the schema names the deletion field, and the list counts live and deleted records apart`() = testApplication {
        admin(seedSchema)
        seed()
        val schema = client.get("/admin/api/schema") { asUser("librarian") }.json()
        val packets = schema["resources"]!!.jsonArray.single().jsonObject
        assertEquals("deletedAt", packets["deletedField"]!!.jsonPrimitive.content)

        assertEquals(HttpStatusCode.NoContent, client.delete("$base/records/p1") { asUser("librarian") }.status)
        assertEquals(listOf("p2", "p3") to 2L, page("", "librarian"))
        assertEquals(listOf("p1") to 1L, page("&deleted=only", "librarian"))
        assertEquals(HttpStatusCode.NotFound, client.get("$base/records/p1") { asUser("librarian") }.status)
        assertEquals(HttpStatusCode.OK, client.get("$base/records/p1?deleted=include") { asUser("librarian") }.status)
        // A volunteer may not delete, so sees no deleted records either.
        assertEquals(HttpStatusCode.Forbidden, client.get("$base/records?deleted=only") { asUser("volunteer") }.status)
        // The export holds what the list does.
        assertEquals(listOf("Chard", "Okra"), exported("", "librarian"))
        assertEquals(listOf("Kale"), exported("?deleted=only", "librarian"))
        assertEquals(HttpStatusCode.Forbidden, client.get("$base/export.csv?deleted=only") { asUser("volunteer") }.status)
    }

    @Test
    fun `records are restored one by one or in bulk, and deleted for good`() = testApplication {
        admin(seedSchema)
        seed()
        val bulk = client.postJson("$base/bulk-delete", """{"ids": ["p1", "p2", "p3"]}""", "librarian")
        assertEquals(listOf("p1", "p2", "p3"), AdminJson.decodeFromString(BulkDeleteResult.serializer(), bulk.bodyAsText()).deleted)
        assertEquals(emptyList<String>() to 0L, page("", "librarian"))

        val one = client.postJson("$base/records/p1/restore", "", "librarian")
        assertEquals(HttpStatusCode.OK, one.status, one.bodyAsText())
        assertEquals(JsonNull, one.json()["deletedAt"])

        val restored = client.postJson("$base/bulk-restore", """{"ids": ["p2", "p1", "nope"]}""", "librarian")
        assertEquals(HttpStatusCode.OK, restored.status, restored.bodyAsText())
        val result = AdminJson.decodeFromString(BulkRestoreResult.serializer(), restored.bodyAsText())
        assertEquals(listOf("p2"), result.restored)
        assertEquals(listOf("p1" to ErrorCode.CONFLICT, "nope" to ErrorCode.NOT_FOUND), result.failed.map { it.id to it.error.error })
        assertEquals(HttpStatusCode.Forbidden, client.postJson("$base/bulk-restore", """{"ids": ["p3"]}""", "volunteer").status)

        val gone = client.postJson("$base/bulk-delete", """{"ids": ["p3"], "permanent": true}""", "librarian")
        assertEquals(listOf("p3"), AdminJson.decodeFromString(BulkDeleteResult.serializer(), gone.bodyAsText()).deleted)
        assertEquals(emptyList<String>() to 0L, page("&deleted=only", "librarian"))
        assertEquals(HttpStatusCode.NoContent, client.delete("$base/records/p2?permanent=true") { asUser("librarian") }.status)
        assertEquals(listOf("p1") to 1L, page("&deleted=include", "librarian"))
        assertNotEquals(HttpStatusCode.OK, client.get("$base/records/p2?deleted=include") { asUser("librarian") }.status)
    }
}
