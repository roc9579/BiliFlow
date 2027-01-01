# R8 发布构建规则（v0.31.0 / P1-7）
# 项目使用 Koin 运行期 DSL、Room(KSP 生成代码)、OkHttp/Coil/Media3（均自带 consumer rules），
# JSON 由 org.json 手工解析，无模型类反射；以下仅补充运行期按名字定位的入口。

# 保留 BiliFlow 自身入口与 Compose / Koin 生成符号的类名，避免调试与组件查找异常
-keep class io.github.roc9579.biliflow.BiliFlowApplication { *; }
-keep class io.github.roc9579.biliflow.MainActivity { *; }
-keep class io.github.roc9579.biliflow.player.PlaybackService { *; }

# Room 生成的 Dao / Database 实现由 KSP 产出，保留其反射入口
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Dao interface * { *; }

# Media3 / Compose 的 @Composable 与 PlayerView 在 XML 中按全名引用
-keep class androidx.media3.ui.PlayerView { *; }
