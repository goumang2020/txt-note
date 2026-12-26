# 网页剪藏：txtNote Web Clipper

## 使用方式

第一版是 Chrome / Edge / Brave 等 Chromium 桌面浏览器的 Manifest V3 扩展，流程是：

1. 安装扩展后，将 txtNote 图标固定到浏览器工具栏。
2. 打开要保存的网页，等正文加载完成，点击 **txtNote** 图标一次。
3. 扩展将当前页面正文转成 UTF-8 Markdown，通过浏览器下载为 `文章标题.md`；同名文件自动添加后缀，不会覆盖。
4. 在 txtNote 中导入该 `.md` 文件。剪藏文档可编辑、建立笔记间的引用，也可独立保存在本地。

一次点击完成**网页提取、转换和下载**，当前没有通过原生消息桥直接把文档写入 txtNote 数据库，导入是单独一步。浏览器若配置了每次询问下载位置，仍可能弹出保存对话框。

### 从代码安装

在仓库根目录执行：

```sh
cd browser-extension
npm ci
npm run build
```

打开 Chrome 的扩展管理页 `chrome://extensions`（Edge 为 `edge://extensions`），启用开发者模式，选择“加载已解压的扩展程序”，指向生成的 `browser-extension/dist`。扩展未上架商店。

- 图标显示 `...`：正在转换。
- 图标显示 `OK`：下载已经发起，请在浏览器下载记录中查看。
- 图标显示 `!`：剪藏失败，将鼠标移到图标上查看原因；不会生成空文件。

## 开源实现调研

| 项目 | 许可证 | 能力及取舍 |
| --- | --- | --- |
| [MarkDownload](https://github.com/deathau/markdownload) | Apache-2.0 | 成熟的浏览器剪藏参考：Reader View 抽取 + HTML 转 Markdown + 文件下载。txtNote 复用这一组合思路，不直接 fork 整个扩展。 |
| [Mozilla Readability](https://github.com/mozilla/readability) | Apache-2.0 | Firefox Reader View 的独立正文抽取库；接收页面 DOM，剔除广告、导航等噪声。已接入 0.6.0。 |
| [Turndown](https://github.com/mixmark-io/turndown) | MIT | 浏览器端 HTML → Markdown，支持自定义规则；配合 [turndown-plugin-gfm](https://github.com/mixmark-io/turndown-plugin-gfm)（MIT）生成表格等语法。已接入 7.2.5 / 1.0.2。 |
| [Obsidian Web Clipper](https://github.com/obsidianmd/obsidian-clipper) | MIT（其品牌资产不包含在许可内） | 使用 Defuddle 抽取正文并支持丰富的模板、网页标注和保存交互，适合作为以后扩展的产品参考。 |
| [Defuddle](https://github.com/kepano/defuddle) | MIT | 抽取正文和页面元数据，也支持 Markdown 输出；可在真实网页集上与 Readability 对比，特别是技术文档、脚注、数学公式。当前不引入第二套提取器。 |
| [Microsoft MarkItDown](https://github.com/microsoft/markitdown) | MIT | Python 多格式转 Markdown（包括 HTML、PDF、Office）。适合未来文件转换能力，不适合直接在移动端原生笔记或浏览器扩展里嵌入。 |

## 当前实现

```text
用户明确点击浏览器工具栏
      ↓
activeTab + scripting（仅当前标签页的隔离执行环境）
      ↓
复制 DOM → Readability → 清理链接/内容 → Turndown + GFM
      ↓
标题、网页来源、剪藏时间、Markdown 正文
      ↓
下载 UTF-8 .md → txtNote 导入
```

运行时代码和依赖一起打包到 `dist`，包含各依赖原始 LICENSE 文件；没有 CDN 脚本、没有云服务、没有 AI 调用，也不申请全站读取权限。参考 [Chrome activeTab](https://developer.chrome.com/docs/extensions/develop/concepts/activeTab) 和 [downloads API](https://developer.chrome.com/docs/extensions/reference/api/downloads)。

保留标题层级、段落、链接、代码块、列表、常见 GFM 格式与图像的绝对 HTTP(S) URL；无表头的简单表格会加上列序号，复杂跨行/跨列表格可能简化。清除表单、可执行内容、危险协议等，原网页 DOM 不会被修改。Markdown 是外部内容，导入后仍应按不可信文档处理。

边界：

- 剪藏的是**当前已加载的页面正文**，不是网站镜像，不会递归爬取所有子页面，也不会破解付费墙、读取密码框或加载跨域 iframe。
- 图像只保存 HTTP(S) 链接，不下载二进制图片；正文离线可读，但断网后远程图片可能不可用。链接和来源 URL（包括其查询参数）保存在本地文件中，分享前注意检查。
- 受保护的浏览器页面、部分复杂动态网站或纯图片页面可能无法剪藏，超出 40,000 个元素或 2 MiB Markdown 的页面也会拒绝转换。
- Firefox、Safari、移动端分享菜单及浏览器到 txtNote 的直接原生桥暂未接入。

## 验证

```sh
cd browser-extension
npm ci
npm test
```

测试执行真实上游 Readability/Turndown 浏览器脚本（JSDOM），覆盖中文标题/正文、链接、代码、表格、隐藏与危险内容、空页面、文件名和 UTF-8 下载；工具栏入口通过模拟 Chrome 扩展 API 串联实际转换与下载参数。

真实浏览器工具栏点击仍需手动验收。本次环境自带的 Chromium 可执行文件缺失；另获取了 Chrome for Testing 159.0.8154.112，但启动时因执行环境禁止创建所需 socket 而退出。不能把模拟 API 测试当作实际扩展运行。建议本机使用上述加载方法，打开一篇普通技术文章，确认：

- 单击扩展图标，下载了一份非空 `.md`，同名文件没有覆盖；
- 文件有原页面标题、URL、日期，并且主要标题、正文、代码块与表格仍正确；
- txtNote 导入后显示为 Markdown，正文和中文可完整编辑，建立笔记引用后仍能进行导航；
- 受限制网页不生成空文件，并显示失败状态。
