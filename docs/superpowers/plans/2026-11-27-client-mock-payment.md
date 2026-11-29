# MyPetStore 用户端教学模拟支付实施计划

**目标** 在现有 `MyPetStore-SSM` 订单基线上实现用户端教学模拟支付（模拟支付页、明确成功/失败动作、首次凭证与时间保存、结果展示及与取消订单的并发互斥验证），不引入真实支付、回调、流水表、失败历史、退款、发货、确认收货或自动关单，不修改课程表结构、技术栈及已有下单/取消主逻辑。

**架构** 沿用 Spring MVC、Thymeleaf、MyBatis-Plus、MySQL 8.4 与 Spring Security。Controller 从 `@AuthenticationPrincipal CustomerIdentity` 取当前用户 ID、手工校验固定参数并组织视图与 `303` 重定向（不绑定完整订单实体）；Service 经 Spring 事务代理完成归属校验、状态迁移、重复提交幂等、凭证与时间生成（不依赖 `HttpSession`、模板或请求对象）；Mapper 使用参数化 SQL 按 `(user_id, id)` 限定读写与锁，复用 `OrderMapper.lockOwnedOrder` 使支付与取消在 `sales_order.PRIMARY` 主键记录锁上串行。

**依据** [PRD V1.1](../../../MyPetStore-PRD.pdf) FR-P-01、FR-O-03、FR-O-04、第 8 章、AC-18、AC-19、AC-20、AC-24、§11.3、§13–§14；[课程 SQL](../../../01-schema.sql)；[含演示数据 SQL](../../../02-schema-with-demo.sql)；[客户端 README](../../../MyPetStore-SSM/README.md)；[订单取消与联合验收](../../../MyPetStore-SSM/docs/verification/2026-11-27-client-order-cancel.md)。

## 阶段 0 · 订单基线核对

| 项目 | 实查结果 |
| --- | --- |
| 工作区与开工状态 | `/Users/liurenjie/Desktop/软件开发架构平台`。开工时本地位于 `feat/client-order`，HEAD 为 `3ce59c03218f157e2f0e5724ea000f89e389ba96`（`feat(order): 取消待支付订单并恢复库存`），与 `origin/feat/client-order` 同步。已跟踪文件干净；工作区原有 5 项无关未跟踪文件/目录全部原样保留，不暂存、不清理。 |
| `origin` 与合并基线 | `origin` 为 `https://gitee.com/sakura420/petstore`（课程仓库）。经 `git ls-remote origin` 与 `git fetch origin master` 核实，远端 `master` 为 `44651152841ce96e743073f39fe226687f63eeab`（`!4 feat(order): 实现用户端整车结算、订单查询与取消`，`Merge: b95bfdb 3ce59c0`）。`git merge-base --is-ancestor 3ce59c0... 4465115...` 为真，且两提交完整代码树 `git diff --stat` 为空（逐字一致）。 |
| 基线标签与功能分支 | 确认本地与远端均无同名引用后，在 `44651152841ce96e743073f39fe226687f63eeab` 创建本地注释标签 `backup-before-mock-payment-4465115`（标签对象 `9de965dc365f227796a4c6de7ce6b539748f971b`，阶段 4 核对远端后再推送），并从该提交创建并切换至分支 `feat/mock-payment`。 |
| 课程 SQL 核对 | `01-schema.sql` 与 `02-schema-with-demo.sql` 的 `sales_order` 及 `sales_order_item` 定义完全一致。`sales_order` 包含 `total_amount DECIMAL(12,2)`、`payment_method VARCHAR(16)`（ASCII 区分大小写）、`payment_no VARCHAR(40)`（`UNIQUE KEY uk_order_payment_no`）、`paid_at DATETIME`；CHECK 约束 `ck_order_payment_info` 强制 `PENDING_PAYMENT`/`CANCELLED` 支付三字段全空，`PAID`/`SHIPPED`/`COMPLETED` 为 `MOCK` + 非空 `payment_no` + 非空 `paid_at`；`ck_order_time_sequence` 强制 `paid_at >= created_at`。 |
| 基线构建验证 | 以 JDK 27 运行 `./scripts/mvn27 -o -B -ntp clean verify`，171 项测试声明中 **136 项通过、0 失败、0 错误、35 项显式实库声明默认跳过**，`BUILD SUCCESS`。 |

## 文档与代码核对（无主流程冲突）

| 位置 | 核对发现与本轮口径 |
| --- | --- |
| 原型 `ViewOrder.html` 与 PRD §4.1、FR-P-01、§13 | 原型缺少独立 `Payment.html`，并包含自动关单倒计时、静态地址、MasterCard/UPS 与运费优惠。本轮严格按 PRD 新增正式 `Payment.html`，移除倒计时/渠道输入，仅展示数据库订单号、固定人民币两位小数总额与「教学模拟支付，不涉及真实资金」。 |
| 现有 `ViewOrder.html:68`、`ClientOrderMySqlTest.java:300`、`MyPetStore-SSM/README.md:14` | 上一阶段在待支付详情页保留了「模拟支付尚未开放」占位文案。本轮替换为进入 `GET /orders/payment?id=<id>` 的真实入口并保留原有取消表单，同步更新对应测试断言与 README。 |
| `02-schema-with-demo.sql:640` 的 `CONCAT('MOCK-', order_no)` 与 `VARCHAR(40)` | 课程 SQL 限制 `payment_no VARCHAR(40)` 且全局唯一。若对任意长达 40 字符的 `order_no` 拼前缀可能越界；本轮按 BR-13 由服务端独立生成 `"MOCK-" + UUID(32位小写十六进制)`（固定 37 字符 ≤ 40），不依赖最大编号加一或客户端输入，满足唯一键与长度约束。 |

## 拟用路由、请求防护与提示契约

在 `OrderRouteConfiguration` 新增 `PAYMENT_PATH = "/orders/payment"`，按 HTTP 方法分别注册两条 `ProtectedCustomerRoute`（均要求 `ROLE_CUSTOMER`），统一复用 `CustomerAccessFilter` 启用客户复查、Spring Security CSRF 与 `Cache-Control: no-store`。

| 路由 | 方法与参数 | 职责、查询边界与响应口径 |
| --- | --- | --- |
| `GET /orders/payment` | `id`（必填单值正 `BIGINT`） | 完整请求中由 `CustomerAccessFilter` 复查 `store_user` 启用客户状态，由 `CustomerNavigationAdvice` 查询一次 `cart_item` 徽标；**支付业务查询本身只读调用 `OrderMapper.selectOwnedOrder(userId, orderId)` 读 `sales_order`**，不加行锁、不查 `product` 或 `sales_order_item`。`id` 非法/缺失/重复/溢出返回 `400`（未进入支付查询）；查无本人订单返回统一 `403`（与不存在相同响应体，不泄露任何订单字段）；本人订单非 `PENDING_PAYMENT` 返回 `409`（不渲染支付表单，提供 `/orders` 入口）；本人 `PENDING_PAYMENT` 返回 `200` 渲染 `Payment.html`，展示 `order_no`、只取 `sales_order.total_amount` 的人民币两位小数金额、「教学模拟支付，不涉及真实资金」，以及两个独立带 `_csrf` 的表单（「模拟支付成功」`outcome=SUCCESS`、「模拟支付失败」`outcome=FAILURE`，仅提交 `orderId` 和 `outcome`，不提交金额）。 |
| `POST /orders/payment` | `orderId`（必填单值正 `BIGINT`）、`outcome`（必填单值，严格仅接受 `SUCCESS` 或 `FAILURE`）、`_csrf` | 忽略任何额外提交的金额、用户 ID、角色、状态、支付方式、凭证或时间字段。缺/错 CSRF 返回 `403`；未登录（带有效 CSRF）进入 `LoginReturnTargets` 清除旧回跳并跳转 `/login`，登录后跳转 `/main`，**绝不自动重放支付 POST**。通过安全链后，`CustomerNavigationAdvice` 仅对 `POST /orders/payment` 跳过 `cart_item` 徽标查询；若 `orderId` 或 `outcome` 非法，直接返回 `400`，**不调用 `OrderPaymentService`，不执行任何订单、商品或购物车 SQL**。进入事务后，成功/失败/重复成功按下方一次性关联 Flash 契约返回 `303 /orders/detail?id=<orderId>&notice=<一次性服务端随机键>`；查无本人订单返回统一 `403`；状态冲突返回 `409`。 |

### 配套集成点与错误边界

- **`LoginReturnTargets`（入口登记 + 登录成功端复查）**：
  - **`commence`**：仅在受保护 GET 分支为 `PAYMENT_PATH` 增加规范化处理——将单值正 `BIGINT` `id`（去除前导零、丢弃多余查询参数）保存为 `/orders/payment?id=<id>`；缺失、非正、溢出或重复 `id` 统一保存为 `/orders`。带有效 CSRF 的匿名 `POST /orders/payment` 命中既有受保护 POST 分支，调用 `clearReturnTarget(request)` 清除旧回跳并跳 `/login`，登录后回 `/main`，绝不重放 POST。
  - **`protectedGetForTarget`**：与 `ORDER_DETAIL_TARGET` 并列，新增严格校验 `/orders/payment?id=<正BIGINT>` 的受保护 GET 目标识别并返回 `protectedGet(PAYMENT_PATH)`，由 `onAuthenticationSuccess` 复查当前主体权限后回跳该地址。
  - **`publicTarget`**：保持现有公开路由白名单不变，绝不放行 `/orders/payment`（手工访问 `/login?returnTo=/orders/payment?id=7` 登录后回 `/main`）。
- **Flash 归属与一次性 `notice` 关联契约**：
  - 为区分同一 Session 内同一订单不同次提交的「模拟支付失败」「首次模拟支付成功」与「支付已处理」，并支持正常跟随 `303` 与串行刷新，`POST /orders/payment` 在 Service 返回 `PaymentResult`（`PAID` / `ALREADY_PAID` / `FAILED`）后，由 Controller 生成不透明服务端随机关联键 `notice`（如 32 位随机 hex，本身不承载业务语义），将 `PaymentResult` 存入 Spring MVC 默认 `SessionFlashMapManager` 的 `FlashMap`，并以 `303 See Other` 重定向到 `/orders/detail?id=<orderId>&notice=<token>`（绑定当前 Session、`targetRequestPath=/orders/detail` 与 `targetRequestParams={id, notice}`）。
  - `GET /orders/detail` 始终优先从 `OrderQueryService.detail(userId, orderId)` 重新读库渲染订单状态、金额、支付方式、凭证与时间；仅当存在由当前请求匹配到的 Input Flash `PaymentResult`，且与数据库当前最新 `order.status()` 一致时，才展示对应短暂提示：
    - `FAILED` 仅在数据库当前 `status == PENDING_PAYMENT` 时显示「模拟支付失败，订单仍为待支付，可重新支付或取消。」；
    - `PAID` 仅在数据库当前 `status == PAID` 时显示「模拟支付成功，订单已转为待发货。」；
    - `ALREADY_PAID` 仅在数据库当前 `status == PAID` 时显示「支付已处理，已保留首次支付凭证与时间。」。
  - **默认 `SessionFlashMapManager` 边界与降级语义**：URL 中的 `notice` 仅用于关联当次提交，Controller 不信任、不校验报错、也不回显该值。正常跟随 `303` 时，同会话反序打开不同 `notice` 的两个标签页各自命中对应提示，普通 `/orders/detail?id=<id>`、其他订单和其他会话均取不到提示，串行刷新后提示清空；手工伪造 `notice` 或失败后订单已被其他请求支付/取消时均不渲染过时提示。同时明确 Spring 7.0.10 默认 `AbstractFlashMapManager` 的并发与参数边界：其在会话锁外先匹配、会话锁内再删除，且查询匹配采用「包含预期参数值」（附加额外或重复 `notice` 参数也可能命中），因此本教学场景仅将其定位为提交关联与短暂提示，**不承诺同一带 `notice` 链接被并发打开时的严格单次消费**（允许同一链接并发请求重复显示或提示被提前消费）；每次详情的真实业务状态、金额、凭证、时间及提示适用性均继续查库验证。游客访问 `/orders/detail?id=7&notice=...` 仍由 `LoginReturnTargets` 规范化为 `/orders/detail?id=7`。
- **`CustomerNavigationAdvice`**：纳入 `OrderPaymentController`。`GET /orders/payment` 渲染通用页头时执行一次本人购物车徽标查询；`POST /orders/payment` 按方法+路径（`"POST".equals(method) && PAYMENT_PATH.equals(path)`）跳过徽标查询。
- **异常与 500 路由边界**：
  - `OrderErrorHandler` 纳入 `OrderPaymentController`、处理 `OrderPaymentRejected`（`ORDER_UNAVAILABLE -> 403`、`STATE_CONFLICT -> 409`），并将 `PAYMENT_PATH` 加入 `unavailable(...)` 的订单分支：订单/支付业务查询、写入故障、唯一键冲突、死锁、锁超时或导航徽标数据访问异常，统一返回 `500` 订单错误页并提供 `/orders` 入口，不泄露 SQL/堆栈，绝不显示支付成功。
  - 认证过滤器 `CustomerAccessFilter` 复查 `store_user` 发生的数据库异常，继续沿用既有 `LoginResponses.accessUnavailable` 返回认证错误页（`500`），不改动现有认证过滤链。
- **`ViewOrder.html`**：本人 `PENDING_PAYMENT` 详情把「模拟支付尚未开放」替换为指向 `/orders/payment?id=<id>` 的真实入口，保留 `<details>` 取消订单表单；`PAID`/`SHIPPED`/`COMPLETED`/`CANCELLED` 不渲染支付入口和取消表单。

## 支付与取消的锁定方式与事务设计

### 共享串行点、缓存语义与索引锁说明

- **支付事务 `OrderPaymentService.submit(long userId, long orderId, PaymentOutcome outcome)`**：通过 Spring `@Transactional` 代理进入独立事务（Service 不依赖 `HttpSession`、模板或 Servlet 请求对象），第一条业务 SQL 直接复用现有 `OrderMapper.lockOwnedOrder(userId, orderId)`：
  ```sql
  SELECT status, created_at AS createdAt
  FROM sales_order
  WHERE id = #{orderId} AND user_id = #{userId}
  FOR UPDATE
  ```
  该方法配置 `@Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)`：`useCache = false` 针对 MyBatis 二级缓存，`flushCache = TRUE` 使执行此锁定查询前清空当前 `SqlSession` 一级缓存，确保读取数据库当前行而非缓存旧值。
- **与取消事务 `OrderCancellationService.cancel` 的互斥与锁边界**：
  - 取消事务保持现有实现不变：第一步同样执行 `OrderMapper.lockOwnedOrder(userId, orderId)`，若为 `PENDING_PAYMENT` 再按 `product_id ASC` 锁 `product` 返库。
  - 两业务的**共享串行点**是同一条 `sales_order.PRIMARY` 排他记录锁（`X,REC_NOT_GAP`）。支付事务不锁 `store_user`、不查也不锁 `product`、`sales_order_item` 或 `cart_item`，与取消之间不存在锁顺序环路。
  - 当支付执行条件 `UPDATE` 修改 `status` 与 `payment_no` 时，除已持有的 `sales_order.PRIMARY` 排他记录锁外，InnoDB 还会按 MySQL 8.4 加锁规则在相关次级索引（如 `idx_order_status_created`、`uk_order_payment_no`）上获取必要的次级索引记录锁/唯一性检查锁，并在当前事务提交或回滚时一并释放。

### 锁内状态迁移规则

| 锁后读到的最新状态 | 提交动作 | 数据库写入 | 返回结果 |
| --- | --- | --- | --- |
| `null`（不存在或不属于本人） | `SUCCESS` / `FAILURE` | 无写入 | 抛 `OrderPaymentRejected(ORDER_UNAVAILABLE)` -> `403` |
| `PENDING_PAYMENT` | `FAILURE` | 无写入（支付三字段保持 `NULL`，`updated_at` 不变，不写失败历史，不改库存） | `PaymentResult.FAILED` -> `303 /orders/detail?id=<id>&notice=<token>` |
| `PENDING_PAYMENT` | `SUCCESS` | 执行一次条件更新：`UPDATE sales_order SET status = 'PAID', payment_method = 'MOCK', payment_no = #{paymentNo}, paid_at = #{paidAt}, updated_at = #{paidAt} WHERE id = #{orderId} AND user_id = #{userId} AND status = 'PENDING_PAYMENT'`，检查影响行数 `== 1`。时间复用 `OrderTimeConfiguration` 的 `Asia/Shanghai` 时钟截断整秒且不早于 `createdAt`。 | `PaymentResult.PAID` -> `303 /orders/detail?id=<id>&notice=<token>` |
| `PAID` | `SUCCESS` | 无写入（不调用凭证生成器、不执行 `UPDATE`，保留首次 `payment_no`/`paid_at`/`updated_at`） | `PaymentResult.ALREADY_PAID` -> `303 /orders/detail?id=<id>&notice=<token>` |
| `PAID` | `FAILURE` | 无写入 | 抛 `OrderPaymentRejected(STATE_CONFLICT)` -> `409` |
| `CANCELLED` / `SHIPPED` / `COMPLETED` | `SUCCESS` 或 `FAILURE` | 无写入 | 抛 `OrderPaymentRejected(STATE_CONFLICT)` -> `409` |

## 阶段划分与验收计划

### 阶段 1 · 支付主流程

- **代码交付**：新增 `OrderPaymentController`、`OrderPaymentService`、`OrderPaymentRejected`、`PaymentOutcome`、`PaymentResult`、`PaymentNumberGenerator`（服务端唯一凭证生成接口，默认实现返回 `"MOCK-" + UUID(32位小写十六进制)`）、`templates/Payment.html`；扩展 `OrderRouteConfiguration`、`OrderMapper`（新增 `markPendingOrderPaid`，保持 `lockOwnedOrder` 兼容，零改动 `OrderCancellationService` 与 `OrderCancellationMvcTest`）、`OrderErrorHandler`、`OrderController`、`LoginReturnTargets`、`CustomerNavigationAdvice`、`ViewOrder.html`、`catalog.css` 与 `MyPetStore-SSM/README.md`。
- **MVC 验收（`OrderPaymentMvcTest`）**：
  - 路由与防护：GET/POST 参数 `400`（已鉴权 POST 的 `400` 断言未调用 `OrderPaymentService` 且与 `OrderMapper`/`OrderProductMapper`/`CartMapper` 无交互）、CSRF 缺失/错误 `403`、非待支付 `409`、越权/不存在同体 `403`、GET 只读且不查商品/明细、忽略篡改字段。
  - 登录回跳：同一 `MockHttpSession` 完成匿名 GET → `POST /login` → 核对 `302 Location`，覆盖规范化合法 ID（`/orders/payment?id=00015&amount=0.01` → `/orders/payment?id=15`）、缺失/非法/重复 ID 回 `/orders`、公开 `returnTo=/orders/payment?id=15` 回 `/main`、带有效 CSRF 的匿名 `POST /orders/payment` 清掉旧回跳并在登录后回 `/main`（绝不重放 POST）。
  - Flash 归属与 500 边界：真实跟随 `303 Location`，验证区分不同次提交、正常跟随 `303` 与串行刷新（同会话双标签页反序打开不同 `notice` 各自命中首次成功/已处理、普通 `/orders/detail?id=<id>` 不取提示、跨订单/跨会话不串、串行刷新后清空、失败后订单状态被改为 `PAID`/`CANCELLED` 时不渲染失败提示）；验证业务/导航 DB 故障经 `OrderErrorHandler` 返回 `500` 带 `/orders` 入口，以及 `CustomerAccessFilter` 账号复查故障沿用认证 `500` 错误页。
- **隔离 MySQL 8.4.10 主流程与回滚验收**：
  1. **失败 → 成功 → 间隔时间重复成功（AC-20）**：真实下单生成两明细待支付订单；执行 `FAILURE` 后用独立连接比对 `sales_order` 整行（含 `updated_at` 与支付三字段为空）、`sales_order_item`、`product`、`cart_item` 均与提交前逐字段相等，并跟随 `303` 确认失败提示与重试/取消入口；再执行 `SUCCESS` 确认 `PAID`/`MOCK`/唯一 `payment_no`/`paid_at == updated_at`，跟随 `303` 确认详情显示「待发货」「已模拟支付」、凭证与时间且无支付/取消入口；推进测试时钟后再提交 `SUCCESS`，确认跟随 `303` 提示已处理，且独立连接查四表全字段（含 `payment_no`、`paid_at`、`updated_at`、库存和版本）完全不变。
  2. **金额与明细快照（AC-19）**：下单后在隔离库涨价、改名、换封面并下架商品，验证 `GET /orders/payment`、提交 `POST /orders/payment`（夹带伪造 `totalAmount`/`amount`/`price`/`userId`/`paymentNo`）及成功详情仍以原 `sales_order.total_amount` 成交并展示原 `sales_order_item` 成交明细快照，数据库中主表金额与全部明细快照均未变化。
  3. **时钟边界与异常回滚**：
     - 同秒与时钟回拨场景：`paid_at == updated_at == created_at`；
     - **写后异常回滚（`OrderFaultConfiguration.AfterWriteFault`）**：因 `AfterWriteFault` 使用 `ThreadLocal`，复用现有取消回滚用例做法，在测试线程 `arm(OrderMapper.class, "markPendingOrderPaid", 1)` 并直接调用 Spring 注入的真实 `OrderPaymentService` 代理（`finally` 清理规则），验证捕获 `InjectedWriteFailure` 后，通过预先借出的独立自动提交连接对比操作前后的 `sales_order` 整行（含 `updated_at`、`status='PENDING_PAYMENT'`、支付三字段全空）、`sales_order_item`、`product`（库存与版本）、`cart_item` 逐字段相等；
     - **唯一键冲突回滚（`uk_order_payment_no`）**：通过测试配置 `@Primary` 可编程 `PaymentNumberGenerator`（线程安全、不依赖 `ThreadLocal`，`@AfterEach` 重置）返回另一笔已支付订单已占用的 `payment_no`，经真实 HTTP `POST /orders/payment` 验证返回 `500`（提供 `/orders` 入口、不泄露内部 SQL/异常文案、绝不显示支付成功），并由独立连接对比操作前后的四表全字段（含 `sales_order` 整行及 `updated_at`、明细、库存与版本、购物车）完全不变。
- 通过后提交 `feat(payment): 实现订单教学模拟支付`，送审通过后再进入阶段 2。

### 阶段 2 · 并发与联合验收

在隔离 MySQL 8.4.10（独立非 3306 端口、临时数据目录、开启 `performance_schema`、空库仅导入一次 `01-schema.sql`、测试方法不包外层事务、结果均由独立连接查询核对 `sales_order`、`sales_order_item`、`product`、`cart_item`）中验收：

#### 1. 两种并发竞争顺序（AC-24）

前置：用真实 HTTP 下单创建至少两条商品明细的待支付订单（A `32.50×2`，下单后 `10:v8`；B `18.00×1`，下单后 `7:v4`；总额 `83.00`；本人购物车已空）。使用同一买家的两个独立登录 HTTP 会话（分别持各自 Session Cookie 与有效 CSRF token），支付会话先读 `GET /orders/payment?id=<id>`，取消会话先读 `GET /orders/detail?id=<id>`。协调连接开启事务执行 `SELECT CONNECTION_ID() FROM sales_order WHERE id = ? FOR UPDATE` 持 `sales_order.PRIMARY` 排他记录锁。

- **双等待观测与 MySQL 8.4 CATS 实际调度权重验证**：
  - 按指定顺序先发第一请求，联查 `performance_schema.data_lock_waits`、`data_locks` 与 `threads` 确认 **1** 个等待事务/线程（记录其 `REQUESTING_ENGINE_TRANSACTION_ID`）；再发第二请求，确认 **2** 个不同 `REQUESTING_ENGINE_TRANSACTION_ID` 和 **2** 个不同 `REQUESTING_THREAD_ID` 同时以 `X,REC_NOT_GAP` 等待协调连接持有的 `sales_order.PRIMARY`（`LOCK_DATA = <id>`）。
  - 释放协调连接前，按上述两笔等待事务的 `REQUESTING_ENGINE_TRANSACTION_ID` 查询 `INFORMATION_SCHEMA.INNODB_TRX.TRX_SCHEDULE_WEIGHT` 核对实际调度权重相等（不预设固定数值，并记录观测到的实际权重与事务 ID）；同时断言两异步 HTTP 请求均未完成且四表快照不变。
  - 释放后仍以**硬断言指定方向的实际赢家**、双方 `303`/`409` 响应与四表快照为通过标准并记录实际赢家；若实库观测中无法获得稳定等权，双等待继续作为同一主键行真实竞争证据，另以仅测试生效的同步点分别控制两个获胜方向并核对各自 `303`/`409` 与四表结果。

| 顺序 | 预期双方响应与实际赢家断言 | 独立连接核对四表最终结果 |
| --- | --- | --- |
| **支付先提交** | 硬断言实际赢家为支付：支付返回 `303 /orders/detail?id=<id>&notice=<token>`（跟随 GET 展示「待发货」「已模拟支付」、凭证与时间，无支付/取消表单）；取消返回 `409`（提示仅待支付可取消）。 | `sales_order`：`status='PAID'`、`payment_method='MOCK'`、唯一 `payment_no`、非空 `paid_at == updated_at`、`cancelled_at IS NULL`、`total_amount=83.00`；`sales_order_item` 不变；`product` 保持 `10:v8` 与 `7:v4`（**不返还库存、不递增版本**）；`cart_item` 保持为空。 |
| **取消先提交** | 硬断言实际赢家为取消：取消返回 `303 /orders/detail?id=<id>`（跟随 GET 展示「已取消」「取消已处理」、取消时间，无支付/取消表单）；支付返回 `409`（拒绝支付冲突提示）。 | `sales_order`：`status='CANCELLED'`、非空 `cancelled_at == updated_at`、**`payment_method`/`payment_no`/`paid_at` 均为 `NULL`**、`total_amount=83.00`；`sales_order_item` 不变；`product` 精确恢复一次为 `12:v9` 与 `8:v5`；`cart_item` 保持为空（不回填购物车）。 |

#### 2. 并发重复模拟成功、越权防护与全链路回归

- **并发重复模拟成功**：两个独立登录会话同时发送 `POST /orders/payment`（`SUCCESS`），由协调连接持 `sales_order.PRIMARY` 锁并通过 `performance_schema` 确认 2 个不同事务与线程同时等待同一主键锁且四表不变后释放。测试夹具配置：① 可区分序列的 `PaymentNumberGenerator`（依次提供 `MOCK-CONCURRENT-1-...`、`MOCK-CONCURRENT-2-...` 并计数调用次数）；② `FixtureClock.tickSecondsFrom(firstTime)`（每次读时钟递增 1 秒）；③ 记录 `OrderMapper.markPendingOrderPaid` 实际执行次数。释放后硬断言：
  - 双方均返回带各自一次性 `notice` 的 `303 /orders/detail?id=<id>&notice=<token>`；
  - 两个会话各自跟随自己的 `303` 执行 `GET`，**恰好一个展示「模拟支付成功」提示、另一个展示「支付已处理」提示**，且两者展示的凭证与时间相同；
  - 独立连接查库核对：数据库中 `payment_no` 严格等于首次生成的 `MOCK-CONCURRENT-1-...`、`paid_at == updated_at == firstTime`（保留首笔数据），`PaymentNumberGenerator` 调用次数与 `markPendingOrderPaid` 更新次数均为 **1**，`sales_order_item`、`product`（`10:v8` 与 `7:v4`）、`cart_item` 全部不变。
- **越权与请求防护（AC-18 等）**：隔离 MySQL 真实 HTTP 验证甲持有效会话与 CSRF 访问乙的 `GET /orders/payment?id=...` 及提交 `POST /orders/payment`（`SUCCESS`/`FAILURE` + 篡改 `userId`/`role`/`totalAmount`）均返回与不存在 ID 完全一致的 `403`、不泄露乙的任何订单信息，独立连接核对操作前后四表（含 `sales_order` 整行及 `updated_at`）完全不变；另验证未登录、禁用账号、缺/错 CSRF、非法 `outcome`、已取消/已发货/已完成订单及已支付订单提交 `FAILURE` 均无法支付。
- **浏览器端到端与既有流程回归**：在隔离临时库启动应用，桌面浏览器（`1366×768` 与 `1920×1080` 视口）走通「下单 → 支付页 → 模拟失败 → 重试成功 → 订单详情」，核对支付后详情不再提供支付或取消入口；回归订单列表筛选分页、待支付取消、重复取消和登录退出；记录脱敏证据、AI 偏差/修正复验记录及复跑命令至 `MyPetStore-SSM/docs/verification/2026-11-27-client-mock-payment.md`。
- 通过后提交 `test(payment): 验证模拟支付与取消的事务竞争`，送审通过后核对远程备份与推送（最终由审查员确认并按约定发起远端 PR）。
