# 用户端教学模拟支付验收记录

2026-11-27 至 2026-11-28 在 `feat/mock-payment` 上完成阶段 0、阶段 1、阶段 2 联合验收及复审修订。订单基线为 `origin/master` 的 PR `!4` 合并提交 `44651152841ce96e743073f39fe226687f63eeab`（本地注释标签 `backup-before-mock-payment-4465115`，包含已验收订单提交 `3ce59c03218f157e2f0e5724ea000f89e389ba96` 且两提交树一致）。阶段 0 审查通过于 `c3202cb37bb7ee489ffee11814dde4a53359efd1`，阶段 1 审查通过于 `94734e8168ee8b20bbd463a4b5910c99a6a4243c`。 [实施计划](../../../docs/superpowers/plans/2026-11-27-client-mock-payment.md) · [取消和联合验收](2026-11-27-client-order-cancel.md)

## 实现调用链与关键机制

1. **金额来源**：`GET /orders/payment?id=…` 完整请求经 `CustomerAccessFilter` 复查 `store_user` 与 `CustomerNavigationAdvice` 读取本人购物车徽标；支付业务本身由 `OrderPaymentService.loadForPayment` 在只读事务内仅调用 `OrderMapper.selectOwnedOrder(userId, orderId)` 读 `sales_order`，不加行锁、不查 `product` 或 `sales_order_item`。`Payment.html` 展示订单号、只取 `sales_order.total_amount`（`BigDecimal`）的人民币两位小数总额、「教学模拟支付，不涉及真实资金」，以及两个带 `_csrf` 的独立表单（`outcome=SUCCESS` / `FAILURE`，无金额输入、无银行卡字段）。下单后商品涨价、改名、换封面、下架或售罄均不改变待支付订单总额或明细快照，客户端篡改价格/`userId`/`paymentNo` 无效。
2. **首次支付结果保存**：`OrderPaymentController.submitPayment` 从 `@AuthenticationPrincipal CustomerIdentity` 取当前用户 ID，手工校验单值正 `BIGINT` `orderId` 与严格枚举 `outcome`（`SUCCESS`/`FAILURE`）。`OrderPaymentService.submit` 入口先拒绝 `null` 动作，经 Spring `@Transactional` 代理进入事务并调用 `OrderMapper.lockOwnedOrder(userId, orderId)`（`FOR UPDATE`，`useCache = false` 禁用二级缓存、`flushCache = TRUE` 清空当前 `SqlSession` 一级缓存）：
   - `PENDING_PAYMENT` + `FAILURE`：零写库，支付三字段仍为 `NULL`，`updated_at` 不变；
   - `PENDING_PAYMENT` + `SUCCESS`：复用 `OrderTimeConfiguration` 的 `Asia/Shanghai` 时钟截断整秒且不早于 `created_at`，通过 `PaymentNumberGenerator` 生成服务端唯一 37 字符凭证 `MOCK-<32位小写十六进制>`，执行一次条件 `UPDATE`（限定 `id`、`user_id`、`status='PENDING_PAYMENT'`）同时写入 `PAID`、`MOCK`、`payment_no`、`paid_at`、`updated_at` 并校验影响行数为 `1`；
   - `PAID` + `SUCCESS`：幂等返回 `ALREADY_PAID`，不调用凭证生成器、不执行 `UPDATE`，保留首次凭证、`paid_at` 与 `updated_at`；
   - `PAID` + `FAILURE` 及 `CANCELLED`/`SHIPPED`/`COMPLETED`：拒绝返回 `409`。
3. **支付与取消为何只能有一个成功**：`OrderPaymentService.submit` 与既有 `OrderCancellationService.cancel` 均在独立数据库事务的第一步执行同一条 `OrderMapper.lockOwnedOrder(userId, orderId)`，在 `sales_order.PRIMARY` 排他记录锁（`X,REC_NOT_GAP`）上严格串行。支付事务不锁商品或用户，取消事务维持原有锁序与按 `product_id ASC` 返库行为不变。先获锁并提交的一方将 `status` 改为 `PAID` 或 `CANCELLED`；后获锁的一方通过 `FOR UPDATE` 当前读看到最新已提交状态后立即拒绝（`409`），从而确保支付先提交时库存不返还、取消先提交时支付三字段为空且库存仅返还一次。
4. **规范路由匹配与一次性 `notice` 提示**：`LoginReturnTargets` 复用 `ProtectedCustomerRoute.matcher()`（`PathPatternRequestMatcher`）在 `commence` 与 `protectedGetForTarget` 两端一致处理规范路径与等价编码路径（如 `/orders/%70ayment`）；`CustomerNavigationAdvice` 与 `OrderErrorHandler` 优先读取 `HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE`。`POST /orders/payment` 以一次性随机键 `notice` 绑定 Spring 默认 `SessionFlashMapManager` 返回 `303 /orders/detail?id=<id>&notice=<token>`，详情页始终查库渲染业务字段并校验数据库最新状态与提示语义一致后再展示。 [支付控制器](../../src/main/java/com/mypetstore/order/OrderPaymentController.java) · [支付服务](../../src/main/java/com/mypetstore/order/OrderPaymentService.java) · [订单 SQL](../../src/main/java/com/mypetstore/order/OrderMapper.java)

## 常规构建与 MVC 验收

- 运行 `./scripts/mvn27 -o -B -ntp clean verify`：**199 项测试声明中 155 项通过（含 19 项 `OrderPaymentMvcTest`）、0 失败、0 错误、44 项显式实库声明默认跳过，`BUILD SUCCESS`**。
- `OrderPaymentMvcTest` 覆盖：待支付详情入口替换与非待支付隐藏、GET 只读不查商品/明细与无金额字段、GET/POST 参数 `400`（已鉴权 POST `400` 零订单/商品/购物车 SQL）、CSRF `403`、归属/不存在同体 `403`、非待支付与非法迁移 `409`、影响行数非 1 及业务/导航 DB 故障走 `OrderErrorHandler` 返回 `500` 带 `/orders`、认证复查故障沿用认证 `500` 错误页、同会话登录回跳全分支（规范化合法 ID、非法 ID 回 `/orders`、公开 `returnTo` 回 `/main`、匿名 POST 清旧目标回 `/main`）、禁用账号拒绝、真实跟随 `303` 的 Flash 归属校验（双标签页反序打开、普通详情 GET 不取提示、跨订单/跨会话/伪造参数不串、串行刷新清空、状态变更抑制过时提示）、等价编码路径 `/orders/%70ayment` 四条回归及 `submit(..., null)` 服务边界零写库。 [支付 MVC 测试](../../src/test/java/com/mypetstore/order/OrderPaymentMvcTest.java)

## 隔离 MySQL 8.4.10 实库与并发验收

使用独立临时实例（MySQL `8.4.10`，非 `3306` 回环端口，独立临时数据目录与 socket，`performance_schema=ON`，空库仅导入一次原版 `01-schema.sql`，所有测试不包外层测试事务，最终均通过独立自动提交 JDBC 连接核对 `sales_order`、`sales_order_item`、`product`、`cart_item`）。
共执行两轮修订后独立复跑：
- **第 1 轮全量联合回归**（隔离端口 `33185`）：运行 `ClientOrderMySqlTest,CartMySqlTest`，**59 项全部通过（订单与支付 44 项 + 购物车 15 项）、0 失败、0 错误，`BUILD SUCCESS`**。
- **第 2 轮并发定向复跑**（隔离端口 `33186`）：单独复跑 `ClientOrderMySqlTest#concurrentPaymentAndCancellationSerializeOnOrderRowAndOnlyWinnerTransitions`（内建独立只读连接在首笔事务入队时主动查询 `INFORMATION_SCHEMA.INNODB_TRX` 复现 100ms 快照缓存复用场景），**2/2 全部通过，`BUILD SUCCESS`**。 [订单与支付实库测试](../../src/test/java/com/mypetstore/order/ClientOrderMySqlTest.java)

### 1. 主流程、快照、权限防护与回滚

| 场景 | 预期 | 隔离库实测与独立连接数据库对照（端口 `33185`） |
| --- | --- | --- |
| 失败 → 成功 → 间隔 5 秒重复成功（AC-20） | 失败零写入且可重试/取消；成功写入 `PAID`/`MOCK`/唯一凭证/首次时间；间隔重复成功保留首次凭证、`paid_at` 与 `updated_at`，库存与版本全程不变 | 真实下单生成两明细待支付单（总额 `83.00`，A `10:v8`、B `7:v4`，车空）。模拟失败返回 `303`，独立连接比对 `sales_order` 整行（含 `updated_at`、支付三字段全 `NULL`）、明细、商品与购物车与提交前逐字段相等，跟随 `303` 显示失败提示与支付/取消入口，串行刷新后提示清空。随后模拟成功写入 `PAID`/`MOCK`/`MOCK-4daf10546810417486794cc4c2eb8f60`/`2026-11-28 12:23:03`（`paid_at == updated_at`），详情显示待发货/已模拟支付/凭证/时间且隐藏支付与取消入口。推进时钟 5 秒后重复成功返回 `303`，跟随详情显示已处理提示与原凭证时间，独立连接核对四表全字段与首次支付后逐字段相等，库存维持 `10:v8`、`7:v4`。 |
| 金额与成交明细快照（AC-19） | 下单后商品涨价、改名、换封面、下架、售罄后仍按原 `total_amount` 展示并完成模拟支付，额外价格、`userId` 与 `paymentNo` 字段无效 | 下单后将 A 涨价至 `99.90` 并下架为 `DRAFT`、B 涨价至 `45.00` 且售罄（库存 `0`）。`GET /orders/payment` 返回 `200` 仅展示 `¥83.00`；提交 `SUCCESS` 并夹带 `totalAmount=0.01&amount=0.01&price=0.01&unitPrice=0.01&userId=<他人ID>&paymentNo=CLIENT-FORGED-AC19` 成功转 `PAID`；独立连接核对 `sales_order.user_id` 仍为本人、`payment_no` 为服务端生成 `MOCK-<32hex>`、`total_amount = 83.00`、两条 `sales_order_item` 全字段快照与改价后 `product` 均未变化，详情展示原商品名、封面、单价小计与 `¥83.00`。 |
| 等价编码路径与空动作服务边界 | 嵌入式 Tomcat 匿名 GET/POST `/orders/%70ayment` 按规范路由回跳与清理旧目标；直调 `submit(..., null)` 拒绝零写库 | 匿名 `GET /orders/%70ayment?id=000<id>&amount=0.01` 登录后 `302 /orders/payment?id=<id>`；预存旧目标后匿名带有效 CSRF 提交 `POST /orders/%70ayment`，登录后清旧目标回 `/main`；直调 `payment.submit(userId, id, null)` 抛 `IllegalArgumentException`，凭证生成计数为 `0`，独立连接核对四表与订单整行不变。 |
| 越权、禁用账号、请求防护与非法状态（AC-18） | 乙访问或提交甲订单返回同体 `403` 且不泄露信息；游客按 GET/无 CSRF POST/带 CSRF POST 分别处理；禁用账号均 `302 /login`；缺/错 CSRF `403`；非法动作/ID `400`；非待支付或已支付失败 `409`；数据不变 | 乙持有效会话与 CSRF 请求甲的 `GET /orders/payment` 与 `POST /orders/payment`（`SUCCESS`/`FAILURE` + 篡改 `userId`/`role`/`totalAmount`）均返回与未知 ID 逐字节一致的 `403` 且不含订单号或金额；规范路径游客 `GET /orders/payment?id=<id>` 返回 `302` 且 `Location=/login`、游客无 CSRF `POST /orders/payment` 返回 `403`、游客带有效 CSRF `POST /orders/payment` 返回 `302` 且 `Location=/login` 并清除旧目标（随后登录 `Location=/main`，不重放支付）；账号禁用后双独立会话发起 GET 与带 CSRF POST 均返回 `302` 且 `Location=/login`；本人缺/错 CSRF `403`；非法 `outcome`/`orderId` `400`；`CANCELLED`/`SHIPPED`/`COMPLETED` 的 GET/POST 与 `PAID` 的 GET/`FAILURE` 均 `409`；独立连接核对所有操作前后四表（含 `sales_order` 整行与 `updated_at`）完全不变。 |
| 时钟同秒/回拨、写后异常与唯一键冲突回滚 | 同秒与 `-10s` 回拨满足 `paid_at == updated_at == created_at`；写后异常与 `uk_order_payment_no` 冲突整笔回滚 | `0s` 与 `-10s` 均 `303` 且 `paid_at == updated_at == created_at`；测试线程 `arm(OrderMapper.class, "markPendingOrderPaid", 1)` 直调 Spring 代理捕获 `InjectedWriteFailure`，以及线程安全测试凭证生成器经真实 HTTP 触发 `DuplicateKeyException` 返回 `500`（带 `/orders` 且无内部泄露），独立自动提交连接核对操作前后四表与 `sales_order` 整行（含 `updated_at`）完全不变。 |

### 2. 并发事务竞争实库取证（AC-24 与并发重复成功）

以下三项并发场景均使用同一买家的两个独立登录 HTTP 会话，由协调连接持 `sales_order.PRIMARY` 排他记录锁（`X,REC_NOT_GAP`），并通过 `performance_schema.data_lock_waits` / `data_locks` / `threads` 确认 2 个不同 `REQUESTING_ENGINE_TRANSACTION_ID` 与 2 个不同 `REQUESTING_THREAD_ID` 同时等待同一订单主键锁、释放前双方均未返回且四表保持初始快照。
- **支付／取消双方向竞争（AC-24）**：在首笔事务入队后由独立只读连接主动执行一次 `SELECT COUNT(*) FROM information_schema.innodb_trx`（持续复现 MySQL 8.4.10 `trx0i_s.cc` 100ms 事务快照缓存复用场景），再通过 `awaitEqualScheduleWeights` 以 `120ms` 采样间隔（超过 100ms 缓存窗口）有界等待，在释放前确认两笔等待事务在 `INFORMATION_SCHEMA.INNODB_TRX` 中同时可见且 `TRX_SCHEDULE_WEIGHT` 相等；释放后按指定赢家硬断言 `303/409`、胜方详情页时间字段与独立连接查库结果逐项一致。
- **并发重复模拟成功**：重点验证同一订单行双事务/双线程并发等待、`303/303`（恰好 1 个首次成功提示、1 个已处理提示）、首笔凭证与时间保留，以及 `PaymentNumberGenerator` 调用计数与 `OrderMapper.markPendingOrderPaid` 执行计数各为 `1`（该场景无需指定固定赢家，不做等权约束）。

| 并发场景 | 锁等待与（AC-24）CATS 实际权重证据 | 双方 HTTP 响应与胜方详情断言 | 独立连接核对四表最终结果 |
| --- | --- | --- | --- |
| **支付先提交 vs 取消后判断**（两明细待支付单，下单后 A `10:v8`、B `7:v4`） | 全量轮（`33185`）：`[txId=2013/threadId=47, txId=2014/threadId=48]`，`TRX_SCHEDULE_WEIGHT={2013=1, 2014=1}`；定向复跑轮（`33186`）：`[txId=1380/threadId=49, txId=1381/threadId=48]`，`TRX_SCHEDULE_WEIGHT={1380=1, 1381=1}`（含只读连接预热 `INNODB_TRX` 缓存） | 支付 `303 /orders/detail?id=<id>&notice=<token>`（跟随 GET 硬断言「模拟支付成功，订单已转为待发货。」「待发货」「已模拟支付」「教学模拟支付」、凭证号及 `<dt>支付时间</dt><dd><paid_at></dd>` 与数据库时间一致，无支付/取消表单）；取消 `409`（提示仅待支付可取消，含 `/orders`） | 实际赢家：`PAYMENT`。`sales_order` 为 `PAID`/`MOCK`/唯一 `payment_no`/`paid_at == updated_at`/`cancelled_at IS NULL`/`total_amount=83.00`；`sales_order_item` 与空 `cart_item` 不变；`product` 保持 `10:v8` 与 `7:v4`（**不返还库存、不递增版本**）。 |
| **取消先提交 vs 支付后判断**（两明细待支付单，下单后 A `10:v8`、B `7:v4`） | 全量轮（`33185`）：`[txId=2030/threadId=48, txId=2031/threadId=47]`，`TRX_SCHEDULE_WEIGHT={2030=1, 2031=1}`；定向复跑轮（`33186`）：`[txId=1401/threadId=48, txId=1402/threadId=49]`，`TRX_SCHEDULE_WEIGHT={1401=1, 1402=1}`（含只读连接预热 `INNODB_TRX` 缓存） | 取消 `303 /orders/detail?id=<id>`（跟随 GET 硬断言「已取消」「取消已处理」「订单总额」「¥83.00」及 `<dt>取消时间</dt><dd><cancelled_at></dd>` 与数据库时间一致，无支付/取消表单，无教学模拟支付）；支付 `409`（提示当前状态无法模拟支付，含 `/orders`） | 实际赢家：`CANCELLATION`。`sales_order` 为 `CANCELLED`/`cancelled_at == updated_at`/**支付三字段全 `NULL`**/`total_amount=83.00`；`sales_order_item` 与空 `cart_item` 不变；`product` 精确恢复一次为 `12:v9` 与 `8:v5`。 |
| **并发重复模拟成功**（双独立会话同提交 `SUCCESS`，配合序列凭证与递增秒时钟） | 全量轮（`33185`）：同一订单主键双等待 `[txId=1790/threadId=48, txId=1791/threadId=50]` | 双方均 `303`（两个不同 `notice`）；两会话各自跟随 GET 后，**恰好 1 个展示「模拟支付成功」、1 个展示「支付已处理」**，均展示相同首次凭证与时间 | 数据库严格保留首笔凭证 `MOCK-90f6e27e000000000000000000000001` 与首次 `paid_at == updated_at == 2026-11-28 12:23:03`；`PaymentNumberGenerator` 调用次数为 **1**、`OrderMapper.markPendingOrderPaid` 实际执行次数为 **1**；`product` 维持 `10:v8` 与 `7:v4`，明细与购物车不变。 |

## 桌面 Chrome 双视口全链路端到端验收与数据库对照

- **实测环境**：本机 `Google Chrome 158.0.8127.88`（无痕模式 + 独立临时用户目录，DevTools 协议分别设置 `1366×768` 与 `1920×1080` 两个桌面视口），访问打包后 JAR 在隔离临时库（独立 MySQL `8.4.10` 端口 `33187`，空库仅导入一次原版 `01-schema.sql`）启动的客户端 `http://127.0.0.1:18080`。
  （注：内置 Electron Webview 代理在当前宿主环境报 `ISOLATED_WORLD_UNAVAILABLE` 且不支持视口设置，改用本机真实 Google Chrome 桌面浏览器按 PRD NFR-08 在两个桌面视口分别走通完整主流程并人工审图。）
- **两个视口各自完整执行的主流程**：`1366×768` 与 `1920×1080` 均独立从游客 `/main` 起步，依次完成：
  1. 登录 → 商品 1 加购 2 件、商品 2 加购 1 件（车合计 `¥83.00`，徽标 `3`）→ `/checkout` 下单生成**支付单 A**；
  2. 待支付详情核对「去模拟支付」「取消订单」齐全且无「模拟支付尚未开放」→ 进入 `/orders/payment`（订单号一致、应付总额 `¥83.00`、「教学模拟支付，不涉及真实资金」、两明确按钮、无金额/卡号输入）；
  3. 点击「模拟支付失败」→ 回到详情展示失败提示与支付/取消入口，独立连接比对数据库快照与下单后逐字段一致；
  4. 再进支付页点击「模拟支付成功」→ 回到详情展示成功提示、「待发货」「教学模拟支付」、37 字符凭证、精确支付时间与「已模拟支付 ¥83.00」，隐藏支付与取消表单；刷新详情后一次性提示清空且状态与凭证时间稳定保留；
  5. 再购商品 1 数量 1 下单生成**取消单 B**（`¥32.50`）→ 详情展开并点击「确认取消」→ 状态变为「已取消」「取消已处理」、展示取消时间、无支付/取消入口；
  6. **重复取消核验**：等待 `1.2s` 后在同会话使用原取消表单数据重提 `POST /orders/cancel`，独立连接核对 `product`、`sales_order`、`sales_order_item`、`cart_item` 快照与首次取消后完全一致（`cancelled_at`/`updated_at` 与商品库存/版本均无二次变更）；
  7. **真实分页与状态筛选**：访问 `/orders?pageSize=1` 验证第 1 页 → 点击「下一页」进入 `page=2` 展示另一订单 → 点击「上一页」返回 `page=1`；分别按 `PAID` 与 `CANCELLED` 筛选命中支付单 A 与取消单 B；
  8. 点击「退出登录」返回游客 `/main` 且徽标归 `0`。
- **双视口布局核查**：`1366×768` 与 `1920×1080` 的支付页、失败后详情、成功后详情、取消后详情与分页列表页均无水平溢出（`docOverflow=false`），右侧订单摘要所有 `<dt>` 标签均为单行（`lines=1`），37 字符凭证与订单号折行清晰，按钮尺寸完整无遮挡，已人工检查页面截图确认渲染正常。

| 桌面视口 | 支付单 A（失败 → 成功 → 刷新）与数据库结果 | 取消单 B（取消 → 1.2s 后同表单重提取消）与数据库结果 | 分页/筛选与阶段末商品库存/版本对照（初始：商品 1 `12/v7`、商品 2 `8/v3`） |
| --- | --- | --- | --- |
| **`1366×768`** | 单号 `PS8c44e589e66145c68e7b24f892693821`（`id=1`，`¥83.00`）；失败后整行与下单后一致（`PENDING_PAYMENT`，三字段全 `NULL`）；成功后 `PAID`/`MOCK`/`MOCK-5d868d1e8d1643d9af96e397561c72f5`，`paid_at == updated_at == 2026-11-28 12:26:46`，刷新提示清空 | 单号 `PS75e9134e46fb47c48e19b0ab42ef2b66`（`id=2`，`¥32.50`）；首次取消后 `CANCELLED`、`cancelled_at == updated_at == 2026-11-28 12:26:46`、支付三字段全 `NULL`；`1.2s` 后同表单重提取消，独立连接四表快照与首次取消后逐行一致 | `/orders?pageSize=1` 共 `2` 单，实际点击「下一页」「上一页」切换 `id=2`/`id=1`，`PAID`/`CANCELLED` 筛选精准命中；商品 1：`12/v7 → 10/v8（单1）→ 10/v8（失败与成功不变）→ 9/v9（单2）→ 10/v10（首次与重提取消保持一致）`，商品 2：`8/v3 → 7/v4`，购物车 `0` 行 |
| **`1920×1080`** | 单号 `PSd5e93ce6fa7c40cdaad4bb5b7289125f`（`id=3`，`¥83.00`）；失败后整行与下单后一致（`PENDING_PAYMENT`，三字段全 `NULL`）；成功后 `PAID`/`MOCK`/`MOCK-6738f61d23d241f9a0417cdb3fcba669`，`paid_at == updated_at == 2026-11-28 12:26:48`，刷新提示清空 | 单号 `PS4bceb0ac745b4537bd91754356b23c0b`（`id=4`，`¥32.50`）；首次取消后 `CANCELLED`、`cancelled_at == updated_at == 2026-11-28 12:26:48`、支付三字段全 `NULL`；`1.2s` 后同表单重提取消，独立连接四表快照与首次取消后逐行一致 | `/orders?pageSize=1` 共 `4` 单，实际点击「下一页」「上一页」及 `PAID`/`CANCELLED` 筛选精准命中；商品 1：`10/v10 → 8/v11（单3）→ 8/v11（失败与成功不变）→ 7/v12（单4）→ 8/v13（首次与重提取消保持一致）`，商品 2：`7/v4 → 6/v5`，购物车 `0` 行 |

## 本轮 AI 偏差、修正方式与复验结果

1. **计划阶段底层机制纠偏（阶段 0 审查）**：初版计划遗漏了 `LoginReturnTargets.protectedGetForTarget` 对 `/orders/payment?id=...` 的登录成功端识别、未限定 Spring 7.0.10 默认 `SessionFlashMapManager` 的同链接并发消费边界，并误推 MySQL 8.4 CATS 无阻塞即权重为 0。已修订计划并落实：登录回跳两端闭环；采用一次性 `notice` 关联键并注明默认 Flash 边界；实库改为实际查询 `INFORMATION_SCHEMA.INNODB_TRX.TRX_SCHEDULE_WEIGHT` 验证等权。
2. **MVC 异常测试打桩顺序错误（阶段 1 自测）**：首版 `OrderPaymentMvcTest` 对同一 Mock 方法先 `thenThrow` 后再 `when(...)` 触发旧异常（1 Error）。改为 `doReturn(...).when(...)` 后复跑全部通过。
3. **等价编码路径 `/orders/%70ayment` 不一致（阶段 1 审查）**：`LoginReturnTargets`、`CustomerNavigationAdvice` 与 `OrderErrorHandler` 原先按未解码原始 URI 匹配。改为安全链复用 `ProtectedCustomerRoute.matcher()`、MVC 侧优先读 `HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE`，并补充 4 条 MVC 回归与嵌入式 Tomcat 真实 HTTP 复验通过。
4. **服务层未显式拦截 `null` 支付动作与 AC-19 实库遗漏篡改字段（阶段 1 审查）**：在 `OrderPaymentService.submit` 入口首行拒绝 `null` 并用显式 `switch (outcome)` 限制写库；在 AC-19 实库请求中补齐 `userId` 与 `paymentNo` 篡改参数并核对归属与服务端生成凭证，复跑全部通过。
5. **并发快照缓存采样、胜方详情时间、文档归述与双视口覆盖修订（阶段 2 审查）**：
   - 原 AC-24 仅单次读取 `INFORMATION_SCHEMA.INNODB_TRX`，若外部只读连接在首笔入队时读取过该表，MySQL 8.4.10 `trx0i_s.cc` 在 100ms 内复用旧快照导致 `expected 2 but was 1`；已改为 `awaitEqualScheduleWeights`（`120ms` 间隔有界等待）并在用例中内建独立只读连接主动预热 `INNODB_TRX` 缓存，经全量与定向两轮隔离实库复跑通过。
   - 为 AC-24 支付胜方与取消胜方详情页补齐 `<dt>支付时间</dt><dd>…</dd>`、`<dt>取消时间</dt><dd>…</dd>` 与数据库时间一致性的硬断言。
   - 在权限实库用例中补齐规范路径匿名带有效 CSRF `POST /orders/payment` 返回 `302 /login` 并清旧目标（登录后 `/main`）的 `Location` 断言，同时在文档中精确区分游客 GET/POST 与并发等权观测的适用范围。
   - 使用 Chrome `158.0.8127.88` 在 `1366×768` 与 `1920×1080` 两个桌面视口各自完整重跑整条用户主流程（含 `/orders?pageSize=1` 真实翻页与 `1.2s` 后同表单重提取消的数据库快照对照）并补齐验收表。

## 复跑命令

常规离线构建（JDK 27）：

```sh
cd "/Users/liurenjie/Desktop/软件开发架构平台/MyPetStore-SSM"
env -u PETSTORE_AUTH_REAL_DB -u PETSTORE_CART_REAL_DB -u PETSTORE_ORDER_REAL_DB ./scripts/mvn27 -o -B -ntp clean verify
```

隔离 MySQL 8.4 实库与并发联合回归（需在独立非 `3306` 端口与临时数据目录启动开启 `performance_schema` 的 MySQL 8.4，空库仅执行一次原版 `01-schema.sql`，并配置 `PETSTORE_DB_URL`、`PETSTORE_DB_USERNAME`、`PETSTORE_DB_PASSWORD` 及 `PETSTORE_ORDER_*`、`PETSTORE_CART_*` 守卫环境变量，且测试账号具有 `MyPetStore.*`、`SELECT ON performance_schema.*` 及 `PROCESS` 权限）：

```sh
env -u PETSTORE_AUTH_REAL_DB PETSTORE_ORDER_REAL_DB=true PETSTORE_CART_REAL_DB=true ./scripts/mvn27 -o -B -ntp -Dtest=ClientOrderMySqlTest,CartMySqlTest test
```

验收完成后已停止并清理临时隔离 MySQL 实例、临时应用进程及临时浏览器配置目录，未改动本机 `3306` 课程数据库。
