package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Menus remain fixed; entered detail views may scroll naturally. No pagination. */
@Composable
internal fun AksaraModalPages(
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    enabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.then(if (enabled) Modifier.verticalScroll(rememberScrollState()) else Modifier),
        verticalArrangement=verticalArrangement, content=content)
}

/** Record lists are content, not menu pages. Retain lazy composition and native gestures. */
@Composable
internal fun AksaraFixedLazyPages(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: LazyListScope.() -> Unit
) {
    LazyColumn(modifier, contentPadding=contentPadding,
        verticalArrangement=verticalArrangement, content=content)
}
