# 用户端数据库购物车实施计划

目标是在现有商品详情和客户认证上接入数据库购物车。车页展示本人的条目、实时商品信息、金额和整车结算条件。结算入口显示「结算尚未开放」。

架构沿用 JDK 27、Spring Boot 4.1.2、Spring MVC、Thymeleaf、MyBatis-Plus 和 MySQL。Controller 从已认证主体取得用户 ID，Service 处理规则与事务，Mapper 访问课程七表中的 `store_user`、`cart_item` 和 `product`。

## 阶段 0 核对

| 依据 | 本轮落实范围 |
| --- | --- |
| PRD §4.3、FR-G-03、FR-C-01，PDF 第 9、13、14–15 页 | 详情按商品 ID 加购，同账号同商品累加。车和徽标从数据库取数，徽标含失效条目的件数。游客徽标为 0，先登录再从商品 GET 重新确认加购。 |
| PRD FR-C-02，PDF 第 15 页 | 修改数量和移除校验归属与旧版本。空车提供选购入口，整车有失效条目时显示原因与处理入口。 |
| PRD BR-01、BR-04 至 BR-06、BR-12 和 §8.2，PDF 第 23–24 页 | 服务端决定身份与归属。单种 1–99 件，最多 20 种 SKU。购物车跨会话持久化，金额由当前商品价计算。 |
| PRD §8.5 和 AC-08 至 AC-11、AC-17，PDF 第 26、31–32 页 | 写购物车前锁用户主键行，重复加购验证累加值，绝对修改和移除验证版本。AC-17 覆盖购物车并发部分。 |
| 课程 SQL `01-schema.sql` 与 `02-schema-with-demo.sql` | 七表 DDL 一致。`store_user.id` 是 InnoDB 主键。`cart_item` 有自增主键、`UNIQUE(user_id,product_id)`、两个 `RESTRICT` 外键、数量 `1–99` 和 `version >= 0` 的 CHECK，初始版本为 `0`。这套 DDL 可直接使用，20 种限制由 Service 保证。 |
| 课程 SQL 的 `product` | `price` 为 `DECIMAL(12,2)`，`stock` 非负。`DRAFT` 表示下架，`ON_SALE` 且库存为 0 表示售罄。购物车读取当前产品数据。 |

资料依据为《MyPetStore PRD》V1.1 学生实施基线、课程实验指导书、客户端 README 和两份课程 SQL。指导书将购物车、订单和支付列为实验模块，本轮交付按阶段停在购物车与结算条件。正式 `Product.html` 当前禁用加购，正式导航当前显示固定的 0。`CustomerAccessFilter` 的导航识别范围目前是 `/main`、`/category` 和 `/product`，车页需接入相同的身份展示。 [PRD](../../../MyPetStore-PRD.pdf) · [实验指导书](../../../《软件开发架构平台》实验指导书2025级_实验一.doc) · [客户端 README](../../../MyPetStore-SSM/README.md) · [01-schema.sql](../../../01-schema.sql) · [02-schema-with-demo.sql](../../../02-schema-with-demo.sql)

| 差异位置 | 对本轮的影响 |
| --- | --- |
| `ui-reference/Cart.html` 与 `ui-reference/js/store.js` 使用固定徽标、静态商品、美元、勾选、运费、优惠，以及通向 `ListOrders.html` 的结算链接。PRD §13 的页面改造表和 FR-C-02 要求整车与当前数据库金额。 | 保留原型供对照。正式车页复用现有目录页样式，使用自己的 Thymeleaf 模板、人民币与数据库数据。结算路径等 Checkout 接入后再开放。 |
| PRD FR-C-02 描述有效整车进入 Checkout，本轮明确将 Checkout 留到后续。 | 车页展示条目与金额是否满足整车结算条件，操作区显示「结算尚未开放」。 |
| PRD §8.2、BR-12 和课程 SQL 的 `sales_order.total_amount`、`sales_order_item.line_amount` 都限制待写入的订单金额范围。购物车的 `BigDecimal` 金额可能大于 `DECIMAL(12,2)` 可保存的上限。 | 车页保留完整金额，并在合计大于 `9999999999.99` 时标记金额超出结算范围。金额上限用于整车条件判断。金额变动由后续 Checkout 重新查询核验。 |

本轮限于已登录客户的整车操作。课程 SQL、管理端、订单、库存扣减、支付、游客购物车、账号合并、勾选、立即购买和附加费用属于范围外。 [原型购物车](../../../MyPetStore-SSM/src/main/resources/ui-reference/Cart.html) · [原型脚本](../../../MyPetStore-SSM/src/main/resources/ui-reference/js/store.js)

### Git 与基线证据

- 仓库根目录为 `/Users/liurenjie/Desktop/软件开发架构平台`。开工时 `feat/user-auth` 指向 `573eac5f1ce538f0fc0a40813b0a3b49b44bebd7`，暂存区和已跟踪文件无差异。已有未跟踪的历史验收附件、软著材料和个人文档留在工作区。
- `origin` 与上一轮用户确认的课程 Gitee 仓库一致。实际查询并获取到远端默认分支 `master` 的 `a69dc67b7294ca282124e2f5a5b3a18ba418b8a7`。它是登录 PR #2 的合并提交，包含验收提交 `a02d69a`，代码树与 `573eac5` 相同。由该合并提交创建注释标签 `backup-before-cart-a69dc67` 和 `feat/cart`。 [远端确认记录](2026-11-23-product-browse-main.md) · [课程仓库](https://gitee.com/sakura420/petstore)
- 在客户端运行 `env -u PETSTORE_AUTH_REAL_DB ./scripts/mvn27 -o -B -ntp clean verify`。构建退出码为 0，79 项测试通过，0 失败、0 错误，2 项既有的隔离 MySQL 测试默认跳过。构建仍报告 Lombok 和 Mockito 警告。本机已识别 MySQL 8.4.10 和 Chrome 158.0.8127.88，实际购物车验收从后续阶段开始。
- 阶段 0 修订时重跑基线构建，测试数与结果一致。在仅开放本次临时 Unix socket 的 MySQL 8.4.10 实例导入原版 `01-schema.sql`，用一个合成 `store_user` 行做锁等待探测。协调连接持锁时，两个客户端对同一主键执行 `SELECT … FOR UPDATE`。联表查询观测到两个不同事务同时以 `X,REC_NOT_GAP` 等待同一主键行，阻塞方都是协调连接的同一个已授予行锁。协调事务提交后，两个客户端均完成。在后续阶段用相同观测方法验证真实购物车请求。

## 接口

四条路由随对应阶段注册精确的 `ProtectedCustomerRoute`，要求 `ROLE_CUSTOMER`。Controller 使用小范围的表单字段和 `@AuthenticationPrincipal CustomerIdentity`。

| 请求 | 表单字段 | 结果 |
| --- | --- | --- |
| `GET /cart` | 无 | 200 渲染 `Cart.html`。游客进入登录，认证后返回 `/cart`。 |
| `POST /cart/items/add` | `productId`、`quantity`、CSRF | 增量。事务成功后 303 到 `/cart#cart-product-<productId>`，锚点定位刚加购的商品。 |
| `POST /cart/items/update` | `itemId`、`quantity`、`version`、CSRF | 绝对数量。事务成功后 303 到 `/cart` 并刷新条目版本与金额。 |
| `POST /cart/items/remove` | `itemId`、`version`、CSRF | 移除本人匹配版本的条目。事务成功后 303 到 `/cart`。 |

每个必填业务字段只接受一个由 ASCII 数字组成的十进制整数。ID 是正 `BIGINT`，版本是非负 `BIGINT`，数量为 `1–99`。加购回跳中的片段只用服务端校验后的商品 ID 定位。页面在 `GET /cart` 重新从数据库取条目、数量和金额。登录 Session 沿用现有认证、CSRF 和站内返回所需状态。

| 响应 | 触发条件与反馈 |
| --- | --- |
| 302 | 需要重新登录。若过滤器通过后，写事务锁内复查发现账号禁用、角色变化或账号不存在，结束事务并回滚。Web 层复用既有的身份清理，清空 `SecurityContext`，失效本端旧 Session 和 `PETSTORE_USER_SESSION` Cookie，再跳到 `/login`。 |
| 400 | 已认证请求的字段格式错误、缺失、重复或数值超出输入范围，提示修正输入。 |
| 403 | 按条目 ID 与当前用户 ID 查不到行时统一显示「无法操作该购物车条目，请返回购物车刷新后重试」并提供 `/cart` 入口。此规则覆盖他人条目、未知 ID、另一会话已删除和删除后重新加购的旧 ID。查询与响应只使用当前用户范围。CSRF 失败仍使用安全链的表单校验提示。 |
| 409 | 锁后查到仍存在的本人条目且版本不符，显示「购物车已变化，请刷新后重试」及 `/cart` 入口。 |
| 422 | 加购商品不存在或不可售、可用库存不足、累加后超过 99、或新增超过 20 种，提示业务限制并提供返回链接。 |
| 500 | 数据库访问故障、锁异常，或持锁校验通过后写入影响的行数异常，返回通用错误页和重试入口。 |

游客可从详情页走现有的 `GET /login?returnTo=…`，返回目标由服务端构造为 `/product?id=…`。匿名 POST 先由安全链校验 CSRF。对校验通过的加购 POST，`LoginReturnTargets.commence` 使用 `getParameterValues("productId")` 取值，严格要求恰好一个、全为 ASCII 数字且可解析为大于 0 的 `long`。将解析后的标准数字拼成 `/product?id=<id>`，再走原有站内 GET 返回校验。对 ID 缺失、非法或重复的加购 POST，以及匿名改量、移除 POST，主动移除当前匿名 Session 中残留的 `RETURN_TARGET`，登录后回到 `/main`。对 `GET /cart` 则保留现有受保护 GET 回跳机制。登录后的用户在返回页重新填写并提交数量。

## 关键调用链

1. **身份。** `UserAuthService.authenticate` 用数据库账号的 `id` 创建 `CustomerIdentity`。`UserAuthSecurityConfig` 注册方法与路径，`CustomerAccessFilter` 在业务处理前复查角色和启用状态。车 Controller 将主体 ID 作为 `userId` 传给 Service。Mapper 的列表、徽标和条目定位都用这个 ID 过滤。 [UserAuthService.java](../../../MyPetStore-SSM/src/main/java/com/mypetstore/auth/UserAuthService.java) · [CustomerAccessFilter.java](../../../MyPetStore-SSM/src/main/java/com/mypetstore/auth/CustomerAccessFilter.java) · [LoginReturnTargets.java](../../../MyPetStore-SSM/src/main/java/com/mypetstore/auth/LoginReturnTargets.java)
2. **读取。** `CartService.loadCart(userId)` 查询本人的 `cart_item JOIN product`，保留所有商品状态，按条目 ID 稳定排序。复用 `CatalogImageResolver`。逐项用 `BigDecimal` 计算当前价小计，合计只累加有效项。行状态依次判定下架、售罄、库存不足或有效。`GET /cart` 直接用这批条目的数量和渲染徽标。`CustomerNavigationAdvice` 只在首页、分类和详情的身份复查成功后额外查询本人 `SUM(quantity)`，数据库异常由现有商城错误处理返回 500。游客显示 0。条目、价格和可结算状态随本次请求读库，验收时核对已登录页面的缓存头。 [导航片段](../../../MyPetStore-SSM/src/main/resources/templates/catalog/fragments.html) · [封面解析](../../../MyPetStore-SSM/src/main/java/com/mypetstore/catalog/CatalogImageResolver.java)
3. **事务。** `CartService.add`、`update`、`remove` 由 Controller 经 Spring 代理进入写事务。第一条 SQL 按 `store_user.id` 执行 `SELECT … FOR UPDATE` 复核 `CUSTOMER`、`ENABLED`。复核失败时抛出可区分的运行时异常，回滚后由 Web 层按 302 契约复用过滤器的会话清理和 `LoginReturnTargets`。用户行在空车时仍存在。同账号后到请求在取锁后再读条目和计数。Filter 的普通查询在写事务外，事务内的第一条普通读发生在取得用户锁后，即使使用 MySQL 默认 `REPEATABLE READ` 也在持锁后建立快照。锁定查询和事务内购物车查行及计数使用 `useCache = false` 与 `flushCache = TRUE`，让这些 SQL 每次实际到库。加购和改量按商品主键使用 `FOR SHARE` 读取库存和状态，持锁到事务结束。未来下单同样先锁用户、再处理本人的数据库车。 [MyBatis 本地缓存](https://mybatis.org/mybatis-3/java-api#local-cache) · [Mapper 缓存选项](https://mybatis.org/mybatis-3/sqlmap-xml.html#select)
4. **合并与版本。** 加购先在锁内确认商品存在且为 `ON_SALE`。按锁后读到的数量算累加值，同时校验 `≤ 99` 和 `≤ 当前库存`。新增条目前核对当前 SKU 数，20 种含失效条目。合并使用读到的条目版本条件写入并递增版本。改量与移除先按条目 ID 和本人用户 ID 查询，查不到按统一的 403 响应，查到但版本不同按 409 响应。改量核对归属及版本后才校验 `ON_SALE` 和库存，下架或售罄条目仍可移除。改量和移除 SQL 均以 `id = #{itemId} AND user_id = #{userId} AND version = #{expectedVersion}` 为条件，其中版本来自表单。更新 SQL 自增版本，新增使用自增条目 ID。用户锁串行化写入，版本校验保护操作人打开页面时看到的状态。任何计划写入须正好影响 1 行，行数异常则按技术错误回滚。 [cart_item DDL](../../../01-schema.sql)

整车具备条件要求车非空、每条商品仍可按当前数量购买，而且有效商品合计在订单金额表示范围内。库存不足的上架条目可降至库存允许的数量。「商品合计」与「应付总额」均以人民币 `¥` 展示有效条目行小计之和，保留两位小数。失效行标明未计入合计，操作区显示「结算尚未开放」。整车条件随读库重新计算，作为后续结算的服务层输入。

## 文件与验收顺序

以下 Java 文件位于 `MyPetStore-SSM/src/main/java/com/mypetstore/`。每一阶段独立验证、提交并交由 Agent HUD 的 Antigravity `Gemini 4 Neon (XHigh)` 审查，通过后停在该阶段的交付点。

| 阶段 | 预计修改文件 | 本阶段应验收的结果 |
| --- | --- | --- |
| 1 本人查询与徽标 | 新增 `cart/CartController.java`、`cart/CartRouteConfiguration.java`、`cart/CartService.java`、`cart/CartMapper.java`、`cart/CartItemRow.java`、`cart/CartView.java`、`templates/Cart.html`。接入 `auth/CustomerAccessFilter.java`、`auth/CustomerNavigationAdvice.java`、`templates/catalog/fragments.html`、`static/css/catalog.css` 及相关测试。 | `CartReadMvcTest` 验证游客登录回 `/cart`、空车链接、本人数据、三类失效理由、合计、徽标及查询失败。隔离 MySQL 用两账号验证列表、价格与总件数。核对 `/cart` 仅用一次列表查询读取购物车数据，登录后的商品浏览页徽标查询故障返回 500。 |
| 2 加入与合并 | 新增 `cart/CartItemController.java`、`cart/CartOperationException.java`、`auth/CustomerSessionInvalidation.java`、写操作查询投影和 `CartMySqlTest`。扩充 `CartMapper`、`CartService`、路由配置、认证 Mapper、Service、Filter 与 `LoginReturnTargets`，以及 `templates/Product.html` 和 `templates/cart/request-error.html`。 | 验证真实 CSRF、GET 无业务写入、合法匿名 POST 只返回商品 GET，以及先访问 `/cart` 后提交缺失、非法或重复商品 ID 的有效 CSRF 匿名 POST，登录后回 `/main`。用隔离 MySQL 验证 `2 + 3` 得到一行 `5` 且版本增加，覆盖 0、负数、小数、100、合并超过 99 或库存、第 21 种、满 20 种时给已有项加量和失效项计入种类。对被拒请求记录车和版本不变。 |
| 3 改量、移除与整车条件 | 扩充 `CartItemController`、`CartRouteConfiguration`、`CartService`、`CartMapper`、`CartView`、`templates/Cart.html`、购物车错误页、登录返回处理和测试。 | 绝对数量更新自增版本，非法 0 保持原行，三类失效行可移除，库存不足可降量。另一会话改量或加购递增版本后，旧版本改量与移除均得 409，即使商品也已下架。另一会话删除、删除后重加的旧 ID 请求、未知 ID 与跨账号请求均得一致 403 和刷新入口。核对新条目与他人条目数据不受影响。检查匿名改量与移除清除旧回跳目标，核对整车条件、金额展示及「结算尚未开放」。 |
| 4 联合验收与发布 | 完善 `MyPetStore-SSM/src/test/java/com/mypetstore/cart/CartMySqlTest.java`、客户端 README 和客户端 `docs/verification/` 下的当轮验收记录。 | 完成重登、第二浏览器、应用重启、两账号隔离、三组真实并发、价格与状态变化、完整浏览器流程、商品与认证回归。记录命令、预期、实际、提交和脱敏的数据库对照。审查通过后推送分支与标签、核对远端引用，并向 Gitee `master` 提交 PR。 |

### 真实 MySQL 与浏览器证据

- 在专用临时数据目录、独立 socket 和非共享 TCP 端口运行 MySQL 8.4，使用原版 `01-schema.sql` 初始化该实例的空库。启用 `performance_schema`，用 `PETSTORE_CART_REAL_DB=true` 单独开启 `CartMySqlTest`。写入测试夹具前核验 `LOWER(DATABASE()) = 'mypetstore'`、`@@port` 与本次端口一致且不为 3306、`@@datadir` 的规范路径与本次临时目录一致。任一检查失败立即停止。用 BCrypt 创建两个可实际登录的客户和至少 21 种测试商品，准备空车、失效商品及高价边界。应用通过既有数据源环境变量使用该实例，沿用 `scripts/mvn27`、`scripts/run-local`。
- 阶段 2 用隔离 MySQL 复现锁内身份复查。协调连接在事务内禁用账号或修改角色，让持有效 Session 和 CSRF 的请求通过读取提交态的 Filter 复查，再等待用户行锁。确认实际等待后提交账号变更，验证请求回滚、跳转 `/login`、旧会话失效和车数据不变。用空车测试账号同法验证账号被删除的情况。
- 用独立登录会话和独立数据库连接提交三组并发请求。协调连接先以 `FOR UPDATE` 持有目标用户行。两个工作请求同时发起，在协调连接释放前，以 `ENGINE` 和请求、阻塞锁 ID 将 `performance_schema.data_lock_waits` 与 `data_locks` 关联。单次查询确认两个不同的 `REQUESTING_ENGINE_TRANSACTION_ID` 和不同线程均在等待，且各自的事务 ID 均不同于协调连接持有的事务 ID。所请求锁是本测试库 `store_user` 的 `PRIMARY` 记录锁，`LOCK_MODE = 'X,REC_NOT_GAP'`、`LOCK_STATUS = 'WAITING'`、`LOCK_DATA` 为本测试用户的 ID。以阻塞锁的 `GRANTED` 状态与 `threads.PROCESSLIST_ID` 核对协调连接和该行，再释放协调锁。 [MySQL 等待关系](https://dev.mysql.com/doc/refman/8.4/en/performance-schema-data-lock-waits-table.html) · [MySQL 锁记录列](https://dev.mysql.com/doc/refman/8.4/en/performance-schema-data-locks-table.html)
- 核对同商品并发加购只有一行且数量累加，19 种同时新增两种时只有一种成功。相同旧版本并发改量与移除时，若改量先成功，移除得 409，保留改量结果及新版本。若移除先成功，改量得带刷新入口的 403，原行保持已删除。两种结果都要求恰好一个 303。记录两请求的响应和最终行数、数量、版本。
- 使用 Chrome 走通「登录 → 商品详情 → 加车 → 改量 → 移除」，验证登录回跳无自动加购。覆盖 1366×768 和 1920×1080。先用 Chrome 加购，再用 Safari 独立登录同账号检查数据库车，重启应用后重新登录查询。验证首页、分类、详情、登录和退出。价格、库存、下架在隔离库按场景修改，购物车动作前后对照商品库存、价格和商品版本。
- 运行 `./scripts/mvn27 -o -B -ntp clean verify` 和明确启用的隔离 MySQL 用例。记录请求方法、状态、相对跳转、脱敏账号代号和必要的数据库数值。实验报告记录实际偏差、修正和复验结果。
