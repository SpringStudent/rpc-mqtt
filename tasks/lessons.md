- 2026-06-24: When adding an API that claims to dispatch internally, do not return `CompletableFuture<?>` if callers must immediately cast unless the user explicitly chooses that breaking signature change. Prefer a typed result wrapper or separate typed methods by default so the caller does not inherit the dispatch burden.
- 2026-12-01: `RpcMqttContext` 是 ThreadLocal 且承载接收线程池复用的线程，上下文"设置"和"清理"必须由同一个 filter 的 `try/finally` 完成，不能用"链尾 filter 负责清理"的写法：链上任何 filter 直接 return 结果（不调 `chain.doFilter`）就会跳过链尾 filter，把上下文泄漏给下一个复用该线程的请求。退出时应"恢复进入前的上下文"而不是 `removeContext()`，否则业务方法内再发起一次 RPC 时外层上下文会被清空。
- 2026-12-01: `RpcMqttChain` 的 `index` 是实例字段且不回退，一条链只能走一次；filter 里不能重试 `chain.doFilter`、不能把 `doFilter` 丢到其它线程、不能缓存 chain 复用，否则会跳过后续 filter 或越界。
- 2026-12-01: `RpcMqttPayLoad.getRpcMqttContext()` 与报文共用同一个 `attributes` Map，业务写入会随响应回传，因此只能放 JSON 可序列化对象；`setRpcMqttContext(ctx)` 里 `clear()+putAll()` 必须先判 `ctx.getAttributes() != this.attributes`，否则传入自身上文会把数据清空。
- 2026-12-01: MQTT 对同一 topic 的多个订阅者是"复制投递"，所以 `routeKey` 冲突会让所有订阅者都执行同一次请求（副作用重复）。客户端无法在协议层阻止，只能靠心跳 payload 带实例标识做冲突检测并告警。
- 2026-12-01: 处理外部输入的入口不要只 `catch (Exception)`：`Error`（如返回值序列化时的 `StackOverflowError`）会穿透到线程池、打死工作线程并让请求静默丢失、调用方只能等到超时。入口统一 `catch (Throwable)` 并保证一定回执。
- 2026-12-01: `RpcMqttInvoker.call()` 不要把随机选中的 `routeKey` / 生成的 `replyTopic` 写回调用方的 `req`（会在复用 req 时把目标钉死）；需要 filter 可见就临时设置并在 finally 恢复。
- 2026-12-01: 组件 `destroy()` 必须主动 `completeExceptionally` 结束在途 `CompletableFuture`：只 `calls.clear()` 的话，超时任务也取不到 future，无参 `get()` 的调用方会永久阻塞。

