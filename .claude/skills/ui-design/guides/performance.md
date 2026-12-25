# 状态形状与帧率

## Flow 与状态形状

- 屏幕一律用 `collectAsStateWithLifecycle()`，进入后台即停止收集（`collectAsState` 在后台仍驱动重组）。
- UiState `data class` 标 `@Immutable`；大集合字段用 `ImmutableList` / `ImmutableMap` / `PersistentSet`，且从生产端（Repository / Provider）起就是这个类型。作为 composable 参数的集合全程保持不可变类型，composable 才可 skip。

## 帧率级读取

- 滚动折叠比例、动画进度这类每帧变化的值，以 `State<T>` 或 `() -> T` 透传，由消费方在 **layout / draw 阶段**读：布局用自定义 `layout{}` modifier（`SearchBar.topInset` 是现成范式），绘制用 `graphicsLayer{}` / `onDrawBehind{}`。`derivedStateOf` + `by` 解包、`Modifier.padding(value)`、`Modifier.rotate/scale/alpha` 都属于组合期读，会让整个 restart scope 每帧失效；后几种合并进已有的 `graphicsLayer{}` 即可。夹紧成布尔或离散档位后可以在组合期读。订阅列表的长按拖动排序按这个范式写：`SubscriptionReorderState.dragOffsetY` 只在被拖卡片的 `graphicsLayer{}` 里读，拖动中的落位由 `onMove` 改本地顺序，松手才提交。
- 持续动画按页面生命周期与可见性门控：关于页在 RESUMED 时开启 [BgEffectBackground](../../../../android/app/src/main/kotlin/com/clashgo/android/ui/component/effect/BgEffectBackground.kt)，滚动主体消失后 `alpha()` 归零，[BgEffectModifier](../../../../android/app/src/main/kotlin/com/clashgo/android/ui/component/effect/BgEffectModifier.kt) 停止帧循环。alpha 与色阶在 draw 阶段读取；标题仅按折叠布尔状态更新，由组件处理颜色动画。

## ViewModel 侧的生命周期门控

- **Koin single VM 的初始化按需进行**：ViewModel 随冷启动构造、`onCleared` 不会触发，分应用代理由页面 `repeatOnLifecycle(STARTED)` 调用可取消的 `refreshApps()`，每次进入或返回前台重新枚举，离开时取消；筛选流的 `WhileSubscribed` 停止延迟不控制刷新。分应用列表用「持 INTERNET 权限的包名集合 + `getInstalledApplications`」两次窄查询（`getInstalledPackages(GET_PERMISSIONS)` 会把完整权限数组过 Binder，易触发 `TransactionTooLargeException`）。
- **viewModelScope 的后台任务按 UI 可见性门控**：`HomeViewModel` 的系统信息采样（`NetworkInterface` 枚举 + `/proc/<pid>/stat`，均阻塞，放在 IO）、uptime 计数收敛到 `pollWhileVisible(interval)`，运行配置改为回到首页可见时先记 `ProxyServiceBridge.configRevision` 基线并拉一次，再按基线过滤收集该事件（补拉途中发生的递增由 StateFlow 初始回放补刷，不用事后 `drop(1)` 漏掉途中递增；也不再 2s 轮询 `/configs`），均由 `HomeScreen` 的 `LifecycleStartEffect` 经 `setPageVisible` 驱动；切到其它 Tab、进入二级页或退到后台都会停止。
- **日志采集与页面刷新分离**：`CoreLogCollector` 只在应用前台且 repository 非空时订阅 `/logs`，由 `MainActivity.onStart/onStop` 驱动；`DiagnosticLogStore` 分别保存两类日志与递增编号，`LifecycleStartEffect` 只控制 `LogViewModel` 的快照订阅（按 `revision` 唤醒并以 80ms 窗口合并，快照在 Default 线程生成，空闲挂起不空转），最多展示 500 条。列表按接收顺序由新到旧排列（导出保持文件里的时间顺序），跟随的 `LaunchedEffect` key 使用 `logs.firstOrNull()?.id`。
- **日志默认从顶部查看**：停在顶部时跟随最新日志，向下查看历史时按条目 key 保持阅读位置；嵌套滚动用 `canScrollBackward` 更新跟随状态，新增日志不改变跟随意图。停止滚动后用 `requestScrollToItem(0)` 回到顶部，清空、切换类型或等级时重新开启跟随。
