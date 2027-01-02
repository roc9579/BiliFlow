package io.github.roc9579.biliflow.di

import io.github.roc9579.biliflow.data.BiliFeedRepository
import io.github.roc9579.biliflow.data.FeedRepository
import io.github.roc9579.biliflow.data.remote.AccountSession
import io.github.roc9579.biliflow.data.remote.AppTokenManager
import io.github.roc9579.biliflow.data.remote.BiliApiClient
import io.github.roc9579.biliflow.data.remote.BuvidProvider
import io.github.roc9579.biliflow.data.remote.CredentialStore
import io.github.roc9579.biliflow.data.remote.QrLoginClient
import io.github.roc9579.biliflow.data.SettingsStore
import io.github.roc9579.biliflow.data.remote.WbiSigner
import io.github.roc9579.biliflow.player.PlayerController
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val appModule = module {
    // 凭据与网络层：设备指纹、WBI 签名器、统一 API 客户端各自独立
    single { CredentialStore(androidContext()) }
    single { SettingsStore(androidContext()) }
    single { BiliApiClient(get()) }
    single { WbiSigner(get()) }
    single { BuvidProvider(get(), get()) }
    single { QrLoginClient(get(), get(), get()) }
    single { AccountSession(get(), get()) }
    // App access_key 生命周期：临近过期 / 被服务端判定失效时用 refresh_token 自动续期
    single { AppTokenManager(get(), get()) }

    // 第二个参数是 SettingsStore：读取用户播放偏好（预载开关 / 默认清晰度 / 默认音轨等），主 Player 仍全局唯一
    // 第三参数：播放器 CDN 数据源与 API 客户端共享 OkHttp 连接池（M-2 预连接复用）
    single { PlayerController(androidContext(), get(), get<BiliApiClient>().http) }
    // M2 默认接真实数据源；示例源保留为离线兜底，由 UI 在异常时切换
    single<FeedRepository> { BiliFeedRepository(get(), get(), get(), get(), get()) }
}
