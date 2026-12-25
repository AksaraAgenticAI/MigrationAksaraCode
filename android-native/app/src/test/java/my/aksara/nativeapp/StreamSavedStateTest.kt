package my.aksara.nativeapp

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import java.io.Serializable
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.schabi.newpipe.aksara.SavedFields
import org.schabi.newpipe.aksara.State

/** Stream keeps what a person was doing when Android recreates its screens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class StreamSavedStateTest {
    private open class Parent {
        @State @JvmField var url:String?=null
        @State @JvmField var loading=AtomicBoolean()
        @State @JvmField var service=-1
    }
    private class Screen:Parent() {
        @State @JvmField var service2=1.5
        @State @JvmField var position:Long?=null
        @State @JvmField var filters=arrayOf<String>()
        @State @JvmField var order=ArrayList<Long>()
        @State @JvmField var chosen=HashSet<Long>()
        @State @JvmField var list:Parcelable?=null
        @State @JvmField var cleared:String?="default"
        @JvmField var notKept="default"
    }

    /** Through bytes, as when Android ends the process. */
    private fun throughParcel(state:Bundle):Bundle{
        val parcel=Parcel.obtain()
        try{parcel.writeBundle(state);parcel.setDataPosition(0);return parcel.readBundle(null)!!}finally{parcel.recycle()}
    }

    @Test fun fieldsOfAScreenAndItsParentsSurviveAnEndedProcess(){
        val before=Screen().apply{
            url="https://example.org/v";loading.set(true);service=3;service2=0.75;position=42L;filters=arrayOf("videos","all")
            order=arrayListOf(3L,1L);chosen=hashSetOf(7L);list=Bundle().apply{putInt("row",9)};cleared=null;notKept="changed"
        }
        val after=Screen()
        SavedFields.restore(after,throughParcel(Bundle().also{SavedFields.save(before,it)}))
        assertEquals("https://example.org/v",after.url);assertTrue(after.loading.get());assertEquals(3,after.service)
        assertEquals(0.75,after.service2,0.0);assertEquals(42L,after.position);assertArrayEquals(arrayOf("videos","all"),after.filters)
        assertEquals(listOf(3L,1L),after.order);assertEquals(setOf(7L),after.chosen);assertEquals(9,(after.list as Bundle).getInt("row"))
        assertNull(after.cleared);assertEquals("default",after.notKept)
    }
    @Test fun aNewScreenKeepsItsDefaults(){
        val screen=Screen()
        SavedFields.restore(screen,null);SavedFields.restore(screen,Bundle())
        assertEquals(-1,screen.service);assertEquals("default",screen.cleared)
    }
    @Test fun everyStreamScreenStillHasItsFieldsAndEachCanBeSaved(){
        val p="org.schabi.newpipe."
        val expected=mapOf(
            "RouterActivity" to 3,"settings.SettingsActivity" to 2,"local.playlist.LocalPlaylistFragment" to 3,"local.history.StatisticsPlaylistFragment" to 1,
            "local.feed.FeedFragment" to 1,"local.bookmark.BookmarkFragment" to 1,"local.subscription.dialog.FeedGroupDialog" to 9,
            "local.subscription.dialog.FeedGroupReorderDialog" to 1,"local.subscription.SubscriptionsImportFragment" to 1,"local.subscription.SubscriptionFragment" to 2,
            "BaseFragment" to 1,"fragments.detail.DescriptionFragment" to 1,"fragments.detail.VideoDetailFragment" to 6,"fragments.BlankFragment" to 1,
            "fragments.list.channel.ChannelTabFragment" to 2,"fragments.list.channel.ChannelFragment" to 3,"fragments.list.channel.ChannelAboutFragment" to 1,
            "fragments.list.kiosk.KioskFragment" to 2,"fragments.list.search.SearchFragment" to 10,"fragments.list.BaseListInfoFragment" to 3,
            "fragments.list.comments.CommentRepliesFragment" to 1,"fragments.BaseStateFragment" to 2,"download.DownloadDialog" to 8,"player.helper.PlaybackParameterDialog" to 6)
        for((name,count) in expected){
            val type=Class.forName(p+name,false,javaClass.classLoader)
            val own=SavedFields.of(type).filter{it.declaringClass==type}
            assertEquals(name,count,own.size)
            own.forEach{assertTrue("$name.${it.name}",it.type.isPrimitive||it.type.isInterface||Parcelable::class.java.isAssignableFrom(it.type)||Serializable::class.java.isAssignableFrom(it.type))}
        }
    }
}
