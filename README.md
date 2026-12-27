# Pixel 工具箱

现在临时 Root 确实给安卓带来了很大的可玩性。我根据客户的需求和自己平时用得最多的三个功能，做了一个简单的 App：

**1. 给手机卡写入 VoLTE 和 Vo5G**

这和“Shizuku + IMS”的方式不同，后者一重启，VoLTE 或 5G 就会失效。

这里是通过 Root 直接写入配置文件，可以一次写入多张 SIM 卡。只要不恢复出厂设置、不更新系统，配置就一直有效，重启也不受影响。

**2. 小白条沉浸**

Pixel 官方的小白条沉浸做得很差，这里提供两种方案：

- 动态取色，填充底部颜色
- 降低导航栏高度，让内容延伸到底部

**3. 应用双开，照片和文件互通**

和在私密空间、工作空间里单独开相比，这里的双开最大的优势是数据互通：同一张照片、同一个文件，两个 App 都能读取。

| 功能 | 需要 |
|---|---|
| SIM 配置 | Root，临时 Root 也可以 |
| 小白条沉浸 | LSPosed，作用域只选“系统框架” |
| 应用双开 | Root |

界面采用 Material 3 Expressive。

<img src="docs/images/使用教程-2.png" width="360" alt="首页和功能介绍"> <img src="docs/images/使用教程-1.png" width="360" alt="三种方案对比">

## 下载与使用

在 [Releases](../../releases/latest) 下载 APK。使用方法见[使用说明](docs/使用说明.md)或[图片版](docs/images/使用教程-长图.png)。

SIM 配置和应用双开需要 Android 12 或更高版本，底部沉浸需要 Android 15 或更高版本。目前只在 Pixel 10 Pro（Android 17）上测试过。

## 权限

- **Root**：点“去授权”后才会使用。
- **查看已安装应用**：用来列出可克隆的应用和例外名单。
- **电话**：用来读取当前 SIM 的网络状态。
- 联网只用来向 GitHub 查询有没有新版本，不上传任何信息，也没有后台服务。下载由浏览器打开 GitHub 完成。

## 注意

SIM 配置会修改系统的运营商配置，删除副本会清除其中的数据。使用前请备份重要内容，风险自负。

## 构建

需要 JDK 21 和 Android SDK 36。

```
gradle assembleRelease -Prepo=https://github.com/DongJinle/Pixel-Toolbox -Pkeystore=签名文件 -PkeystorePassword=密码 -PkeyAlias=别名
```

不提供签名参数时，使用本机的调试签名。`libs/xposed-api-82.jar` 只在编译时使用。
