package io.github.basekt.schema

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A mistake in a schema's definition, at [path] such as `resources.books.fields.title`. */
@Serializable
public data class SchemaProblem(
    /** Where the problem is, as a dotted path of names. */
    val path: String,
    /** What is wrong, in a sentence. */
    val message: String,
)

/** Thrown when a schema with [problems] is built, decoded or installed. */
public class InvalidSchemaException(
    /** Every problem found. */
    public val problems: List<SchemaProblem>,
) : IllegalArgumentException(
    "Invalid schema:\n" + problems.joinToString("\n") { "  ${it.path}: ${it.message}" },
)

/** The JSON format of schemas: a `kind` property tells the variants of rules, relations and access apart. */
internal val SchemaJson: Json = Json {
    classDiscriminator = "kind"
    ignoreUnknownKeys = false
    prettyPrint = false
}

private val namePattern = Regex("[A-Za-z][A-Za-z0-9_]*")

private val extensionKey = Regex("[A-Za-z][A-Za-z0-9_.-]*")

/** A time zone region of the IANA database, such as `Asia/Manila` or `UTC`. Fixed offsets aren't regions. */
private val timeZonePattern = Regex("[A-Za-z][A-Za-z0-9_+-]*(/[A-Za-z0-9_+-]+)*")

/** A bucket name: the first segment of a file's key. */
private val bucketPattern = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")

internal object SchemaChecker {
    fun check(schema: Schema): List<SchemaProblem> {
        val problems = mutableListOf<SchemaProblem>()
        fun problem(path: String, message: String) = problems.add(SchemaProblem(path, message))

        if (schema.resources.isEmpty()) problem("resources", "A schema needs at least one resource.")
        duplicates(schema.resources.map { it.name }).forEach { problem("resources.$it", "Resource '$it' is declared twice.") }

        for (resource in schema.resources) {
            val at = "resources.${resource.name}"
            if (!namePattern.matches(resource.name)) problem(at, "'${resource.name}' is not a valid name: use letters, digits and '_', starting with a letter.")
            duplicates(resource.fields.map { it.name }).forEach { problem("$at.fields.$it", "Field '$it' is declared twice.") }
            for (field in resource.fields) checkField(schema, field, "$at.fields.${field.name}", ::problem)
            duplicates(resource.relations.map { it.name }).forEach { problem("$at.relations.$it", "Relation '$it' is declared twice.") }
            for (relation in resource.relations) checkRelation(schema, resource, relation, "$at.relations.${relation.name}", ::problem)
            val versions = resource.fields.filter { it.auto == Auto.Version }
            if (versions.size > 1) problem("$at.fields", "A resource has at most one version field, not ${versions.joinToString { it.name }}.")
            checkSoftDelete(schema, resource, at, ::problem)
            duplicates(resource.actions.map { it.name }).forEach { problem("$at.actions.$it", "Action '$it' is declared twice.") }
            for (action in resource.actions) checkAction(schema, action, "$at.actions.${action.name}", ::problem)
            checkWorkflow(schema, resource, "$at.workflow", ::problem)
            if (resource.group != null && resource.group.isBlank()) problem("$at.group", "A menu group can't be blank.")
            duplicates(resource.reports.map { it.name }).forEach { problem("$at.reports.$it", "Report '$it' is declared twice.") }
            for (report in resource.reports) checkReport(resource, report, "$at.reports.${report.name}", ::problem)
            for (key in resource.extensions.keys) if (!extensionKey.matches(key)) problem("$at.extensions.$key", "'$key' is not a valid extension key: use letters, digits, '.', '_' and '-', starting with a letter.")
            for (field in resource.fields) (field.auto as? Auto.Inherited)?.let { checkInherited(schema, resource, field, it, "$at.fields.${field.name}", ::problem) }
            resource.permissions.scopes.forEachIndexed { i, scope -> checkScope(resource, scope, "$at.permissions.scopes.$i", ::problem) }
            checkId(resource, "$at.id", ::problem)
            if (resource.provided) checkProvided(resource, at, ::problem)
            for (field in resource.fields) {
                val target = field.target?.let { schema.resource(it) }
                if (field.type == FieldType.REFERENCE && target?.provided == true) {
                    problem("$at.fields.${field.name}", "'${target.name}' is provided by the application's code, so no reference field can point to it.")
                }
            }
        }
        return problems
    }

    private fun checkField(
        schema: Schema,
        field: Field,
        at: String,
        problem: (String, String) -> Unit,
        input: Boolean = false,
        item: Boolean = false,
    ) {
        if (field.list && field.type == FieldType.FILE) problem(at, "A list can't hold files.")
        if (field.list && field.unique) problem(at, "A list can't be unique.")
        if (field.list && field.auto != null) problem(at, "A list can't be set automatically.")
        if (field.type == FieldType.OBJECT) {
            when {
                input -> problem(at, "An action's input can't hold objects.")
                item -> problem(at, "An object's item can't hold objects.")
                !field.list -> problem(at, "An object field is a list: declare it with objects().")
            }
            val subFields = field.fields.orEmpty()
            if (subFields.isEmpty()) problem(at, "An object field needs at least one field of its own.")
            duplicates(subFields.map { it.name }).forEach { problem("$at.fields.$it", "Field '$it' is declared twice.") }
            for (sub in subFields) checkField(schema, sub, "$at.fields.${sub.name}", problem, item = true)
            if (field.unique) problem(at, "An object field can't be unique.")
            if (field.hidden) problem(at, "An object field can't be hidden.")
        } else {
            if (field.fields != null) problem(at, "Only an object field has fields of its own.")
            if (field.itemIds) problem(at, "Only an object field's items can have ids.")
        }
        if (item) {
            if (field.type == FieldType.FILE) problem(at, "An object's item can't hold files.")
            if (field.type == FieldType.REFERENCE) problem(at, "An object's item can't hold references.")
            if (field.unique) problem(at, "An object's field can't be unique.")
            if (field.auto != null) problem(at, "An object's field can't be set automatically.")
            if (field.hidden) problem(at, "An object's field can't be hidden.")
        }
        if (!namePattern.matches(field.name)) problem(at, "'${field.name}' is not a valid name: use letters, digits and '_', starting with a letter.")
        if (field.name == Resource.ID) problem(at, "'${Resource.ID}' is reserved: every record has it already.")
        when (field.type) {
            FieldType.ENUM -> when {
                field.values.isNullOrEmpty() -> problem(at, "An enum field needs at least one value.")
                field.values.size != field.values.toSet().size -> problem(at, "An enum field's values must be unique.")
            }
            FieldType.REFERENCE -> when {
                field.target == null -> problem(at, "A reference field needs a target resource.")
                schema.resource(field.target) == null -> problem(at, "The target resource '${field.target}' doesn't exist.")
            }
            FieldType.FILE -> if (field.bucket == null || !bucketPattern.matches(field.bucket)) {
                problem(at, "A file field needs a bucket name of letters, digits, '.', '_' and '-', starting with a letter or digit.")
            }
            else -> Unit
        }
        if (field.type != FieldType.ENUM && field.values != null) problem(at, "Only an enum field has values.")
        if (field.type != FieldType.REFERENCE && field.target != null) problem(at, "Only a reference field has a target.")
        if (field.type != FieldType.FILE && field.bucket != null) problem(at, "Only a file field has a bucket.")
        field.markdown?.let { options ->
            if (field.type != FieldType.STRING) problem(at, "Only a string field can be Markdown, not ${field.type.name.lowercase()}.")
            if (field.unique) problem(at, "A Markdown field can't be unique.")
            if (options.maxLength !in 1..MarkdownOptions.LIMIT) {
                problem(at, "A Markdown field's maxLength must be between 1 and ${MarkdownOptions.LIMIT}, not ${options.maxLength}.")
            }
            when {
                options.imageBucket == null -> Unit
                !options.images -> problem(at, "Only a Markdown field that allows images has an image bucket.")
                !bucketPattern.matches(options.imageBucket) ->
                    problem(at, "A Markdown field's image bucket is a name of letters, digits, '.', '_' and '-', starting with a letter or digit.")
            }
        }
        if (field.hidden && field.required) problem(at, "A hidden field can't be required: no client could fill it in.")
        if (field.unique && field.auto != null && field.auto !is Auto.Sequence) {
            problem(at, "Only a sequence can be an automatic unique field.")
        }
        for (rule in field.rules) checkRule(field, rule, at, problem)
        field.auto?.let { checkAuto(field, it, at, problem) }
    }

    private fun checkInherited(schema: Schema, resource: Resource, field: Field, auto: Auto.Inherited, at: String, problem: (String, String) -> Unit) {
        val via = resource.field(auto.via)
        if (via == null || via.type != FieldType.REFERENCE) {
            problem(at, "An inherited field needs a reference field to copy through, but '${auto.via}' isn't one.")
            return
        }
        val parent = schema.resource(via.target.orEmpty())?.field(auto.field)
        when {
            parent == null -> problem(at, "'${via.target}' has no field '${auto.field}' to inherit.")
            parent.type != field.type || parent.list != field.list -> problem(at, "'${via.target}.${auto.field}' has a different type than this field.")
            parent.auto is Auto.Inherited -> Unit
        }
    }

    private fun checkAuto(field: Field, auto: Auto, at: String, problem: (String, String) -> Unit) {
        when (auto) {
            Auto.CreatedAt, Auto.UpdatedAt -> if (field.type != FieldType.INSTANT) {
                problem(at, "A creation or update time needs an instant field.")
            }
            Auto.State -> if (field.type != FieldType.ENUM) problem(at, "A workflow's state needs an enum field.")
            Auto.Version -> if (field.type != FieldType.INT && field.type != FieldType.LONG) {
                problem(at, "A version needs an int or long field.")
            }
            Auto.CreatedBy, Auto.UpdatedBy -> if (field.type != FieldType.STRING && field.type != FieldType.REFERENCE) {
                problem(at, "A caller id needs a string or reference field.")
            }
            Auto.DeletedAt -> {
                if (field.type != FieldType.INSTANT) problem(at, "A deletion time needs an instant field.")
                if (field.required) problem(at, "A deletion time can't be required: a live record has none.")
            }
            // Checked against the resource and schema, with the other cross-field rules.
            is Auto.Inherited -> Unit
            is Auto.Sequence -> {
                if (field.type != FieldType.STRING && field.type != FieldType.INT && field.type != FieldType.LONG) {
                    problem(at, "A sequence needs a string, int or long field.")
                }
                if (field.type != FieldType.STRING && (auto.prefix.isNotEmpty() || auto.digits != 0)) {
                    problem(at, "Only a string sequence has a prefix or digits.")
                }
                if (auto.digits !in 0..18) problem(at, "A sequence's digits must be between 0 and 18, not ${auto.digits}.")
                if (auto.start < 0) problem(at, "A sequence can't start below 0.")
            }
        }
    }

    private fun checkRule(field: Field, rule: Rule, at: String, problem: (String, String) -> Unit) {
        val numeric = field.type == FieldType.INT || field.type == FieldType.LONG || field.type == FieldType.DECIMAL
        val text = field.type == FieldType.STRING
        when (rule) {
            is Rule.Min, is Rule.Max -> {
                val bound = if (rule is Rule.Min) rule.value else (rule as Rule.Max).value
                val name = if (rule is Rule.Min) "min" else "max"
                if (!numeric) problem(at, "The $name rule applies to int, long and decimal fields only.")
                else if (Value.Decimal.parseOrNull(bound) == null) problem(at, "The $name bound '$bound' is not a decimal number.")
            }
            is Rule.Length -> when {
                !text -> problem(at, "The length rule applies to string fields only.")
                rule.min == null && rule.max == null -> problem(at, "The length rule needs a min, a max or both.")
                (rule.min ?: 0) < 0 || (rule.max ?: 0) < 0 -> problem(at, "Length bounds can't be negative.")
                rule.min != null && rule.max != null && rule.min > rule.max -> problem(at, "The length min is greater than its max.")
            }
            is Rule.Pattern -> when {
                !text -> problem(at, "The pattern rule applies to string fields only.")
                runCatching { Regex(rule.regex) }.isFailure -> problem(at, "The pattern '${rule.regex}' is not a valid regular expression.")
            }
            is Rule.Custom -> if (rule.name.isBlank()) problem(at, "A custom rule needs a validator name.")
        }
    }

    private fun checkRelation(schema: Schema, resource: Resource, relation: Relation, at: String, problem: (String, String) -> Unit) {
        val target = schema.resource(relation.target)
        if (target == null) {
            problem(at, "The target resource '${relation.target}' doesn't exist.")
            return
        }
        when (relation) {
            is Relation.BelongsTo -> {
                val field = resource.field(relation.field)
                if (field?.type != FieldType.REFERENCE || field.target != target.name) {
                    problem(at, "'${relation.field}' must be a reference field on '${resource.name}' that targets '${target.name}'.")
                } else if (field.list) {
                    problem(at, "'${relation.field}' is a list of references, which a relation can't use yet.")
                } else if (relation.onDelete == OnDelete.SET_NULL) {
                    if (field.required) problem(at, "'${relation.field}' is required, so deleting the target can't set it to null.")
                    if (field.name in resource.id.key) problem(at, "'${relation.field}' is part of the id, so deleting the target can't set it to null.")
                }
            }
            is Relation.HasMany -> {
                val field = target.field(relation.foreignField)
                if (field?.type != FieldType.REFERENCE || field.target != resource.name) {
                    problem(at, "'${relation.foreignField}' must be a reference field on '${target.name}' that targets '${resource.name}'.")
                } else if (field.list) {
                    problem(at, "'${relation.foreignField}' is a list of references, which a relation can't use yet.")
                }
            }
        }
    }

    private fun checkId(resource: Resource, at: String, problem: (String, String) -> Unit) {
        val id = resource.id
        val text = Field(Resource.ID, FieldType.STRING)
        for (rule in id.rules) {
            if (rule is Rule.Min || rule is Rule.Max) problem("$at.rules", "An id takes length, pattern and custom rules only.")
            else checkRule(text, rule, "$at.rules", problem)
        }
        if (id.source != IdSource.KEY) {
            if (id.key.isNotEmpty()) problem("$at.key", "Only an id of source 'key' has key fields.")
            return
        }
        if (id.format != null) problem("$at.format", "A key id is made from its fields, so it has no format of its own.")
        if (id.rules.isNotEmpty()) problem("$at.rules", "A key id is made by the server, so it takes no rules: put them on its fields.")
        if (id.key.size < 2) problem("$at.key", "A key needs at least two fields; for one, use a natural id.")
        duplicates(id.key).forEach { problem("$at.key", "'$it' is in the key twice.") }
        for (name in id.key.distinct()) {
            val field = resource.field(name)
            when {
                field == null -> problem("$at.key", "'${resource.name}' has no field '$name'.")
                field.type !in keyTypes -> problem("$at.key", "'$name' is a ${field.type.name.lowercase()} field; a key takes string, enum, reference, int and long fields.")
                field.auto != null && field.auto != Auto.CreatedBy && field.auto !is Auto.Inherited ->
                    problem("$at.key", "'$name' changes on its own, so it can't be part of the key.")
                field.hidden -> problem("$at.key", "'$name' is hidden, so it can't be part of an id the API shows.")
                field.list -> problem("$at.key", "'$name' is a list, so it can't be part of the key.")
            }
        }
    }

    /** Refuses what a resource whose records come from the application's code could never serve: anything written. */
    /**
     * A resource keeps deleted records through one deletion time. Its `deleted` query parameter takes the name, and a
     * delete that cascades must be able to keep the records it reaches too, so a restore can bring them back.
     */
    private fun checkSoftDelete(schema: Schema, resource: Resource, at: String, problem: (String, String) -> Unit) {
        val times = resource.fields.filter { it.auto == Auto.DeletedAt }
        if (times.size > 1) problem("$at.fields", "A resource has at most one deletion time, not ${times.joinToString { it.name }}.")
        if (times.isEmpty()) return
        val parameter = Resource.DELETED_PARAMETER
        if (resource.field(parameter) != null) {
            problem("$at.fields.$parameter", "A resource that keeps deleted records takes '$parameter' as a query parameter, so no field can have that name.")
        }
        for (child in schema.resources) {
            for (relation in child.relations.filterIsInstance<Relation.BelongsTo>()) {
                if (relation.target != resource.name || relation.onDelete != OnDelete.CASCADE || child.deletedField != null) continue
                problem(
                    "resources.${child.name}.relations.${relation.name}",
                    "'${resource.name}' keeps deleted records, so deleting one can't cascade to '${child.name}', which doesn't: " +
                        "give '${child.name}' softDelete() too, or another onDelete.",
                )
            }
        }
    }

    private fun checkProvided(resource: Resource, at: String, problem: (String, String) -> Unit) {
        val permissions = resource.permissions
        for (operation in listOf(Operation.CREATE, Operation.UPDATE, Operation.DELETE)) {
            if (permissions.of(operation) != Access.Nobody) {
                problem("$at.permissions", "A provided resource is read-only, so it can't grant ${operation.name.lowercase()}.")
            }
        }
        if (resource.workflow != null) problem("$at.workflow", "A provided resource is read-only, so it can't have a workflow.")
        if (resource.reports.isNotEmpty()) problem("$at.reports", "A provided resource can't be aggregated, so it can't have reports.")
        if (resource.id != IdSpec()) problem("$at.id", "A provided resource's ids come from its provider, so they take no source, rules or key.")
        for (field in resource.fields) {
            val path = "$at.fields.${field.name}"
            if (field.auto != null) problem(path, "A provided resource is never written, so the server can't set its fields.")
            if (field.unique) problem(path, "A provided resource is never written, so a field can't be unique.")
            if (field.type == FieldType.FILE) problem(path, "A provided resource is never written, so it can't have a file field.")
        }
    }

    private val keyTypes = setOf(FieldType.STRING, FieldType.ENUM, FieldType.REFERENCE, FieldType.INT, FieldType.LONG)

    private fun checkWorkflow(schema: Schema, resource: Resource, at: String, problem: (String, String) -> Unit) {
        val states = resource.fields.filter { it.auto == Auto.State }
        val workflow = resource.workflow
        if (workflow == null) {
            for (field in states) problem("${at.removeSuffix(".workflow")}.fields.${field.name}", "A state field needs a workflow.")
            return
        }
        val field = resource.field(workflow.field)
        if (field == null || field.type != FieldType.ENUM) {
            problem(at, "The workflow's field '${workflow.field}' must be an enum field of '${resource.name}'.")
            return
        }
        if (field.auto != Auto.State) problem(at, "The workflow's field '${workflow.field}' must be its state, not set otherwise.")
        val values = field.values.orEmpty()
        if (workflow.initial !in values) problem(at, "The initial state '${workflow.initial}' isn't one of ${values.joinToString()}.")
        duplicates(workflow.transitions.map { it.name }).forEach { problem("$at.transitions.$it", "Transition '$it' is declared twice.") }
        for (transition in workflow.transitions) {
            val path = "$at.transitions.${transition.name}"
            checkAction(schema, transition.asAction(), path, problem)
            if (resource.action(transition.name) != null) problem(path, "'${transition.name}' is also an action's name.")
            if (transition.from.isEmpty()) problem(path, "A transition needs at least one state to start from.")
            (transition.from + transition.to).filter { it !in values }.forEach { problem(path, "'$it' isn't one of ${values.joinToString()}.") }
        }
    }

    private fun checkAction(schema: Schema, action: Action, at: String, problem: (String, String) -> Unit) {
        if (!namePattern.matches(action.name)) problem(at, "'${action.name}' is not a valid name: use letters, digits and '_', starting with a letter.")
        if (action.confirm != null && action.confirm.isBlank()) problem(at, "A confirmation question can't be blank.")
        duplicates(action.input.map { it.name }).forEach { problem("$at.input.$it", "Input field '$it' is declared twice.") }
        for (field in action.input) {
            checkField(schema, field, "$at.input.${field.name}", problem, input = true)
            if (field.auto != null) problem("$at.input.${field.name}", "An action's input is the caller's, so the server can't set it.")
            if (field.hidden) problem("$at.input.${field.name}", "An action's input comes from the caller, so it can't be hidden.")
        }
    }

    private fun checkReport(resource: Resource, report: Report, at: String, problem: (String, String) -> Unit) {
        if (!namePattern.matches(report.name)) problem(at, "'${report.name}' is not a valid name: use letters, digits and '_', starting with a letter.")
        // A report shows what the API serves, so it can't total a hidden field; nor group by or total a list.
        fun visible(name: String): Field? = resource.field(name)?.takeUnless { it.hidden || it.list }
        when {
            report.chart == Chart.NUMBER && report.groupBy != null -> problem(at, "A number has no groups, so it can't group by '${report.groupBy}'.")
            report.chart != Chart.NUMBER && report.groupBy == null -> problem(at, "A ${report.chart.name.lowercase()} chart needs a field to group by.")
            report.groupBy != null && visible(report.groupBy) == null -> problem(at, "The group field '${report.groupBy}' doesn't exist on '${resource.name}'.")
            report.bucket != null && visible(report.groupBy.orEmpty())?.type != FieldType.INSTANT ->
                problem(at, "Only an instant field can be grouped by ${report.bucket.name.lowercase()}, not '${report.groupBy}'.")
        }
        val field = report.field
        if (field == null) {
            if (report.function != ReportFunction.COUNT) problem(at, "${report.function.name.lowercase()} needs a field.")
        } else {
            val type = visible(field)?.type
            when {
                type == null -> problem(at, "The field '$field' doesn't exist on '${resource.name}'.")
                report.function != ReportFunction.COUNT && type != FieldType.INT && type != FieldType.LONG && type != FieldType.DECIMAL ->
                    problem(at, "A chart needs numbers, so ${report.function.name.lowercase()} needs an int, long or decimal field, not '$field'.")
            }
        }
        if (report.limit !in 1..MAX_REPORT_GROUPS) problem(at, "A report shows from 1 to $MAX_REPORT_GROUPS groups, not ${report.limit}.")
        if (report.timeZone != null) {
            if (report.bucket == null && report.range == null) problem(at, "A time zone only applies to a time bucket or a range.")
            if (!timeZonePattern.matches(report.timeZone)) problem(at, "'${report.timeZone}' is not a time zone region such as Asia/Manila or UTC.")
        }
        report.filters.forEachIndexed { i, filter -> checkReportFilter(::visible, filter, "$at.filters.$i", problem) }
        report.range?.let { range ->
            if (visible(range.field)?.type != FieldType.INSTANT) problem("$at.range", "A range needs an instant field, not '${range.field}'.")
            if (range.last !in 1..MAX_RANGE_SPANS) problem("$at.range", "A range holds from 1 to $MAX_RANGE_SPANS spans, not ${range.last}.")
        }
        if (report.compare != null) {
            if (report.range == null) problem("$at.compare", "A comparison needs a range to compare with an earlier one.")
            if (report.chart == Chart.PIE) problem("$at.compare", "A pie can't show a comparison: use a bar, a line or a number.")
        }
    }

    private fun checkReportFilter(visible: (String) -> Field?, filter: ReportFilter, at: String, problem: (String, String) -> Unit) {
        val field = visible(filter.field)
        val name = filter.operator.name.lowercase()
        when {
            field == null -> problem(at, "The filtered field '${filter.field}' doesn't exist.")
            filter.operator == ReportOperator.NULL ->
                if (filter.values.singleOrNull() !in setOf("true", "false")) problem(at, "A null filter takes true or false.")
            filter.operator == ReportOperator.IN -> when {
                filter.values.isEmpty() -> problem(at, "An in filter needs at least one value.")
                // The values travel comma-separated, like the API's `field[in]=a,b`.
                filter.values.any { ',' in it } -> problem(at, "An in filter's values can't contain ','.")
            }
            filter.values.size != 1 -> problem(at, "A $name filter takes one value, not ${filter.values.size}.")
            filter.operator == ReportOperator.CONTAINS && field.type != FieldType.STRING ->
                problem(at, "A contains filter applies to string fields only.")
        }
        if (field != null && filter.operator != ReportOperator.NULL && filter.operator != ReportOperator.CONTAINS) {
            filter.values.filter { field.parse(it) == null }.forEach { problem(at, "'$it' is not a valid value for '${field.name}'.") }
        }
    }

    private fun checkScope(resource: Resource, scope: Scope, at: String, problem: (String, String) -> Unit) {
        for (clause in scope.clauses) {
            if (clause.field != Resource.ID) {
                val field = resource.field(clause.field)
                when {
                    field == null -> problem(at, "The scoped field '${clause.field}' doesn't exist on '${resource.name}'.")
                    field.list -> problem(at, "The scoped field '${clause.field}' is a list; a scope needs one value per record.")
                    field.type != FieldType.STRING && field.type != FieldType.ENUM && field.type != FieldType.REFERENCE ->
                        problem(at, "The scoped field '${clause.field}' must be a string, enum or reference field.")
                }
            }
            val match = clause.match
            if (match is ScopeMatch.Attribute && match.name.isBlank()) problem(at, "A scope needs an attribute name.")
        }
        if (scope.operations.isEmpty()) problem(at, "A scope needs at least one operation.")
        if (scope.unless.any { it.isBlank() }) problem(at, "A scope's unless roles can't be blank.")
    }

    private fun duplicates(names: List<String>): Set<String> =
        names.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
}
