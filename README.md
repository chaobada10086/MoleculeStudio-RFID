# MoleculeStudio RFID

[![License MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](LICENSE)

[桌面版 MoleculeStudio](https://github.com/chaobada10086/MoleculeStudio) 的 Android 试剂库存客户端，面向 Android 6.0 RFID 手持机。支持查看和编辑试剂记录、新瓶入库、盘点、查找和报废。应用包名为 `com.lab.rfidinventory`，清单版本为 `3.2.2-MS128`（34），最低 API 21，目标 API 23。

## 连接桌面端

1. 在电脑上打开 MoleculeStudio 的数据库工作区，确认局域网服务已开启。
2. 让手持机和电脑接入同一个可信局域网，在连接页面自动发现电脑，或手动填写电脑地址，例如 `http://192.168.1.20:18680`。
3. 根据桌面端设置输入访问密码。首次使用建议用测试库检查读写和盘点流程，操作正式库存前请备份。

自动发现使用 UDP 18681，数据服务默认使用 HTTP 18680。HTTP 明文传输，访问密码也没有传输层加密。请勿将服务端口映射到公网。

## 在 Windows 上构建

使用 PowerShell 和 JDK 21。将以下工具放在同一个目录中，工具本身不随仓库分发。

| 相对路径 | 来源 |
| --- | --- |
| android-23.jar | Android SDK platforms/android-23/android.jar 的副本 |
| aapt2/aapt2.exe | Android SDK Build Tools |
| ecj.jar | Eclipse Java 编译器（测试使用 3.38.0） |
| r8.jar | 含 D8 的 R8 独立版 |
| apksig.jar | Android APK 签名库 com.android.tools.build:apksig |

在仓库根目录执行以下命令，将路径改为本机目录。

```powershell
.\build.ps1 -ToolsDir C:\AndroidTools -JavaBin C:\Java\jdk-21\bin
```

输出文件为 `dist/MoleculeStudio-RFID-debug.apk`。每次构建都会创建独立调试签名，无法直接覆盖不同签名的旧版本。卸载会清除本地数据，请先备份。请勿提交签名密钥或库存数据。

## RFID 驱动

默认构建可编译和签名，未包含手持机厂商的二进制驱动。读写实体标签需要兼容的 `com.RFID.RFIDReader` 和原生库。持有相应授权时，可将以下文件放在本机仓库中，再给构建命令追加 `-WithVendor`。

```text
vendor/classes2.dex
vendor/jniLibs/armeabi/libUHFRdAPI.so
vendor/jniLibs/mips/libModuleAPI_Android.so
```

此时输出为 `dist/MoleculeStudio-RFID-vendor-debug.apk`。硬件兼容性和读写效果需在对应手持机上验证。

## 许可

项目自有和获准重新许可的源码及文档采用 [MIT + NO CLAUDE（MITNC-1.0）](LICENSE)。独立开发者可按条款使用、修改和商用。第 2 条排除 Anthropic 及其指定关联主体，要求再分发和衍生作品保留这一限制。该许可属于源码可见许可，不符合 [OSI 开源定义第 5 条](https://opensource.org/osd)。

[此前已发布的版本](https://github.com/chaobada10086/MoleculeStudio-RFID/tree/1c548174e3a2c09196f9abd2799dab21c39575bb)仍按 Apache-2.0 授权。未获重新许可的既有贡献保留原授权。第三方构建工具和设备驱动适用各自的许可条款。
