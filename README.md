# PadReaderPro

为小米平板（Xiaomi Pad 6S Pro）设计的 PDF 阅读器，界面与交互按 Apple Human Interface Guidelines 和 Apple Books 的方式重新设计，Kotlin + Jetpack Compose 编写。

A PDF reader for Xiaomi tablets, redesigned following Apple's Human Interface Guidelines and Apple Books, built with Kotlin and Jetpack Compose.

## 功能 Features

- **原版排版**：保持 PDF 原样，11 种背景主题（白、纸黄、护眼、奶油、雾蓝、樱粉、薄荷、薰衣草、深灰、夜晚、深棕）直接换纸色与文字颜色
- **可编辑重排**：整书文字提取（PDFBox）+ 中文 OCR（ML Kit）兜底，智能排版修正英文空格、中文段落、标点与跨页断段
- **全书自动分页**：重排文字按字号、边距、行距重新分页，一屏一页，不在页内滚动；横屏双页对开
- **中英对照**：双语书按句配对，一句英文一句中文交替排版
- **字体**：MiSans（编译时从小米官方下载嵌入）、Apple Sans 风格（Inter 西文 + 系统中文）、系统黑体、衬线、等宽，以及导入自定义字体文件；五档字重、字号、行距、段距、页边距、两端对齐、文字颜色、亮度均可调
- **目录 / 书签 / 书内搜索**，阅读进度、收藏、书架搜索与排序、智能封面（自动选取 PDF 首页）
- 仿真翻页 / 平滑滑动 / 无动画三种翻页，手写笔按键翻页

## 构建 Build

需要 JDK 17 与 Gradle 8.9。MiSans 字体文件不随仓库分发（小米授权允许嵌入软件，但不允许再分发字体文件本身），构建前请从小米官方下载 MiSans 并把五个字重放到指定位置，GitHub Actions 工作流会自动完成这一步：

```bash
curl -L -o /tmp/MiSans.zip https://hyperos.mi.com/font-download/MiSans.zip
cd feature/reader/src/main/res/font
for w in Light Regular Medium Semibold Bold; do
  unzip -o -j /tmp/MiSans.zip "MiSans/ttf/MiSans-$w.ttf"
  mv "MiSans-$w.ttf" "misans_$(echo $w | tr '[:upper:]' '[:lower:]').ttf"
done
cd -
gradle :app:assembleDebug
```

## 字体与授权 Fonts & License

- 代码采用 MIT 许可证，见 [LICENSE](LICENSE)
- Inter 字体遵循 SIL Open Font License 1.1，见 [licenses/Inter-LICENSE.txt](licenses/Inter-LICENSE.txt)
- MiSans 字体由小米提供，构建时从官方下载并嵌入，仓库不包含其字体文件
- Apple 的 SF Pro / 苹方因授权限制不内置，可在应用内通过「导入字体文件」使用自己的字体
