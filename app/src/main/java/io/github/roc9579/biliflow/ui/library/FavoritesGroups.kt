package io.github.roc9579.biliflow.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.roc9579.biliflow.data.FeedRepository
import io.github.roc9579.biliflow.data.model.FavFolder
import io.github.roc9579.biliflow.data.model.VideoItem
import io.github.roc9579.biliflow.ui.components.VideoCardRow
import io.github.roc9579.biliflow.ui.theme.BiliFlowTokens
import kotlinx.coroutines.launch

/** 单个收藏夹分组的加载状态。 */
private data class FolderState(
    val items: List<VideoItem> = emptyList(),
    val page: Int = 0,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = true,
    val error: String? = null,
    val started: Boolean = false
)

/** 收藏夹页的扁平行模型：按收藏夹分组（组头 → 视频 → 组尾）渲染。 */
private sealed interface FavRow {
    val key: String
    data class Header(val folder: FavFolder) : FavRow { override val key = "h-${folder.id}" }
    data class Video(val folderId: Long, val video: VideoItem, val list: List<VideoItem>, val page: Int) : FavRow {
        override val key = "v-$folderId-${video.id}"
    }
    data class Footer(val folder: FavFolder, val state: FolderState) : FavRow {
        override val key = "f-${folder.id}"
    }
}

/**
 * 收藏夹分组列表（v0.34.0）：进入收藏夹后展示全部收藏夹分组（默认收藏夹 + 自建收藏夹），
 * 每个分组标题下按官方顺序展示该收藏夹的视频；滚动到组尾自动续拉下一页，不改变官方顺序。
 */
@Composable
fun FavoritesGroups(
    repository: FeedRepository,
    onOpenVideo: (items: List<VideoItem>, clickedId: String, loadedPage: Int) -> Unit
) {
    var folders by remember { mutableStateOf<List<FavFolder>?>(null) }
    var loadingFolders by remember { mutableStateOf(true) }
    var foldersError by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableStateOf(0) }
    val states = remember { mutableStateMapOf<Long, FolderState>() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(reloadNonce) {
        loadingFolders = true
        foldersError = null
        try {
            folders = repository.favFolders()
        } catch (e: Exception) {
            foldersError = e.message ?: "收藏夹加载失败，请稍后重试"
            folders = emptyList()
        } finally {
            loadingFolders = false
        }
    }

    fun loadPage(folder: FavFolder, reset: Boolean) {
        val cur = states[folder.id] ?: FolderState()
        if (cur.loading || cur.loadingMore) return
        if (!reset && !cur.hasMore) return
        val nextPage = if (reset) 1 else cur.page + 1
        states[folder.id] = cur.copy(
            loading = reset,
            loadingMore = !reset,
            error = null,
            started = true
        )
        scope.launch {
            try {
                val list = repository.favFolderVideos(folder.id, nextPage, 20)
                val base = states[folder.id] ?: cur
                val merged = if (reset) list else {
                    val seen = base.items.mapTo(HashSet()) { it.id }
                    base.items + list.filter { it.id !in seen }
                }
                states[folder.id] = base.copy(
                    items = merged,
                    page = nextPage,
                    loading = false,
                    loadingMore = false,
                    hasMore = list.size >= 20,
                    error = null,
                    started = true
                )
            } catch (e: Exception) {
                val base = states[folder.id] ?: cur
                states[folder.id] = base.copy(
                    loading = false,
                    loadingMore = false,
                    error = e.message ?: "加载失败",
                    started = true
                )
            }
        }
    }

    val folderList = folders
    if (loadingFolders && folderList == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.dp,
                color = BiliFlowTokens.BiliPink
            )
        }
        return
    }
    if (foldersError != null && folderList.isNullOrEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = foldersError ?: "收藏夹加载失败",
                color = BiliFlowTokens.TextMuted,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "点击重试",
                color = BiliFlowTokens.BiliPink,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(BiliFlowTokens.BiliPink.copy(alpha = 0.16f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { reloadNonce++ }
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
        return
    }
    if (folderList.isNullOrEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("收藏夹：暂无内容", color = BiliFlowTokens.TextMuted, fontSize = 13.sp)
        }
        return
    }

    // 在组合期读取状态表并展开为扁平行，分组头 / 视频 / 组尾按收藏夹顺序依次排列
    val rows = buildList {
        for (folder in folderList) {
            val st = states[folder.id] ?: FolderState()
            add(FavRow.Header(folder))
            for (video in st.items) {
                add(FavRow.Video(folder.id, video, st.items, st.page.coerceAtLeast(1)))
            }
            add(FavRow.Footer(folder, st))
        }
    }

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(rows, key = { it.key }) { row ->
            when (row) {
                is FavRow.Header -> {
                    LaunchedEffect(row.folder.id) {
                        if (states[row.folder.id]?.started != true) loadPage(row.folder, reset = true)
                    }
                    FolderHeader(row.folder, states[row.folder.id]?.items?.size)
                }
                is FavRow.Video -> {
                    VideoCardRow(row.video) { onOpenVideo(row.list, row.video.id, row.page) }
                }
                is FavRow.Footer -> {
                    FolderFooter(row.folder, row.state, onRetry = { loadPage(row.folder, reset = true) }, onLoadMore = {
                        loadPage(row.folder, reset = false)
                    })
                }
            }
        }
    }
}

@Composable
private fun FolderHeader(folder: FavFolder, loadedCount: Int?) {
    val countText = when {
        loadedCount != null && loadedCount > 0 ->
            if (folder.mediaCount > loadedCount) "${folder.mediaCount} 个视频" else "${loadedCount} 个视频"
        folder.mediaCount > 0 -> "${folder.mediaCount} 个视频"
        else -> "收藏夹分组"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.Folder,
            contentDescription = null,
            tint = BiliFlowTokens.BiliPink,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.size(8.dp))
        Text(
            text = folder.title,
            color = BiliFlowTokens.TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(text = countText, color = BiliFlowTokens.TextMuted, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun FolderFooter(
    folder: FavFolder,
    state: FolderState,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        when {
            state.loading || state.loadingMore -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = BiliFlowTokens.BiliPink
                )
                Spacer(Modifier.size(8.dp))
                Text("加载中…", color = BiliFlowTokens.TextMuted, fontSize = 11.sp)
            }
            state.error != null -> Text(
                text = "加载失败：${state.error}，点击重试",
                color = BiliFlowTokens.BiliPink,
                fontSize = 12.sp,
                modifier = Modifier
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onRetry() }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
            state.hasMore && state.started -> {
                // 组尾进入可视区自动续拉下一页
                LaunchedEffect(folder.id, state.page) { onLoadMore() }
                Text("上拉加载更多", color = BiliFlowTokens.TextMuted, fontSize = 11.sp)
            }
            state.items.isEmpty() -> Text(
                text = "这个收藏夹还是空的",
                color = BiliFlowTokens.TextMuted,
                fontSize = 11.sp
            )
            else -> Text(
                text = "— ${folder.title} 已全部加载 —",
                color = BiliFlowTokens.TextMuted.copy(alpha = 0.7f),
                fontSize = 11.sp
            )
        }
    }
}
