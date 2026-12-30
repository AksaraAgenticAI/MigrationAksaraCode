package acr.browser.lightning.aksara

import acr.browser.lightning.BrowserApp

/** Normal-browser database only. The host declares the read provider in :browser, never incognito.
 * Return titles, kind and visitation time; URLs, page bodies, private sessions and cookies never leave here. */
object BrowserExploreReader {
    data class Row(val title:String,val kind:String,val at:Long?)
    suspend fun read(selector:String):List<Row> {
        val component=BrowserApp.current.applicationComponent
        val bookmarks=component.exploreBookmarks().getAllBookmarksSorted().asSequence()
            .filter{it.title.isNotBlank()}.map{Row(it.title.take(200),"Bookmark",null)}
        val history=(if(selector.isBlank())component.exploreHistory().lastHundredVisitedHistoryEntries()
            else component.exploreHistory().findHistoryEntriesContaining(selector)).asSequence()
            .filter{it.title.isNotBlank()}.map{Row(it.title.take(200),"Recent page",it.lastTimeVisited)}
        return (bookmarks+history).filter{selector.isBlank()||it.title.contains(selector,true)}.take(40).toList()
    }
}
