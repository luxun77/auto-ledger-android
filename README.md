# 自动记账 · Android

[![Android](https://github.com/luxun77/auto-ledger-android/actions/workflows/android.yml/badge.svg?branch=main)](https://github.com/luxun77/auto-ledger-android/actions/workflows/android.yml)
[反馈记账问题](https://github.com/luxun77/auto-ledger-android/issues/new?template=bug.yml) · [提出功能建议](https://github.com/luxun77/auto-ledger-android/issues/new?template=idea.yml) · [参与开发](CONTRIBUTING.md)

一款本地运行的 Android 记账应用。付款之后，尽量把商户和买到的东西记下来，让你过几天还能看懂每笔开销。基于 [Dyki 的无感记账](https://github.com/DykiSensei/seamless-bookkeeping) 继续开发。

| 你想做什么 | 应用如何处理 |
| --- | --- |
| 看清钱花在哪里 | 从已授权的支付通知、银行消息和订单提示提取商户或商品，匹配时间、金额与方向，避免重复记账。 |
| 减少手写备注 | 结合本机记账习惯补充备注。推测的用途会标注“可能是”，手写内容优先。 |
| 核对旧账 | 选择微信或支付宝导出的 CSV、XLSX 文件，预览匹配结果后再确认。 |
| 分开看零食、奶茶和正餐 | 单独统计零食饮品，也可查看分类支出、收支趋势和预算。 |

## 从源码运行

需要 JDK 21、Android SDK 35 和可用的 Android 7.0 及以上测试设备。可使用 Android Studio 打开根目录，或在设置好 `ANDROID_HOME` 后运行以下命令。

```sh
git clone https://github.com/luxun77/auto-ledger-android.git
cd auto-ledger-android
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

在 Windows 上请使用纯英文路径，例如 `D:\Projects\auto-ledger-android`。路径含中文时，Android 构建工具可能拒绝启动或找不到测试类。把 `./gradlew` 换成 `gradlew.bat`。调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。默认支持 ARM64 和 ARMv7，x86_64 模拟器可加 `-PemuAbi=x86_64`。调试版与正式版使用不同签名，请在独立测试设备或模拟器上运行，避免卸载已有账本。

## 授权与隐私

手动记账无需开启自动识别。可按需授予通知使用权、银行短信读取和接收权限。可选的无障碍服务会在支持的支付页面读取界面信息，部分场景使用本机截图和离线 OCR。系统限制、通知隐藏、相同金额的多笔付款都可能影响识别，请核对重要记录。

账本保存在本机。**请勿把真实账单、原始通知、短信、诊断日志、带有个人信息的截图贴到公开 Issue。** 例如可以用“向示例面馆付款 12.34 元”和“几秒后收到一条扣款提醒”描述重复记账。

## 欢迎告诉我们

- 哪些手机或系统版本会频繁中断自动记账？
- 哪种付款场景最容易漏掉商户或把金额记重？
- 如果只能改一个操作，你最想让哪一步更快？

[填写反馈](https://github.com/luxun77/auto-ledger-android/issues/new/choose) · [浏览已有讨论](https://github.com/luxun77/auto-ledger-android/issues)

代码沿用 [MIT 许可](LICENSE)，保留原作者 Dyki 的版权声明。[第三方组件与许可](THIRD_PARTY.md)
