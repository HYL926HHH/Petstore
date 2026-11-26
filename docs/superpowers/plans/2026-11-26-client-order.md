# MyPetStore 用户端订单实施计划

> 按 `superpowers:executing-plans` 逐任务实施。每个任务独立验收、提交，送同一项目对话内的 Gemini 4 Neon Extra 审查，通过后再进入下一步。

**目标** 从本人整车确认进入待支付订单，支持查询本人订单快照与取消待支付订单并恢复库存。

**架构** Spring MVC 与 Thymeleaf 渲染。Controller 从认证主体取得当前用户 ID、处理请求和临时确认。Service 处理规则、金额与事务，Mapper 用参数化 SQL 访问 MySQL。沿用 JDK 27、Spring Boot 4.1.2、MyBatis-Plus 3.5.18 和现有 Maven 脚本。

**依据** [PRD V1.1](../../../MyPetStore-PRD.pdf) §6.10–§6.13、§8、§14，[课程 SQL](../../../01-schema.sql)、[含演示数据的课程 SQL](../../../02-schema-with-demo.sql)、[客户端 README](../../../MyPetStore-SSM/README.md) 和 [购物车联合验收](../../../MyPetStore-SSM/docs/verification/2026-11-26-cart-integration.md)。

## 阶段 0 核对与回退点

| 项目 | 实查结果 |
| --- | --- |
| 仓库与开工版本 | 仓库根目录 `/Users/liurenjie/Desktop/软件开发架构平台`。开工时 `feat/cart` 与 `origin/feat/cart` 同为 `7408d0d52406cdb963abeaedf8544a1d1684c094`，已跟踪文件干净，原有未跟踪材料留在工作区。 |
| `origin` 与合并基线 | `https://gitee.com/sakura420/petstore`。从远端读取并获取 `master` 的 `b95bfdbb7ca02f5d9c471c9b84c701fccc36d22a`。这是购物车 PR `!3` 合并提交，第二父提交为 `7408d0d`。`git merge-base --is-ancestor` 通过，两者完整代码树一致。 |
| 回退点与分支 | 注释标签 `backup-before-client-order-b95bfdb` 和新分支 `feat/client-order` 均以该合并提交为起点。创建前检查了本地和远端同名引用。 |
| 数据约束 | 两份课程 SQL 的七张表定义逐一相同。订单使用 `sales_order` 与 `sales_order_item`。订单号唯一，明细同单同商品唯一，外键保留人员与商品关联。单价、行金额、总额均为 `DECIMAL(12,2)`。数据库检查五种状态、支付字段与相关时间组合及明细金额。 |
| 现有互斥点 | `CartService.add/update/remove` 已通过 `UserAuthService.lockActiveCustomer` 在事务第一条业务 SQL 锁 `store_user` 主键行。`CartMapper.selectItems` 按用户读库并关联当前商品，改量、移除的 SQL 按条目、本人和版本限定。下单沿用同一用户行互斥点。 |
| 基线构建 | 在客户端以 JDK 27 执行 `env -u PETSTORE_AUTH_REAL_DB -u PETSTORE_CART_REAL_DB -u PETSTORE_ORDER_REAL_DB ./scripts/mvn27 -o -B -ntp clean verify`，99 项通过、0 失败、0 错误、14 项显式实库声明默认跳过。本阶段未运行订单业务测试。 |

## 差异与本轮口径

| 位置 | 差异与处理 |
| --- | --- |
| `ui-reference/Cart.html:171` 与 PRD §4.1、§6.10（PDF 第 8、16 页） | 原型从购物车直接指向 `ListOrders.html`，PRD 要求新增确认页。本轮正式购物车接入 `/checkout`，新建正式 `Checkout.html`，原型保留用于对照。 |
| `ui-reference/ListOrders.html:28,49–53,102–103`、`ViewOrder.html:63,87,114–116` 与 §6.12、§8.3、§14（PDF 第 17、25、37 页） | 原型搜索商品名、使用模拟状态和静态订单，并展示物流、真实渠道、倒计时及售后入口。正式页采用本人数据库订单、完整单号精确查询和五种状态，用成交快照及已有 `MOCK` 支付信息。原型仅作布局参考。 |
| PRD §3.2–§3.3（PDF 第 6 页）与 §6.11（第 16 页） | 独立请求幂等标识分别写为 P2 本期排除与 P1。本轮按用户给定范围采用会话内确认标识与数据库事务来拒绝同一车重复成交。同车只能成交一次仍是 P0。确认标识用于绑定用户看到的页面。 |
| PRD §6.12–§6.14（PDF 第 17–18 页）及 AC-24 | PRD 完整流程含模拟支付及支付与取消竞争。本次分工到结算、下单查询、取消为止。待支付详情显示「模拟支付尚未开放」，历史支付资料照常显示。支付、发货、确认收货、支付与取消竞争留待后续，相关用例单列为未验证。 |

## 路由与参数

所有路由以对应 HTTP 方法和路径登记为 `ProtectedCustomerRoute`，需要 `ROLE_CUSTOMER`。Controller 只用 `@AuthenticationPrincipal CustomerIdentity` 的 ID。表单只读取列出的固定字段，敏感或未知字段不参与计算和授权。POST 沿用 Spring Security 的 CSRF，成功返回 `303` 至 GET。

| 任务 | 路由 | 参数 | 响应 |
| --- | --- | --- | --- |
| 1 | `GET /checkout` | 无 | 本人整车当前数据及本次确认。不可结算返回 `422`，显示具体原因和 `/cart` 入口。 |
| 2 | `POST /orders/create` | `confirmationId`、`receiverName`、`receiverPhone`、`receiverAddress`、`_csrf` | 事务成功后 `303 /orders/detail?id=<新订单主键>`。 |
| 2 | `GET /orders` | 可选 `status`、`orderNo`、`page`、`pageSize` | 本人订单列表、筛选和后端分页。 |
| 2 | `GET /orders/detail` | `id`，必填正 `BIGINT` | 本人订单详情与明细。查不到本人订单统一 `403`。 |
| 3 | `POST /orders/cancel` | `orderId`，必填正 `BIGINT`，以及 `_csrf` | 成功或已处理的重复取消 `303` 至本人详情。其他状态拒绝取消。 |

沿用 `LoginReturnTargets` 限定站内 GET。游客访问 `/checkout` 或 `/orders` 保存路径。订单详情 GET 只保留唯一且合法的正整数 `id`，规范成 `/orders/detail?id=<id>` 并复查该路径权限。非法或缺失详情 ID 的游客回到 `/orders`，已认证的非法参数返回 `400`。匿名下单或取消清掉可能残留的登录回跳目标，沿用 `/main` 兜底。表单及收货字段不进入登录回跳，登录成功只执行 GET。认证后的订单页与结算页沿用 `Cache-Control: no-store`。

| 响应 | 口径 |
| --- | --- |
| `400` | 非法字段、重复参数、超长或分页格式错误。验证过权限与 CSRF 的收货表单回显经校验的合法字段并指出错误。 |
| `403` | 查无本人订单统一提示无权操作，提供 `/orders` 入口。CSRF 失败沿用现有表单校验提示。 |
| `409` | 确认标识已失效、整车变动、任一单价变化或订单状态不允许取消。下单失败提示重新核对，并用最新可取得的整车数据展示更新内容。 |
| `422` | 空车、商品失效或库存不足、金额越界。说明原因并提供 `/cart` 修正入口。 |
| `500` | 技术错误提供通用提示和重试入口。事务失败由异常触发回滚，响应和日志不输出 SQL、原始收货内容或内部堆栈。 |

## 任务 1 · 整车结算确认

**预计文件。** 客户端 `src/main/java/com/mypetstore/order/` 下新增 `OrderRouteConfiguration.java`、`CheckoutController.java`、`CheckoutService.java`、`CheckoutConfirmation.java`、`CheckoutSessionConfirmations.java`、`OrderAmounts.java`、`ShippingInput.java` 与错误处理。修改 `auth/CustomerAccessFilter.java`、`CustomerNavigationAdvice.java`，新增 `templates/Checkout.html`，调整正式 `templates/Cart.html` 和商城样式。新增 `CheckoutMvcTest`、`ClientOrderMySqlTest` 的确认用例，更新购物车入口断言及 README，记录阶段验收。

**接口。** `CheckoutService.prepare(long userId)` 从现有 `CartMapper.selectItems(userId)` 获取本人全车当前行，返回确认展示数据及不可变的 `CheckoutConfirmation`。确认包含 `userId`，其条目记录有 `itemId`、`productId`、`quantity`、`version` 与 `unitPrice`。确认页导航件数从同一批查询结果汇总。`OrderAmounts` 供确认与创建共同使用，以 `setScale(2, RoundingMode.UNNECESSARY)` 检查行金额和总额可无舍入表示为两位小数，要求金额为正且 `≤9999999999.99`。`ShippingInput` 表达校验成功的收货信息，复用 `TextInput.stripWhitespace`，按 Unicode 码点计 `1–50`、`1–30`、`1–255` 字符，电话作为字符串。Controller 负责字段绑定和渲染错误。

- [ ] 用 MVC 和隔离 MySQL 测试锁定空车、任一失效行、单行超限、各行合法但合计超限、恰好金额上限以及本人数据隔离。合法示例 A `32.50×2`、B `18.00×1`，期望 `¥65.00`、`¥18.00`、`¥83.00`。新增前先跑对应测试并记录与基线的差异。
- [ ] 从 `/cart` 的可结算状态接入确认页。GET 用普通 SELECT 重新查询本人整车，校验每行上架、库存充足、数量与金额。只在会话登记临时确认，商城业务表无写入。确认价是读页时的快照，库存仍可被其他事务使用。确认页展示订单商品与收货字段，并显示「下单尚未开放」。本阶段不登记创建订单 POST，收货校验用例直接覆盖规则，真实提交与失败回显在任务 2 接入。
- [ ] Web 层每次呈现有效确认生成独立随机 `confirmationId`，在本登录会话的单一属性保存 ID 与不可变确认，页面使用同一 ID。重新呈现确认覆盖旧确认。空车或失效确认页清理旧确认。会话失效须重新登录和确认。用 `HttpSessionMutexListener` 与 `WebUtils.getSessionMutex` 保护确认的读取、替换与按标识清理，锁只包围这些短操作。提交时需在该会话中读到与当前用户和表单 ID 都相符的同一快照，从匹配点起只使用该不可变快照。收货信息仅在当前 HTTP 请求处理和展示。
- [ ] 在隔离库读 `cart_item`、`product`、`sales_order`、`sales_order_item` 前后快照。多会话验证 GET 会重新读库，同会话两次确认生成不同 ID，另一会话不能取得原确认，失效会话无有效确认。以有效 CSRF 提交未开放的创建路径仍由安全链拒绝。基本构建与实际 GET 验收通过后提交「校验整车和临时确认」，送审暂停。

## 任务 2 · 原子创建与本人查询

**预计文件。** 在 `order/` 新增 `OrderCreateService.java`、`OrderQueryService.java`、`OrderController.java`、`OrderMapper.java`、`OrderProductMapper.java`、`OrderListQuery.java`、状态枚举及持久化投影。扩展 `CartMapper.java` 增加只读条目 ID、商品 ID、数量与版本的本人查询，复用版本条件删除。扩展任务 1 的确认 Controller、错误处理、路由及登录返回目标。新增 `templates/ListOrders.html`、`ViewOrder.html`，接入公共导航的订单入口和 PRD §14 的「我的」默认回到订单，修改 `Checkout.html` 和 README。补充 MVC、`ClientOrderMySqlTest` 与仅测试使用的 `OrderFaultConfiguration`。

**接口与事务。** Web 层按单值读取表单并取出同会话的匹配确认，调用代理入口 `OrderCreateService.create(long userId, CheckoutConfirmation confirmation, ShippingInput shipping)` 返回新订单主键。跳转及清理会话在该调用成功返回之后执行。清理只移除对应用户与本次 ID 的确认，保留并发打开的后续确认。若旧表单匹配失败或业务发现车或价格已改变，返回 `409`。渲染该响应时重读购物车，能结算则显示更新后的内容与新的确认标识，用户重新确认再 POST。无法结算则给出原因与 `/cart` 入口。经过鉴权与 CSRF 校验的失败响应中，校验合法的收货字段在当前响应转义回显。数据库不可用时显示通用重试入口。

- [ ] 让新实库场景覆盖 AC-12 至 AC-17 的订单部分。检查空、超长和重复字段都不写库。篡改价格、总额、用户 ID、角色、状态时，仍按已认证用户和当前数据库产生 `83.00` 的一主两明细。旧确认测试涵盖不同标签页覆盖、会话过期、另一会话加量、新增、删除和同 SKU 删除后重加。单价变化用 `32.50→31.50` 与 `18.00→20.00`，总额仍为 `83.00`，期望逐项比较拒绝并返回新的确认内容。
- [ ] 编写 `@Transactional` 下单入口。从取锁到写完使用同一连接事务。首条业务 SQL 调用 `UserAuthService.lockActiveCustomer(userId)` 锁用户并复查 `CUSTOMER` / `ENABLED`。持锁后查询本人全车，比较整组条目 ID、商品 ID、购买数量和条目版本。写事务在取得用户锁前不启动普通读视图，读取条目禁用缓存并清除本地缓存。DB 锁内账号失效沿用既有异常及 Web 会话清理。
- [ ] 对本次商品按主键升序逐一 `SELECT … FOR UPDATE`，取得当前 `status`、`stock`、`price`、`version` 和 `sku/name/cover_image`。按锁住后每项单价用 `BigDecimal.compareTo` 匹配确认，再检查上架、库存、金额范围。订单号服务端生成，例如 `PS` 加 UUID 的 32 个十六进制字符，课程唯一键兜底。插入 `PENDING_PAYMENT` 主记录，用 MyBatis 生成键回填并检查主键大于 0 及影响一行，再逐条插入全部明细快照。支付字段、取消及后续时间按课程约束留空。`created_at` 与业务取消时间同按 `Asia/Shanghai` 写入，MySQL `DATETIME` 读为 `LocalDateTime`。渲染时仅将快照封面交给现有站内图片回退规则。
- [ ] 对每个商品按已确认数量条件扣减 `stock` 并执行 `version = version + 1`，SQL 条件含主键、锁定版本、可售状态与足量库存。清理时逐条调用 `CartMapper.deleteItem(userId, itemId, expectedVersion)`。每次写入都核对一行，累计清理数量等于本次核对条目数。任一错误抛出事务入口。订单主表、全部明细、全部库存和商品版本、指定购物车条目必须一起提交或一起回滚。
- [ ] 列表 `OrderQueryService` 按本人 ID 加筛选和计数、使用 `ORDER BY created_at DESC, id DESC LIMIT … OFFSET …`。`status` 缺省或 `ALL` 查全部，其他值只允许 `PENDING_PAYMENT`、`PAID`、`SHIPPED`、`COMPLETED`、`CANCELLED`，对应「待支付」「待发货」「已发货」「已完成」「已取消」。`orderNo` 修剪首尾空白，最多 40 字符，空值无条件，按完整值 `=` 与状态联合查询。`page` 默认 1，32 位合法整数小于 1 归一，格式错误和溢出 `400`。`pageSize` 默认 10，必须在 `1–50`。使用 `long` 计算偏移量，超过末页显示空结果与有效页链接，翻页保留筛选与 `pageSize`。覆盖 AC-30，包括同一创建时间按 ID 排序和查询账号切换。
- [ ] 详情主记录和明细查询都带本人范围。只读事务内读一致的结果。从主记录显示实际业务时间、收货快照与总额，从 `sales_order_item` 显示名称、封面、单价、数量与行金额快照。待支付金额标「应付」，已支付历史状态展示「教学模拟支付」、保存的凭证和时间，金额标「已模拟支付」，已取消显示取消时间。用授权失败与未知 ID 的相同 `403`、历史商品改名/改价/换封面/下架的快照比对、文本转义与 CSRF 断言覆盖 AC-18、AC-19、AC-31 的本轮部分。
- [ ] 真实 MySQL 比对 A 库存 `12→10`、版本 `7→8`，B 库存 `8→7`、版本 `3→4`，订单 `83.00`、两快照行 `65.00` 和 `18.00`，已核对条目清理。任一商品下架或不足时全表相关快照不变。分别实际执行写主记录后、扣首项后、删完本次条目后抛异常，验证主表、明细、库存、商品版本和车全部等于提交前。
- [ ] 两个独立会话、各已确认同一车，数据库协调连接在两请求等同一用户主键锁后释放。期望一单、一次扣减，后到请求失败。另按「加购先拿用户锁」与「下单先拿用户锁」复现交错。加购先提交时旧确认被拒且保留新条目。下单先提交时后续加购属于新车并保留。记录实际锁等待、响应和 SQL 快照，验收后提交「原子创建订单并查询本人快照」，送审暂停。

## 任务 3 · 取消待支付订单并恢复库存

**预计文件。** 新增 `OrderCancellationService.java`，扩展订单路由、`OrderController.java`、`OrderMapper.java`、`OrderProductMapper.java`、`LoginReturnTargets.java` 与 `templates/ViewOrder.html`。新增取消测试和验收记录，完善 README。

**接口与事务。** Controller 按认证用户调用独立代理入口 `OrderCancellationService.cancel(long userId, long orderId)`。详情仅在 `PENDING_PAYMENT` 提供带 CSRF 的 POST 表单，并说明此操作关闭订单并返还库存。新取消和已处理的重复请求均 `303` 至本人详情。详情读取到数据库状态 `CANCELLED` 时显示「取消已处理」及数据库的首次取消时间。

- [ ] 用 MVC 和隔离 MySQL 用例覆盖 AC-18、AC-21–23。本次含合法、已取消、已支付与后续状态、他人或不存在、无效 CSRF、下架恢复、溢出、故障回滚和同时取消。
- [ ] 事务第一条业务查询按 `id` 与 `user_id` 锁 `sales_order` 主键行 `FOR UPDATE`。这里采用订单行互斥，现有账号可用性检查由安全过滤链执行。查不到本人行统一 `403`。锁后读到 `CANCELLED` 直接返回已处理，不执行更新。其他非 `PENDING_PAYMENT` 状态拒绝。未来模拟支付同样先锁本人订单、再复查状态。
- [ ] 从本人订单已保存的 `sales_order_item` 读取商品和数量，按商品主键升序逐个锁当前 `product` 行。明细缺失或商品缺失按技术错误回滚。以 `long` 校验数据库现值与应返数量之和不超过有符号 `INT` 上限 `2147483647`。条件更新本人订单为 `CANCELLED`，同时写首次 `cancelled_at`，限定 `status = 'PENDING_PAYMENT'` 并检查影响一行。按明细增加当前库存并递增商品版本，校验版本、库存边界及每次影响行数。下架状态保留。订单收货、金额、快照明细与购物车全字段保持。
- [ ] 创建两明细完好的待支付单。隔离夹具在取消前改变其中一个商品的库存或下架状态，验证每项按当前库存增量恢复。再用顺序重复和两独立会话同订单并发取消，验证库存和版本仅恢复一次，首次取消时间保持；顺序重复验收跨数据库时间精度。测试协调连接按本人订单行取锁，观察两请求等待同一 `sales_order` 主键后释放。恢复第一项库存后注入异常，核对独立连接看到待支付、取消时间仍空、两商品库存与版本均等于取消前。
- [ ] 运行相关测试与全量构建。Chrome 在隔离库实际走「购物车 → 确认 → 下单 → 我的订单 → 取消」，并回归目录、登录和购物车。按 PRD 检查 `1366×768` 与 `1920×1080` 桌面布局。保存脱敏状态码、路由和必要数据库对照，提交「取消待支付订单并恢复库存」，送审暂停。

## 实库与发布约定

- 延续购物车取证方法。使用独立 MySQL 8.4 实例、临时数据目录、独立 socket 和非 3306 回环端口，在空实例仅导入一次原版 `01-schema.sql`。以 `PETSTORE_ORDER_REAL_DB=true` 显式启用 `ClientOrderMySqlTest`，用 `PETSTORE_ORDER_TEST_PORT` 与 `PETSTORE_ORDER_TEST_DATADIR` 核对 `@@port`、规范 `@@datadir` 及 `LOWER(DATABASE()) = 'mypetstore'`，并拒绝 3306，全部通过才写夹具。
- 测试故障注入仅在 `src/test`，使用 MyBatis `Executor.update` 拦截器在指定语句 `proceed()` 成功影响预期行后抛异常。按映射语句与第几次执行触发，直接调用 Spring 容器中的真实 Service 代理。测试方法不包外层事务。失败后以独立连接查询实际已提交状态。生产代码无注入开关。
- 并发使用独立登录会话与真实 HTTP 请求。协调连接先锁指定主键行，联查 `performance_schema.data_lock_waits`、`data_locks`、`threads`，核对两个不同事务、线程在等待协调连接已授予的同库同表同主键记录锁，确认重叠再释放。记录两个响应、最终状态、库存及版本。顺序重提与并发结果各自保留。
- 每个任务记录实际操作、预期、结果、缺口和脱敏的数据库对照。普通构建使用 `./scripts/mvn27 -o -B -ntp clean verify`，独立实库以 `-Dtest=ClientOrderMySqlTest` 运行。先用 `-Dtest=CheckoutMvcTest,CartReadMvcTest` 或相应订单 MVC 套件验收新增入口。仅在验收并检查暂存差异后提交。本阶段提交计划文档。
- 最终审查通过后正常推送 `feat/client-order` 与 `backup-before-client-order-b95bfdb` 到已确认的 `origin`，核对分支头、标签对象及标签解析提交，再向 Gitee `master` 发起 PR。保留本地提交、标签和用户原有文件。远端不可用时记录原因与待办状态。
