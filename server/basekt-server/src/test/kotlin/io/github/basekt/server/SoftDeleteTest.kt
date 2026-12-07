package io.github.basekt.server

import io.github.basekt.data.Comparison
import io.github.basekt.data.Filter
import io.github.basekt.data.memory.InMemoryDataSource
import io.github.basekt.schema.OnDelete
import io.github.basekt.schema.Resource
import io.github.basekt.schema.Schema
import io.github.basekt.schema.Value
import io.github.basekt.schema.schema
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * A made-up cooking school that keeps what its editors delete: courses hold lessons, a lesson's steps go with it, and
 * a student's bookmark outlives the lesson it named.
 */
class SoftDeleteTest {
    private val schoolSchema: Schema = schema {
        resource("courses") {
            string("title") { required() }
            string("code") { unique() }
            hasMany("lessons", "lessons", foreignField = "courseId")
            softDelete()
            permissions { read(authenticated); write("editor") }
        }
        resource("lessons") {
            string("title") { required() }
            belongsTo("course", "courses") { required() }
            int("minutes")
            softDelete()
            action("tidy", io.github.basekt.schema.ActionTarget.RESOURCE) { allow("editor") }
            permissions { read(authenticated); write("editor") }
        }
        resource("steps") {
            string("text") { required() }
            belongsTo("lesson", "lessons", onDelete = OnDelete.CASCADE) { required() }
            softDelete("removedAt")
            permissions { read(authenticated); write("editor") }
        }
        resource("bookmarks") {
            belongsTo("lesson", "lessons", onDelete = OnDelete.SET_NULL)
            permissions { read(authenticated); write(authenticated) }
        }
    }

    /** A clock the test moves by hand. */
    private class TestClock(var now: Instant) : Clock {
        override fun now(): Instant = now
    }

    private val start = Instant.parse("2026-12-07T08:00:00Z")
    private val clock = TestClock(start)
    private val written = CopyOnWriteArrayList<String>()
    private val hookCalls = CopyOnWriteArrayList<String>()
    private lateinit var runtime: BaseKtRuntime

    private fun Change.label(): String = when (this) {
        is Change.Created -> "created ${resource.name}/${record[Resource.ID]}"
        is Change.Updated -> "updated ${resource.name}/${after[Resource.ID]}"
        is Change.Deleted -> "deleted ${resource.name}/${before[Resource.ID]}"
    }

    private fun app(setup: BaseKtConfig.() -> Unit = {}, test: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            install(BaseKt) {
                dataSource = InMemoryDataSource()
                schema = schoolSchema
                identities = headerIdentities
                clock = this@SoftDeleteTest.clock
                actions {
                    // Deletes every lesson without minutes, and brings back the one called "Knife skills".
                    on("lessons", "tidy") {
                        val lessons = schoolSchema.resource("lessons")!!
                        val removed = deleteWhere(lessons, Filter.IsNull("minutes", true))
                        restore(lessons, "knives")
                        buildJsonObject { put("removed", removed) }
                    }
                }
                setup()
            }
            runtime = baseKt
            baseKt.service.extend(object : WriteExtension {
                override suspend fun written(change: Change, context: WriteContext) {
                    written += change.label()
                }
            })
        }
        test()
    }

    private val editor: HttpRequestBuilder.() -> Unit = { caller("ed", listOf("editor")) }
    private val student: HttpRequestBuilder.() -> Unit = { caller("st") }

    private suspend fun ApplicationTestBuilder.make(path: String, body: String, who: HttpRequestBuilder.() -> Unit = editor) {
        val response = client.post(path) { who(); json(body) }
        assertEquals(HttpStatusCode.Created, response.status, "POST $path $body: ${response.json()}")
    }

    private suspend fun ApplicationTestBuilder.ids(path: String, who: HttpRequestBuilder.() -> Unit = editor): List<String> {
        val response = client.get(path) { who() }
        assertEquals(HttpStatusCode.OK, response.status, "GET $path: ${response.json()}")
        return response.json()["items"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }
    }

    private suspend fun ApplicationTestBuilder.message(response: io.ktor.client.statement.HttpResponse): String =
        response.json()["message"]!!.jsonPrimitive.content

    private suspend fun ApplicationTestBuilder.seed() {
        make("/api/courses", """{"id": "c1", "title": "Basics", "code": "BAS"}""")
        make("/api/lessons", """{"id": "l1", "title": "Stock", "courseId": "c1", "minutes": 30}""")
        make("/api/lessons", """{"id": "l2", "title": "Sauces", "courseId": "c1", "minutes": 45}""")
    }

    @Test
    fun `a delete keeps the record, and lists, reads, children and reports leave it out`() = app {
        seed()
        written.clear()
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/lessons/l1") { editor() }.status)

        assertEquals(listOf("l2"), ids("/api/lessons?sort=id"))
        assertEquals(listOf("l2"), ids("/api/courses/c1/lessons?sort=id"))
        assertEquals(HttpStatusCode.NotFound, client.get("/api/lessons/l1") { editor() }.status)
        val counted = client.get("/api/aggregate/lessons?count") { editor() }.json()
        assertEquals("1", counted["groups"]!!.jsonArray.single().jsonObject["values"]!!.jsonObject["count"]!!.jsonPrimitive.content)

        // Whoever may delete sees what was deleted, and when.
        assertEquals(listOf("l1"), ids("/api/lessons?deleted=only"))
        assertEquals(listOf("l1", "l2"), ids("/api/lessons?deleted=include&sort=id"))
        val kept = client.get("/api/lessons/l1?deleted=include") { editor() }.json()
        assertEquals("2026-12-07T08:00:00Z", kept["deletedAt"]!!.jsonPrimitive.content)
        assertEquals(listOf("updated lessons/l1"), written)

        // Others don't.
        val refused = client.get("/api/lessons?deleted=only") { student() }
        assertEquals(HttpStatusCode.Forbidden, refused.status)
        assertEquals("Only callers who may delete 'lessons' records see the deleted ones.", message(refused))
        assertEquals(HttpStatusCode.Forbidden, client.get("/api/lessons/l1?deleted=include") { student() }.status)
    }

    @Test
    fun `only a delete sets the deletion time, and a deleted record can't be changed`() = app {
        seed()
        val sent = client.post("/api/lessons") { editor(); json("""{"title": "Roux", "courseId": "c1", "deletedAt": "2026-01-01T00:00:00Z"}""") }
        assertEquals(HttpStatusCode.UnprocessableEntity, sent.status)
        assertEquals("read_only", sent.json()["fields"]!!.jsonArray.single().jsonObject["code"]!!.jsonPrimitive.content)

        client.delete("/api/lessons/l1") { editor() }
        assertEquals(HttpStatusCode.NotFound, client.patch("/api/lessons/l1") { editor(); json("""{"title": "Stocks"}""") }.status)
        // Deleting it again finds nothing: it is already deleted.
        assertEquals(HttpStatusCode.NotFound, client.delete("/api/lessons/l1") { editor() }.status)
        val live = client.post("/api/lessons/l2/restore") { editor() }
        assertEquals(HttpStatusCode.Conflict, live.status)
        assertEquals("'lessons/l2' isn't deleted, so there is nothing to restore.", message(live))
        // A resource that doesn't keep deleted records has no restore.
        make("/api/bookmarks", """{"id": "b1", "lessonId": "l2"}""", student)
        assertEquals(HttpStatusCode.NotFound, client.post("/api/bookmarks/b1/restore") { student() }.status)
    }

    @Test
    fun `only live records hold a delete back, and deleting for good counts the deleted ones too`() = app {
        seed()
        val held = client.delete("/api/courses/c1") { editor() }
        assertEquals(HttpStatusCode.Conflict, held.status)
        assertEquals("'courses/c1' can't be deleted while 2 'lessons' records point to it through 'course', such as 'l1'.", message(held))

        client.delete("/api/lessons/l1") { editor() }
        client.delete("/api/lessons/l2") { editor() }
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/courses/c1") { editor() }.status)

        val forGood = client.delete("/api/courses/c1?permanent=true") { editor() }
        assertEquals(HttpStatusCode.Conflict, forGood.status)
        assertEquals(
            "'courses/c1' can't be deleted for good while 2 deleted 'lessons' records point to it through 'course', such as 'l1': delete them for good first.",
            message(forGood),
        )
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/lessons/l1?permanent=true") { editor() }.status)
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/lessons/l2?permanent=true") { editor() }.status)
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/courses/c1?permanent=true") { editor() }.status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/courses/c1?deleted=include") { editor() }.status)
        assertEquals(emptyList(), ids("/api/lessons?deleted=include"))
    }

    @Test
    fun `a cascade keeps what it reaches, and a restore brings back only what went with the record`() = app {
        seed()
        make("/api/steps", """{"id": "s1", "text": "Roast the bones", "lessonId": "l1"}""")
        make("/api/steps", """{"id": "s2", "text": "Skim", "lessonId": "l1"}""")
        make("/api/steps", """{"id": "s3", "text": "Strain", "lessonId": "l1"}""")
        client.delete("/api/steps/s3") { editor() }

        clock.now = start + 5.minutes
        written.clear()
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/lessons/l1") { editor() }.status)
        assertEquals(listOf("updated lessons/l1", "updated steps/s1", "updated steps/s2"), written)
        assertEquals(emptyList(), ids("/api/steps"))
        val step = client.get("/api/steps/s1?deleted=include") { editor() }.json()
        assertEquals("2026-12-07T08:05:00Z", step["removedAt"]!!.jsonPrimitive.content)

        written.clear()
        val restored = client.post("/api/lessons/l1/restore") { editor() }
        assertEquals(HttpStatusCode.OK, restored.status)
        assertEquals(JsonNull, restored.json()["deletedAt"])
        assertEquals("Stock", restored.json()["title"]!!.jsonPrimitive.content)
        assertEquals(listOf("updated lessons/l1", "updated steps/s1", "updated steps/s2"), written)
        // The step deleted on its own, earlier, stays deleted.
        assertEquals(listOf("s1", "s2"), ids("/api/steps?sort=id"))
        assertEquals(listOf("s3"), ids("/api/steps?deleted=only"))
    }

    @Test
    fun `a restore waits for what the record points to, and nothing new may point to a deleted record`() = app {
        seed()
        client.delete("/api/lessons/l1") { editor() }
        client.delete("/api/lessons/l2") { editor() }
        client.delete("/api/courses/c1") { editor() }

        val early = client.post("/api/lessons/l1/restore") { editor() }
        assertEquals(HttpStatusCode.Conflict, early.status)
        assertEquals("Restore 'courses/c1' first: 'lessons/l1' points to it through 'courseId'.", message(early))

        val pointing = client.post("/api/lessons") { editor(); json("""{"title": "Roux", "courseId": "c1"}""") }
        assertEquals(HttpStatusCode.UnprocessableEntity, pointing.status)
        assertEquals("'courses/c1' is deleted.", pointing.json()["fields"]!!.jsonArray.single().jsonObject["message"]!!.jsonPrimitive.content)

        assertEquals(HttpStatusCode.OK, client.post("/api/courses/c1/restore") { editor() }.status)
        assertEquals(HttpStatusCode.OK, client.post("/api/lessons/l1/restore") { editor() }.status)
        assertEquals(listOf("l1"), ids("/api/lessons"))
    }

    @Test
    fun `a reference set to null on delete is kept while the record is deleted, and cleared when it is deleted for good`() = app {
        seed()
        make("/api/bookmarks", """{"id": "b1", "lessonId": "l1"}""", student)
        client.delete("/api/lessons/l1") { editor() }
        assertEquals("l1", client.get("/api/bookmarks/b1") { student() }.json()["lessonId"]!!.jsonPrimitive.content)

        client.delete("/api/lessons/l1?permanent=true") { editor() }
        assertEquals(JsonNull, client.get("/api/bookmarks/b1") { student() }.json()["lessonId"])
    }

    @Test
    fun `the delete hooks run once, when the record leaves the live ones, and may refuse it`() = app(
        setup = {
            hooks {
                beforeDelete("lessons") { deletion ->
                    hookCalls += "before ${deletion.id}"
                    if (deletion.id == "l2") veto("Sauces stay.") else proceed(Unit)
                }
                afterDelete("lessons") { deleted -> hookCalls += "after ${deleted[Resource.ID]}" }
            }
        },
    ) {
        seed()
        client.delete("/api/lessons/l1") { editor() }
        written.clear()
        client.delete("/api/lessons/l1?permanent=true") { editor() }
        assertEquals(listOf("before l1", "after l1"), hookCalls)
        assertEquals(listOf("deleted lessons/l1"), written)

        val vetoed = client.delete("/api/lessons/l2") { editor() }
        assertEquals(HttpStatusCode.UnprocessableEntity, vetoed.status)
        assertEquals("Sauces stay.", message(vetoed))
        assertEquals(listOf("l2"), ids("/api/lessons"))
    }

    @Test
    fun `a deleted record keeps its unique values, so a restore never clashes`() = app {
        seed()
        client.delete("/api/lessons/l1") { editor() }
        client.delete("/api/lessons/l2") { editor() }
        client.delete("/api/courses/c1") { editor() }
        val clash = client.post("/api/courses") { editor(); json("""{"title": "Basics again", "code": "BAS"}""") }
        assertEquals(HttpStatusCode.UnprocessableEntity, clash.status)
        assertEquals("unique", clash.json()["fields"]!!.jsonArray.single().jsonObject["code"]!!.jsonPrimitive.content)
    }

    @Test
    fun `an action deletes what is live and restores what is deleted`() = app {
        seed()
        make("/api/lessons", """{"id": "knives", "title": "Knife skills", "courseId": "c1"}""")
        make("/api/lessons", """{"id": "plating", "title": "Plating", "courseId": "c1"}""")
        client.delete("/api/lessons/knives") { editor() }

        // "knives" has no minutes either, but it is already deleted, so only "plating" is.
        val tidied = client.post("/api/lessons/actions/tidy") { editor() }
        assertEquals(HttpStatusCode.OK, tidied.status, tidied.json().toString())
        assertEquals("1", tidied.json()["removed"]!!.jsonPrimitive.content)
        assertEquals(listOf("knives", "l1", "l2"), ids("/api/lessons?sort=id"))
        assertEquals(listOf("plating"), ids("/api/lessons?deleted=only"))
    }

    @Test
    fun `the deleted and permanent parameters are checked`() = app {
        seed()
        val badChoice = client.get("/api/lessons?deleted=maybe") { editor() }
        assertEquals(HttpStatusCode.BadRequest, badChoice.status)
        assertEquals("deleted takes only, include or exclude, not 'maybe'.", message(badChoice))
        assertEquals(HttpStatusCode.BadRequest, client.delete("/api/lessons/l1?permanent=yes") { editor() }.status)
        // A filter on the deletion time works like any other.
        client.delete("/api/lessons/l1") { editor() }
        assertEquals(listOf("l1"), ids("/api/lessons?deleted=include&deletedAt[null]=false"))
        assertNotEquals(emptyList(), ids("/api/lessons?deleted=exclude"))
    }

    @Test
    fun `a direct read of the data source sees deleted records as they are`() = app {
        seed()
        client.delete("/api/lessons/l1") { editor() }
        val lessons = schoolSchema.resource("lessons")!!
        val stored = runtime.dataSource.get(lessons, "l1")!!
        assertEquals(Value.Timestamp(start), stored["deletedAt"])
        val live = runtime.dataSource.list(
            lessons,
            io.github.basekt.data.Query(filter = runtime.service.deletedFilter(lessons)),
        ).items.map { it[Resource.ID] }
        assertEquals(listOf<Value?>(Value.Text("l2")), live)
        val viaFilter = Filter.Compare("courseId", Comparison.EQ, Value.Text("c1"))
        assertEquals(2, runtime.dataSource.list(lessons, io.github.basekt.data.Query(filter = viaFilter)).items.size)
    }
}
