package my.aksara.nativeapp.feature.chat
import my.aksara.nativeapp.core.network.NativeSkillRegistryV9
import org.junit.Assert.*
import org.junit.Test
class NativeSkillRegistryV9Test {
 @Test fun catalogue(){val a=NativeSkillRegistryV9.all;assertEquals(100,a.size);assertEquals(100,a.map{it.id}.toSet().size);assertEquals(10,a.groupBy{it.domain}.size);assertTrue(a.groupBy{it.domain}.values.all{it.size==10});assertTrue(a.all{it.guide.isNotBlank()&&it.aliases.isNotEmpty()})}
 @Test fun routeBounded(){val r=NativeSkillRegistryV9.route("debug build merah gcc python logcat ram statistik");assertTrue(r.size in 1..4);assertEquals(r,NativeSkillRegistryV9.route("debug build merah gcc python logcat ram statistik"));assertTrue(NativeSkillRegistryV9.route("debug").any{it.id=="s023"});assertTrue(NativeSkillRegistryV9.route("bateri").any{it.id=="s042"});assertTrue(NativeSkillRegistryV9.route("bonjour").isEmpty())}
 @Test fun attachments(){assertTrue(NativeSkillRegistryV9.route("tolong",document=true).any{it.id=="s073"});assertTrue(NativeSkillRegistryV9.route("tolong",media=true).any{it.id=="s071"})}
 @Test fun allNamedSkillsRoutable(){NativeSkillRegistryV9.all.forEach{skill->assertTrue(skill.title,NativeSkillRegistryV9.route(skill.title).any{it.id==skill.id})}}
 @Test fun externalCatalogue(){val a=NativeSkillRegistryV9.catalogue;assertEquals(150,a.size);assertEquals(150,a.map{it.id}.toSet().size);assertEquals(40,a.count{it.id.startsWith("nv")});assertEquals(10,a.count{it.id.startsWith("hm")});a.filter{it.id.startsWith("nv")||it.id.startsWith("hm")}.forEach{skill->assertTrue(skill.title,NativeSkillRegistryV9.route(skill.title).any{it.id==skill.id})}}
 @Test fun gatewaySkillEvidenceIsOptionalAndRestrictedToCatalogue(){
    val base=org.json.JSONObject().put("type","done").put("reply","ok").put("provider","nvidia")
    val old=my.aksara.nativeapp.core.network.Ndjson.parse(base.toString()) as my.aksara.nativeapp.core.network.ChatEvent.Done
    assertNull(old.acceptedCoreSkills)
    base.put("acceptedCoreSkills",org.json.JSONArray(listOf("nv001","bad","nv001","hm001","s001")))
    val new=my.aksara.nativeapp.core.network.Ndjson.parse(base.toString()) as my.aksara.nativeapp.core.network.ChatEvent.Done
    assertEquals(listOf("nv001","hm001"),new.acceptedCoreSkills)
 }
 @Test fun manualGuidanceFiltersBeforeTheFourSkillCap(){
    val q="Code Generation Code Refactoring Performance Optimization Software Architecture logik"
    val chosen=NativeSkillRegistryV9.route(q,manualGuidance=true)
    assertTrue(chosen.any{it.id=="s001"})
    assertTrue(chosen.all{it.domain=="Cognitive"})
    val attachments=NativeSkillRegistryV9.route(q,document=true,media=true,manualGuidance=true)
    assertTrue(attachments.any{it.id=="s073"})
    assertTrue(attachments.any{it.id=="s071"})
    assertTrue(attachments.size<=4)
 }
 @Test fun localFacts(){assertTrue(NativeSkillRegistryV9.answer("Apa itu Aksara Intelligence V9?")!!.contains("100"));assertNull(NativeSkillRegistryV9.answer("Jalankan gcc"))}
 @Test fun colloquialSkillInventoryIsLocal(){
    for(q in listOf("skill apa aksara ada","Aksara ada skill apa?","apa skill yang aksara ada")){
        assertTrue(q,NativeSkillRegistryV9.answer(q)?.contains("150 playbook berdaftar")==true)
    }
    assertNull(NativeSkillRegistryV9.answer("jalankan skill aksara"))
 }
}
