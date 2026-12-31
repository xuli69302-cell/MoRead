<p align="center">
  <img src="docs/images/icon.png" width="112" alt="MoRead 图标" />
</p>

<h1 align="center">本地阅读 · MoRead 纯本地分支</h1>

<p align="center">
  <a href="https://github.com/xuli69302-cell/MoRead/actions"><img src="https://img.shields.io/badge/build-GitHub%20Actions-0a0a0a" alt="CI Build" /></a>
  <a href="https://github.com/xuli69302-cell/MoRead/releases/latest"><img src="https://img.shields.io/github/v/release/xuli69302-cell/MoRead?label=%E4%B8%8B%E8%BD%BD&color=0a0a0a" alt="Latest release" /></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-0a0a0a" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/License-GPL--3.0-0a0a0a" alt="License GPL-3.0" />
</p>

## 项目来源（请先阅读）

本仓库是 **墨知 MoRead** 的 **Fork / 二次修改分支**，**项目原创者及上游维护者为 [ovo066](https://github.com/ovo066)**：

- **上游原项目仓库**：[https://github.com/ovo066/MoRead](https://github.com/ovo066/MoRead)
- **本仓库地址**：[https://github.com/xuli69302-cell/MoRead](https://github.com/xuli69302-cell/MoRead)（GitHub Fork，上游原版代码与版权归 ovo066 及上游各贡献者所有）
- **上游原版说明文档**：[上游 README.md](https://github.com/ovo066/MoRead/blob/main/README.md) · [上游简体中文说明](https://github.com/ovo066/MoRead/blob/main/README.zh-CN.md)

原版 MoRead 是一款“本地优先、可选接入 AI 伴读（BYOK）”的 Android 阅读器。本仓库在保留上游本地阅读核心能力的基础上，**删掉了伴读 AI 与「智能服务」相关功能**，做成一个不依赖云端大模型的纯本地阅读器。

修改过程使用了 AI 辅助完成。本分支遵循与上游一致的 **GPL-3.0** 开源许可证（见仓库内 [LICENSE](LICENSE) 与 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)），源码公开可自由查看与修改。

## 本分支与上游的区别

| 项目 | 上游原版 ovo066/MoRead | 本仓库（本地阅读分支） |
| --- | --- | --- |
| 应用名称 | 墨知 / MoRead | **本地阅读** |
| 包名（applicationId） | `com.mozhi.reader` | `com.mozhi.reader.local`（与上游不同，**可与原版同时安装、互不覆盖**） |
| 伴读 AI（角色对话、段落陪读讨论等） | 有 | **已移除** |
| 设置中的「智能服务」入口 | 有 | **已移除**（仅保留阅读、数据、应用三类本地设置） |
| 其他 AI 界面（主动批注设置、GenUI 卡片、模型/AI 伴读测试等） | 有 | **已清理移除**（累计删减约 4.8 万行代码与对应测试） |
| 书架封面交互 | 点击进入详情/原逻辑 | **单击封面直接进阅读；长按封面进书籍详情；长按书名/作者保留快捷操作菜单**；拖拽排序与多选保持不变 |
| 安装包获取 | 上游 Releases | 通过本仓库 [GitHub Actions](https://github.com/xuli69302-cell/MoRead/actions) 自动构建并上传签名 APK |

> 当前 `main` 分支已包含上述全部去 AI 化修改与书架手势调整，README 与代码保持一致。

## 保留的主要功能（纯本地阅读）

- **多格式书籍导入**：TXT、EPUB、Markdown、HTML 以及无 DRM 的 MOBI / AZW3（导入时本地转换为 EPUB，全程不联网）；自动编码识别、基于 Legado 规则集的正则章节切分、自定义章节规则与导入预览、重复书籍检测。
- **原生阅读排版与翻页**：经典/现代卷页、覆盖、滑动等翻页动画；EPUB CSS、表格、浮动与图片排版，竖排与竖排标点支持；字号、行距、页边距、字体库、浅色/深色主题与三色阅读配色自定义；无封面书籍自动生成文字封面；简繁转换并保持阅读进度。
- **书签、划线与笔记回顾**：文本选择手柄、多种划线样式、段落批注、书签、书内搜索；分页模式下拉快速加书签；「划线与笔记回顾」支持按书筛选、卡片浏览、管理与导出摘录。
- **本地词典与语言学习**：离线 MDX / MDD 词典（含配套 CSS、字体和图片），点选查词、生词收藏与学习语言设置。
- **听书朗读与统计**：听书朗读（含系统 TTS 语音引擎），逐句高亮、自动翻页/切章与通知栏播放控制；阅读时长与热力图统计。
- **书架整理与大屏适配**：分组、合集、置顶、阅读状态筛选、拖拽排序与长按合并/换位、多选批量操作；自适应手机/平板网格、双页并排与设置侧栏。
- **数据与隐私**：无账号、无广告、无使用行为追踪；本地书籍在无网络环境下完整可用；支持本地数据备份与存储管理。仅在用户主动配置并使用可选的外部朗读/接口功能时才会发起对应网络请求。

## 界面示意

以下书架与阅读界面截图沿用自上游仓库（界面布局基本一致；截图中如含上游原版文案，以实际「本地阅读」界面为准，伴读入口已移除）：

<table>
  <tr>
    <td align="center" width="50%"><img src="docs/images/screenshot-bookshelf.png" width="360" alt="书架" /><br /><b>书架</b> · 继续阅读、网格与布局整理</td>
    <td align="center" width="50%"><img src="docs/images/screenshot-reader.png" width="360" alt="阅读器" /><br /><b>阅读器</b> · 排版与划线批注</td>
  </tr>
</table>

## 下载安装与自行编译

### 直接安装

**方式一（推荐）**：直接前往 [Releases 下载页](https://github.com/xuli69302-cell/MoRead/releases/latest)，下载 `MoRead-Local-1.6.0-universal.apk`（安卓通用包，包含 arm64 / arm / x86 / x86_64 全部架构，约 24.4 MB）。

**方式二（最新 CI 构建）**：打开本仓库的 [Actions 页面](https://github.com/xuli69302-cell/MoRead/actions)，进入最新一次构建成功的 **Android CI** 记录，在底部 Artifacts 下载 `local-reader-release-apk`。

安装到 Android 8.0（API 26）及以上设备即可。包名为 `com.mozhi.reader.local`，不会覆盖已安装的上游原版 MoRead；签名说明详见 [Releases 页面](https://github.com/xuli69302-cell/MoRead/releases/tag/1.6.0-local)。

### 本地编译

```bash
# 环境要求：JDK 21、Android SDK 37
./gradlew assembleRelease
```

产物位于 `app/build/outputs/apk/release/`。运行单元测试：

```bash
./gradlew testDebugUnitTest
```

## 开源许可与致谢

- 本仓库作为上游的衍生作品，继续采用 **GNU General Public License v3.0（GPL-3.0）** 授权，详见 [LICENSE](LICENSE)。
- 特别致谢上游原作者 **[ovo066](https://github.com/ovo066)** 以及 MoRead 的所有贡献者；没有上游项目就没有本分支。
- 第三方组件及其许可声明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 与 `licenses/` 目录。
