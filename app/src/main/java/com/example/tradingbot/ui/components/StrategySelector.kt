package com.example.tradingbot.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tradingbot.model.StrategyType
import com.example.tradingbot.ui.theme.PrimaryBlue
import com.example.tradingbot.ui.theme.SurfaceVariantDark
import com.example.tradingbot.ui.theme.TextPrimary
import com.example.tradingbot.ui.theme.TextSecondary

@Composable
fun StrategySelector(selected: StrategyType, onSelect: (StrategyType) -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StrategyType.entries.forEach { strategy ->
            val checked = strategy == selected
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(if (checked) PrimaryBlue.copy(alpha = 0.2f) else SurfaceVariantDark)
                    .border(1.dp, if (checked) PrimaryBlue else Color.Transparent, shape)
                    .selectable(checked, role = Role.RadioButton) { onSelect(strategy) }
                    .padding(10.dp)
            ) {
                Text(
                    strategy.displayName,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (checked) PrimaryBlue else TextPrimary
                )
                Text(strategy.description, fontSize = 10.sp, color = TextSecondary)
            }
        }
    }
}
