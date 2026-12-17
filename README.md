<p align="center">
  <img src="app/src/main/res/drawable-nodpi/app_icon.png" width="72" alt="Komanga Pocket 图标">
</p>

# Komanga Pocket for Android

Komanga Pocket 是一个连接自建 Komga 的 Android 漫画阅读器。可以在手机上逛自己的漫画库，从上次读到的那一页接着看，出门前也可以先把章节下载好。

Android 版用 Kotlin 和 Jetpack Compose 编写，保留了 iOS 版的杂志刊头、封面排版和底部三个入口。窗口拉宽后，导航会移到侧边，漫画库和详情也会重新排版。

当前版本 **0.1.11-preview（Build 12）** · Android 8.0 及以上

[Android 最新版下载](https://github.com/ChrisShen-github/Komanga-Pocket-Android/releases/latest) · [Komanga Pocket iOS 版](https://github.com/ChrisShen-github/Komanga-Pocket-IOS)

## 截图

| 首页 | 漫画库 | 作品详情 | 阅读器 |
| :---: | :---: | :---: | :---: |
| <img src="docs/media/readme-home.jpg" width="180" alt="完整首页，显示《哆啦A梦》的续读卡片和下方的漫画书架"> | <img src="docs/media/readme-library.jpg" width="180" alt="六部作品在漫画库中排成三列两行"> | <img src="docs/media/readme-detail.jpg" width="180" alt="《更衣人偶坠入爱河》的封面、简介和章节列表"> | <img src="docs/media/readme-reader.jpg" width="180" alt="阅读器打开《更衣人偶坠入爱河》的漫画页"> |

### Android 平板 · 横屏

| 首页 | 漫画库 |
| :---: | :---: |
| [<img src="docs/media/readme-tablet-home.jpg" width="420" alt="平板首页，侧栏旁显示哆啦A梦的续读卡片和下方书架">](docs/media/readme-tablet-home.jpg) | [<img src="docs/media/readme-tablet.jpg" width="420" alt="平板漫画库，左侧是导航栏，右侧是六列封面网格">](docs/media/readme-tablet.jpg) |
| **作品详情** | **阅读器** |
| [<img src="docs/media/readme-tablet-detail.jpg" width="420" alt="平板横屏下的更衣人偶坠入爱河作品详情">](docs/media/readme-tablet-detail.jpg) | [<img src="docs/media/readme-tablet-reader.jpg" width="420" alt="平板横屏阅读更衣人偶坠入爱河，显示页码和阅读工具栏">](docs/media/readme-tablet-reader.jpg) |

## 安装和连接

在 [GitHub Releases](https://github.com/ChrisShen-github/Komanga-Pocket-Android/releases) 选择版本，从该版本的 Assets 下载签名 APK。在 Android 设备上打开 `.apk` 即可安装。已经用 Android Studio 装过 Debug 包的设备会遇到签名冲突。也可以按下面的步骤从源码构建。

1. 打开 App，点「添加 Komga 服务器」。手边没有服务器时，可以点「浏览演示漫画库」先试用。
2. 填写手机能访问的服务器地址。地址可以带端口或反向代理子路径，例如 `https://manga.example.com/komga`。
3. 选择账号密码或 API Key，点「连接服务器」。如果还没部署 Komga，可以先看 [Komga 搭建文档](https://komga.org/docs/category/installation/)。

已经连上之后，可以从「我的 → 管理服务器」添加或切换连接。登录信息使用 Android Keystore 加密保存在设备上。

在「我的 → 设置 → 应用锁」开启后，每次启动或从后台返回，都要通过系统验证才能继续阅读。可以用设备的锁屏密码，也可以在支持的设备上用指纹解锁。应用锁默认关闭。

## 找漫画和阅读

- **浏览漫画库** · 可按作品名或作者搜索，也能按漫画库、阅读状态、标签和收藏夹筛选。手机默认三列，可以切换网格或列表。
- **继续阅读** · 从首页找最近读过的作品，或打开详情选一话。阅读器默认隐藏工具栏，点屏幕中央唤出。默认往右滑进入下一页，可在「阅读设置」里改方向、手势和单页／双页／连续滚动模式。
- **EPUB** · Komga 可按页输出的纯图 EPUB 支持漫画翻页和章节下载。文字 EPUB 可联网阅读、查看目录、调整字号和同步阅读位置，也可以切换叠页翻动和连续滚动。
- **同步进度** · 在不同设备上使用同一个 Komga 账号，阅读位置通过服务器同步。离线阅读的进度先记在本机，恢复连接后再提交。
- **离线阅读** · 从作品详情的章节列表下载，在「我的 → 下载」查看。完整下载的章节可以断网打开。离线浏览和搜索限于本机已缓存的目录。
- **记录和收藏** · 页书签可以跳回保存的页。「我的」可查阅读历史、统计和收藏夹。这些记录和下载按本机的服务器及账号分开管理。

## 从源码构建

在 Android Studio 中打开仓库根目录，用 SDK Manager 安装 **Android SDK Platform 37**。Gradle JDK 可选 Android Studio 自带的 JDK。完成 Gradle 同步后，选 `app` 运行配置，再选设备或模拟器运行。

Windows PowerShell

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
```

macOS 或 Linux

```sh
bash ./gradlew :app:assembleDebug :app:lintDebug
```

生成的调试 APK 在 `app/build/outputs/apk/debug/app-debug.apk`。已经装了签名版时，可以用 `-PpocketQa` 构建一个能与它并存的调试包。

## 开源许可证

Komanga Pocket 源码采用 [GNU 通用公共许可证第 3 版（GPL-3.0-only）](LICENSE)。

Komanga Pocket 的应用名称、App 图标和仓库中的漫画截图不在本项目的 GPL 授权范围内。截图中的漫画作品及封面版权归各自权利人。
