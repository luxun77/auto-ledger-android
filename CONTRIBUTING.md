# 一起改进自动记账

想反馈漏记、重复记账、备注不准确或想要的新功能？请先查找已有 [Issues](https://github.com/luxun77/auto-ledger-android/issues)，再选择对应的[中文表单](https://github.com/luxun77/auto-ledger-android/issues/new/choose)。

**只提供虚构样例。** 例如用“向示例面馆付款 12.34 元”和“几秒后收到银行通知”说明先后顺序。不要提供真实时间、商户、手机号、截图、病历、账号、交易编号或原始诊断日志。发现可能导致信息泄露的问题请用仓库 Security 页面中的私密漏洞报告渠道。

## 提交代码

1. 从最新的 `main` 创建单项改动分支。一次 PR 解决一个问题。
2. 为解析、金额、账单匹配和去重规则补充合成测试。不要降低测试标准或提交本地配置。
3. 运行 `./gradlew :app:testDebugUnitTest :app:assembleDebug`，Windows 下使用 `gradlew.bat`。
4. 在 PR 里写明影响范围和验证结果。检查通过后还需代码审查。提交变化后会重新检查，存在疑问时先保留分支。

请勿将通知、短信、账单或无障碍识别结果发送给第三方。变更权限、数据库、网络访问或构建流程时需单独说明。
