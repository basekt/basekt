package io.github.basekt.schema

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SoftDeleteSchemaTest {
    /** A made-up recipe box that keeps deleted recipes, and their steps with them. */
    private val recipeSchema = schema {
        resource("recipes") {
            string("title") { required() }
            softDelete()
            permissions { read(everyone); write(authenticated) }
        }
        resource("steps") {
            string("text") { required() }
            belongsTo("recipe", "recipes", onDelete = OnDelete.CASCADE) { required() }
            instant("removedAt") { deletedAt() }
            permissions { read(everyone); write(authenticated) }
        }
        resource("ratings") {
            int("stars")
            belongsTo("recipe", "recipes", onDelete = OnDelete.SET_NULL)
            permissions { read(everyone); write(authenticated) }
        }
    }

    private fun problems(block: SchemaBuilder.() -> Unit): List<String> =
        assertFailsWith<InvalidSchemaException> { schema(block) }.problems.map { "${it.path}: ${it.message}" }

    @Test
    fun `softDelete declares the deletion time that survives a JSON round trip`() {
        val recipes = recipeSchema.resource("recipes")!!
        assertEquals(Field("deletedAt", FieldType.INSTANT, auto = Auto.DeletedAt), recipes.deletedField)
        assertEquals("removedAt", recipeSchema.resource("steps")!!.deletedField!!.name)
        assertNull(recipeSchema.resource("ratings")!!.deletedField)
        assertEquals(recipeSchema, Schema.fromJson(recipeSchema.toJson()))
        assertTrue("\"kind\":\"deletedAt\"" in recipeSchema.toJson())
    }

    @Test
    fun `a deletion time is one optional instant field`() {
        assertEquals(
            listOf(
                "resources.notes.fields.gone: A deletion time needs an instant field.",
                "resources.notes.fields.erased: A deletion time can't be required: a live record has none.",
                "resources.notes.fields: A resource has at most one deletion time, not gone, erased.",
            ),
            problems {
                resource("notes") {
                    string("gone") { deletedAt() }
                    instant("erased") { required(); deletedAt() }
                    permissions { read(everyone) }
                }
            },
        )
    }

    @Test
    fun `a resource that keeps deleted records can't have a field called deleted`() {
        assertEquals(
            listOf(
                "resources.notes.fields.deleted: A resource that keeps deleted records takes 'deleted' as a query parameter, so no field can have that name.",
            ),
            problems {
                resource("notes") {
                    bool("deleted")
                    softDelete()
                    permissions { read(everyone) }
                }
            },
        )
    }

    @Test
    fun `a delete that keeps the record can only cascade to records that can be kept too`() {
        assertEquals(
            listOf(
                "resources.pages.relations.notebook: 'notebooks' keeps deleted records, so deleting one can't cascade to 'pages', which doesn't: " +
                    "give 'pages' softDelete() too, or another onDelete.",
            ),
            problems {
                resource("notebooks") {
                    softDelete()
                    permissions { read(everyone) }
                }
                resource("pages") {
                    belongsTo("notebook", "notebooks", onDelete = OnDelete.CASCADE)
                    permissions { read(everyone) }
                }
            },
        )
    }

    @Test
    fun `a provided resource can't keep deleted records`() {
        val found = problems {
            resource("queue") {
                provided()
                softDelete()
                permissions { read(everyone) }
            }
        }
        assertEquals(listOf("resources.queue.fields.deletedAt: A provided resource is never written, so the server can't set its fields."), found)
    }
}
