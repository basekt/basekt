package io.github.basekt.server

import io.github.basekt.schema.Resource

/**
 * Which records a read reaches on a resource that keeps deleted records (see [io.github.basekt.schema.Auto.DeletedAt]).
 * Only callers who may delete the resource's records see the deleted ones.
 */
public enum class DeletedRecords {
    /** Only live records, as every read does by default. */
    EXCLUDE,

    /** Only deleted records: what can be restored or deleted for good. */
    ONLY,

    /** Live and deleted records alike. */
    INCLUDE,
    ;

    /** Whether a record that [deleted] or not is one this choice reaches. */
    public fun admits(deleted: Boolean): Boolean = when (this) {
        EXCLUDE -> !deleted
        ONLY -> deleted
        INCLUDE -> true
    }

    /** Reads the `deleted` query parameter. */
    public companion object {
        /**
         * Returns the choice [value] names: `only` or `include`, and [EXCLUDE] when it is `exclude` or absent. Throws
         * [ErrorCode.INVALID_QUERY] for anything else.
         */
        public fun parse(value: String?): DeletedRecords = when (value) {
            null, "", "exclude" -> EXCLUDE
            "only" -> ONLY
            "include" -> INCLUDE
            else -> throw ApiException(
                ErrorCode.INVALID_QUERY,
                "${Resource.DELETED_PARAMETER} takes only, include or exclude, not '$value'.",
            )
        }
    }
}
