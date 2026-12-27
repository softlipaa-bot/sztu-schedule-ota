# SZTU 教务 · 深技大课表

适用于深圳技术大学学生的 Android 教务客户端。当前版本 **2.4.7**，版本代码 84，支持 Android 8.0 及以上。

[下载 2.4.7 APK](https://github.com/softlipaa-bot/sztu-schedule-ota/releases/download/v2.4.7/sztu-schedule-latest.apk) · [版本说明与校验文件](https://github.com/softlipaa-bot/sztu-schedule-ota/releases/tag/v2.4.7) · [历史版本](https://github.com/softlipaa-bot/sztu-schedule-ota/releases)

## 使用

- **今日**展示当天课表、最近出勤和下一节课。无课时显示下一次已确认的课程。点首页图标即可查成绩和考试安排。
- **课表**支持左右滑动换周，也可以在表格下方直接选择教学周。点课程查看时间、教师和地点。
- **出勤**使用教学辅助系统，支持按学期、时间范围和出勤状态查看记录。
- **设置**提供登录与同步、浅色和深色外观、背景图、教学楼地图、校历起点和版本更新。

### 成绩和考试安排

首次查询需要联网。请在学校统一身份认证页面完成登录。成绩支持按学期和课程筛选、查看汇总与隐藏分数。考试按时间排列，可点开查看考场、座位等已公布信息。

成绩和考试按学期加密保存在本机。再次打开优先读取已保存的结果，不会定时或后台更新。需要新数据时，点查询页右上角的刷新按钮。网络异常时保留上次结果。**考试安排可能调整，考前请主动刷新并以学校通知为准。**

在「设置 → 登录与同步」中可清除成绩和考试缓存。重新进行交互式教务认证后会清理旧查询记录。若设备无法使用安全存储，查询结果仅在当前应用进程内保留。

### 从旧版升级

本次为非强制更新。已安装本仓库发布的旧版时，可直接覆盖安装。2.4.7 已移除对分易及相关监听服务，升级时会清理该模块的独立偏好和通知。课表、教学辅助出勤和桌面小组件仍可使用。

## 构建

准备 JDK 17 或更高版本、Android SDK 36、Node.js 和 npm。通过本机 `local.properties` 或 `ANDROID_HOME` 指定 Android SDK。以下命令适用于 Windows，在仓库根目录执行。

```bat
cd web
npm ci
npm run build
cd ..
gradlew.bat assembleDebug
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。本地构建使用本机签名，签名不一致时无法覆盖安装 GitHub 发布版。

## 测试

Kotlin 单元测试在 Windows 上使用 `tools\run-kotlin-tests.bat`。前端与教务查询回归使用 Python、Playwright 和 Chrome，测试以本地模拟数据运行。

```bat
set APK=app\build\outputs\apk\debug\app-debug.apk
python -X utf8 tools\test-web-startup.py --apk %APK%
python -X utf8 tools\test-web-ui.py --apk %APK%
python -X utf8 tools\test-academic.py --apk %APK%
python -X utf8 tools\test-query-cache.py --apk %APK%
python -X utf8 tools\test-detail-motion.py --apk %APK%
```

## 许可证

原创项目代码采用 [MIT License](LICENSE)。第三方代码、依赖及素材的原有权利和许可证继续适用。旧版本涉及的第三方实现保留[来源声明](third_party/duifene_auto_sign.NOTICE)。
