package my.aksara.nativeapp.core.design

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Shared Liquid Glass search control used by search surfaces throughout Aksara.
 * The caller owns query state and supplies the semantic label for its context.
 */
@Composable
fun AksaraGlobalSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = "Search",
    maxLength: Int = 160
) {
    AksaraGlassSurface(
        modifier.fillMaxWidth().height(52.dp),
        radius = 14.dp,
        border = Color.Transparent
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.size(30.dp),contentAlignment=Alignment.Center) {
                AksaraIcon("search", Modifier.size(18.dp), AksaraUnifiedGlass.primary)
            }
            BasicTextField(
                value = value,
                onValueChange = { onValueChange(it.take(maxLength.coerceAtLeast(1))) },
                modifier = Modifier.weight(1f).semantics {
                    this.contentDescription = contentDescription
                },
                singleLine = true,
                textStyle = AksaraTypography.style(
                    12f, 19f, color = uiTextColor(AksaraUnifiedGlass.primary)
                ).copy(fontFamily = FluidityTypography.body),
                cursorBrush = SolidColor(AksaraUnifiedGlass.primary),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            AksaraText("Search",Modifier.align(Alignment.Center),size=11f,color=AksaraUnifiedGlass.muted)
                        }
                        inner()
                    }
                }
            )
            if (value.isNotEmpty()) {
                Box(
                    Modifier.size(30.dp).clickable { onValueChange("") }.semantics {
                        this.contentDescription = "Kosongkan carian"
                    },
                    contentAlignment = Alignment.Center
                ) {
                    AksaraIcon("close", Modifier.size(15.dp), AksaraUnifiedGlass.primary)
                }
            } else Spacer(Modifier.size(30.dp))
        }
    }
}
