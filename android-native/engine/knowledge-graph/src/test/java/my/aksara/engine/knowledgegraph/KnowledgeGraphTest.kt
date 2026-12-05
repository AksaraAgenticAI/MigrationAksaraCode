package my.aksara.engine.knowledgegraph

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KnowledgeGraphTest {
    private fun node(id: String, label: String) = GraphNode(
        id = id, kind = "concept", label = label, createdAtEpochMs = 1L
    )

    @Test
    fun traversalReturnsBoundedRelatedNodesInBreadthFirstOrder() {
        val store = InMemoryKnowledgeGraphStore()
        store.upsertNode(node("a", "A"))
        store.upsertNode(node("b", "B"))
        store.upsertNode(node("c", "C"))
        store.upsertNode(node("d", "D"))
        store.upsertEdge(GraphEdge("ab", "a", "b", "relates_to", .9f, createdAtEpochMs = 1))
        store.upsertEdge(GraphEdge("bc", "b", "c", "supports", .8f, createdAtEpochMs = 2))
        store.upsertEdge(GraphEdge("ad", "a", "d", "mentions", .7f, createdAtEpochMs = 3))

        val result = KnowledgeGraphTraversal(store).traverse(
            GraphTraversalRequest("a", maxDepth = 2, maxResults = 3)
        )

        assertEquals(listOf("b", "d", "c"), result.map { it.node.id })
        assertEquals(listOf(1, 1, 2), result.map { it.depth })
    }

    @Test
    fun relationFilterAndMissingSeedAreSafe() {
        val store = InMemoryKnowledgeGraphStore()
        store.upsertNode(node("a", "A"))
        store.upsertNode(node("b", "B"))
        store.upsertEdge(GraphEdge("ab", "a", "b", "supports", .9f, createdAtEpochMs = 1))

        val filtered = KnowledgeGraphTraversal(store).traverse(
            GraphTraversalRequest("a", allowedRelations = setOf("contradicts"))
        )
        assertTrue(filtered.isEmpty())
        assertTrue(KnowledgeGraphTraversal(store).traverse(GraphTraversalRequest("missing")).isEmpty())
    }

    @Test
    fun edgeRequiresExistingEndpointsAndValidWeight() {
        val store = InMemoryKnowledgeGraphStore()
        store.upsertNode(node("a", "A"))
        try {
            store.upsertEdge(GraphEdge("bad", "a", "missing", "relates_to", createdAtEpochMs = 1))
            throw AssertionError("Expected missing endpoint to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
        store.upsertNode(node("b", "B"))
        try {
            store.upsertEdge(GraphEdge("bad-weight", "a", "b", "relates_to", 1.2f, createdAtEpochMs = 1))
            throw AssertionError("Expected out-of-range weight to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    fun normalizedLookupUsesKindAndNormalizedLabel() {
        val store = InMemoryKnowledgeGraphStore()
        store.upsertNode(node("a", "Shaiful"))
        assertEquals("a", store.findNodeByNormalizedLabel("concept", "shaiful")?.id)
        assertTrue(store.findNodeByNormalizedLabel("person", "shaiful") == null)
    }
}
