package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
import my.aksara.nativeapp.core.design.isKnownAksaraIcon

class NativeEvolutionContractTest{
 @Test fun hubDestinationsHaveUniqueKnownIcons(){
  val entries=AksaraHubDestinations
  assertEquals(4,entries.size);assertEquals(entries.size,entries.map{it.icon}.toSet().size);assertEquals(entries.size,entries.map{it.route}.toSet().size)
  assertTrue(entries.all{isKnownAksaraIcon(it.icon)&&it.title.isNotBlank()})
 }
}
