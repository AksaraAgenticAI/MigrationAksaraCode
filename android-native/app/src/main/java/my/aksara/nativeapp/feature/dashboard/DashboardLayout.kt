package my.aksara.nativeapp.feature.dashboard

/** Panel geometry in dp, free of Compose so that every window class can be checked in a unit test. */
internal object DashboardLayout {
    /** Owner-locked 65:35 split between the panel and the live wallpaper. */
    const val PANEL_RATIO=.65f
    const val CHAT_PANEL_RATIO=.80f
    /** On very wide windows the panel stops growing; the wallpaper takes the rest. */
    const val PANEL_MAX=760f
    const val PADDING=12f
    const val GAP=8f
    const val CARD_PADDING=10f
    const val CARD_ICON=32f
    const val CARD_ICON_GAP=7f
    const val CARD_LABEL_GAP=1f
    private const val CARD_MIN=152f
    private const val COLUMNS_MAX=4
    /** Past a quarter of the panel, or a deliberate flick, a swipe closes instead of springing back. */
    private const val CLOSE_FRACTION=.25f
    const val CLOSE_VELOCITY=700f

    fun panelWidth(window:Float):Float=(window*PANEL_RATIO).coerceIn(0f,PANEL_MAX)
    fun chatPanelWidth(window:Float):Float=(window*CHAT_PANEL_RATIO).coerceIn(0f,PANEL_MAX)

    /** Two columns in portrait phones, more only where each card keeps a readable width at the current font scale. */
    fun columns(panel:Float,fontScale:Float=1f):Int {
        val card=CARD_MIN*fontScale.coerceIn(1f,1.6f)
        return ((panel-2*PADDING+GAP)/(card+GAP)).toInt().coerceIn(2,COLUMNS_MAX)
    }
    /** Width left for the two labels of a card. */
    fun labelWidth(grid:Float,columns:Int):Float=
        ((grid-2*PADDING-(columns-1)*GAP)/columns-2*CARD_PADDING).coerceAtLeast(1f)
    /** Everything in a card that is not text. */
    const val CARD_CHROME=2*CARD_PADDING+CARD_ICON+CARD_ICON_GAP+CARD_LABEL_GAP
    /** Each card takes the height of the tallest one in its own row, so a long name never adds empty space elsewhere. */
    fun rowHeights(heights:List<Float>,columns:Int):List<Float> =
        heights.chunked(columns).flatMap{row->List(row.size){row.max()}}
    /** [offset] is the negative horizontal displacement of the panel. */
    fun closes(offset:Float,width:Float,velocity:Float):Boolean = when {
        velocity<=-CLOSE_VELOCITY->true
        velocity>=CLOSE_VELOCITY->false
        else->-offset>width*CLOSE_FRACTION
    }
}
