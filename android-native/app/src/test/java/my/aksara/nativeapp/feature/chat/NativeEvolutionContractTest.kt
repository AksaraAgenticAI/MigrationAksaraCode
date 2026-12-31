package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
import my.aksara.nativeapp.core.design.isKnownAksaraIcon
import my.aksara.nativeapp.feature.dashboard.DashboardModules

class NativeEvolutionContractTest{
 @Test fun dashboardModulesHaveUniqueKnownIcons(){
  val entries=DashboardModules.all
  assertEquals(16,entries.size);assertEquals(entries.size,entries.map{it.icon}.toSet().size);assertEquals(entries.size,entries.map{it.id}.toSet().size)
  assertTrue(entries.map{it.id}.containsAll(listOf("video","office","learning","world")))
  assertTrue(entries.all{isKnownAksaraIcon(it.icon)&&it.primary.isNotBlank()&&it.secondary.isNotBlank()})
 }
}
