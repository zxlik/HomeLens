# 拾景 HomeLens

用安卓手机通过家庭 Wi-Fi 浏览 Windows 电脑和移动硬盘里的照片、视频。电脑负责索引、缩略图和按需转码，安卓端用 LibVLC 优先直放。缓存上限 200 GB，按生成时间清理。

**[下载安装包](https://github.com/zxlik/HomeLens/releases/latest)** · [使用说明](使用说明.txt) · [第三方组件](第三方组件.txt)

安卓 2.3.1 搭配电脑端 2.3.0 使用。已运行电脑端 2.3.0 的用户只需更新安卓端。仅在可信家庭局域网使用，HTTP 明文传输，请使用单独的访问密码，不要映射到公网。

## 2.3.1

- 下载 `HomeLens-2.3.1-Android.apk` 安装「拾景」。它可直接更新「拾景 TS测试」，也可与「拾景 2.1」共存。从「拾景 2.1」切换时需重新连接电脑，收藏、观看记录和设置不会自动迁移。
- 修复部分 TS 原视频能播放但总时长为零、进度条无法拖动的问题。支持横滑、双击快进或后退、预览和续播。
- 播放器无法提供总时长时，安卓端读取文件首尾的时间戳估算时长。仍无法估算时按百分比跳转。可变码率视频的跳转位置可能有偏差。

## 2.3.0

- 视频拖动按需取帧，照片已看标记、视频进度与完播标记保存在本机。
- 空闲时停止定期轮询硬盘。保留目录监听、插拔检查和手机主动刷新，实际休眠由系统及硬件决定。
- 首页收藏、置顶、最近导入，支持固定密码可选自动连接。新增照片胶片栏、下拉退出、惯性平移、网格缩放和位置记忆。

## 2.2.1

双击平滑放大或复原，双指缩小后回弹，顶部提供复原按钮。底图与高清图块分层显示。安卓逻辑测试不替代真机显示测试。

## 2.2.0

- Windows 监听目录变动，按需更新文件记录，保留手动重扫和离线索引。
- Android 提供文件夹封面、3 GB 本地缩略图缓存、最近浏览和大图可见区域加载。
- 视频支持长按 2 倍速、左侧亮度、右侧音量及兼容版渐进播放。限制和回退行为见使用说明。
- APK 沿用「拾景 2.1」的应用名、包名和签名，版本号 2.2.1。

## 两台电脑同步开发

发布安卓更新时，先把改动推送到 `main`，然后在 [Android APK](https://github.com/zxlik/HomeLens/actions/workflows/android.yml) 点击 **Run workflow**，选择 `main`。完成后从 Artifacts 下载 `HomeLens-Android`，解压得到签名 APK。工作流只构建，不会自动发版。

签名通过 GitHub Actions 的 `HOMELENS_P12_BASE64` 和 `HOMELENS_P12_PASSWORD` 提供。两台电脑无需互传私钥。保留独立的离线备份，禁止把签名文件和密码提交进 Git。更新时保持包名 `cn.homelens.gallery.tstest` 和签名不变，递增 AndroidManifest.xml 的 versionCode。

首次在 PowerShell 中执行

```powershell
git clone https://github.com/zxlik/HomeLens.git
cd HomeLens
.\restore.ps1
```

恢复脚本从固定版本的安装包和 Maven Central 提取三个依赖，校验 SHA-256。可在两台电脑分别运行一次。每次修改前执行 `git pull --ff-only`。修改后先检查 `git status`，只添加本次需要的文件，然后提交并推送。

```powershell
git add Android/MainActivity.java
git diff --cached --stat
git commit -m "更新安卓浏览功能"
git push
```

## 构建

- 电脑端需要 Windows x64 和 .NET 10 SDK。运行 `.\build.cmd win10`，输出在 `publish/win10`。标准版运行 `.\build.cmd`。
- 本地安卓构建需要 Python 3、JDK 17+、Android SDK 35 及 Build Tools 36.0.0，设置 JAVA_HOME 和 ANDROID_SDK_ROOT。使用 `python Android/build.py` 构建「拾景」，脚本会验证签名证书。HOMELENS_KEY 指向正式签名 .p12，默认使用 `Android/.signing/ts-test.p12`，同目录放置同名 .pass。
- 仅更新安卓端时，可运行 `python package.py --win10-zip ".work\HomeLens-2.3.1-Win10-Android.zip"`。脚本核对原发布包的 SHA-256，复用 Windows 2.3.0，生成双端安装包。
- 安卓和 Windows 均构建后，在同一个 PowerShell 窗口执行以下命令进行电脑端自检和打包。

```powershell
$env:TEMP = (New-Item .work -ItemType Directory -Force).FullName
$env:TMP = $env:TEMP
$p = Start-Process .\publish\win10\HomeLens.exe -ArgumentList '--verify' -Wait -PassThru
if ($p.ExitCode -eq 0) { python package.py }
```

## 安卓逻辑测试

```cmd
javac -encoding UTF-8 -d .work/tests Android/ThumbStore.java Android/checks/CacheTest.java Android/AutoNext.java Android/GalleryRows.java Android/PhotoPlan.java Android/PhotoTransform.java Android/VideoFrame.java Android/checks/PhotoPlanTest.java Android/checks/ViewerTest.java Android/checks/GalleryRowsTest.java
java -ea -cp .work/tests cn.homelens.gallery.PhotoPlanTest
java -ea -cp .work/tests cn.homelens.gallery.ViewerTest
java -ea -cp .work/tests cn.homelens.gallery.CacheTest
java -ea -cp .work/tests cn.homelens.gallery.GalleryRowsTest
javac -encoding UTF-8 -d .work/tests Android/TsDuration.java Android/checks/TsDurationTest.java
java -ea -cp .work/tests cn.homelens.gallery.TsDurationTest
```

