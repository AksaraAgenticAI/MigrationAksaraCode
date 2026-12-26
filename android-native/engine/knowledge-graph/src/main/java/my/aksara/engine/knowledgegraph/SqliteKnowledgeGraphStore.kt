package my.aksara.engine.knowledgegraph

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * App-private SQLite persistence. No prompt text, embeddings, or remote identifiers
 * are written implicitly; callers choose the node labels and source references.
 */
class SqliteKnowledgeGraphStore(context: Context) : KnowledgeGraphStore {
    private val helper = GraphDbHelper(context.applicationContext)

    override fun upsertNode(node: GraphNode) {
        require(node.id.isNotBlank() && node.kind.isNotBlank() && node.label.isNotBlank())
        require(node.normalizedLabel.isNotBlank())
        val values = ContentValues().apply {
            put("node_id", node.id)
            put("kind", node.kind)
            put("label", node.label)
            put("normalized_label", node.normalizedLabel)
            put("created_at_ms", node.createdAtEpochMs)
        }
        val db = helper.writableDatabase
        val updated = db.update("graph_nodes", values, "node_id = ?", arrayOf(node.id))
        if (updated == 0) db.insertWithOnConflict("graph_nodes", null, values, SQLiteDatabase.CONFLICT_ABORT)
    }

    override fun upsertEdge(edge: GraphEdge) {
        require(edge.id.isNotBlank() && edge.relation.isNotBlank())
        require(edge.sourceNodeId != edge.targetNodeId)
        require(edge.weight.isFinite() && edge.weight in 0f..1f)
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            check(nodeExists(db, edge.sourceNodeId) && nodeExists(db, edge.targetNodeId)) {
                "Both graph endpoints must exist before an edge is written"
            }
            val values = ContentValues().apply {
                put("edge_id", edge.id)
                put("source_node_id", edge.sourceNodeId)
                put("target_node_id", edge.targetNodeId)
                put("relation", edge.relation)
                put("weight", edge.weight)
                put("source_ref", edge.sourceRef)
                put("created_at_ms", edge.createdAtEpochMs)
            }
            db.insertWithOnConflict("graph_edges", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override fun findNode(id: String): GraphNode? =
        helper.readableDatabase.rawQuery(
            "SELECT node_id, kind, label, normalized_label, created_at_ms FROM graph_nodes WHERE node_id = ? LIMIT 1",
            arrayOf(id)
        ).use { cursor -> if (cursor.moveToFirst()) cursor.toGraphNode() else null }

    override fun findNodeByNormalizedLabel(kind: String, normalizedLabel: String): GraphNode? =
        helper.readableDatabase.rawQuery(
            "SELECT node_id, kind, label, normalized_label, created_at_ms FROM graph_nodes WHERE kind = ? AND normalized_label = ? LIMIT 1",
            arrayOf(kind, normalizedLabel)
        ).use { cursor -> if (cursor.moveToFirst()) cursor.toGraphNode() else null }

    override fun neighbors(nodeId: String, limit: Int): List<GraphNeighbor> {
        require(limit in 1..500)
        val sql = """
            SELECT n.node_id, n.kind, n.label, n.normalized_label, n.created_at_ms,
                   e.edge_id, e.source_node_id, e.target_node_id, e.relation, e.weight, e.source_ref, e.created_at_ms
            FROM graph_edges e
            JOIN graph_nodes n ON n.node_id = CASE
                WHEN e.source_node_id = ? THEN e.target_node_id ELSE e.source_node_id END
            WHERE e.source_node_id = ? OR e.target_node_id = ?
            ORDER BY e.weight DESC, e.created_at_ms DESC
            LIMIT ?
        """.trimIndent()
        return helper.readableDatabase.rawQuery(sql, arrayOf(nodeId, nodeId, nodeId, limit.toString())).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val node = cursor.toGraphNode()
                    val edge = GraphEdge(
                        id = cursor.getString(5),
                        sourceNodeId = cursor.getString(6),
                        targetNodeId = cursor.getString(7),
                        relation = cursor.getString(8),
                        weight = cursor.getFloat(9),
                        sourceRef = if (cursor.isNull(10)) null else cursor.getString(10),
                        createdAtEpochMs = cursor.getLong(11)
                    )
                    add(GraphNeighbor(node, edge, 1))
                }
            }
        }
    }

    override fun removeNodes(ids: Collection<String>): Int {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val neighbours = HashSet<String>()
            var removed = 0
            for (id in ids) {
                db.rawQuery("SELECT source_node_id FROM graph_edges WHERE target_node_id = ? UNION SELECT target_node_id FROM graph_edges WHERE source_node_id = ?",
                    arrayOf(id, id)).use { while (it.moveToNext()) neighbours += it.getString(0) }
                // Its edges go with it: both ends are declared ON DELETE CASCADE.
                removed += db.delete("graph_nodes", "node_id = ?", arrayOf(id))
            }
            for (id in neighbours) removed += db.delete("graph_nodes", "node_id = ? AND NOT EXISTS (SELECT 1 FROM graph_edges WHERE source_node_id = ?) " +
                "AND NOT EXISTS (SELECT 1 FROM graph_edges WHERE target_node_id = ?)", arrayOf(id, id, id))
            db.setTransactionSuccessful()
            return removed
        } finally {
            db.endTransaction()
        }
    }

    override fun batch(writes: () -> Unit) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try { writes(); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    override fun clear(): Int {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val edges = db.delete("graph_edges", null, null)
            val nodes = db.delete("graph_nodes", null, null)
            db.setTransactionSuccessful()
            return edges + nodes
        } finally {
            db.endTransaction()
        }
    }

    override fun close() = helper.close()

    private fun nodeExists(db: SQLiteDatabase, id: String): Boolean =
        db.rawQuery("SELECT 1 FROM graph_nodes WHERE node_id = ? LIMIT 1", arrayOf(id)).use { it.moveToFirst() }

    private fun android.database.Cursor.toGraphNode() = GraphNode(
        id = getString(0),
        kind = getString(1),
        label = getString(2),
        normalizedLabel = getString(3),
        createdAtEpochMs = getLong(4)
    )

    private class GraphDbHelper(context: Context) :
        SQLiteOpenHelper(context, "aksara_knowledge_graph.db", null, 1) {
        override fun onConfigure(db: SQLiteDatabase) {
            db.setForeignKeyConstraintsEnabled(true)
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE graph_nodes (
                    node_id TEXT PRIMARY KEY NOT NULL,
                    kind TEXT NOT NULL,
                    label TEXT NOT NULL,
                    normalized_label TEXT NOT NULL,
                    created_at_ms INTEGER NOT NULL
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX idx_graph_nodes_label ON graph_nodes(kind, normalized_label)")
            db.execSQL("""
                CREATE TABLE graph_edges (
                    edge_id TEXT PRIMARY KEY NOT NULL,
                    source_node_id TEXT NOT NULL REFERENCES graph_nodes(node_id) ON DELETE CASCADE,
                    target_node_id TEXT NOT NULL REFERENCES graph_nodes(node_id) ON DELETE CASCADE,
                    relation TEXT NOT NULL,
                    weight REAL NOT NULL CHECK(weight >= 0 AND weight <= 1),
                    source_ref TEXT,
                    created_at_ms INTEGER NOT NULL,
                    CHECK(source_node_id <> target_node_id)
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX idx_graph_edges_source ON graph_edges(source_node_id, relation, weight)")
            db.execSQL("CREATE INDEX idx_graph_edges_target ON graph_edges(target_node_id, relation, weight)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // Versioned migrations must be added before increasing the schema version.
        }
    }
}
