package io.github.roc9579.biliflow.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S-1（ROADMAP 支线）：方法级 Baseline Profile 采集器。
 *
 * 覆盖热路径：冷启动 → 竖滑刷流（共享视频层 / Pager / 占位渲染）→ 左右切源（角色互换轨道）→
 * 双击评论面板（VideoSheet 弹簧）→ 侧边栏抽屉（DrawerSheet）。
 * 采集目标 app 的 benchmark 变体（与 release 同配置：R8 混淆）——混淆后符号与线上产物一致，
 * profile 直接可用。
 *
 * 运行：`./gradlew :benchmark:connectedBenchmarkAndroidTest`（需真机连接、屏幕点亮）。
 * 产物：benchmark/build/outputs/connected_android_test_additional_output/**/baseline-prof.txt，
 * 由 tools/merge_baseline_profile.py 合并进 app/src/main/baseline-prof.txt。
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun generate() {
        baselineProfileRule.collect(
            packageName = "io.github.roc9579.biliflow",
            includeInStartupProfile = true
        ) {
            pressHome()
            startActivityAndWait()

            val w = device.displayWidth
            val h = device.displayHeight
            val cx = w / 2
            val cy = h / 2
            // 横滑切源坐标：起点 ≥ 屏宽 62%，避开系统返回手势区（UX_SPEC §4.2 规则 6）
            val hFrom = (w * 0.62).toInt()
            val hTo = (w * 0.08).toInt()

            // 竖滑刷流：覆盖 Pager 翻页、播放提前、预览接管、占位渲染
            repeat(6) {
                device.swipe(cx, (h * 0.82).toInt(), cx, (h * 0.22).toInt(), 15)
                device.waitForIdle(600)
            }
            repeat(2) {
                device.swipe(cx, (h * 0.25).toInt(), cx, (h * 0.80).toInt(), 15)
                device.waitForIdle(600)
            }

            // 左右切源：覆盖来源待命槽位滑入、角色互换、来源卡片覆层
            repeat(2) {
                device.swipe(hFrom, cy, hTo, cy, 20)
                device.waitForIdle(800)
                device.swipe(hTo, cy, hFrom, cy, 20)
                device.waitForIdle(800)
            }

            // 双击评论面板：VideoSheet 弹簧、评论列表渲染
            device.click(cx, cy)
            device.click(cx, cy)
            device.waitForIdle(1000)
            device.pressBack()
            device.waitForIdle(600)

            // 侧边栏抽屉：左缘滑出（DrawerSheet 展开 / 收起）
            device.swipe(10, cy, (w * 0.55).toInt(), cy, 25)
            device.waitForIdle(1000)
            device.pressBack()
            device.waitForIdle(600)
        }
    }
}
