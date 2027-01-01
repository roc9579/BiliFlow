package io.github.roc9579.biliflow

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import io.github.roc9579.biliflow.data.remote.BiliApiClient
import io.github.roc9579.biliflow.data.remote.BiliEndpoints
import io.github.roc9579.biliflow.data.remote.CredentialStore
import io.github.roc9579.biliflow.di.appModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin

class BiliFlowApplication : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        // 先装文件日志与崩溃捕获，保证后续启动 / 播放 / 网络日志都能被反馈导出
        runCatching { io.github.roc9579.biliflow.util.AppLog.installCrashHandler(this) }
        startKoin {
            androidContext(this@BiliFlowApplication)
            modules(appModule)
        }
        // P0-5 / P1-8：App 启动即后台预热凭据解密缓存与 5 个 ExoPlayer + SimpleCache，
        // 让 Koin 单例解析、播放器构造与磁盘缓存建库都不占用首屏 / 首滑的主线程帧预算。
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { GlobalContext.get().get<CredentialStore>() }
            runCatching { GlobalContext.get().get<io.github.roc9579.biliflow.player.PlayerController>() }
        }
    }

    /** Coil 3 需显式接入网络 fetcher；封面 CDN 与 API 共用同一套 UA / Referer 策略。 */
    override fun newImageLoader(context: Context): ImageLoader {
        val callFactory = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("User-Agent", BiliEndpoints.UA)
                    .apply {
                        if (BiliApiClient.usesBiliHeaders(chain.request().url.host)) {
                            header("Referer", BiliEndpoints.REFERER)
                        }
                    }
                    .build()
                chain.proceed(request)
            }
            .build()
        return ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { callFactory })) }
            .build()
    }
}
