package im.savy.app.push

import kotlinx.serialization.Serializable

/** The person's table of notifications in one CRM, as `GET /app/notices` says it. A channel missing in [Row.cells] is one the row does not have. */
@Serializable
data class Table(val cols: List<Col> = emptyList(), val groups: List<Group> = emptyList(), val where: String = "", val elsewhere: Boolean = false, val ask: Boolean = false) {
    @Serializable data class Col(val id: String = "", val label: String = "")
    @Serializable data class Group(val label: String = "", val rows: List<Row> = emptyList())
    @Serializable data class Row(val id: String = "", val label: String = "", val cells: Map<String, Boolean> = emptyMap())

    fun with(row: String, channel: String, on: Boolean) = copy(groups = groups.map { g -> g.copy(rows = g.rows.map { if (it.id == row) it.copy(cells = it.cells + (channel to on)) else it }) })
}
