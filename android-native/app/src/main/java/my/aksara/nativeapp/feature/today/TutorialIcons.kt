package my.aksara.nativeapp.feature.today

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import my.aksara.nativeapp.core.design.HumanisticAsset
import my.aksara.nativeapp.core.design.AksaraIcon

/** Dedicated, distinct local artwork for each tutorial category and tool. */
internal object TutorialGlyphs {
    val assets = mapOf(
        "start" to "getting-started",
        "chat" to "tutorial-chat",
        "adaptive" to "tutorial-adaptive",
        "thinking" to "tutorial-thinking",
        "voice" to "tutorial-voice",
        "autonomous" to "tutorial-autonomous",
        "agentic" to "tutorial-agentic",
        "workspace" to "tutorial-workspace",
        "background" to "tutorial-background",
        "studio" to "tutorial-studio",
        "audio" to "tutorial-audio",
        "media" to "tutorial-media",
        "linux" to "tutorial-cortex",
        "research" to "tutorial-research",
        "data" to "tutorial-data",
        "intelligence" to "tutorial-intelligence",
        "privacy" to "tutorial-privacy",
        "diagnostics" to "tutorial-diagnostics",
        "today" to "tutorial-today",
        "literary" to "tutorial-literary",
        "builder" to "tutorial-builder",
        "readiness" to "tutorial-readiness",
        "fix" to "tutorial-fix",
        "tests" to "tutorial-tests",
        "changes" to "tutorial-changes"
    )
}
@Composable internal fun TutorialIcon(id:String,modifier:Modifier,color:Color){
    val artwork=TutorialGlyphs.assets[id] ?: TutorialGlyphs.assets.getValue("start")
    if(artwork=="tutorial-chat") AksaraIcon(artwork,modifier,color)
    else HumanisticAsset(artwork,modifier)
}
