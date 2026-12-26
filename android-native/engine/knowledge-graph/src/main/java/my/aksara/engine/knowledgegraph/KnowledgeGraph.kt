package my.aksara.engine.knowledgegraph

import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

data class GraphNode(
    val id: String,
    val kind: String,
    val label: String,
    val normalizedLabel: String = label.trim().lowercase(),
    val createdAtEpochMs: Long
)

data class GraphEdge(
    val id: String,
    val sourceNodeId: String,
    val targetNodeId: String,
    val relation: String,
    val weight: Float = 1f,
    val sourceRef: String? = null,
    val createdAtEpochMs: Long
)

data class GraphNeighbor(val node: GraphNode, val edge: GraphEdge, val depth: Int)

data class GraphTraversalRequest(
    val seedNodeId: String,
    val maxDepth: Int = 2,
    val maxResults: Int = 40,
    val allowedRelations: Set<String>? = null
)

interface KnowledgeGraphStore : AutoCloseable {
    fun upsertNode(node: GraphNode)
    fun upsertEdge(edge: GraphEdge)
    fun findNode(id: String): GraphNode?
    fun findNodeByNormalizedLabel(kind: String, normalizedLabel: String): GraphNode?
    fun neighbors(nodeId: String, limit: Int): List<GraphNeighbor>
    /** Removes these nodes, their edges, and every neighbour that is left without any edge. */
    fun removeNodes(ids: Collection<String>): Int
    /** Writes that belong together. */
    fun batch(writes: () -> Unit) = writes()
    /** Clear derived graph data when its canonical memory source is disabled or rebuilt. */
    fun clear(): Int
    override fun close() = Unit
}

/** Deterministic store for contract tests and non-persistent graph operations. */
class InMemoryKnowledgeGraphStore : KnowledgeGraphStore {
    private val lock = ReentrantReadWriteLock()
    private val nodes = linkedMapOf<String, GraphNode>()
    private val edges = linkedMapOf<String, GraphEdge>()

    override fun upsertNode(node: GraphNode) = lock.write {
        require(node.id.isNotBlank() && node.kind.isNotBlank() && node.label.isNotBlank())
        require(node.normalizedLabel.isNotBlank())
        nodes[node.id] = node
    }

    override fun upsertEdge(edge: GraphEdge) = lock.write {
        require(edge.id.isNotBlank() && edge.relation.isNotBlank())
        require(edge.sourceNodeId != edge.targetNodeId)
        require(edge.weight.isFinite() && edge.weight in 0f..1f)
        require(nodes.containsKey(edge.sourceNodeId) && nodes.containsKey(edge.targetNodeId)) {
            "Both graph endpoints must exist before an edge is written"
        }
        edges[edge.id] = edge
    }

    override fun findNode(id: String): GraphNode? = lock.read { nodes[id] }

    override fun findNodeByNormalizedLabel(kind: String, normalizedLabel: String): GraphNode? =
        lock.read { nodes.values.firstOrNull { it.kind == kind && it.normalizedLabel == normalizedLabel } }

    override fun removeNodes(ids: Collection<String>): Int = lock.write {
        val gone = ids.toSet()
        val cut = edges.values.filter { it.sourceNodeId in gone || it.targetNodeId in gone }
        cut.forEach { edges.remove(it.id) }
        val linked = edges.values.flatMapTo(HashSet()) { listOf(it.sourceNodeId, it.targetNodeId) }
        val orphans = cut.flatMap { listOf(it.sourceNodeId, it.targetNodeId) }.toSet() - gone - linked
        (gone + orphans).count { nodes.remove(it) != null }
    }

    override fun clear(): Int = lock.write {
        val removed = nodes.size + edges.size
        edges.clear()
        nodes.clear()
        removed
    }

    override fun neighbors(nodeId: String, limit: Int): List<GraphNeighbor> = lock.read {
        require(limit in 1..500)
        edges.values.asSequence()
            .filter { it.sourceNodeId == nodeId || it.targetNodeId == nodeId }
            .sortedByDescending { it.weight }
            .mapNotNull { edge ->
                val otherId = if (edge.sourceNodeId == nodeId) edge.targetNodeId else edge.sourceNodeId
                nodes[otherId]?.let { GraphNeighbor(it, edge, 1) }
            }
            .take(limit)
            .toList()
    }
}

class KnowledgeGraphTraversal(private val store: KnowledgeGraphStore) {
    fun traverse(request: GraphTraversalRequest): List<GraphNeighbor> {
        require(request.maxDepth in 1..4)
        require(request.maxResults in 1..200)
        if (store.findNode(request.seedNodeId) == null) return emptyList()

        val visited = mutableSetOf(request.seedNodeId)
        val queue = ArrayDeque<Pair<String, Int>>()
        val results = mutableListOf<GraphNeighbor>()
        queue.add(request.seedNodeId to 0)

        while (queue.isNotEmpty() && results.size < request.maxResults) {
            val (currentId, depth) = queue.removeFirst()
            if (depth >= request.maxDepth) continue
            for (neighbor in store.neighbors(currentId, 500)) {
                if (request.allowedRelations != null && neighbor.edge.relation !in request.allowedRelations) continue
                if (!visited.add(neighbor.node.id)) continue
                val nextDepth = depth + 1
                results += neighbor.copy(depth = nextDepth)
                if (nextDepth < request.maxDepth) queue.add(neighbor.node.id to nextDepth)
                if (results.size >= request.maxResults) break
            }
        }
        return results
    }
}
