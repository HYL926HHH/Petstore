# 用户端教学模拟支付验收记录

2026-11-27 在 `feat/mock-payment` 上推进。订单基线为 `origin/master` 的 PR `!4` 合并提交 `44651152841ce96e743073f39fe226687f63eeab`（本地注释标签 `backup-before-mock-payment-4465115`，包含已验收订单提交 `3ce59c03218f157e2f0e5724ea000f89e389ba96` 且两提交树一致）。阶段 0 计划审查通过于 `c3202cb37bb7ee489ffee11814dde4a53359efd1`。 [实施计划](../../../docs/superpowers/plans/2026-11-27-client-mock-payment.md) · [取消和联合验收](2026-11-27-client-order-cancel.md)

## 阶段 1 · 支付主流程调用链与实现边界

1. **入口与参数校验**：本人待支付订单详情把「模拟支付尚未开放」替换为指向 `GET /orders/payment?id=<orderId>` 的「去模拟支付」入口，并保留 `<details>` 取消表单；已支付、已发货、已完成、已取消订单均不渲染支付或取消入口。`OrderRouteConfiguration` 按 HTTP 方法注册 `GET /orders/payment` 与 `POST /orders/payment` 为 `ProtectedCustomerRoute`（`ROLE_CUSTOMER`），统一复用 `CustomerAccessFilter` 账号复查、Spring Security CSRF 与 `Cache-Control: no-store`。 [路由配置](../../src/main/java/com/mypetstore/order/OrderRouteConfiguration.java) · [详情模板](../../src/main/resources/templates/ViewOrder.html) · [支付模板](../../src/main/resources/templates/Payment.html)
2. **金额来源与只读支付页**：`GET /orders/payment?id=…` 完整请求经 `CustomerAccessFilter` 复查 `store_user` 与 `CustomerNavigationAdvice` 读取本人购物车徽标；支付业务本身由 `OrderPaymentService.loadForPayment` 在只读事务内仅调用 `OrderMapper.selectOwnedOrder(userId, orderId)` 读 `sales_order`，不加行锁、不查 `product` 或 `sales_order_item`。`Payment.html` 展示订单号、只取 `sales_order.total_amount` 的人民币两位小数总额、「教学模拟支付，不涉及真实资金」，以及两个带 `_csrf` 的独立表单（`outcome=SUCCESS` / `FAILURE`，不含金额输入字段）。
3. **锁内状态迁移与首次凭证保存**：`OrderPaymentController.submitPayment` 从 `@AuthenticationPrincipal CustomerIdentity` 取得当前用户 ID，手工校验单值正 `BIGINT` `orderId` 与严格枚举 `outcome`（`SUCCESS`/`FAILURE`），忽略额外篡改字段；已鉴权 `400` 提前返回，不调用支付 Service、不执行订单或购物车 SQL（`CustomerNavigationAdvice` 按 `POST /orders/payment` 跳过徽标查询）。`OrderPaymentService.submit` 经 Spring `@Transactional` 代理进入事务，第一条业务 SQL 复用 `OrderMapper.lockOwnedOrder(userId, orderId)`（`FOR UPDATE`，`useCache = false` 禁用二级缓存、`flushCache = TRUE` 清空当前 `SqlSession` 一级缓存），与 `OrderCancellationService` 在同一 `sales_order.PRIMARY` 记录锁上串行：
   - 查无本人订单 → `403`（与不存在同响应体，不泄露订单信息）；
   - `PENDING_PAYMENT` + `FAILURE` → 零写库，返回 `PaymentResult.FAILED`；
   - `PENDING_PAYMENT` + `SUCCESS` → 复用 `OrderTimeConfiguration` 的 `Asia/Shanghai` 时钟截断整秒且不早于 `created_at`，通过 `PaymentNumberGenerator` 生成固定 37 字符唯一凭证 `MOCK-<32位小写十六进制>`，执行一次条件 `UPDATE`（限定 `id`、`user_id`、`status='PENDING_PAYMENT'`）同时写入 `PAID`、`MOCK`、`payment_no`、`paid_at`、`updated_at` 并校验影响行数为 `1`；
   - `PAID` + `SUCCESS` → 不调用凭证生成器、不执行 `UPDATE`，保留首次凭证与时间，返回 `PaymentResult.ALREADY_PAID`；
   - `PAID` + `FAILURE` 及 `CANCELLED`/`SHIPPED`/`COMPLETED` → `409`。
   [支付控制器](../../src/main/java/com/mypetstore/order/OrderPaymentController.java) · [支付服务](../../src/main/java/com/mypetstore/order/OrderPaymentService.java) · [订单 SQL](../../src/main/java/com/mypetstore/order/OrderMapper.java)
4. **登录回跳与一次性 `notice` 提示**：`LoginReturnTargets` 在 `commence` 与 `protectedGetForTarget` 同步支持 `/orders/payment?id=<正BIGINT>` 规范化回跳，缺失/非法/重复 `id` 回退 `/orders`，不开放 `publicTarget`，匿名 `POST /orders/payment` 清理旧回跳且绝不重放。`POST /orders/payment` 成功后以一次性不透明随机 `notice` 绑定 Spring 默认 `SessionFlashMapManager` 并返回 `303 /orders/detail?id=<id>&notice=<token>`；`OrderController.orderDetail` 重新读库渲染所有订单字段，仅在消费到的 Input Flash 与数据库当前状态一致时展示对应提示。 [登录回跳](../../src/main/java/com/mypetstore/auth/LoginReturnTargets.java) · [订单控制器](../../src/main/java/com/mypetstore/order/OrderController.java) · [异常处理](../../src/main/java/com/mypetstore/order/OrderErrorHandler.java)

## 阶段 1 · 执行与实库证据

### 常规构建与 MVC 验收

- 运行 `./scripts/mvn27 -o -B -ntp clean verify`：**196 项测试声明中 155 项通过（含 19 项 `OrderPaymentMvcTest`）、0 失败、0 错误、41 项显式实库声明默认跳过，`BUILD SUCCESS`**。
- `OrderPaymentMvcTest` 覆盖：详情入口替换与非待支付隐藏、GET 只读不查商品/明细与无金额字段、GET/POST 参数 `400`（已鉴权 POST `400` 零订单/商品/购物车 SQL）、CSRF `403`、归属/不存在同体 `403`、非待支付与非法迁移 `409`、影响行数非 1 及业务/导航 DB 故障走 `OrderErrorHandler` 返回 `500` 带 `/orders`、认证复查故障沿用认证 `500` 错误页、同会话登录回跳全分支（规范化合法 ID、非法 ID 回 `/orders`、公开 `returnTo` 回 `/main`、匿名 POST 清旧目标回 `/main`）、禁用账号拒绝、真实跟随 `303` 的 Flash 归属校验（双标签页反序打开、普通详情 GET 不取提示、跨订单/跨会话/伪造参数不串、串行刷新清空、状态变更后抑制过时提示）、等价编码路径 `/orders/%70ayment` 四条回归（匿名 GET/POST 回跳、已鉴权无效 POST 零 `CartMapper.sumQuantity`、支付查询 500 含 `/orders`），以及 `OrderPaymentService.submit(..., null)` 服务边界拒绝零写库。 [支付 MVC 测试](../../src/test/java/com/mypetstore/order/OrderPaymentMvcTest.java)

### 隔离 MySQL 8.4.10 阶段 1 实库验收

使用独立临时实例（MySQL `8.4.10`，非 `3306` 回环端口 `33182`，独立临时数据目录与 socket，`performance_schema=ON`，空库仅导入一次原版 `01-schema.sql`）。`ClientOrderMySqlTest` 全套 **40 项通过、0 失败、0 错误**（原有 33 项订单/取消测试全部回归通过，新增 7 项模拟支付阶段 1 实库测试执行通过）。 [实库测试](../../src/test/java/com/mypetstore/order/ClientOrderMySqlTest.java)

| 场景 | 预期 | 隔离库实测与前后数据库对照 |
| --- | --- | --- |
| 失败 → 成功 → 间隔 5 秒重复成功（AC-20） | 失败零写入且可重试/取消；成功写入 `PAID`/`MOCK`/唯一凭证/首次时间；间隔重复成功保留首次凭证、`paid_at` 与 `updated_at`，库存与版本全程不变 | 真实下单生成两明细待支付单（总额 `83.00`，A `10:v8`、B `7:v4`，车空）。模拟失败返回 `303`，独立自动提交连接比对 `sales_order` 整行（含 `updated_at`、支付三字段全 `NULL`）、明细、商品与购物车与提交前逐字段相等，跟随 `303` 显示失败提示与支付/取消入口，串行刷新后提示清空。随后模拟成功写入 `PAID`/`MOCK`/`MOCK-06b413153d854bcca534909c5157c965`/`2026-11-27 17:56:39`（`paid_at == updated_at`），详情显示待发货/已模拟支付/凭证/时间且隐藏支付与取消入口。时钟推进 5 秒后重复成功返回 `303`，跟随详情显示已处理提示与原凭证时间，独立连接核对四表全字段与首次支付后完全一致，库存保持 `10:v8`、`7:v4`。 |
| 金额与成交明细快照（AC-19） | 下单后商品涨价、改名、换封面、下架、售罄后仍按原 `total_amount` 展示并完成模拟支付，额外价格、`userId` 与 `paymentNo` 字段无效 | 下单后将 A 涨价至 `99.90` 并下架为 `DRAFT`、B 涨价至 `45.00` 且售罄（库存 `0`）。`GET /orders/payment` 返回 `200` 仅展示 `¥83.00`；提交 `SUCCESS` 并夹带 `totalAmount=0.01&amount=0.01&price=0.01&unitPrice=0.01&userId=<他人ID>&paymentNo=CLIENT-FORGED-AC19` 成功转 `PAID`；独立连接核对 `sales_order.user_id` 仍为本人、`payment_no` 为服务端生成的 `MOCK-<32hex>`（不含伪造值）、`total_amount = 83.00`、两条 `sales_order_item` 全字段快照与改价后 `product` 均未变化，详情仍展示原商品名、封面、单价小计与 `¥83.00`。 |
| 等价编码路径 `/orders/%70ayment` 与空动作服务边界 | 嵌入式 Tomcat 匿名 GET/POST 编码路径按规范路由回跳与清理旧目标；直调 `submit(..., null)` 拒绝且零写库 | 匿名 `GET /orders/%70ayment?id=000<id>&amount=0.01` 登录后 `302 /orders/payment?id=<id>`；预存旧回跳后匿名带有效 CSRF 提交 `POST /orders/%70ayment`，登录后清旧目标回 `/main`；直调 `payment.submit(userId, id, null)` 抛 `IllegalArgumentException`，凭证生成调用次数为 `0`，独立连接核对订单整行与四表不变。 |
| 时钟同秒与回拨 `-10s` | `paid_at` 与 `updated_at` 截断整秒且不早于 `created_at` | `0s` 与 `-10s` 两次测试均 `303`，独立核对 `paid_at == updated_at == created_at`（纳秒为 0），库存保持 `10:v8`、`7:v4`。 |
| 写后异常回滚 | `markPendingOrderPaid` 返回影响 1 行后抛异常时整笔回滚 | 测试线程 `arm(OrderMapper.class, "markPendingOrderPaid", 1)` 并直调 Spring 代理 `OrderPaymentService.submit`，捕获 `InjectedWriteFailure` 后，预借独立自动提交连接核对 `sales_order` 整行（含 `updated_at`、`PENDING_PAYMENT`、支付三字段全 `NULL`）、明细、库存版本与购物车均与提交前完全一致。 |
| `uk_order_payment_no` 唯一键冲突回滚 | 经真实 HTTP 触发唯一键冲突时返回 `500`、带 `/orders` 且整笔回滚 | 通过线程安全测试 `PaymentNumberGenerator` 返回已有已支付订单占用的凭证，真实 HTTP `POST /orders/payment` 返回 `500`（含 `/orders` 链接，不含凭证值、`uk_order_payment_no` 或「支付成功」），独立连接核对操作前后四表整行快照完全一致。 |

## 阶段 1 · 偏差、修正与未验证项

- **AI 编写测试时的偏差与复验**：首版 `OrderPaymentMvcTest` 在同一测试方法内对 `orders.lockOwnedOrder` 先配置 `thenThrow(...)` 后又直接调用 `when(orders.lockOwnedOrder(...)).thenReturn(...)`，导致 Mockito 二次打桩时直接触发旧异常（1 项 Error）。修正为 `doReturn(...).when(orders).lockOwnedOrder(...)` 后复跑通过。
- **阶段 1 审查发现的 3 项偏差与复验**：
  1. **等价编码路径不一致**：`LoginReturnTargets`、`CustomerNavigationAdvice` 与 `OrderErrorHandler` 原先用未解码原始 URI 比对 `/orders/payment`，导致 `/orders/%70ayment` 回跳、徽标跳过与 500 错误页落错分支。已改为 `LoginReturnTargets` 复用 `ProtectedCustomerRoute.matcher()`（`PathPatternRequestMatcher`）匹配规范路径，`CustomerNavigationAdvice` 与 `OrderErrorHandler` 优先读取 `HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE`。已通过 `OrderPaymentMvcTest`（4 条编码回归）与嵌入式 Tomcat 真实 HTTP 实库复验。
  2. **服务层未显式拦截 `null` 动作**：`OrderPaymentService.submit` 原先在 `PENDING_PAYMENT` 分支仅判断 `FAILURE` 后直接进入成功更新。已在入口首行拦截 `outcome == null` 并用 `switch (outcome)` 限定仅显式 `SUCCESS` 写库，补齐 MVC 与实库零写库断言。
  3. **AC-19 实库请求遗漏 `userId` 与 `paymentNo` 篡改字段**：已在 `paymentUsesOrderSnapshotAmountEvenAfterPriceIncreaseAndOffShelf` 补齐 `userId` 与 `paymentNo` 篡改参数并核对归属与服务端生成凭证。
- **阶段 1 暂未验证项（留待阶段 2）**：
  1. 隔离 MySQL 并发支付与取消的两种获胜顺序（支付先提交 vs 取消先提交，含 `performance_schema` 双等待与 `INNODB_TRX.TRX_SCHEDULE_WEIGHT` 观测）；
  2. 隔离 MySQL 并发重复模拟成功（双独立会话同争 `sales_order.PRIMARY`、凭证生成/更新次数与首笔保留验证）；
  3. 隔离 MySQL 实库跨账号越权（甲请求乙的支付页与支付 POST）、禁用账号与全套非待支付状态 HTTP 防护用例；
  4. 桌面浏览器（`1366×768` 与 `1920×1080`）端到端「下单 → 支付页 → 模拟失败 → 重试成功 → 订单详情」及既有订单/取消/登录流程回归。

## 复跑命令

```sh
cd "/Users/liurenjie/Desktop/软件开发架构平台/MyPetStore-SSM"
env -u PETSTORE_AUTH_REAL_DB -u PETSTORE_CART_REAL_DB -u PETSTORE_ORDER_REAL_DB ./scripts/mvn27 -o -B -ntp clean verify
```

隔离 MySQL 实库测试需在独立非 `3306` 端口与临时数据目录启动开启 `performance_schema` 的 MySQL 8.4 实例，空库仅执行一次原版 `01-schema.sql`，并配置 `PETSTORE_DB_URL`、`PETSTORE_DB_USERNAME`、`PETSTORE_DB_PASSWORD`、`PETSTORE_ORDER_REAL_DB=true`、`PETSTORE_ORDER_TEST_PORT`、`PETSTORE_ORDER_TEST_DATADIR` 后执行：

```sh
env -u PETSTORE_AUTH_REAL_DB PETSTORE_ORDER_REAL_DB=true ./scripts/mvn27 -o -B -ntp -Dtest=ClientOrderMySqlTest test
```
