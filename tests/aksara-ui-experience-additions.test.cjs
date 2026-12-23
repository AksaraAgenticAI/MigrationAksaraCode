const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs");
const read=p=>fs.readFileSync("android-native/app/src/main/java/my/aksara/nativeapp/"+p,"utf8");
test("Inspector maps only recognized legacy modes and retains real trace metadata",()=>{
 const s=read("feature/chat/AksaraIntelligenceInspector.kt");assert.ok(s.includes("if(it in thinkingModeIds)thinkingModeLabel(it) else it"));assert.ok(s.includes('uiLabel("Research Status","Status kajian")'));assert.ok(s.includes('uiLabel("Not Requested","Tidak diminta")'));
});
test("Profile width and quote source layout use independent display-only presentation",()=>{
 const s=read("feature/chat/AksaraScreen.kt");assert.ok(s.includes("minimum=identityMinimum"));assert.ok(s.includes("maxLines=1,softWrap=false"));assert.ok(s.includes("NativeMarkdown(quoteFooter,Modifier.fillMaxWidth(),alignEnd=true,onMessageLongPress=messageLongPress)"));assert.ok(s.includes("onReuse(message.text)"));
});
test("Dashboard reserves BTC ETH SOL and uses state-aware holiday data",()=>{
 const s=read("feature/today/TodayScreen.kt");assert.ok(s.includes('listOf("BTC","ETH","SOL").forEach'));assert.ok(s.includes("coins[symbol]"));assert.ok(s.includes("holidaysRepo.stateOf(context,holidayLocation)"));assert.ok(s.includes("nextStateHoliday(current.entries,calendarDay)"));assert.ok(!s.includes("MalaysiaCalendarEvents.deviceEvents"));
});
