package io.github.roc9579.biliflow.ui.feed

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.roc9579.biliflow.data.model.InteractionState
import io.github.roc9579.biliflow.ui.components.AppIcons
import io.github.roc9579.biliflow.ui.theme.BiliFlowTokens
import io.github.roc9579.biliflow.ui.theme.IosSheetDragHandle
import io.github.roc9579.biliflow.ui.theme.IosSheetScrim
import io.github.roc9579.biliflow.ui.theme.IosSheetShape

/**
 * 长按画面中间 1/3 弹出的抖音式「更多」网格面板。
 *
 * 与右侧栏重复的点赞、一键三连、关闭弹幕、倍速、视频详情、相关推荐均已移除：
 * 点赞 / 长按点赞一键三连在右侧栏，简介 / 选集 / 相关推荐在左下可展开文案区，
 * 弹幕开关与倍速保留在左下胶囊与右侧栏。这里只保留投币、收藏、稍后再看、
 * 分享、复制、发弹幕、不喜欢、换一批 9 项，采用 3×3 均衡排布。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickActionPanel(
    title: String,
    bvid: String,
    loggedIn: Boolean,
    interaction: InteractionState,
    onDismiss: () -> Unit,
    onNotice: (String) -> Unit,
    onCoin: () -> Unit,
    onFavorite: () -> Unit,
    onWatchLater: () -> Unit,
    onShare: () -> Unit,
    onSendDanmaku: () -> Unit,
    onNotInterested: () -> Unit,
    onRefreshFeed: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun copy(text: String, label: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        onNotice("已复制$label")
    }

    fun systemShare() {
        if (bvid.isBlank()) { onNotice("该视频暂无分享内容"); return }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "$title https://www.bilibili.com/video/$bvid")
        }
        try {
            context.startActivity(Intent.createChooser(intent, "分享视频"))
            onShare()
        } catch (e: Exception) {
            onNotice("无法打开分享面板")
        }
    }

    val actions = buildList {
        add(ActionItem(
            AppIcons.Coin,
            if (interaction.coined) "已投币" else "投币",
            if (interaction.coined) BiliFlowTokens.BiliPink else BiliFlowTokens.TextPrimary
        ) { onCoin() })
        add(ActionItem(
            if (interaction.faved) AppIcons.StarFilled else AppIcons.StarOutline,
            if (interaction.faved) "已收藏" else "收藏",
            if (interaction.faved) BiliFlowTokens.BiliPink else BiliFlowTokens.TextPrimary
        ) { onFavorite() })
        add(ActionItem(Icons.Filled.WatchLater, "稍后再看") { onWatchLater() })
        add(ActionItem(AppIcons.Share, "分享") { systemShare() })
        add(ActionItem(Icons.Filled.ContentCopy, "复制 BV") {
            if (bvid.isNotBlank()) copy(bvid, "BV 号") else onNotice("该视频暂无 BV 号")
        })
        add(ActionItem(Icons.Filled.Link, "复制链接") {
            if (bvid.isNotBlank()) copy("https://www.bilibili.com/video/$bvid", "视频链接")
            else onNotice("该视频暂无链接")
        })
        add(ActionItem(Icons.AutoMirrored.Filled.Send, "发弹幕") { onSendDanmaku() })
        add(ActionItem(AppIcons.ThumbDownOutline, "不喜欢") { onNotInterested() })
        add(ActionItem(Icons.Filled.Refresh, "换一批") { onRefreshFeed() })
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = IosSheetShape,
        containerColor = BiliFlowTokens.Surface,
        scrimColor = IosSheetScrim,
        dragHandle = { IosSheetDragHandle() }
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text(
                text = title.ifEmpty { "视频操作" },
                color = BiliFlowTokens.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (bvid.isNotBlank()) {
                    Text(text = bvid, color = BiliFlowTokens.TextMuted, fontSize = 11.sp)
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (loggedIn) "已登录 · 互动可用" else "未登录 · 互动需登录",
                    color = if (loggedIn) BiliFlowTokens.BiliPink else BiliFlowTokens.TextMuted,
                    fontSize = 11.sp
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = Color.White.copy(alpha = 0.08f))

            // 3 列等宽网格：每格「图标 + 文案」，9 项正好铺满 3×3，无空位
            actions.chunked(3).forEach { row ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    row.forEach { item ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    item.onClick()
                                    onDismiss()
                                }
                                .padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.label,
                                tint = item.tint,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.height(7.dp))
                            Text(
                                text = item.label,
                                color = BiliFlowTokens.TextMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

private data class ActionItem(
    val icon: ImageVector,
    val label: String,
    val tint: Color = BiliFlowTokens.TextPrimary,
    val onClick: () -> Unit
)
