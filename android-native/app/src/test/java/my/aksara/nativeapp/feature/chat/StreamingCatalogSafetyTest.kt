package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class StreamingCatalogSafetyTest {
    @Test fun onlyHttpsWithoutCredentialsOrFragmentsIsAccepted(){
        assertEquals("https://example.org/live",AksaraStreamingCatalog.safeStreamUrl("https://example.org/live"))
        for(url in listOf("http://example.org/live","file:///data/local/file","content://example/file","https://user:password@example.org/live","https://example.org/live#fragment","https://example.org/\nfile","")){
            assertNull(url,AksaraStreamingCatalog.safeStreamUrl(url))
        }
    }
}
