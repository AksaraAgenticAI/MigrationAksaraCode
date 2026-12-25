package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
class WorkspaceCancellationRegistryTest {
    @Test fun nestedOwnersRestorePreviousCallback(){
        val registry=WorkspaceCancellationRegistry();val queue=Any();val child=Any();var called=""
        registry.register("OpenCode",queue){called="queue"}
        registry.register("OpenCode",child){called="child"}
        registry.stop("OpenCode");assertEquals("child",called)
        registry.unregister("OpenCode",child);registry.stop("OpenCode");assertEquals("queue",called)
        registry.unregister("OpenCode",queue);assertFalse(registry.available("OpenCode"))
    }
    @Test fun unregisteredOwnerCannotCancelNewOwner(){
        val registry=WorkspaceCancellationRegistry();val old=Any();val newer=Any();var calls=0
        registry.register("Media",old){error("stale")}
        registry.unregister("Media",old)
        registry.register("Media",newer){calls++}
        registry.unregister("Media",old);registry.stop("Media");assertEquals(1,calls)
        registry.unregister("Media",newer);registry.stop("Media");assertEquals(1,calls)
    }
}
