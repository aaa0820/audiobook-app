package io.github.aaa0820.audiobook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 跳头尾秒数 −1/+1 微调步进器（2026-12-27 用户要求）：点按 ±1，
 * 长按 400ms 后每 80ms 连加；中间显示当前生效秒数。
 * 播放页弹层（深底）与设置页（浅底）共用，颜色由调用方给。
 */
@Composable
internal fun SkipSecondStepper(
    sec: Int,
    textColor: Color,
    buttonBg: Color,
    buttonTextColor: Color,
    onAdjust: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SkipStepButton("−1", -1, buttonBg, buttonTextColor, onAdjust)
        Text(
            "$sec 秒",
            color = textColor, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            style = TextStyle(fontFeatureSettings = "tnum"),
            modifier = Modifier.width(72.dp),
        )
        SkipStepButton("+1", 1, buttonBg, buttonTextColor, onAdjust)
    }
}

@Composable
private fun SkipStepButton(
    label: String,
    delta: Int,
    bg: Color,
    textColor: Color,
    onAdjust: (Int) -> Unit,
) {
    Box(
        Modifier.clip(RoundedCornerShape(999.dp))
            .background(bg)
            .semantics {
                contentDescription = if (delta < 0) "减少1秒" else "增加1秒"
                role = Role.Button
            }
            .pointerInput(delta) {
                detectTapGestures(
                    onPress = {
                        onAdjust(delta)
                        coroutineScope {
                            val repeat = launch {
                                delay(400)
                                while (isActive) {
                                    onAdjust(delta)
                                    delay(80)
                                }
                            }
                            try {
                                tryAwaitRelease()
                            } finally {
                                repeat.cancel()
                            }
                        }
                    },
                )
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, color = textColor, fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}
