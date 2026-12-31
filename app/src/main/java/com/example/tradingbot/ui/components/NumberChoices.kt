package com.example.tradingbot.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tradingbot.ui.theme.SurfaceVariantDark
import com.example.tradingbot.ui.theme.TextPrimary

@Composable
internal fun <T : Number> NumberChoices(
    options: List<T>,
    selected: T,
    accent: Color,
    modifier: Modifier = Modifier,
    suffix: String = "",
    prefix: String = "",
    onSelect: (T) -> Unit
) {
    val activeText = if (accent.luminance() > 0.4f) Color.Black else Color.White
    Row(
        modifier = modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { value ->
            // The simulator restores multipliers from Float preferences.
            val active = value.toFloat() == selected.toFloat()
            Text(
                text = "$prefix$value$suffix",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (active) activeText else TextPrimary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (active) accent else SurfaceVariantDark)
                    .selectable(active, role = Role.RadioButton) { onSelect(value) }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
    }
}
