# 电池助手 (BatteryHelper)

记录充放电曲线与电池使用统计的 Android App，界面参考 AccuBattery。

## 功能

- **充电 / 放电**：实时显示电量圆环、功率、电压、电流（mA）、温度、电量，以及 AccuBattery 风格的充电/放电统计（屏幕开/关耗电、放电速度、预计可用时间、充电完成统计、充电速度、应用耗电估算）
- **曲线图**：功率、电压、电流、温度、电量 5 个指标独立曲线，支持充电/放电切换、指标筛选（统一配置）、左右滑动显示节点数值、真实时间横轴
- **历史**：充放电会话列表（时间跨度、电量变化、充放电 mAh），点击查看详情统计与曲线
- **通知栏**：前台服务常驻通知实时显示电量、功率、电流、温度，点击可进入 App
- **深色主题**、自适应图标

## 截图

> 待补充

## 技术栈

- Kotlin / Android SDK（minSdk 26，targetSdk 34，compileSdk 34）
- Room（本地数据库）
- MPAndroidChart（图表）
- GitHub Actions（自动构建 Release APK）

## 权限说明

| 权限 | 用途 |
|------|------|
| root（su） | 读取 `/sys/class/power_supply/battery/` 获取电流、电压、温度等硬件数据 |
| PACKAGE_USAGE_STATS | 读取前台应用使用时长，用于应用耗电估算（需在系统设置中授权） |
| QUERY_ALL_PACKAGES | 获取应用名称（Android 11+ 包可见性） |
| FOREGROUND_SERVICE / POST_NOTIFICATIONS | 前台采集服务与常驻通知 |

## 数据来源

通过 root 读取电池 sysfs 节点（1 秒采样）：
- `current_now`（mA，已适配 OPPO 平台单位）
- `voltage_now`（µV）
- `temp`（0.1℃）
- `capacity`（%）
- `status`（Charging / Discharging）
- `charge_full`（µAh，电池容量）

## 构建

### 本地构建

```bash
./gradlew assembleDebug      # Debug APK
./gradlew assembleRelease    # Release APK（需配置签名）
```

Release 签名配置写在 `local.properties`（不入库）：

```properties
sdk.dir=/path/to/Android/Sdk
RELEASE_STORE_FILE=/path/to/release.jks
RELEASE_STORE_PASSWORD=***
RELEASE_KEY_ALIAS=***
RELEASE_KEY_PASSWORD=***
```

### GitHub Actions

push 到 `main` 分支或手动触发 `Build Release APK` workflow，自动构建 release APK 并发布到 [Releases](https://github.com/michael0668/BatteryHelper/releases)。签名信息通过仓库 Secrets 配置（`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`）。

## 下载

前往 [Releases](https://github.com/michael0668/BatteryHelper/releases) 下载最新 `app-release.apk`。

## 项目结构

```
app/src/main/java/com/michael/chargecurve/
├── battery/      # root 读取电池 sysfs
├── data/         # Room 实体与 DAO
├── service/      # 前台采集服务
└── ui/           # 页面（充电/放电/曲线图/历史）
```
