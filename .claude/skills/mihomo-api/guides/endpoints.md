# 接口语义

## 名称作为路径参数

代理组、节点与 provider 名称都是单个路径段，通过 `URLBuilder.appendPathSegments(encodeSlash = true)` 编码；原样拼接会把名称里的 `/`、`?`、`#`、`%` 当成地址结构或转义序列。

内核的 `getEscapeParam` 仅在 chi 使用 `RawPath` 时解码；`RawPath` 为空时参数已由 HTTP 解析器解码，重复处理会把名称中的字面 `%2F` 等序列改掉。修正由 mihomo 派生仓库维护，主仓库通过子模块引用锁定。

## embed mode 下的配置接口

CMFA embed mode 下 `PATCH/PUT /configs`、`POST /restart`、`POST /configs/geo`、`PUT/PATCH /rules`、`POST /upgrade` 均返回 404。配置修改走 `OverrideJsonStore.update{}` + `serviceController.reloadWhenReady()`（VPN 内核内重载，ROOT 重启），UI 用 `RestartRequiredHint` 提示。

## 自定义 reload 接口

`POST /clashgo/reload` 走 external controller 的同一套鉴权。内核重读 `--f` 配置、`--transform` 与 `--override-json` 后重新 Parse；成功 204，配置解析失败 400，TUN 应用失败 500。reload 不重建 route server，否则会关闭正在处理本次请求的控制连接；同 TUN 配置下只走 `OnReload()`，进程与 `/dev/tun` fd 不变。`GET /clashgo/runtime` 在 reload 期间返回 503，结束后恢复 200。

## provider 节点的命名空间

`GET /proxies` 与 `findProxyByName` 只覆盖 runtime proxies（`proxies:` 段 + 代理组），proxy-provider 节点在其中查不到。因此：

- 节点详情合并 `/providers/proxies` 里各 provider 的 `proxies`（runtime 优先，`ProxyViewModel` 维护 `nodeProviderMap`）；
- provider 节点单测走 `GET /providers/proxies/{provider}/{node}/healthcheck`；
- 组测速与组选择照常使用。

只有 provider 型（模板）订阅涉及。

## 首页延迟测试走规则

首页延迟测试经本机 mixed-port 发真实 HTTP 请求（[RuleLatencyTester](../../../../android/app/src/main/kotlin/com/clashgo/android/data/api/RuleLatencyTester.kt)），出口由规则引擎决定，结果反映该域名实际命中的分流。ClashGo 自身流量始终绕过 TUN，mixed-port 是自身请求经过 mihomo 的唯一入口。`/proxies/{name}/delay` 直接拨测指定组的当前节点、绕过规则引擎，且要求传入 proxy 名，适合代理页的节点 / 组测速。

实现约束：
1. 每次测量新建 client，每次都完整握手，结果可比；
2. `followRedirects = false`，耗时只含首个响应；
3. 解析不到 mixed-port 时退回 `GLOBAL` 组拨测，置 `latencyViaRules = false`，UI 标注「未走规则」。

## 自动测试延迟

[AutoDelayTester](../../../../android/app/src/main/kotlin/com/clashgo/android/data/api/AutoDelayTester.kt) 在应用启动时开始工作，与界面无关：连接中的 client、当前订阅与其 `AutoTestDelayIntervalMinutes` 任一变化就重新计时，首轮在一个间隔之后，与 PC 的排期一致。

1. 测全部代理组的成员（去重），经 `MihomoRepository.testDelays` 逐个节点测，与组测速同一路径，不解除固定选择；PC 测完会解除。
2. 每轮结束发出所用的 client，`ProxyViewModel` 只在它仍是自己当前的 client 时刷新，避免 Activity 销毁后拿旧实例请求。
3. 排期通过 `AutoDelayAlarm` 的单次 `ELAPSED_REALTIME_WAKEUP` 闹钟唤醒，精确权限允许时用 `setExactAndAllowWhileIdle`，否则用 `setAndAllowWhileIdle`。完成或失败后等待完整间隔，切换时取消旧任务与闹钟；排期和测速结果只保留在内存。
4. 测不通时 `MihomoRepositoryImpl` 保留该节点最后一次有效延迟并把 `TestedDelay.failed` 置位，不再写 `-1` 覆盖历史结果；离线测速在 `ProxyViewModel.mergeDelays` 做同样处理。界面据此标记「上次值」，避免一轮网络抖动让所有节点同时变 -1、被「隐藏不可用节点」全部抹掉。只有从未测通的节点才是 -1。
4. `AutoDelayReceiver` 在广播返回前取得本轮独立的 `PARTIAL_WAKE_LOCK`，由已有代理前台服务承载异步请求，`finally` 释放锁；深度 Doze 的触发频率与网络仍受系统限制。

## 停止态代理数据

代理未运行时 `ProxyViewModel` 不接受 repository，改走 `OfflineProxyRepository`：把当前订阅的 `config.yaml`、`profile.transform.json` 与 provider 缓存交给 Go 的 `clashgoOfflineProxySnapshot`，用 `config.ParseRawConfig` 解析后导出与 `/proxies`、`/group`、`/providers/proxies` 同形的 JSON。`ParseRawConfig` 不读 provider 缓存，离线导出前必须对 `cfg.Providers` 与 `cfg.RuleProviders` 调用 `Initial()`，否则组里只剩 `COMPATIBLE` 占位。

离线测速走 `clashgoTestOfflineDelays`，在进程内对解析出的 `C.Proxy` 调 `URLTest`，与 `/proxies/{name}/delay`、provider healthcheck 同一路径。Go 侧固定 16 个 worker 从队列取节点，不按节点数量创建 goroutine；Kotlin 传入取消 token 并挂 `awaitCancellation()` watcher，取消后 Go 的 context 同时终止排队与进行中的 `URLTest`，返回 `error: canceled`，Kotlin 再抛出 `CancellationException`，未测节点不会写进结果。离线选节点只写 `ProxySelectionStore`，不碰内核；下次启动由运行态恢复。

运行态测速（单测、组测速、全量测速与定时测速）共用 `MihomoRepositoryImpl.DELAY_CONCURRENCY` 的 16 个许可；`MihomoApiClient` 的 OkHttp 引擎显式把 `Dispatcher.maxRequestsPerHost` 放宽到 32，默认每主机 5 个请求会先把发往 127.0.0.1:9090 的批量测速排队卡住。`MihomoRepositoryImpl.testDelays` 用最多 16 个固定 worker 从共享索引队列取节点（不预先为每个节点创建协程），worker 内仍经 `delaySemaphore` 取许可。运行态测速结果、转圈与失败标记统一由 `delayResults` / `testingNodes` 回流到 `ProxyViewModel`，测试收尾不再调 `loadProxies()` 重拉整份快照。

运行态切换节点走 `PUT /proxies/{group}`，**只影响之后新建的连接**：已经建立的连接仍挂在原节点上，用户看到的就是「切了没反应，重启代理才生效」。`ProxyViewModel.selectProxy` / `unfixProxy` 成功后按 `chains` 含该组名的连接逐个 `DELETE /connections/{id}`（开关 `PROXY_CLOSE_ON_SWITCH`，默认开，入口在「设置 → 应用行为」）；只关该组的连接，DIRECT 与其它组不受影响。重启之所以"看起来生效"，是因为它断开了全部连接。

离线测速按 120ms 间隔限频把累积结果写进 `progressStore`（在 `mu` 锁内做 JSON 序列化，限频避免每个节点完成都阻塞其余 worker；与取消共用同一个 token，结束或取消时删除），未达发布窗口的末尾结果由 native 返回值一次交付。`ClashGoCoreBridge` 每 150ms 轮询 `clashgoQueryProgress` 并只回传尚未见过的节点，`ProxyViewModel` 据此边测边回填延迟、停掉已测节点的转圈，整轮结束再合并一次最终全量结果。发布的是累积结果而不是单条增量，由 `ClashGoCoreBridge` 按已发布快照去重。

`ProxyViewModel` 消费运行态 `delayResults` / `testingNodes` 时用 `CONFLATED` channel 只作唤醒信号，先发布一次后按 100ms 窗口合并：空闲挂起不空转，持续测速时固定节奏刷新且不用 debounce（防持续刷日志/结果时饥饿）；全量 map 差分与 `withDelays` 组列表生成放 Default 线程，`mergeTestedDelays` 对会话延迟/失败表的更新留在主线程。若计算期间 `groups` 引用已被 `loadProxies` 替换则重新唤醒重算，不拿旧列表覆盖新快照。

## 连接速率自行差分

`/connections`（WS，1Hz 全量列表）每条只给累计的 `upload` / `download`。[SpeedDetailSheet](../../../../android/app/src/main/kotlin/com/clashgo/android/ui/screen/home/SpeedDetailSheet.kt) + `updateConnectionRates` 按 `id` 对相邻两次快照差分，再除以实际间隔。

1. 首轮只记基准，第二轮起才输出速率。
2. `topConnectionRates` 用 null 表示「首轮未完成」、空列表表示「无活跃连接」，UI 分别显示 loading 与空态。
3. 订阅只在详情打开期间存续（`DisposableEffect` start/stop），`disconnectStreams` 里同样 stop（旧 client 关闭后基准失效）。

`metadata.process` 依赖 `find-process-mode`，默认注入为 `off`，因此只能按连接统计，按应用聚合没有数据。

连接页的 `/connections` 订阅同样只在本页存续：`ConnectionViewModel` 是 Koin `single`，start/stop 由 `ConnectionScreen` 的 `DisposableEffect` 驱动，`setRepository` 只在 `observing` 时接上。
