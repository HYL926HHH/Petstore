# 用户端教学模拟支付验收记录

2026-11-27 在 `feat/mock-payment` 上完成阶段 0、阶段 1 与阶段 2 联合验收。订单基线为 `origin/master` 的 PR `!4` 合并提交 `44651152841ce96e743073f39fe226687f63eeab`（本地注释标签 `backup-before-mock-payment-4465115`，包含已验收订单提交 `3ce59c03218f157e2f0e5724ea000f89e389ba96` 且两提交树一致）。阶段 0 审查通过于 `c3202cb37bb7ee489ffee11814dde4a53359efd1`，阶段 1 审查通过于 `94734e8168ee8b20bbd463a4b5910c99a6a4243c`。 [实施计划](../../../docs/superpowers/plans/2026-11-27-client-mock-payment.md) · [取消和联合验收](2026-11-27-client-order-cancel.md)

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

使用独立临时实例（MySQL `8.4.10`，非 `3306` 回环端口 `33183`，独立临时数据目录与 socket，`performance_schema=ON`，空库仅导入一次原版 `01-schema.sql`，所有测试不包外层测试事务，最终均通过独立自动提交 JDBC 连接核对 `sales_order`、`sales_order_item`、`product`、`cart_item`）。
联合运行 `ClientOrderMySqlTest,CartMySqlTest`：**59 项全部通过（订单与支付 44 项 + 购物车 15 项）、0 失败、0 错误，`BUILD SUCCESS`**。 [订单与支付实库测试](../../src/test/java/com/mypetstore/order/ClientOrderMySqlTest.java)

### 1. 主流程、快照、权限防护与回滚

| 场景 | 预期 | 隔离库实测与独立连接数据库对照 |
| --- | --- | --- |
| 失败 → 成功 → 间隔 5 秒重复成功（AC-20） | 失败零写入且可重试/取消；成功写入 `PAID`/`MOCK`/唯一凭证/首次时间；间隔重复成功保留首次凭证、`paid_at` 与 `updated_at`，库存与版本全程不变 | 真实下单生成两明细待支付单（总额 `83.00`，A `10:v8`、B `7:v4`，车空）。模拟失败返回 `303`，独立连接比对 `sales_order` 整行（含 `updated_at`、支付三字段全 `NULL`）、明细、商品与购物车与提交前逐字段相等，跟随 `303` 显示失败提示与支付/取消入口，串行刷新后提示清空。随后模拟成功写入 `PAID`/`MOCK`/`MOCK-12612dcd5e25466eb3dd1d0108d36cbe`/`2026-11-27 18:04:49`（`paid_at == updated_at`），详情显示待发货/已模拟支付/凭证/时间且隐藏支付与取消入口。推进时钟 5 秒后重复成功返回 `303`，跟随详情显示已处理提示与原凭证时间，独立连接核对四表全字段与首次支付后逐字段相等，库存维持 `10:v8`、`7:v4`。 |
| 金额与成交明细快照（AC-19） | 下单后商品涨价、改名、换封面、下架、售罄后仍按原 `total_amount` 展示并完成模拟支付，额外价格、`userId` 与 `paymentNo` 字段无效 | 下单后将 A 涨价至 `99.90` 并下架为 `DRAFT`、B 涨价至 `45.00` 且售罄（库存 `0`）。`GET /orders/payment` 返回 `200` 仅展示 `¥83.00`；提交 `SUCCESS` 并夹带 `totalAmount=0.01&amount=0.01&price=0.01&unitPrice=0.01&userId=<他人ID>&paymentNo=CLIENT-FORGED-AC19` 成功转 `PAID`；独立连接核对 `sales_order.user_id` 仍为本人、`payment_no` 为服务端生成 `MOCK-<32hex>`、`total_amount = 83.00`、两条 `sales_order_item` 全字段快照与改价后 `product` 均未变化，详情展示原商品名、封面、单价小计与 `¥83.00`。 |
| 等价编码路径与空动作服务边界 | 嵌入式 Tomcat 匿名 GET/POST `/orders/%70ayment` 按规范路由回跳与清理旧目标；直调 `submit(..., null)` 拒绝零写库 | 匿名 `GET /orders/%70ayment?id=000<id>&amount=0.01` 登录后 `302 /orders/payment?id=<id>`；预存旧目标后匿名带有效 CSRF 提交 `POST /orders/%70ayment`，登录后清旧目标回 `/main`；直调 `payment.submit(userId, id, null)` 抛 `IllegalArgumentException`，凭证生成计数为 `0`，独立连接核对四表与订单整行不变。 |
| 越权、禁用账号、请求防护与非法状态（AC-18） | 乙访问或提交甲订单统一返回同体 `403` 且不泄露信息；未登录/禁用重定向 `/login`；无效 CSRF `403`；非法动作/ID `400`；非待支付或已支付失败 `409`；数据不变 | 乙持有效会话与 CSRF 请求甲的 `GET /orders/payment` 与 `POST /orders/payment`（`SUCCESS`/`FAILURE` + 篡改 `userId`/`role`/`totalAmount`）均返回与未知 ID 逐字节一致的 `403` 且不含订单号或金额；游客/禁用账号（双独立会话分别测 GET 与 POST）均 `302 /login`；缺/错 CSRF `403`；非法 `outcome`/`orderId` `400`；`CANCELLED`/`SHIPPED`/`COMPLETED` 的 GET/POST 与 `PAID` 的 GET/`FAILURE` 均 `409`；独立连接核对所有操作前后四表（含 `sales_order` 整行与 `updated_at`）完全不变。 |
| 时钟同秒/回拨、写后异常与唯一键冲突回滚 | 同秒与 `-10s` 回拨满足 `paid_at == updated_at == created_at`；写后异常与 `uk_order_payment_no` 冲突整笔回滚 | `0s` 与 `-10s` 均 `303` 且 `paid_at == updated_at == created_at`；测试线程 `arm(OrderMapper.class, "markPendingOrderPaid", 1)` 直调 Spring 代理捕获 `InjectedWriteFailure`，以及线程安全测试凭证生成器经真实 HTTP 触发 `DuplicateKeyException` 返回 `500`（带 `/orders` 且无内部泄露），独立自动提交连接核对操作前后四表与 `sales_order` 整行（含 `updated_at`）完全不变。 |

### 2. 并发事务竞争实库取证（AC-24 与并发重复成功）

并发测试均使用同一买家的两个独立登录 HTTP 会话与协调连接持 `sales_order.PRIMARY` 排他记录锁（`X,REC_NOT_GAP`），通过 `performance_schema.data_lock_waits` / `data_locks` / `threads` 确认 2 个不同 `REQUESTING_ENGINE_TRANSACTION_ID` 与 2 个不同 `REQUESTING_THREAD_ID` 同时等待同一订单主键锁，并在释放前通过 `INFORMATION_SCHEMA.INNODB_TRX.TRX_SCHEDULE_WEIGHT` 核对调度权重相等、双方未返回、四表保持初始快照。

| 并发场景 | 锁等待与 CATS 实际权重证据 | 双方 HTTP 响应 | 独立连接核对四表最终结果 |
| --- | --- | --- | --- |
| **支付先提交 vs 取消后判断**（两明细待支付单，下单后 A `10:v8`、B `7:v4`） | 等待事务与线程：`[txId=2013/threadId=47, txId=2014/threadId=48]`；释放前实际 `TRX_SCHEDULE_WEIGHT = {2013=1, 2014=1}`（等权） | 支付 `303 /orders/detail?id=<id>&notice=<token>`（跟随 GET 显示首次支付成功、待发货、已模拟支付、凭证与时间，无支付/取消表单）；取消 `409`（提示仅待支付可取消） | 实际赢家：`PAYMENT`。`sales_order` 为 `PAID`/`MOCK`/唯一 `payment_no`/`paid_at == updated_at`/`cancelled_at IS NULL`/`total_amount=83.00`；`sales_order_item` 与空 `cart_item` 不变；`product` 保持 `10:v8` 与 `7:v4`（**不返还库存、不递增版本**）。 |
| **取消先提交 vs 支付后判断**（两明细待支付单，下单后 A `10:v8`、B `7:v4`） | 等待事务与线程：`[txId=2030/threadId=47, txId=2031/threadId=48]`；释放前实际 `TRX_SCHEDULE_WEIGHT = {2030=1, 2031=1}`（等权） | 取消 `303 /orders/detail?id=<id>`（跟随 GET 显示已取消、取消已处理、取消时间、订单总额 ¥83.00，无支付/取消表单，无教学模拟支付）；支付 `409`（提示当前状态无法模拟支付） | 实际赢家：`CANCELLATION`。`sales_order` 为 `CANCELLED`/`cancelled_at == updated_at`/**支付三字段全 `NULL`**/`total_amount=83.00`；`sales_order_item` 与空 `cart_item` 不变；`product` 精确恢复一次为 `12:v9` 与 `8:v5`。 |
| **并发重复模拟成功**（双独立会话同提交 `SUCCESS`，配合序列凭证与递增秒时钟） | 等待事务与线程：`[txId=1790/threadId=48, txId=1791/threadId=50]` | 双方均 `303`（两个不同 `notice`）；两会话各自跟随 GET 后，**恰好 1 个展示「模拟支付成功」、1 个展示「支付已处理」**，均展示相同首次凭证与时间 | 数据库严格保留首笔凭证 `MOCK-b93c3d98000000000000000000000001` 与首次 `paid_at == updated_at == 2026-11-27 18:04:49`；`PaymentNumberGenerator` 调用次数为 **1**、`OrderMapper.markPendingOrderPaid` 实际执行次数为 **1**；`product` 维持 `10:v8` 与 `7:v4`，明细与购物车不变。 |

## 桌面 Chrome 端到端验收与数据库对照

- **实测环境**：本机 `Google Chrome 158.0.8127.88`（无痕模式 + 独立临时用户目录，DevTools 协议分别设置 `1366×768` 与 `1920×1080` 桌面视口），访问打包后 JAR 在隔离临时库（独立 MySQL 8.4.10 端口 `33184`，空库仅导入一次 `01-schema.sql`）启动的客户端 `http://127.0.0.1:18080`。
  （注：内置 Electron Webview 代理在当前宿主环境报 `ISOLATED_WORLD_UNAVAILABLE` 且不支持视口设置，改用本机真实 Google Chrome 桌面浏览器按 PRD NFR-08 完成双视口实测与人工审图。）
- **`1366×768` 视口主流程**：「首页 → 登录 → 商品 1 加购 2 件、商品 2 加购 1 件（车合计 `¥83.00`，徽标 `3`） → 结算确认下单生成订单 1（`PS793fd2285cb040d69d607618e49a353f`） → 待支付详情（「去模拟支付」与「取消订单」齐全，无「模拟支付尚未开放」） → 模拟支付页（订单号一致、应付总额 `¥83.00`、「教学模拟支付，不涉及真实资金」、两明确按钮、无金额/卡号输入） → 点击「模拟支付失败」（回到详情展示失败提示，无凭证，保留支付/取消入口） → 再进支付页点击「模拟支付成功」（回到详情展示成功提示、「待发货」「教学模拟支付」、凭证 `MOCK-b4fc46b198cc45319ad95a250a09e2cb`、时间 `2026-11-27 18:12:57`、「已模拟支付 ¥83.00」，不再渲染支付或取消入口） → 刷新详情（一次性提示清空，数据库真实状态与凭证时间正常保留）」。
- **`1920×1080` 视口回归**：订单列表按「待发货」查到订单 1；再购商品 1 数量 1 下单生成订单 2（`PSa172d0e680a84a38a87b4619a2b90dc4`，`¥32.50`）→ 详情展开取消并确认取消 → 状态变为「已取消」「取消已处理」且无支付/取消入口 → 订单列表按「已取消」查到订单 2 → 点击「退出登录」返回游客 `/main` 且徽标归 `0`。
- **双视口布局核查**：两个视口各关键页面均无水平溢出（`docOverflow=false`），右侧订单摘要所有 `<dt>` 标签均为单行（无被长订单号/长凭证挤压换行），长订单号与 37 字符凭证优雅折行，按钮尺寸完整无遮挡。

| 隔离库观测点 | 初始状态 | 订单 1 下单后 | 订单 1 模拟失败后 | 订单 1 模拟成功后 | 订单 2 下单并取消后 |
| --- | --- | --- | --- | --- | --- |
| 商品 1 库存 / 版本 | `12 / v7` | `10 / v8` | `10 / v8`（不变） | `10 / v8`（不变） | 下单 `9 / v9` → 取消 `10 / v10` |
| 商品 2 库存 / 版本 | `8 / v3` | `7 / v4` | `7 / v4`（不变） | `7 / v4`（不变） | `7 / v4`（不变） |
| 订单 1 状态与支付字段 | 无 | `PENDING_PAYMENT`，`83.00`，三字段全 `NULL` | 与下单后逐字段相等 | `PAID`，`MOCK`，`MOCK-b4fc46b198cc45319ad95a250a09e2cb`，`paid_at == updated_at` | 保持 `PAID` 与原凭证不变 |
| 订单 2 状态与支付字段 | 无 | 无 | 无 | 无 | `CANCELLED`，`32.50`，`cancelled_at == updated_at`，支付三字段全 `NULL` |
| 购物车行数 | `0` | `0` | `0` | `0` | `0` |

## 本轮 AI 偏差、修正方式与复验结果

1. **计划阶段底层机制纠偏（阶段 0 审查）**：初版计划遗漏了 `LoginReturnTargets.protectedGetForTarget` 对 `/orders/payment?id=...` 的登录成功端识别、未限定 Spring 7.0.10 默认 `SessionFlashMapManager` 的同链接并发消费边界，并误推 MySQL 8.4 CATS 无阻塞即权重为 0。已修订计划并落实：登录回跳两端闭环；采用一次性 `notice` 关联键并注明默认 Flash 边界；实库改为实际查询 `INFORMATION_SCHEMA.INNODB_TRX.TRX_SCHEDULE_WEIGHT` 验证等权（实测为 `{2013=1, 2014=1}` 与 `{2030=1, 2031=1}`）。
2. **MVC 异常测试打桩顺序错误（阶段 1 自测）**：首版 `OrderPaymentMvcTest` 对同一 Mock 方法先 `thenThrow` 后再 `when(...)` 触发旧异常（1 Error）。改为 `doReturn(...).when(...)` 后复跑全部通过。
3. **等价编码路径 `/orders/%70ayment` 不一致（阶段 1 审查）**：`LoginReturnTargets`、`CustomerNavigationAdvice` 与 `OrderErrorHandler` 原先按未解码原始 URI 匹配。改为安全链复用 `ProtectedCustomerRoute.matcher()`、MVC 侧优先读 `HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE`，并补充 4 条 MVC 回归与嵌入式 Tomcat 真实 HTTP 复验通过。
4. **服务层未显式拦截 `null` 支付动作与 AC-19 实库遗漏篡改字段（阶段 1 审查）**：在 `OrderPaymentService.submit` 入口首行拒绝 `null` 并用显式 `switch (outcome)` 限制写库；在 AC-19 实库请求中补齐 `userId` 与 `paymentNo` 篡改参数并核对归属与服务端生成凭证，复跑全部通过。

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
