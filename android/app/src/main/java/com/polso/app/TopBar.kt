package com.polso.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The widest a page's content gets. On a tablet or an open foldable the page sits in the middle instead of stretching. */
internal val MaxContentWidth = 640.dp

/**
 * Every page opened from Coach: Material 3's large top bar with a back arrow, then [content] that scrolls under it.
 * The big title shrinks into a small one as the page scrolls, like Pixel's own Settings, and comes back when you scroll up.
 * The bar reaches up behind the status bar, so when it fills with colour on scroll, the colour goes to the top edge.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CollapsingPage(
    title: String,
    onBack: () -> Unit,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.(Modifier) -> Unit,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val cs = MaterialTheme.colorScheme
    // Filled once content scrolls under the bar. The colour spans the screen; the bar itself lines up with the content column.
    val filled by androidx.compose.animation.animateColorAsState(
        if (scroll.state.overlappedFraction > 0.01f) cs.surfaceContainer else cs.surfaceContainer.copy(alpha = 0f), label = "bar",
    )
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().background(filled), contentAlignment = Alignment.TopCenter) {
        LargeFlexibleTopAppBar(
            title = {
                Text(title, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() })
            },
            subtitle = subtitle?.let { { Text(it, maxLines = 1) } },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            actions = actions,
            windowInsets = WindowInsets.statusBars,
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = androidx.compose.ui.graphics.Color.Transparent, scrolledContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                titleContentColor = cs.onBackground, subtitleContentColor = cs.onSurfaceVariant,
                navigationIconContentColor = cs.onBackground, actionIconContentColor = cs.onBackground,
            ),
            scrollBehavior = scroll,
            modifier = Modifier.widthIn(max = MaxContentWidth),
        )
        }
        // imePadding: the list ends above the keyboard, so a focused field (like the Claude key) scrolls into view.
        content(Modifier.weight(1f).widthIn(max = MaxContentWidth).imePadding().nestedScroll(scroll.nestedScrollConnection))
    }
}
