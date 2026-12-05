# Komanga Pocket for Android

连接自建 Komga 的原生 Android 漫画阅读器。本目录是独立的 Kotlin 与 Jetpack Compose 工程。

当前交付为交互原型。内置与 iOS 相同的演示漫画库，可浏览、搜索、打开作品与进入阅读器。联机功能的开发顺序和验收条件见 [页面对应与开发计划](docs/first-round.md)。

在 Android Studio 中打开本目录，完成 Gradle 同步后运行 `app`。也可以在 PowerShell 执行 `.\gradlew.bat :app:assembleDebug :app:lintDebug`。CLI 需要可用的 JDK 和 Android SDK，实际编译版本见 `app/build.gradle.kts`。

原型入口为首页的「继续阅读」，或「漫画库」里的《雨后电车》。阅读器中央点按开合工具栏，右滑到下一页，左滑回上一页。
