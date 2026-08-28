package com.ljt.news.domain

/**
 * V0.3.0 P4: FTS4 MATCH-expression builder. Pure & unit-testable.
 * User input is split into terms, each quoted to avoid FTS operators breaking the query.
 */
object Fts {
    fun matchQuery(userQuery: String): String {
        val terms = userQuery.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .map { "\"" + it.replace("\"", "") + "\"" }
        return terms.joinToString(" AND ")
    }
}
