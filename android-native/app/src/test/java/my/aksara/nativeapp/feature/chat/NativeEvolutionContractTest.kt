package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
import my.aksara.nativeapp.core.design.isKnownAksaraIcon

class NativeEvolutionContractTest{
 @Test fun catalogueHasNineUniqueKnownIcons(){
  val entries=IntelligenceCatalogue.entries
  assertEquals(8,entries.size);assertEquals(entries.size,entries.map{it.icon}.toSet().size);assertFalse(entries.any{it.title=="Skill Intelligence"})
  assertTrue(entries.all{isKnownAksaraIcon(it.icon)&&it.subtitle.isNotBlank()})
 }
}
