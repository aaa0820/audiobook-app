package io.github.aaa0820.audiobook.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.github.aaa0820.audiobook.data.Levels
import io.github.aaa0820.audiobook.data.NICKNAME_MAX

/**
 * 编辑资料（2026-12-25 用户「听友点进去换头像和名字」）：
 * 「我的」头像行整行点进来，一处换头像+改名字，不再分散弹窗。
 * 头像选图/恢复默认先预览、点保存才落盘（复用 vm.setAvatar/clearAvatar
 * 的裁切存储），昵称限长、空名不能保存；保存后回「我的」，
 * 等级页头像/昵称同步。等级与成就入口放本页（头像行原进等级功能不丢）。
 * 米白金色与「我的」同色调。
 */
@Composable
fun ProfileEditScreen(vm: AppViewModel, padding: PaddingValues) {
    var nameText by remember { mutableStateOf(vm.account.nickname) }
    // 待保存的头像改动：选了新图记 Uri，点了恢复默认记标记，二者互斥
    var pendingAvatar by remember { mutableStateOf<Uri?>(null) }
    var pendingClear by remember { mutableStateOf(false) }
    val pickAvatar = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            pendingAvatar = uri
            pendingClear = false
        }
    }
    val level = Levels.of(vm.growth.total)
    val hasCustomAvatar = pendingAvatar != null ||
        (!pendingClear && vm.avatarFile != null)
    Column(
        Modifier.fillMaxSize().padding(padding).background(Palette.HomeBg)
            .padding(horizontal = 15.dp, vertical = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回",
                tint = Palette.Text,
                modifier = Modifier.size(24.dp)
                    .clip(CircleShape)
                    .clickable { vm.screen = Screen.Profile }
                    .padding(2.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text("编辑资料", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Palette.Text)
        }
        Spacer(Modifier.height(28.dp))
        // 大头像预览：点换图（相册选图），相机角标提示
        Box(
            Modifier.align(Alignment.CenterHorizontally).size(104.dp)
                .clip(CircleShape)
                .clickable {
                    pickAvatar.launch(
                        PickVisualMediaRequest(
                            ActivityResultContracts.PickVisualMedia.ImageOnly,
                        ),
                    )
                },
        ) {
            Box(
                Modifier.size(96.dp).align(Alignment.TopStart)
                    .clip(CircleShape)
                    .background(Palette.HomeGoldLight)
                    .padding(3.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(Palette.HomeGoldLight, Palette.HomeGold),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    nameText.trim().take(1).ifEmpty { "听" },
                    color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold,
                )
                val previewModel: Any? = pendingAvatar
                    ?: if (pendingClear) null else vm.avatarFile
                if (previewModel != null) {
                    AsyncImage(
                        model = previewModel,
                        contentDescription = "头像",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
            Box(
                Modifier.align(Alignment.BottomEnd)
                    .offset(x = (-4).dp, y = (-4).dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Palette.HomeGold)
                    .border(2.dp, Palette.Surface, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.PhotoCamera, contentDescription = "换头像",
                    tint = Palette.OnPrimary, modifier = Modifier.size(15.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.align(Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = {
                pickAvatar.launch(
                    PickVisualMediaRequest(
                        ActivityResultContracts.PickVisualMedia.ImageOnly,
                    ),
                )
            }) {
                Text("更换头像", color = Palette.HomeGoldText, fontSize = 14.sp)
            }
            if (hasCustomAvatar) {
                TextButton(onClick = {
                    pendingAvatar = null
                    pendingClear = true
                }) {
                    Text("恢复默认头像", color = Palette.Muted, fontSize = 14.sp)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        OutlinedTextField(
            value = nameText,
            onValueChange = { nameText = it.take(NICKNAME_MAX) },
            singleLine = true,
            label = { Text("昵称") },
            supportingText = { Text("${nameText.trim().length}/$NICKNAME_MAX") },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Palette.HomeGold,
                focusedLabelColor = Palette.HomeGoldText,
                cursorColor = Palette.HomeGold,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(16.dp))
        Button(
            enabled = nameText.isNotBlank(),
            onClick = {
                pendingAvatar?.let { vm.setAvatar(it) }
                if (pendingClear) vm.clearAvatar()
                vm.rename(nameText)
                vm.screen = Screen.Profile
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = Palette.HomeGold,
                contentColor = Palette.OnPrimary,
                disabledContainerColor = Palette.HomeOutline,
                disabledContentColor = Palette.Muted,
            ),
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.fillMaxWidth().height(46.dp),
        ) {
            Text("保存", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(28.dp))
        // 等级与成就入口（头像行原来进等级，现挪到编辑页，不丢不重复）
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(Palette.HomeGoldSoft, Palette.Surface),
                    ),
                )
                .border(1.dp, Palette.HomeOutline, RoundedCornerShape(16.dp))
                .clickable { vm.screen = Screen.Level }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "等级与成就", fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold, color = Palette.Text,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "LV${level.lv} ${level.title} · 成长值 ${vm.growth.total}",
                    fontSize = 12.sp, color = Palette.Muted,
                )
            }
            Icon(
                Icons.Rounded.ChevronRight, contentDescription = null,
                tint = Palette.Muted, modifier = Modifier.size(20.dp),
            )
        }
    }
}
