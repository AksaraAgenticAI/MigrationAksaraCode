package my.aksara.nativeapp.core.design

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Shared Liquid Glass search field used across Aksara surfaces. */
@Composable
fun AksaraSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    modifier: Modifier = Modifier,
    height: Dp = 48.dp,
    contentDescription: String = "Search"
) {
    AksaraGlassSurface(modifier.fillMaxWidth().height(height), radius = 14.dp) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AksaraIcon("search", Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f).semantics {
                    this.contentDescription = contentDescription
                },
                singleLine = true,
                textStyle = AksaraTypography.style(
                    12f, 19f, color = AksaraUnifiedGlass.primary
                ).copy(fontFamily = FluidityTypography.body),
                cursorBrush = SolidColor(AksaraColors.gold),
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty() && placeholder.isNotEmpty()) {
                            AksaraText(placeholder, size = 11f, color = AksaraUnifiedGlass.muted)
                        }
                        inner()
                    }
                }
            )
            if (value.isNotEmpty()) {
                Spacer(Modifier.width(6.dp))
                AksaraIcon(
                    "close",
                    Modifier.size(16.dp).semantics {
                        this.contentDescription = "Clear search"
                    }.then(Modifier),
                    AksaraUnifiedGlass.secondary
                )
            }
        }
    }
}
