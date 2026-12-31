# 首页

## 状态卡

- **中性卡片与圆形主按钮**：状态卡用 22.dp 圆角与 20.dp 内边距。左侧是状态圆点、22.sp 半粗体状态文字（过渡态显示当前动作文案）和时长 / 当前订阅两列数据，右侧是 88.dp 圆形主按钮（在整卡高度方向垂直居中）：停止态显示 36.dp 播放图标、点击启动（`Home.StartButton`）；运行态显示停止图标、点击停止（`Home.StopButton`）；过渡态换成 34.dp 进度环并禁用点击（运行态与停止中挂 `StopButton`，其余挂 `StartButton`）。按钮用 `squircleBackground` + `squircleClip(50.dp)` + `clickable(role = Button)`，涟漪才和圆形轮廓一致；图标取自 `AppIcons.Play` / `AppIcons.Stop`（固定快照 `MingCutePlayFill` / `MingCuteStopFill`）。圆形主按钮外圈带 10.dp 柔和主色光晕（`drawBehind` 径向渐变，边缘透明度 0.18），不改变按钮尺寸与触摸区域。按压时按钮以弹簧缩放到 0.93；启动 / 停止进入过渡态时图标与进度环通过 `AnimatedContent` 做淡入缩放切换，同时外圈光晕短暂增亮并扩散一圈光晕环，过渡结束即停，不做常驻循环。隧道模式不在首页展示，设置在「系统集成」。首页各卡片内容内边距统一 20.dp（状态卡与路由卡手写 padding，其余卡片设 `insideMargin = PaddingValues(20.dp)`）。
- **时长固定为 `HH:mm:ss`**：20～22.sp 等宽数字（`TextAutoSize` 自动收缩），订阅名为 16.sp、单行省略，与状态标题统一使用 600 字重。标签和底部为 11.sp，文字去掉额外留白。两列按 1.2 / 0.8 权重分配。过渡态保留最后一次运行时长，停止或没有时长时显示 `00:00:00`；满 100 小时显示 `99:99:99`。
- **过渡保持卡片高度**：启动与停止使用底边 3.dp 不定流光，底部 18.dp 信息行放 14.dp / 1.5.dp 圆环，与提示间隔 6.dp。圆环和文案使用当前操作的语义色。进度只表达真实状态，不显示模拟阶段或百分比；停止后不显示端口。
- **底部出口 IP**：非过渡态底部信息行横跨整卡宽度（位于启停按钮下方），左侧显示 20.sp 的国家/地区旗帜（未知地区用 🌐）和 16.sp 出口 IP（未取得或停止时显示 `--`），均用不透明 `onSurface` 颜色避免发灰。IP 占满剩余宽度并按 16→10 sp 自动收缩，完整显示长 IPv6 地址，右侧紧跟当前节点延迟（仅运行中显示；`ProxyViewModel.currentNodeDelay`，未测试显示 `--`、失败显示超时，颜色沿用 `StatusColors.delay`；运行中缺失延迟时首页会触发一次 `testNodeDelay`，失败回退值带 `*` 并用 warning 色）；不再显示混合 / TPROXY 端口。出口信息经混合端口查询不占用常见分流域名的 IP 归属接口，运行中在节点、模式变化或回到首页时刷新；首页不再显示 mihomo 版本。圆点脉冲与流光只在绘制阶段读取动画，按页面生命周期暂停。

## 卡片图标

- 首页卡片内的标题 / 标签统一配 MingCute 线框图标（取自 `AppIcons`），图标与文字垂直居中、间距 6.dp，颜色为 `onSurfaceVariantSummary`，不另加底色。
- 行内标签图标 16.dp：路由卡「当前节点」`AppIcons.Pin`、「模式」`AppIcons.Route`、「实时流量」`AppIcons.TestDelay`；IP 卡 `AppIcons.Global`、系统卡 `AppIcons.Settings`。
- 快捷入口卡标题图标 18.dp：外部资源 `AppIcons.Layers`、连接 `AppIcons.Link`、日志 `AppIcons.File`、DNS `AppIcons.Global`。
- 分区标题「延迟」「工具」沿用 `SmallTitle` 样式，在标题前配 16.dp 图标（`AppIcons.TestDelay` / `AppIcons.Appearance`），颜色 `onBackgroundVariant`，间距 6.dp；外层 `padding(horizontal = 28.dp, vertical = 8.dp)` 保持 `SmallTitle` 默认缩进，标题自身 `insideMargin = PaddingValues(0.dp)`。
- 状态卡沿用状态圆点与「运行时长」`StatusClock` /「当前订阅」`StatusSubscription` 小图标；延迟卡保留各节点状态圆点与刷新图标，不另加卡内图标。

## 路由卡

第二张 22.dp 圆角卡片竖排三行，行间 `HorizontalDivider`（左右 20.dp 内缩），整卡 `Home.RoutingCard`：

- **当前节点**（`Home.CurrentNode`）：整行可点切到代理页（`mainPagerState.animateToPage(1)`），右侧节点名 + `ChevronRight`。节点名取自 `ProxyViewModel.currentNodeName`：`groups` 已按当前模式排好序，第一个 `now` 非空的组就是当前出口；取不到时显示「未选择」。首页不另拉 `/proxies`，状态单一来源于 `ProxyViewModel`。
- **模式**（宿主 `Home.ProxyMode.Menu`）：三段胶囊（规则 / 全局 / 直连 = `Home.ProxyMode.Rule` / `Global` / `Direct`），容器 `squircleBackground(surfaceContainerHigh, 50.dp)` + `squircleClip(50.dp)`，选中段铺 `primary` 并用 `onPrimary` 文字；每段 `selectable(role = Role.RadioButton)` 并包在 `selectableGroup` 里，点同一项不触发重启，回调仍经 `onModeChange` 接 `HomeViewModel.applyProxyRouting`，与代理页共用 `homeUiState.mode`；未知 mode 回退「规则」。
- **实时流量**（`Home.SpeedCard`）：左标签，右侧运行态显示「↓ 下行 ↑ 上行」（14.sp，颜色取 `StatusColors.trafficDownload` / `trafficUpload`），停止态显示 `-- B/s`。运行态整行可点打开 `SpeedDetailSheet`，停止态不可点。`TrafficSparkline` 作为行背景水印铺在行容器底层（`matchParentSize` + 外层 `clipToBounds()`）。

## 启停

启停只有状态卡右侧的圆形主按钮：启动、停止与过渡全部收在这里。首页不再提供热重载或重启按钮，需要重建时先停止再启动。`HomeControlAction` 只含 `Start` / `Stop`，用于状态卡过渡文案与流光着色。

## 卡内水印绘制

速度折线图 [TrafficSparkline](../../../../android/app/src/main/kotlin/com/clashgo/android/ui/screen/home/TrafficSparkline.kt) 放在路由卡的实时流量行背后，颜色与线条参数取自 `HomeShared.kt` 的 `Watermark*` 常量，新增水印同样复用，浓度才一致。首页不展示订阅用量卡，用量信息只在订阅页呈现。miuix `Card` 走 `squircleSurface`（fill + clip），子内容自动裁到圆角，卡内直接铺满绘制即可。

1. `insideMargin = PaddingValues(0.dp)` + 内层 `Box(fillMaxSize)`，文字放进 `Column(padding(20.dp))`，绘制层才能铺满（`BasicCard` 用 `propagateMinConstraints = true`，`fillMaxHeight` 的 Card 会把 min 约束传给 content）。
2. 绘制层用 `Modifier.matchParentSize()`，不参与测量，卡片高度由文字决定。
3. 绘制层自身加 `clipToBounds()`，把滑动中的曲线限制在卡内。

## 1Hz 数据的连续动画

- `TrafficHistory.seq` 单调递增，既是动画 key（能区分「新采样点与上一点等值」），也是动画目标值本身：`Animatable` 追踪 `seq` 这个绝对量，`animateTo(seq)`，下一帧继续以绝对量衔接；进度由 `1 - (seq - scroll.value)` 反推。新点随重组立即进入绘制，而 `LaunchedEffect` 至少晚一帧才启动动画；绝对量方案下动画未启动时进度天然为 0，画面保持连续（相对进度的 `snapTo(0) + animateTo(1)` 会在这一帧来回抖动）。
- 单格时长取 1100ms，略长于 1Hz 推送周期，动画总在跑完前被下一帧接上（稳态落后约 0.1 格），曲线持续滑动。
- 滚动窗口的 x 步长取 `capacity - 2`：窗口填满后，最老的点恰好从 `x=0` 滑到 `x=-step`，左边缘始终有内容。
- 滑入进度与纵轴上限都在 `onDrawBehind` 里读（只重绘不重组）。
- 滚动与纵轴缩放动画放在 `repeatOnLifecycle(STARTED)` 内：主页面保持组合，离屏时动画随生命周期暂停（仅暂停数据收集停不下进行中的动画）。
