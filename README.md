# Pixel 工具箱

给已 Root 的 Pixel 手机用的小工具，界面采用 Material 3 Expressive。

- **SIM 配置**：为所选 SIM 写入 5G SA / NSA、VoLTE、VoNR 配置，调整 LTE 图标。需要 Root。配置写入系统文件，写入一次就能一直用，重启不会失效，不用像 Shizuku + IMS 类工具那样重新设置。只有更新系统或恢复出厂设置后，才需要重新写入。临时 Root 也可以用。
- **底部沉浸**：让应用内容延伸到小白条下方，或用相邻颜色填充底部黑边。需要 LSPosed，作用域只选“系统框架”。
- **应用双开**：用系统自带的克隆空间创建副本。账号和聊天记录分开，照片和视频与主空间共用。需要 Root。

<img src="docs/images/使用教程-2.png" width="360" alt="首页和功能介绍"> <img src="docs/images/使用教程-1.png" width="360" alt="三种方案对比">

## 下载与使用

在 [Releases](../../releases/latest) 下载 APK。使用方法见[使用说明](docs/使用说明.md)或[图片版](docs/images/使用教程-长图.png)。

SIM 配置和应用双开需要 Android 12 或更高版本，底部沉浸需要 Android 15 或更高版本。目前只在 Pixel 10 Pro（Android 17）上测试过。

## 权限

- **Root**：点“去授权”后才会使用。
- **查看已安装应用**：用来列出可克隆的应用和例外名单。
- **电话**：用来读取当前 SIM 的网络状态。
- 没有联网权限，也没有后台服务。查看更新时由浏览器打开 GitHub。

## 注意

SIM 配置会修改系统的运营商配置，删除副本会清除其中的数据。使用前请备份重要内容，风险自负。

## 构建

需要 JDK 21 和 Android SDK 36。

```
gradle assembleRelease -Prepo=https://github.com/DongJinle/Pixel-Toolbox -Pkeystore=签名文件 -PkeystorePassword=密码 -PkeyAlias=别名
```

不提供签名参数时，使用本机的调试签名。`libs/xposed-api-82.jar` 只在编译时使用。
