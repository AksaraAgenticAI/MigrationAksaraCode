package my.aksara.nativeapp

import android.os.Parcelable
import java.io.Serializable
import org.junit.Assert.*
import org.junit.Test
import org.schabi.newpipe.aksara.SavedFields

/** Stream keeps what a person was doing when Android recreates its screens. The round trip runs on a device: StreamSavedStateDeviceTest. */
class StreamSavedStateTest {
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
