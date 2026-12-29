/*
 * SPDX-License-Identifier: MPL-2.0
 */
package acr.browser.lightning.aksara

import my.aksara.look.AksaraSnackbarHost
import my.aksara.look.aksaraSwitchColors
import acr.browser.lightning.BrowserUiEvent
import acr.browser.lightning.R
import acr.browser.lightning.browser.BrowserComposeState
import acr.browser.lightning.browser.BrowserPresenter
import acr.browser.lightning.browser.BrowserViewState
import acr.browser.lightning.browser.compose.AnimatableTabContainer
import acr.browser.lightning.browser.compose.AnimateMutableOffset
import acr.browser.lightning.browser.compose.BrowserDialogs
import acr.browser.lightning.browser.compose.BrowserFindInPage
import acr.browser.lightning.browser.compose.BrowserProgressIndicator
import acr.browser.lightning.browser.compose.BrowserSearchBar
import acr.browser.lightning.browser.compose.BrowserStatusBar
import acr.browser.lightning.browser.compose.sheets.BookmarksBottomSheet
import acr.browser.lightning.browser.menu.MenuSelection
import acr.browser.lightning.browser.tab.TabModel
import acr.browser.lightning.browser.tab.TabViewState
import acr.browser.lightning.preview.TopCropTransformation
import acr.browser.lightning.search.SuggestionsModel
import android.graphics.Bitmap
import android.widget.FrameLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.transformations
import coil3.toBitmap
import kotlinx.coroutines.flow.StateFlow
import my.aksara.look.AksaraDropdownMenu
import my.aksara.look.DashboardButton
import my.aksara.look.aksaraGlass
import my.aksara.look.aksaraWallpaper

private val barHeight = 64.dp
private val contentWidth = 720.dp

/**
 * The browser as Aksara shows it: the address bar on top, and under it the page, the start page or the open tabs.
 * Pages, tabs, downloads and ad blocking are the upstream browser's own.
 */
@Composable
fun AksaraBrowser(
    useBlackStatusBarStateFlow: StateFlow<Boolean?>,
    frameLayout: FrameLayout,
    state: BrowserComposeState,
    presenter: BrowserPresenter,
    suggestionsModel: SuggestionsModel,
    snackbarHostState: SnackbarHostState,
) {
    val plain = MaterialTheme.colorScheme.background
    val barOffset = remember { mutableIntStateOf(0) }
    val barPixels = with(LocalDensity.current) { barHeight.roundToPx() }
    val pageShown = !state.openTabs && !state.isStartPage
    AnimateMutableOffset(
        shouldShow = !pageShown || state.toolbarVisibility != BrowserViewState.ToolbarVisibility.HIDE,
        mutableOffset = barOffset,
        maxOffset = barPixels,
    )
    Scaffold(
        modifier = Modifier.aksaraWallpaper(plain),
        containerColor = Color.Transparent,
        snackbarHost = { AksaraSnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        BrowserStatusBar(state, useBlackStatusBarStateFlow)
        Box(Modifier.fillMaxSize().padding(innerPadding)) {
            // The page stays in place under the start page and the tabs, so that it does not load again.
            AnimatableTabContainer(
                offsetDp = barHeight,
                frameLayout = frameLayout,
                fixedOffset = barPixels,
                mutableOffset = barOffset,
                innerPadding = innerPadding,
            )
            if (!pageShown) {
                Box(
                    Modifier
                        .padding(top = barHeight)
                        .fillMaxSize()
                        .aksaraWallpaper(plain)
                        // Touches between the cards must not reach the page underneath.
                        .pointerInput(Unit) { detectTapGestures { } },
                    contentAlignment = Alignment.TopCenter,
                ) {
                    if (state.openTabs) OpenTabs(state, presenter) else StartPage(state, presenter)
                }
            }
            Column(Modifier.offsetBar(barOffset.intValue, barPixels)) {
                AddressBar(state, presenter, suggestionsModel)
                BrowserFindInPage(state, presenter)
            }
        }
        BookmarksBottomSheet(state, presenter)
        BrowserDialogs(state, presenter)
    }
}

/** Follows the page's scrolling, and fades instead of sliding under the clock. */
private fun Modifier.offsetBar(offset: Int, height: Int): Modifier = graphicsLayer {
    translationY = offset.toFloat()
    alpha = (1f + offset / height.toFloat()).coerceIn(0f, 1f)
}

@Composable
private fun AddressBar(state: BrowserComposeState, presenter: BrowserPresenter, suggestionsModel: SuggestionsModel) {
    Box(Modifier.fillMaxWidth().height(barHeight), contentAlignment = Alignment.TopCenter) {
        Row(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .widthIn(max = contentWidth)
                .fillMaxWidth()
                .height(52.dp)
                .aksaraGlass(26.dp, MaterialTheme.colorScheme.surfaceContainerHighest)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.openTabs) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { presenter.onEvent(BrowserUiEvent.NewTabClick) }
                        .padding(start = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(AksaraIcons.Add, null, Modifier.size(22.dp), MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(R.string.action_new_tab),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                if (!state.isIncognito) {
                    BarButton(AksaraIcons.Private, stringResource(R.string.action_incognito)) {
                        presenter.onEvent(BrowserUiEvent.MenuClick(MenuSelection.NEW_INCOGNITO_TAB))
                    }
                }
            } else {
                if (state.isBackEnabled) {
                    BarButton(AksaraIcons.Back, stringResource(R.string.action_back)) {
                        presenter.onEvent(BrowserUiEvent.BackClick)
                    }
                } else {
                    // A private window keeps its sign in the bar on every page.
                    Icon(
                        if (state.isIncognito) AksaraIcons.Private else AksaraIcons.Search,
                        contentDescription = null,
                        modifier = Modifier.padding(start = 14.dp, end = 4.dp).size(22.dp),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                BrowserSearchBar(state, presenter, suggestionsModel)
            }
            TabCount(state, presenter)
            BrowserMenu(state, presenter)
            // The page has the rest of the bar; a private window belongs to nobody's Dashboard.
            if (!state.isIncognito && (state.isStartPage || state.openTabs)) DashboardButton(tint = MaterialTheme.colorScheme.onSurface)
        }
        Box(
            Modifier.align(Alignment.BottomCenter).widthIn(max = contentWidth).padding(horizontal = 30.dp)
        ) {
            if (!state.openTabs && !state.isStartPage) BrowserProgressIndicator(state)
        }
    }
}

@Composable
internal fun BarButton(icon: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(44.dp)) {
        Icon(
            icon,
            contentDescription = description,
            modifier = Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .38f),
        )
    }
}

@Composable
private fun TabCount(state: BrowserComposeState, presenter: BrowserPresenter) {
    val description = stringResource(if (state.openTabs) R.string.aksara_close_tabs else R.string.aksara_open_tabs)
    val color = MaterialTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button) { presenter.onEvent(BrowserUiEvent.TabCountClick) }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(AksaraIcons.Tab, null, Modifier.size(24.dp), color)
        Text(
            state.tabCountText,
            color = color,
            fontSize = 11.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun StartPage(state: BrowserComposeState, presenter: BrowserPresenter) {
    val text = MaterialTheme.colorScheme.onSurface
    Column(
        modifier = Modifier
            .widthIn(max = contentWidth)
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        // Nothing but the wallpaper until the user has saved or visited a page.
        if (state.startBookmarks.isNotEmpty()) Heading(stringResource(R.string.action_bookmarks))
        state.startBookmarks.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                row.forEach { site ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(role = Role.Button) {
                                presenter.onEvent(BrowserUiEvent.SearchSuggestionClick(site.page))
                            }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier
                                .size(56.dp)
                                .aksaraGlass(18.dp, MaterialTheme.colorScheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) { SiteIcon(site.icon, site.page.title, 28) }
                        Spacer(Modifier.height(7.dp))
                        Text(
                            site.page.title,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 3.dp),
                            color = text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (state.recentPages.isNotEmpty()) {
            Heading(stringResource(R.string.aksara_recent))
            Column(
                Modifier
                    .fillMaxWidth()
                    .aksaraGlass(22.dp, MaterialTheme.colorScheme.surfaceContainer)
                    .padding(vertical = 6.dp)
            ) {
                state.recentPages.forEach { site ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) {
                                presenter.onEvent(BrowserUiEvent.SearchSuggestionClick(site.page))
                            }
                            .heightIn(min = 54.dp)
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SiteIcon(site.icon, null, 20)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                site.page.title.ifBlank { site.page.displayUrl },
                                color = text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                site.page.displayUrl.substringBefore('/'),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(
    text,
    modifier = Modifier.padding(start = 6.dp, top = 12.dp, bottom = 10.dp).semantics { heading() },
    color = MaterialTheme.colorScheme.onSurface,
    style = MaterialTheme.typography.titleSmall,
)

/** The site's own icon once the browser has it; until then its first letter, or a clock in the list of recent pages. */
@Composable
private fun SiteIcon(path: String?, title: String?, size: Int) {
    val fallback: @Composable () -> Unit = {
        if (title == null) {
            Icon(AksaraIcons.Clock, null, tint = MaterialTheme.colorScheme.onSurface)
        } else {
            Text(
                title.trim().take(1).uppercase(),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 21.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
    SubcomposeAsyncImage(
        model = path,
        contentDescription = null,
        modifier = Modifier.size(size.dp),
        contentScale = ContentScale.Fit,
        loading = { Box(contentAlignment = Alignment.Center) { fallback() } },
        success = { SiteBitmap(remember(it) { it.result.image.toBitmap() }, size) },
        error = { Box(contentAlignment = Alignment.Center) { fallback() } },
    )
}

/** A dark icon on a dark theme sits on a light tile, so that a site such as GitHub stays visible. */
@Composable
private fun SiteBitmap(bitmap: Bitmap, size: Int) {
    val lost = remember(bitmap) { bitmap.isDark() } && MaterialTheme.colorScheme.surface.luminance() < .5f
    Image(
        bitmap.asImageBitmap(),
        null,
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape((size * .2f).dp))
            .then(if (lost) Modifier.background(Color(0xffeceff1)).padding((size * .1f).dp) else Modifier),
        contentScale = ContentScale.Fit,
    )
}

/** Whether everything visible in the icon is close to black. A dark icon with light parts can be told apart already. */
private fun Bitmap.isDark(): Boolean {
    val readable = copy(Bitmap.Config.ARGB_8888, false) ?: return false
    val pixels = IntArray(readable.width * readable.height)
    readable.getPixels(pixels, 0, readable.width, 0, 0, readable.width, readable.height)
    val visible = pixels.filter { it ushr 24 > 127 }
    return visible.isNotEmpty() && visible.count { Color(it).luminance() < .1f } > visible.size * .95f
}

@Composable
private fun OpenTabs(state: BrowserComposeState, presenter: BrowserPresenter) {
    val grid = rememberLazyGridState(state.tabs.indexOfFirst { it.isSelected }.coerceAtLeast(0))
    if (state.scrollToTab != -1) {
        LaunchedEffect(state.scrollToTab) {
            grid.scrollToItem(state.scrollToTab)
            presenter.onEvent(BrowserUiEvent.TabScroll)
        }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        state = grid,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        itemsIndexed(state.tabs, key = { _, tab -> tab.id }) { index, tab ->
            TabCard(
                tab = tab,
                modifier = Modifier.animateItem(),
                onOpen = { presenter.onEvent(BrowserUiEvent.TabClick(index)) },
                onOptions = { presenter.onEvent(BrowserUiEvent.TabLongClick(index)) },
                onClose = { presenter.onEvent(BrowserUiEvent.TabClose(index)) },
            )
        }
    }
}

@Composable
private fun TabCard(
    tab: TabViewState,
    modifier: Modifier,
    onOpen: () -> Unit,
    onOptions: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .height(210.dp)
            .aksaraGlass(22.dp, colors.surfaceContainer, selected = tab.isSelected)
            .combinedClickable(onClick = onOpen, onLongClick = onOptions)
            .semantics { selected = tab.isSelected }
            .padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(42.dp), verticalAlignment = Alignment.CenterVertically) {
            when (val icon = tab.icon) {
                is TabModel.Favicon.Icon -> SiteBitmap(remember(icon) { icon.bitmap.asAndroidBitmap() }, 16)
                else -> Icon(AksaraIcons.Page, null, Modifier.size(16.dp), colors.onSurface)
            }
            Text(
                tab.title,
                modifier = Modifier.weight(1f).padding(start = 7.dp),
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge,
            )
            IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                Icon(AksaraIcons.Close, stringResource(R.string.close_tab), Modifier.size(16.dp), colors.onSurface)
            }
        }
        AsyncImage(
            model = (tab.preview as? TabModel.Preview.Image)?.let {
                ImageRequest.Builder(LocalContext.current)
                    .data(it.path)
                    .memoryCacheKey("${it.time}-${it.path}")
                    .transformations(TopCropTransformation)
                    .build()
            },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(13.dp))
                .background(colors.surface.copy(alpha = .5f)),
        )
    }
}

@Composable
private fun BrowserMenu(state: BrowserComposeState, presenter: BrowserPresenter) {
    Box {
        var open by remember { mutableStateOf(false) }
        fun choose(event: BrowserUiEvent) {
            open = false
            presenter.onEvent(event)
        }
        BarButton(AksaraIcons.Menu, stringResource(R.string.aksara_menu)) { open = !open }
        AksaraDropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.width(272.dp),
        ) {
            if (state.enableFullMenu) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    BarButton(AksaraIcons.Forward, stringResource(R.string.action_forward), state.isForwardEnabled) {
                        choose(BrowserUiEvent.ForwardClick)
                    }
                    BarButton(AksaraIcons.Home, stringResource(R.string.home)) { choose(BrowserUiEvent.HomeClick) }
                    BarButton(
                        if (state.isBookmarked) AksaraIcons.StarFilled else AksaraIcons.Star,
                        stringResource(
                            if (state.isBookmarked) R.string.aksara_remove_bookmark else R.string.action_add_bookmark
                        ),
                        state.isBookmarkEnabled,
                    ) { choose(BrowserUiEvent.StarClick) }
                    BarButton(AksaraIcons.Share, stringResource(R.string.action_share)) {
                        choose(BrowserUiEvent.MenuClick(MenuSelection.SHARE))
                    }
                }
            }
            MenuRow(AksaraIcons.Star, stringResource(R.string.action_bookmarks)) {
                choose(BrowserUiEvent.MenuClick(MenuSelection.BOOKMARKS))
            }
            if (!state.isIncognito) {
                MenuRow(AksaraIcons.Clock, stringResource(R.string.action_history)) {
                    choose(BrowserUiEvent.MenuClick(MenuSelection.HISTORY))
                }
                MenuRow(AksaraIcons.Download, stringResource(R.string.action_downloads)) {
                    choose(BrowserUiEvent.MenuClick(MenuSelection.DOWNLOADS))
                }
                MenuRow(AksaraIcons.Private, stringResource(R.string.action_incognito)) {
                    choose(BrowserUiEvent.MenuClick(MenuSelection.NEW_INCOGNITO_TAB))
                }
            }
            if (state.enableFullMenu) {
                AdBlockingRow(state) {
                    choose(
                        if (state.adBlocking == BrowserViewState.AdBlocking.DISABLED) {
                            BrowserUiEvent.MenuClick(MenuSelection.SETTINGS)
                        } else {
                            BrowserUiEvent.ToggleAdBlockingClick
                        }
                    )
                }
                MenuRow(AksaraIcons.Search, stringResource(R.string.action_find)) {
                    choose(BrowserUiEvent.MenuClick(MenuSelection.FIND))
                }
                MenuRow(AksaraIcons.Desktop, stringResource(R.string.aksara_desktop_site)) {
                    choose(BrowserUiEvent.ToggleDesktopAgentClick)
                }
                MenuRow(AksaraIcons.Copy, stringResource(R.string.action_copy)) {
                    choose(BrowserUiEvent.MenuClick(MenuSelection.COPY_LINK))
                }
                if (!state.isIncognito) {
                    MenuRow(AksaraIcons.AddHome, stringResource(R.string.action_add_to_homescreen)) {
                        choose(BrowserUiEvent.MenuClick(MenuSelection.ADD_TO_HOME))
                    }
                }
            }
            if (!state.isIncognito) {
                MenuRow(AksaraIcons.Settings, stringResource(R.string.settings)) {
                    choose(BrowserUiEvent.MenuClick(MenuSelection.SETTINGS))
                }
            }
        }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, text: String, onClick: () -> Unit) = Row(
    modifier = Modifier
        .fillMaxWidth()
        .clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 48.dp)
        .padding(horizontal = 18.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, null, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurface)
    Spacer(Modifier.width(14.dp))
    Text(text, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun AdBlockingRow(state: BrowserComposeState, onClick: () -> Unit) = Row(
    modifier = Modifier
        .fillMaxWidth()
        .toggleable(
            value = state.adBlocking == BrowserViewState.AdBlocking.ON,
            role = Role.Switch,
            onValueChange = { onClick() },
        )
        .heightIn(min = 56.dp)
        .padding(horizontal = 18.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(AksaraIcons.Shield, null, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurface)
    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
        Text(
            stringResource(R.string.aksara_ad_blocking),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            stringResource(
                when (state.adBlocking) {
                    BrowserViewState.AdBlocking.ON -> R.string.aksara_ad_blocking_on
                    BrowserViewState.AdBlocking.OFF_HERE -> R.string.aksara_ad_blocking_off
                    BrowserViewState.AdBlocking.DISABLED -> R.string.aksara_ad_blocking_disabled
                }
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    // The row is the control, so the switch itself takes no touches.
    Switch(
        checked = state.adBlocking == BrowserViewState.AdBlocking.ON,
        onCheckedChange = null,
        modifier = if (my.aksara.look.AksaraLook.isGlass) Modifier.aksaraGlass(999.dp, Color.Transparent) else Modifier,
        thumbContent = my.aksara.look.aksaraSwitchThumb(),
        colors = aksaraSwitchColors(),
    )
}
