# Komanga Pocket for Android

连接自建 Komga 的原生 Android 漫画阅读器。本目录是独立的 Kotlin 与 Jetpack Compose 工程。

当前预览版为 `0.1.3-preview`（Build 4），对照 iOS 0.1.11 调整了漫画库、作品详情、阅读器和「我的」。支持连接自建 Komga、搜索漫画、打开章节、在线阅读和同步进度。内置与 iOS 相同的演示漫画库可单独打开。[页面对应与开发计划](docs/first-round.md)

在 Android Studio 中打开本目录，完成 Gradle 同步后运行 `app`。也可以在 PowerShell 执行 `.\gradlew.bat :app:assembleDebug :app:lintDebug`。CLI 需要可用的 JDK 和 Android SDK，实际编译版本见 `app/build.gradle.kts`。

首次启动点「添加 Komga 服务器」，输入完整地址并选择账号密码或 API Key。地址支持端口和反向代理子路径。可从「我的」更换服务器，或处理与服务器不同的阅读位置。

打开作品后可选章节或继续阅读。阅读器中央点按开合工具栏，右滑到下一页，左滑回上一页。末页工具栏提供「标为已读」。
