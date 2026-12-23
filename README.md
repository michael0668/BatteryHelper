# 电池助手 (BatteryHelper)

记录充放电曲线与电池使用统计的 Android App，界面参考 AccuBattery。

## 功能

- **充电 / 放电**：实时显示电量圆环、功率、电压、电流（mA）、温度、电量；支持充电中 / 已插电未充电 / 放电中三态，展示屏幕开/关耗电、放电速度、预计可用时间、充电完成耗时、充电速度与充满耗时
- **应用耗电**：按应用分别展示前台 / 后台时长与耗电量，支持应用耗电与放电速度双 Tab；前台时长来自系统使用事件，后台时长与耗电来自系统 BatteryStats，息屏待机耗电会扣除已分摊的后台应用耗电
- **曲线图**：功率、电压、电流、温度、电量 5 个指标独立曲线，支持充电 / 放电切换、指标筛选、左右滑动显示节点数值、真实时间横轴
- **历史**：充放电会话列表（时间跨度、电量变化、充放电 mAh），点击查看详情统计、电池使用情况与曲线
- **WebDAV 云备份**：支持配置名称、服务器 URL、用户名、密码与存储路径，可将完整历史记录压缩备份到坚果云等 WebDAV 服务，并从云端去重合并恢复；支持仅手动、每次会话结束或按小时/天/周自动备份
- **电池健康**：电池健康度、估计容量、循环次数、双芯电池支持；无 root 时自动回退到系统 BatteryManager
- **锁屏显示**：支持息屏时或充电时显示时间、日期、充放电状态、电量、功率、电流、电压、温度、健康度、估计容量、本次充放电量；支持自适应亮度、延时变暗、防烧屏像素位移与双击退出
- **通知栏**：前台服务常驻通知实时显示电量、功率、电流、温度，点击可进入 App
- **采样设置**：亮屏 / 息屏采样间隔可分别配置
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
| root（su） | 读取 `/sys/class/power_supply/battery/` 获取电流、电压、温度等硬件数据；无 root 时自动回退到系统 BatteryManager |
| root（su） | 执行 `dumpsys batterystats --charged` 获取应用后台时长与耗电估算（后台应用耗电） |
| PACKAGE_USAGE_STATS | 读取前台应用使用事件，统计应用前台时长，需在系统设置中授权 |
| QUERY_ALL_PACKAGES | 获取应用名称（Android 11+ 包可见性） |
| SYSTEM_ALERT_WINDOW | 锁屏显示悬浮界面（需在系统设置中授权） |
| INTERNET | 连接 WebDAV 服务备份与恢复历史记录 |
| FOREGROUND_SERVICE / POST_NOTIFICATIONS | 前台采集服务与常驻通知 |

## 数据来源

通过 root 读取电池 sysfs 节点（亮屏默认 1 秒、息屏默认 5 秒采样，可配置）：
- `current_now`（mA，已适配 OPPO 平台单位）
- `voltage_now`（µV）
- `temp`（0.1℃，兼容 0.001℃ 平台）
- `capacity`（%）
- `status`（Charging / Full / Discharging）
- `charge_full`（µAh，电池容量）
- `charge_full_design`（µAh，设计容量）
- `cycle_count`（循环次数，部分机型支持）
- `usb / wireless / ac online`（充电器连接状态）

应用耗电数据来源：
- 前台时长：系统 `UsageStatsManager` 的 `MOVE_TO_FOREGROUND / MOVE_TO_BACKGROUND` 事件
- 前台耗电：按实际放电电流采样归因到前台应用
- 后台时长与耗电：系统 `BatteryStats` 按 UID 估算的 `bg / fgs` 状态增量；旧版系统无状态拆分时回退到总耗电扣除前台归因后按息屏占比分摊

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

## 发布说明

见 [RELEASE_NOTES.md](RELEASE_NOTES.md)。

## 项目结构

```
app/src/main/java/com/michael/chargecurve/
├── battery/      # root 读取电池 sysfs 与 BatteryStats 解析
├── data/         # Room 实体、DAO 与设置
├── service/      # 前台采集服务、统计与自动备份检查
├── sync/         # WebDAV 客户端、历史备份与管理
└── ui/           # 页面（充电/放电/曲线图/历史/电池健康/锁屏/设置）
```
