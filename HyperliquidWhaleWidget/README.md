# Hyperliquid 大户监控安卓桌面小组件

这是一个按照苹果自带「股市」小组件风格设计的 **Android 桌面小组件**（纯白底色、细字、分隔线、轻量化曲线），用于实时盯 6 个 Hyperliquid 大户地址。

## 已实现功能
1. **盯 6 个固定大户（全中文）**：
   - `HYPE头号` (`0x082e843a431aef031264dc232693dd710aedca88`)
   - `BTC空头` (`0x218a65e21eddeece7a9df38c6bbdd89f692b7da2`)
   - `BTC抄底` (`0x5d2822d7cf7f3aeefa3b92826645b5838b75caca`)
   - `ETH新户` (`0xeeade075ad49c18774e0aee2443633389226ec4d`)
   - `BTC反手` (`0xf17ee7727b73d356efcca6156f96e0be27de1332`)
   - `麻吉` (`0x020ca66c30bec2c4fe3861a94e4db4a498a35872`)
   - 按**离强平百分比从小到大**排序（最危险的排第一），空仓与读取失败排在最后。
2. **苹果「股市」视觉风格**：
   - 白色背景、细灰分隔线、一人一行。
   - 左侧：大户名字 + 24 小时变动标签，下方小字显示多空与仓位大小。
   - 中间：近 7 天盈亏曲线（赚钱绿色 `#34C759`，亏钱红色 `#FF3B30`，跨过 0 轴时绘制浅灰虚线）。
   - 右侧：离强平百分比，下方小字显示浮盈浮亏。
   - **真机与预览分离**：桌面小组件永远只显示真实链上数据，读不到就显示「读不到」；打开 App 内的预览页面时可以切换到「示例预览」查看有仓位时的样式。
3. **24 小时仓位变动与刷新统计**：
   - 标题旁显示读取时间（`HH:mm`）、最近 24 小时自动更新次数、最长刷新间隔。
   - 本地持久化记录每次仓位快照，自动识别并标注 **加仓 / 减仓 / 清仓 / 反手**，保留 24 小时。
4. **24 小时资金流动（含转账过滤）**：
   - 自动抓取 `userNonFundingLedgerUpdates`，标注 **补钱 / 抽钱**（`deposit` / `withdraw`），保留 24 小时并带上金额。
   - 同时计算 **`send`** 和 **`spotTransfer`**：钱出去显示 **转出**，进来显示 **转入**，**自己转给自己（`user == destination`）自动忽略**。
5. **超轻量 `Path` 曲线渲染**：
   - 不使用任何重型 Chart 图表库，直接用原生 `android.graphics.Path` 将单条折线渲染到极小的 `Bitmap`（默认 `180x56 px`），6 条合计内存占用极低，解决大号/超大号桌面小组件内存超限空白的问题。
   - 自适应尺寸：中号显示前 3 行（离强平最近），大号 / 超大号显示全部 6 行。

## 如何用 Android Studio 打开并安装
1. 解压本压缩包，用 **Android Studio** 打开 `HyperliquidWhaleWidget` 文件夹。
2. 等待 Gradle Sync 完成（需要联网下载 AndroidX / WorkManager / Kotlin 依赖）。
3. 连接安卓手机（开启 USB 调试），点击 **Run** 安装到手机。
4. 在手机桌面长按 → 添加小组件 → 找到 **Hyperliquid 大户监控**，拖到桌面即可（支持拉大/拉小切换中号/大号）。
5. 建议在手机系统设置里给本 App 开启「允许后台运行 / 无电池限制」，以便 `WorkManager` 按约每 15 分钟稳定刷新。


## 用 GitHub Actions 云端免费打包 APK（无需电脑装 Android Studio）
工程内已包含 `.github/workflows/build-apk.yml`：
1. 在 GitHub 新建一个仓库（Public 或 Private 都可以）。
2. 把解压后的 `HyperliquidWhaleWidget` **里面的所有文件和文件夹**（包含隐藏文件夹 `.github`）上传到仓库根目录。
   - **注意**：如果是网页直接拖拽上传，请确认 `.github/workflows/build-apk.yml` 也已上传；或者用 Git 命令行推送。
3. 推送后打开仓库的 **Actions** 标签页，等待 **Build Android Debug APK** 跑成绿色对勾（通常 3～5 分钟）。
4. 点进这次运行记录，拉到页面最下方的 **Artifacts**，下载 `app-debug` 压缩包，解压后把里面的 `app-debug.apk` 直接发到手机安装即可。
