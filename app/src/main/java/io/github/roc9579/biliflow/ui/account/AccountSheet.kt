package io.github.roc9579.biliflow.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.roc9579.biliflow.data.remote.AccountProfile
import io.github.roc9579.biliflow.data.remote.AccountSession
import io.github.roc9579.biliflow.data.remote.QrLoginClient
import io.github.roc9579.biliflow.data.remote.QrStatus
import io.github.roc9579.biliflow.data.remote.QrTicket
import io.github.roc9579.biliflow.ui.theme.BiliFlowTokens
import io.github.roc9579.biliflow.ui.theme.IosSheetDragHandle
import io.github.roc9579.biliflow.ui.theme.IosSheetScrim
import io.github.roc9579.biliflow.ui.theme.IosSheetShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

private enum class LoginMode { QR, COOKIE }

/**
 * 账号面板：扫码登录（官方 HD / App 扫码，同时下发 Web Cookie 与 App access_key）、
 * Cookie 导入（仅 Web 登录态，不含 App 推荐授权）、登录态展示与退出。
 *
 * 二维码只由官方扫码接口下发的 URL 本地编码；扫码轮询与 Cookie 导入都只走公开路径，
 * 凭据经用户主动授权后写入本机加密存储，不上传、不写入日志、不代登录。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSheet(
    onDismiss: () -> Unit,
    onAuthChanged: (String) -> Unit,
    // 抽屉已经读取过资料，直接沿用，避免再次请求 nav 失败时闪出原始扫码登录页
    initialProfile: AccountProfile? = null,
    session: AccountSession = koinInject(),
    qrLogin: QrLoginClient = koinInject()
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf(initialProfile) }
    var profileLoaded by remember { mutableStateOf(initialProfile != null) }
    // 账号资料首次加载完成前不渲染扫码登录页，避免已登录用户弹出账号面板时二维码一闪而过
    var checkingProfile by remember { mutableStateOf(initialProfile == null) }
    var mode by remember { mutableStateOf(LoginMode.QR) }
    var ticket by remember { mutableStateOf<QrTicket?>(null) }
    var qrMessage by remember { mutableStateOf("正在获取二维码…") }
    var cookieText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun refreshProfile() {
        try {
            profile = session.profile()
        } catch (e: Exception) {
            // 网络抖动时保留上一次已知账号，不误判为未登录而弹出扫码页
            if (profile == null) error = "读取账号信息失败：${e.message ?: "网络不可用"}"
        }
        profileLoaded = true
        checkingProfile = false
    }

    suspend fun requestQr() {
        qrMessage = "正在获取二维码…"
        ticket = try {
            qrLogin.generate()
        } catch (e: Exception) {
            qrMessage = "获取二维码失败：${e.message ?: "网络不可用"}"
            null
        }
        if (ticket != null) qrMessage = "请使用 B 站 App 扫码"
    }

    LaunchedEffect(Unit) { refreshProfile() }
    LaunchedEffect(profileLoaded, profile) {
        if (profileLoaded && profile == null && ticket == null) requestQr()
    }

    // 扫码状态机：每 2 秒轮询一次，成功 / 过期即结束，面板关闭时自动取消
    LaunchedEffect(ticket?.key, profile) {
        val current = ticket ?: return@LaunchedEffect
        if (profile != null) return@LaunchedEffect
        while (isActive) {
            delay(2000L)
            val status = try {
                qrLogin.poll(current)
            } catch (e: Exception) {
                qrMessage = "轮询失败：${e.message ?: "网络不可用"}"
                return@LaunchedEffect
            }
            when (status) {
                QrStatus.SUCCESS -> {
                    refreshProfile()
                    onAuthChanged("登录成功：${profile?.name ?: "已授权"}")
                    onDismiss()
                    return@LaunchedEffect
                }
                QrStatus.EXPIRED -> {
                    qrMessage = "二维码已过期，点击刷新重新获取"
                    return@LaunchedEffect
                }
                QrStatus.BLOCKED -> {
                    qrMessage = "登录未完成：需要手机号安全验证，请稍后刷新重试，或改用 Cookie 导入"
                    return@LaunchedEffect
                }
                QrStatus.SCANNED -> qrMessage = "已扫描，请在手机上确认登录"
                QrStatus.WAITING -> qrMessage = "请使用 B 站 App 扫码"
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = IosSheetShape,
        containerColor = BiliFlowTokens.Surface,
        scrimColor = IosSheetScrim,
        dragHandle = { IosSheetDragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(text = "账号", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            HorizontalDivider()

            if (checkingProfile) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = BiliFlowTokens.BiliPink
                    )
                    Spacer(Modifier.padding(horizontal = 10.dp))
                    Text("正在读取账号信息…", style = MaterialTheme.typography.bodySmall, color = BiliFlowTokens.TextMuted)
                }
            } else if (profile != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(
                        model = profile!!.faceUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(56.dp).clip(CircleShape)
                    )
                    Spacer(Modifier.padding(horizontal = 8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = profile!!.name, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "UID ${profile!!.mid}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                val appRecommendReady = remember(profile, session) { session.hasAppRecommendAuth() }
                Text(
                    text = if (appRecommendReady) {
                        "点赞、评论、关注流与个性化推荐已启用；凭据仅加密保存在本机。"
                    } else {
                        "当前登录不含 App 推荐授权（旧版扫码 / Cookie 导入）：推荐会用登录态 Web 推荐。" +
                            "点下方「切换账号 / 重新登录」重新扫码，即可获得与官方 App 一致的个性化推荐。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = {
                        // 主动切换账号才进入扫码 / Cookie 登录页
                        profile = null
                        profileLoaded = true
                        checkingProfile = false
                        error = null
                        scope.launch { requestQr() }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("切换账号 / 重新登录") }
                OutlinedButton(
                    onClick = {
                        session.logout()
                        profile = null
                        cookieText = ""
                        error = null
                        onAuthChanged("已退出登录")
                        scope.launch { requestQr() }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("退出登录") }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LoginMode.entries.forEach { option ->
                        if (option == mode) {
                            Button(onClick = { mode = option }, modifier = Modifier.weight(1f)) {
                                Text(if (option == LoginMode.QR) "扫码登录" else "Cookie 导入")
                            }
                        } else {
                            OutlinedButton(onClick = { mode = option }, modifier = Modifier.weight(1f)) {
                                Text(if (option == LoginMode.QR) "扫码登录" else "Cookie 导入")
                            }
                        }
                    }
                }

                when (mode) {
                    LoginMode.QR -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            ticket?.let {
                                QrCodeImage(
                                    content = it.url,
                                    modifier = Modifier.size(200.dp)
                                )
                            }
                            Text(
                                text = qrMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "扫码并确认后同时获得登录态与官方 App 推荐授权（access_key）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(onClick = { scope.launch { requestQr() } }) {
                                Text("刷新二维码")
                            }
                        }
                    }
                    LoginMode.COOKIE -> {
                        OutlinedTextField(
                            value = cookieText,
                            onValueChange = { cookieText = it; error = null },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("粘贴 Cookie 整串（含 SESSDATA 与 bili_jct）") },
                            minLines = 3,
                            maxLines = 5
                        )
                        Text(
                            text = "从浏览器开发者工具复制本站 Cookie 整串粘贴。仅需 SESSDATA 与 bili_jct，" +
                                "导入前会校验有效性，通过后仅加密保存在本机，不上传、不写入日志。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = {
                                busy = true
                                error = null
                                scope.launch {
                                    session.importCookie(cookieText).fold(
                                        onSuccess = {
                                            busy = false
                                            cookieText = ""
                                            onAuthChanged("登录成功：${it.name}")
                                            onDismiss()
                                        },
                                        onFailure = {
                                            busy = false
                                            error = it.message ?: "Cookie 导入失败"
                                        }
                                    )
                                }
                            },
                            enabled = !busy && cookieText.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (busy) "校验中…" else "校验并导入") }
                    }
                }
            }

            error?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "BiliFlow 为非官方项目；登录由用户主动完成，使用需自行遵守平台条款并承担账号风险。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
