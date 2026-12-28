# 来源与第三方组件

本项目基于 [DykiSensei/seamless-bookkeeping](https://github.com/DykiSensei/seamless-bookkeeping) 修改，保留原始 [MIT 许可](LICENSE)。本版本扩展了本地识别、备注、导入核对、分类和界面，并使用虚构样例进行自动测试。

| 随源码提供的文件 | 来源与说明 |
| --- | --- |
| `app/libs/tesseract4android-4.7.0.aar` | [Tesseract4Android](https://github.com/adaptech-cz/Tesseract4Android)，Copyright 2019 Adaptech s.r.o., Robert Pösel。包含 [Tesseract](https://github.com/tesseract-ocr/tesseract) 与 [Leptonica](licenses/Leptonica.txt) 等原生依赖。 |
| `app/src/main/assets/tessdata/chi_sim.traineddata` | [tessdata_fast 中文简体识别模型](https://github.com/tesseract-ocr/tessdata_fast)，Git 对象 `388bac276d033d06e5ed5ba7a7ad14ae58f97dab`。 |
| `gradle/wrapper` 与启动脚本 | [Gradle 8.9](https://github.com/gradle/gradle/tree/v8.9.0)，参阅 [Gradle NOTICE](licenses/Gradle-NOTICE.txt)。 |

Gradle、Tesseract4Android、Tesseract 和上述识别模型的许可文本见 [Apache License 2.0](licenses/Apache-2.0.txt)。其他库沿用各自许可。Gradle 依赖列表见 [版本目录](gradle/libs.versions.toml) 与 [应用配置](app/build.gradle.kts)。
