# MyPetStore 用户端教学模拟支付实施计划

**目标** 在现有 `MyPetStore-SSM` 订单基线上实现用户端教学模拟支付（模拟支付页、明确成功/失败动作、首次凭证与时间保存、结果展示及与取消订单的并发互斥验证），不引入真实支付、回调、流水表、失败历史、退款、发货、确认收货或自动关单，不修改课程表结构、技术栈及已有下单/取消主逻辑。

**架构** 沿用 Spring MVC、Thymeleaf、MyBatis-Plus、MySQL 8.4 与 Spring Security。Controller 从 `@AuthenticationPrincipal CustomerIdentity` 取当前用户 ID、手工校验固定参数并组织视图与 `303` 重定向（不绑定完整订单实体）；Service 经 Spring 事务代理完成归属校验、状态迁移、重复提交幂等、凭证与时间生成（不依赖 `HttpSession`、模板或请求对象）；Mapper 使用参数化 SQL 按 `(user_id, id)` 限定读写与锁，复用 `OrderMapper.lockOwnedOrder` 使支付与取消争用同一条 `sales_order` 主键记录锁。

**依据** [PRD V1.1](../../../MyPetStore-PRD.pdf) FR-P-01、FR-O-03、FR-O-04、第 8 章、AC-18、AC-19、AC-20、AC-24、§11.3、§13–§14；[课程 SQL](../../../01-schema.sql)；[含演示数据 SQL](../../../02-schema-with-demo.sql)；[客户端 README](../../../MyPetStore-SSM/README.md)；[订单取消与联合验收](../../../MyPetStore-SSM/docs/verification/2026-11-27-client-order-cancel.md)。

## 阶段 0 · 订单基线核对

| 项目 | 实查结果 |
| --- | --- |
| 工作区与开工状态 | `/Users/liurenjie/Desktop/软件开发架构平台`。开工时本地位于 `feat/client-order`，HEAD 为 `3ce59c03218f157e2f0e5724ea000f89e389ba96`（`feat(order): 取消待支付订单并恢复库存`），与 `origin/feat/client-order` 同步。已跟踪文件干净；工作区原有 5 项无关未跟踪文件/目录全部原样保留，不暂存、不清理。 |
| `origin` 与合并基线 | `origin` 为 `https://gitee.com/sakura420/petstore`（课程仓库）。经 `git ls-remote origin` 与 `git fetch origin master` 核实，远端 `master` 为 `44651152841ce96e743073f39fe226687f63eeab`（`!4 feat(order): 实现用户端整车结算、订单查询与取消`，`Merge: b95bfdb 3ce59c0`）。`git merge-base --is-ancestor 3ce59c0... 4465115...` 为真，且两提交完整代码树 `git diff --stat` 为空（逐字一致）。 |
| 基线标签与功能分支 | 确认本地与远端均无同名引用后，在 `44651152841ce96e743073f39fe226687f63eeab` 创建注释标签 `backup-before-mock-payment-4465115`（标签对象 `9de965dc365f227796a4c6de7ce6b539748f971b`），并从该提交创建并切换至分支 `feat/mock-payment`。 |
| 课程 SQL 核对 | `01-schema.sql` 与 `02-schema-with-demo.sql` 的 `sales_order` 及 `sales_order_item` 定义完全一致。`sales_order` 包含 `total_amount DECIMAL(12,2)`、`payment_method VARCHAR(16)`（ASCII 区分大小写）、`payment_no VARCHAR(40)`（`UNIQUE KEY uk_order_payment_no`）、`paid_at DATETIME`；CHECK 约束 `ck_order_payment_info` 强制 `PENDING_PAYMENT`/`CANCELLED` 支付三字段全空，`PAID`/`SHIPPED`/`COMPLETED` 为 `MOCK` + 非空 `payment_no` + 非空 `paid_at`；`ck_order_time_sequence` 强制 `paid_at >= created_at`。 |
| 基线构建验证 | 以 JDK 27 运行 `./scripts/mvn27 -o -B -ntp clean verify`，171 项测试声明中 **136 项通过、0 失败、0 错误、35 项显式实库声明默认跳过**，`BUILD SUCCESS`。 |

## 文档与代码核对（无主流程冲突）

| 位置 | 核对发现与本轮口径 |
| --- | --- |
| 原型 `ViewOrder.html` 与 PRD §4.1、FR-P-01、§13 | 原型缺少独立 `Payment.html`，并包含自动关单倒计时、静态地址、MasterCard/UPS 与运费优惠。本轮严格按 PRD 新增正式 `Payment.html`，移除倒计时/渠道输入，仅展示数据库订单号、固定人民币两位小数总额与「教学模拟支付，不涉及真实资金」。 |
| 现有 `ViewOrder.html:68`、`ClientOrderMySqlTest.java:300`、`MyPetStore-SSM/README.md:14` | 上一阶段在待支付详情页保留了「模拟支付尚未开放」占位文案。本轮替换为进入 `GET /orders/payment?id=<id>` 的真实入口并保留原有取消表单，同步更新对应测试断言与 README。 |
| `02-schema-with-demo.sql:640` 的 `CONCAT('MOCK-', order_no)` 与 `VARCHAR(40)` | 课程 SQL 限制 `payment_no VARCHAR(40)` 且全局唯一。若对任意长达 40 字符的 `order_no` 拼前缀可能越界；本轮按 BR-13 由服务端独立生成 `"MOCK-" + UUID(32位小写十六进制)`（固定 37 字符 ≤ 40），不依赖最大编号加一或客户端输入，满足唯一键与长度约束。 |

## 拟用路由与请求防护

在 `OrderRouteConfiguration` 新增 `PAYMENT_PATH = "/orders/payment"`，按 HTTP 方法分别注册两条 `ProtectedCustomerRoute`（均要求 `ROLE_CUSTOMER`），统一复用 `CustomerAccessFilter` 启用客户复查、Spring Security CSRF 与 `Cache-Control: no-store`。

| 路由 | 方法与参数 | 职责与响应口径 |
| --- | --- | --- |
| `GET /orders/payment` | `id`（必填单值正 `BIGINT`） | **只读**查询本人订单（仅调用 `OrderMapper.selectOwnedOrder`，不加锁、不查商品表或明细表）。`id` 非法/缺失/重复/溢出返回 `400`；查无本人订单返回统一 `403`（与不存在相同响应体，不泄露任何订单字段）；订单非 `PENDING_PAYMENT` 返回 `409`（不渲染支付表单，提供 `/orders` 入口）；本人 `PENDING_PAYMENT` 返回 `200` 渲染 `Payment.html`，展示 `order_no`、只取 `sales_order.total_amount` 的人民币两位小数金额、「教学模拟支付，不涉及真实资金」，以及两个独立带 `_csrf` 的表单（「模拟支付成功」`outcome=SUCCESS`、「模拟支付失败」`outcome=FAILURE`，仅提交 `orderId` 和 `outcome`，不提交金额）。 |
| `POST /orders/payment` | `orderId`（必填单值正 `BIGINT`）、`outcome`（必填单值，严格仅接受 `SUCCESS` 或 `FAILURE`）、`_csrf` | 忽略任何额外提交的金额、用户 ID、角色、状态、支付方式、凭证或时间字段。参数非法返回 `400`（不进 Service/DB）；缺/错 CSRF 返回 `403`；未登录（带有效 CSRF）进入 `LoginReturnTargets` 清除旧回跳并跳转 `/login`，登录后跳转 `/main`，**绝不自动重放支付 POST**。进入事务后，成功/失败/重复成功均写入一次性 `RedirectAttributes` Flash 提示并返回 `303 /orders/detail?id=<orderId>`；查无本人订单返回统一 `403`；状态冲突返回 `409`；写入异常/唯一键冲突/死锁/超时回滚并返回 `500`（带 `/orders` 入口，不泄露内部信息，绝不显示支付成功）。 |

### 配套集成点

- **`LoginReturnTargets`**：仅在受保护 GET `commence` 分支增加 `PAYMENT_PATH` 规范化处理（合法正整数 `id` 记为 `/orders/payment?id=<id>`，忽略多余查询参数；缺失/非法 `id` 回退 `/orders`）；不放行 `publicTarget`；`POST /orders/payment` 自动命中受保护 POST 分支清理回跳，永不重放。
- **`CustomerNavigationAdvice`**：纳入 `OrderPaymentController`。`GET /orders/payment` 渲染通用页头时执行一次本人购物车徽标查询；`POST /orders/payment` 仅按方法+路径（`POST` + `PAYMENT_PATH`）跳过徽标查询，避免多余数据库交互。
- **`OrderErrorHandler`**：纳入 `OrderPaymentController`、新增 `OrderPaymentRejected` 异常处理，并将 `PAYMENT_PATH` 加入 `unavailable(...)` 的订单错误页分支，确保 `500` 返回 `/orders` 入口而非 `/checkout`。
- **`ViewOrder.html` 与 `OrderController.orderDetail`**：本人 `PENDING_PAYMENT` 详情把「模拟支付尚未开放」替换为指向 `/orders/payment?id=<id>` 的真实入口，保留 `<details>` 取消订单表单；`PAID`/`SHIPPED`/`COMPLETED`/`CANCELLED` 不提供支付或取消入口。详情页只读查库后，仅在当前数据库状态与 Flash 提示语义一致时展示本次操作提示（`PENDING_PAYMENT` 展示失败提示，`PAID` 展示首次成功或已处理提示），刷新页面后不残留失败历史，仍由数据库真实字段展示「待发货」「已模拟支付」「教学模拟支付」、凭证与时间。

## 支付与取消的锁定方式与事务设计

### 统一行锁与无死锁顺序

- **支付事务 `OrderPaymentService.submit(long userId, long orderId, PaymentOutcome outcome)`**：通过 Spring `@Transactional` 代理进入独立事务，第一条业务 SQL 直接复用现有 `OrderMapper.lockOwnedOrder(userId, orderId)`：
  ```sql
  SELECT status, created_at AS createdAt
  FROM sales_order
  WHERE id = #{orderId} AND user_id = #{userId}
  FOR UPDATE
  ```
  该方法已配置 `@Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)`。MySQL InnoDB 按主键 `PRIMARY` 对该订单行加排他记录锁 `X,REC_NOT_GAP` 并执行当前读，始终读取最新已提交状态。
- **与取消事务 `OrderCancellationService.cancel` 的互斥**：
  - 取消事务保持现有实现不变：第一步同样调用 `OrderMapper.lockOwnedOrder(userId, orderId)` 锁同一条 `sales_order` 主键行，若为 `PENDING_PAYMENT` 再按 `product_id ASC` 锁 `product` 返库。
  - 支付事务**仅持有这一把 `sales_order` 主键记录锁**，不锁 `store_user`、不查也不锁 `product`、`sales_order_item` 或 `cart_item`。
  - 两者共享的唯一锁对象即同一条 `sales_order` 主键行且均位于事务第一步，无锁序环路。

### 锁内状态迁移规则

| 锁后读到的最新状态 | 提交动作 | 数据库写入 | 返回结果 |
| --- | --- | --- | --- |
| `null`（不存在或不属于本人） | `SUCCESS` / `FAILURE` | 无写入 | 抛 `OrderPaymentRejected(ORDER_UNAVAILABLE)` -> `403` |
| `PENDING_PAYMENT` | `FAILURE` | 无写入（支付三字段保持 `NULL`，不写失败历史，不改库存） | `PaymentResult.FAILED` -> `303 /orders/detail?id=<id>`（提示失败，可重试或取消） |
| `PENDING_PAYMENT` | `SUCCESS` | 执行一次条件更新：`UPDATE sales_order SET status = 'PAID', payment_method = 'MOCK', payment_no = #{paymentNo}, paid_at = #{paidAt}, updated_at = #{paidAt} WHERE id = #{orderId} AND user_id = #{userId} AND status = 'PENDING_PAYMENT'`，检查影响行数 `== 1`。时间复用 `OrderTimeConfiguration` 的 `Asia/Shanghai` 时钟截断整秒且不早于 `createdAt`。 | `PaymentResult.PAID` -> `303 /orders/detail?id=<id>`（展示待发货、已模拟支付、凭证与时间） |
| `PAID` | `SUCCESS` | 无写入（不重新生成凭证、不执行 `UPDATE`，保留首次 `payment_no`/`paid_at`/`updated_at`） | `PaymentResult.ALREADY_PAID` -> `303 /orders/detail?id=<id>`（提示已处理） |
| `PAID` | `FAILURE` | 无写入 | 抛 `OrderPaymentRejected(STATE_CONFLICT)` -> `409` |
| `CANCELLED` / `SHIPPED` / `COMPLETED` | `SUCCESS` / `FAILURE` | 无写入 | 抛 `OrderPaymentRejected(STATE_CONFLICT)` -> `409` |

## 阶段划分与验收计划

### 阶段 1 · 支付主流程

- 新增 `OrderPaymentController`、`OrderPaymentService`、`OrderPaymentRejected`、`PaymentOutcome`、`PaymentResult`、`PaymentNumberGenerator`、`templates/Payment.html`，并按上文接入路由、Mapper 条件更新、错误处理、回跳、导航、详情页和样式。
- 新增 `OrderPaymentMvcTest` 覆盖参数校验、CSRF、越权 `403`、非待支付 `409`、GET 只读、忽略篡改字段、登录回跳与匿名 POST 不重放、数据库故障 `500` 及 Flash 状态交叉校验。
- 在隔离 MySQL 8.4.10 中验收：
  1. **失败 → 成功 → 间隔时间重复成功**：真实下单生成两明细待支付订单，验证失败无凭证、成功写入 `PAID` / `MOCK` / 唯一 `payment_no` / 首次 `paid_at`、间隔时钟再提交重复成功时 `payment_no`/`paid_at`/`updated_at` 完全不变，三次操作商品库存和版本始终不变。
  2. **时钟边界与异常回滚**：验证同秒与时钟回拨场景下 `paid_at == updated_at == created_at`；通过测试期 `PaymentNumberGenerator` 覆盖验证 `uk_order_payment_no` 唯一键冲突回滚、通过 `OrderFaultConfiguration` 验证写后异常回滚，独立自动提交连接核对订单仍为 `PENDING_PAYMENT` 且支付字段全空。
  3. **金额快照（AC-19）**：下单后在隔离库涨价并下架商品，验证支付页、成功提交和详情页仍以原 `sales_order.total_amount` 为准且可完成模拟支付，额外提交的 `totalAmount`/`amount`/`price` 无效。
- 跑通常规构建与相关实库测试后提交 `feat(payment): 实现订单教学模拟支付`，送审通过后再进入阶段 2。

### 阶段 2 · 并发与联合验收

在隔离 MySQL 8.4.10（独立非 3306 端口、临时数据目录、开启 `performance_schema`、空库仅导入一次 `01-schema.sql`、测试方法不包外层事务、结果通过独立连接查询核对 `sales_order`、`sales_order_item`、`product`、`cart_item`）中复用 `ClientOrderMySqlTest` 的协调连接与 `performance_schema` 锁等待验证机制：

#### 1. 两种并发竞争顺序（AC-24）

前置：用真实 HTTP 下单创建包含两条商品明细的待支付订单（A `32.50×2`，下单后 `10:v8`；B `18.00×1`，下单后 `7:v4`；总额 `83.00`；本人购物车已空）。使用同一买家的两个独立登录 HTTP 会话（分别持各自 Session Cookie 与有效 CSRF token），其中支付会话预先打开 `GET /orders/payment?id=<id>`，取消会话预先打开 `GET /orders/detail?id=<id>`。协调连接开启事务执行 `SELECT CONNECTION_ID() FROM sales_order WHERE id = ? FOR UPDATE` 持有该订单主键排他记录锁。

| 顺序 | 同步与入队方式 | 预期双方响应 | 独立连接核对四表最终结果 |
| --- | --- | --- | --- |
| **支付先提交** | 先异步发送 `POST /orders/payment`（`SUCCESS`），联查 `performance_schema.data_lock_waits` / `data_locks` / `threads` 确认 **1** 个独立事务/线程等待 `sales_order.PRIMARY`（`X,REC_NOT_GAP`）锁；再异步发送 `POST /orders/cancel`，确认 **2** 个不同事务、**2** 个不同线程同时等待同一主键锁，且释放前双方未完成、四表保持初始快照；随后提交协调连接释放行锁。 | 支付 `303 /orders/detail?id=<id>`（详情展示「待发货」「已模拟支付」、凭证与时间，无支付/取消表单）；取消 `409`（提示仅待支付可取消）。 | `sales_order`：`status='PAID'`、`payment_method='MOCK'`、唯一 `payment_no`、非空 `paid_at == updated_at`、`cancelled_at IS NULL`、`total_amount=83.00`；`sales_order_item` 不变；`product` 保持 `10:v8` 与 `7:v4`（**不返还库存、不递增版本**）；`cart_item` 保持为空。 |
| **取消先提交** | 先异步发送 `POST /orders/cancel` 并确认 **1** 个等待；再异步发送 `POST /orders/payment`（`SUCCESS`）并确认 **2** 个不同事务、**2** 个不同线程等待同一 `sales_order.PRIMARY` 锁，释放前双方未完成、四表快照不变；随后提交协调连接释放行锁。 | 取消 `303 /orders/detail?id=<id>`（详情展示「已取消」「取消已处理」、取消时间，无支付/取消表单）；支付 `409`（拒绝支付冲突提示）。 | `sales_order`：`status='CANCELLED'`、非空 `cancelled_at == updated_at`、**`payment_method`/`payment_no`/`paid_at` 均为 `NULL`**、`total_amount=83.00`；`sales_order_item` 不变；`product` 精确恢复一次为 `12:v9` 与 `8:v5`；`cart_item` 保持为空（不回填购物车）。 |

#### 2. 并发重复成功、越权防护与全链路回归

- **并发重复模拟成功**：两个独立会话同时发送 `POST /orders/payment`（`SUCCESS`），配合 `FixtureClock.tickSecondsFrom` 使每次时钟读取递增 1 秒；通过协调连接与 `performance_schema` 确认 2 个不同事务/线程等待同一 `sales_order.PRIMARY` 记录锁后释放。断言双方均返回 `303 /orders/detail?id=<id>`，数据库仅写入第一笔的唯一 `payment_no` 与首次 `paid_at`（`updated_at == paid_at`），两商品库存与版本保持 `10:v8`、`7:v4`。
- **越权与请求防护（AC-18 等）**：在隔离 MySQL 用真实 HTTP 验证甲持有效会话与 CSRF 访问乙的 `GET /orders/payment?id=...` 及提交 `POST /orders/payment`（`SUCCESS`/`FAILURE` + 篡改 `userId`/`role`/`totalAmount`）均返回与不存在 ID 完全一致的 `403`、不泄露乙的任何信息且数据库不变；覆盖未登录、禁用账号、缺/错 CSRF、非法 `outcome`、已取消/已发货/已完成订单及已支付订单提交 `FAILURE`。
- **浏览器端到端与既有流程回归**：在隔离临时库启动应用，桌面浏览器（`1366×768` 与 `1920×1080`）走通「下单 → 支付页 → 模拟失败 → 重试成功 → 订单详情」，核对支付后不再显示支付或取消入口；回归订单列表筛选分页、待支付取消、重复取消与登录退出；保存脱敏验证记录至 `MyPetStore-SSM/docs/verification/2026-11-27-client-mock-payment.md` 及复跑命令。
- 通过后提交 `test(payment): 验证模拟支付与取消的事务竞争`，送审通过后核对远程备份与推送（最终由审查员确认并按约定发起远端 PR）。
