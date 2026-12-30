package my.aksara.nativeapp.feature.chat

import android.content.Context
import my.aksara.nativeapp.core.storage.*

/** The initial conversations are local starter messages, never provider-generated replies. */
internal object DefaultPinnedChats {
    const val MODEL="local-chat-starter"
    private const val FIRST="aksara-starter-random-thoughts-v1"
    private const val SECOND="aksara-starter-crazy-ideas-v1"
    private val ids=listOf(FIRST,SECOND)
    private val names=mapOf(FIRST to "Random Thoughts",SECOND to "Crazy Ideas")

    fun starters(at:Long)=ids.map{Message(it,"assistant",names.getValue(it),at=at,provider="aksara_local",model=MODEL)}
    suspend fun seed(context:Context,store:SessionStore,snapshot:SessionSnapshot):SessionSnapshot {
        val prefs=context.getSharedPreferences("aksara_chat_starters",Context.MODE_PRIVATE)
        if(prefs.getBoolean("initialized",false))return snapshot
        val info=context.packageManager.getPackageInfo(context.packageName,0)
        // A newly installed APK may contain a restored archive. Never seed into
        // it or into an updated installation, even when its archive is empty.
        if(info.firstInstallTime!=info.lastUpdateTime||snapshot.damagedSessions>0){
            prefs.edit().putBoolean("initialized",true).commit()
            return snapshot
        }
        val marks=store.readSessionMarks()?:SessionMarks()
        val interrupted=snapshot.messages==starters(info.firstInstallTime)&&snapshot.sessionStarts==ids
        if(!interrupted&&(snapshot.messages.isNotEmpty()||marks.pinned.isNotEmpty()||marks.titles.isNotEmpty())){
            prefs.edit().putBoolean("initialized",true).commit()
            return snapshot
        }
        val seeded=if(interrupted)snapshot else SessionSnapshot(starters(info.firstInstallTime),ids)
        if(!interrupted)store.save(seeded.messages,seeded.sessionStarts)
        store.writeSessionMarks(SessionMarks(ids,names))
        check(prefs.edit().putBoolean("initialized",true).commit()){"Starter marker unavailable"}
        return seeded
    }
}
