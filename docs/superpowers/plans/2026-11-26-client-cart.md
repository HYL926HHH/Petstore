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

## 接口

四条路由随对应阶段注册精确的 `ProtectedCustomerRoute`，要求 `ROLE_CUSTOMER`。Controller 使用小范围的表单字段和 `@AuthenticationPrincipal CustomerIdentity`。

| 请求 | 表单字段 | 结果 |
| --- | --- | --- |
| `GET /cart` | 无 | 200 渲染 `Cart.html`。游客进入登录，认证后返回 `/cart`。 |
| `POST /cart/items/add` | `productId`、`quantity`、CSRF | 增量。事务成功后 303 到 `/cart`，以重新读到的条目和数量反馈结果。 |
| `POST /cart/items/update` | `itemId`、`quantity`、`version`、CSRF | 绝对数量。事务成功后 303 到 `/cart` 并刷新条目版本与金额。 |
| `POST /cart/items/remove` | `itemId`、`version`、CSRF | 移除本人匹配版本的条目。事务成功后 303 到 `/cart`。 |

字段绑定要求单个十进制整数。ID 为正的 `BIGINT`，版本为非负 `BIGINT`，数量为 `1–99`。格式、缺失、重复字段和输入范围错误返回 400。商品不存在、下架、库存不足、累加超过 99 及新增超过 20 种返回 422，给出具体原因与返回链接。归属不匹配或条目不存在统一返回 403，文案和返回购物车入口一致。归属成立的旧版本返回 409 及「购物车已变化，请刷新后重试」。现有安全链提供 CSRF 失败的 403 响应。数据库访问失败或锁异常返回通用 500 和重试入口。

游客详情上的加购入口使用现有 `GET /login?returnTo=…`，由服务端生成 `/product?id=…`。有效 CSRF 的匿名加购 POST 如进入现有认证入口，也只根据单个合法商品 ID 构造并验证同一站内 GET 目标。缺失或无效 CSRF 由安全链先拒绝。登录会话只需保存现有的安全上下文、CSRF 状态和站内返回目标，数量由用户回到详情后重新提交。

## 关键调用链

1. **身份。** `UserAuthService.authenticate` 用数据库账号的 `id` 创建 `CustomerIdentity`。`UserAuthSecurityConfig` 注册方法与路径，`CustomerAccessFilter` 在业务处理前复查角色和启用状态。车 Controller 将主体 ID 作为 `userId` 传给 Service。Mapper 的列表、徽标和条目定位都用这个 ID 过滤。 [UserAuthService.java](../../../MyPetStore-SSM/src/main/java/com/mypetstore/auth/UserAuthService.java) · [CustomerAccessFilter.java](../../../MyPetStore-SSM/src/main/java/com/mypetstore/auth/CustomerAccessFilter.java) · [LoginReturnTargets.java](../../../MyPetStore-SSM/src/main/java/com/mypetstore/auth/LoginReturnTargets.java)
2. **读取。** `CartService.loadCart(userId)` 查询本人的 `cart_item JOIN product`，保留所有商品状态，按条目 ID 稳定排序。复用 `CatalogImageResolver`。逐项用 `BigDecimal` 计算当前价小计，合计只累加有效项。行状态依次判定下架、售罄、库存不足或有效。车页徽标对同一次查询的所有数量求和，商品页导航在身份复查成功后用按用户限定的 `SUM(quantity)`。游客无需查询购物车，显示 0。条目、价格和可结算状态随本次请求重新查询和渲染，验收时核对已登录页面的缓存头。 [导航片段](../../../MyPetStore-SSM/src/main/resources/templates/catalog/fragments.html) · [封面解析](../../../MyPetStore-SSM/src/main/java/com/mypetstore/catalog/CatalogImageResolver.java)
3. **事务。** `CartService.add`、`update`、`remove` 是经 Spring 代理调用的事务入口。第一条 SQL 按 `store_user.id` 执行 `SELECT … FOR UPDATE`，并用锁到的数据复核 `CUSTOMER`、`ENABLED`。用户行在空车时仍存在。每次写事务的购物车读取都在取锁后执行，第二个同账号请求等到第一个提交或回滚后再读。加购及改量按商品主键使用 `FOR SHARE` 读取库存和状态，使本次检查依据保持至事务结束。移除只需核对条目。未来下单同样先锁用户、再处理本人的数据库车。
4. **版本。** 加购按锁后读到的数量增量合并，以读到的条目版本条件写入，并将 `version` 加 1。修改和移除使用表单提交的版本，对 `id = #{itemId} AND user_id = #{userId} AND version = #{expectedVersion}` 执行写入。修改 SQL 自增版本，插入使用自增条目 ID。用户锁串行化写入，版本仍保留页面看到的状态，旧页面即使排到锁也会被拒绝。任何计划写入须正好影响 1 行，否则抛异常退出事务。本人条目的条件写入失败使用 409。数据库错误沿异常路径回滚。 [cart_item DDL](../../../01-schema.sql)

整车具备条件要求车非空、每条商品仍可按当前数量购买，而且有效商品合计在订单金额表示范围内。库存不足的上架条目可降至库存允许的数量。页面的商品金额与商品合计保持两位小数，失效行标明未计入合计。整车条件随读库重新计算，作为后续结算的服务层输入。

## 文件与验收顺序

以下 Java 文件位于 `MyPetStore-SSM/src/main/java/com/mypetstore/`。每一阶段独立验证、提交并交由 Agent HUD 的 Antigravity `Gemini 4 Neon (XHigh)` 审查，通过后停在该阶段的交付点。

| 阶段 | 预计修改文件 | 本阶段应验收的结果 |
| --- | --- | --- |
| 1 本人查询与徽标 | 新增 `cart/CartController.java`、`cart/CartRouteConfiguration.java`、`cart/CartService.java`、`cart/CartMapper.java`、`cart/CartItemRow.java`、`cart/CartView.java`、`templates/Cart.html`。接入 `auth/CustomerAccessFilter.java`、`auth/CustomerNavigationAdvice.java`、`templates/catalog/fragments.html`、`static/css/catalog.css` 及相关测试。 | `CartReadMvcTest` 验证游客登录回 `/cart`、空车链接、本人数据、三类失效理由、合计、徽标及查询失败。隔离 MySQL 用两账号验证列表、价格与总件数；车页复用同一批条目计算徽标。 |
| 2 加入与合并 | 新增 `cart/CartItemController.java`、`cart/CartOperationException.java` 和写操作查询投影。扩充 `CartMapper`、`CartService`、路由配置、`auth/StoreUserAuthMapper.java`、`auth/UserAuthService.java`、`auth/LoginReturnTargets.java`、`templates/Product.html` 和 `templates/cart/request-error.html`。 | Servlet/Thymeleaf 表单与独立 MySQL 证明 `2 + 3` 得到一行 `5` 且版本增加。验证 0、负数、小数、100、合并数量、库存、第 21 种及满 20 种时可给已有条目加量，失败前后车和版本一致。验证匿名入口、真实有效与无效 CSRF、账号重新复查及 GET 无业务写入。 |
| 3 改量、移除与整车条件 | 扩充 `CartItemController`、`CartRouteConfiguration`、`CartService`、`CartMapper`、`CartView`、`templates/Cart.html`、购物车错误页和测试。 | 绝对数量更新、自增版本、非法 0 保持原行、三类失效行可移除、库存不足可降量。两会话核对旧版修改和删除 409、重加后的新条目不受旧 ID 表单影响。真账号互投对方 ID 得到一致 403。检查整车条件与页面的「结算尚未开放」。 |
| 4 联合验收与发布 | 完善 `MyPetStore-SSM/src/test/java/com/mypetstore/cart/CartMySqlTest.java`、客户端 README 和客户端 `docs/verification/` 下的当轮验收记录。 | 完成重登、第二浏览器、应用重启、两账号隔离、三组真实并发、价格与状态变化、完整浏览器流程、商品与认证回归。记录命令、预期、实际、提交和脱敏的数据库对照。审查通过后推送分支与标签、核对远端引用，并向 Gitee `master` 提交 PR。 |

### 真实 MySQL 与浏览器证据

- 在专用临时数据目录、独立 socket 和非共享端口运行 MySQL 8.4，使用原版 `01-schema.sql` 初始化该实例的空库。实库测试显式启用，写入测试数据前检查端口与 `@@datadir` 指向本次实例。用 BCrypt 创建两个可实际登录的客户和至少 21 种测试商品，准备空车、失效商品及高价边界。应用通过既有环境变量使用该实例，沿用 `scripts/mvn27`、`scripts/run-local`。
- 用独立登录会话和独立数据库连接提交三组并发请求。协调连接先锁同一用户行，两个工作请求同时发起，在 MySQL 等待视图确认两笔事务在释放前重叠等待，再放行。核对同商品新增或累加结果、19 种并加两种后的唯一成功、相同版本改量与删除中的唯一成功。记录两请求的响应和最终行数、数量、版本。
- 使用 Chrome 走通「登录 → 商品详情 → 加车 → 改量 → 移除」，验证登录回跳无自动加购。覆盖 1366×768 和 1920×1080。先用 Chrome 加购，再用 Safari 独立登录同账号检查数据库车，重启应用后重新登录查询。验证首页、分类、详情、登录和退出。价格、库存、下架在隔离库按场景修改，购物车动作前后对照商品库存、价格和商品版本。
- 运行 `./scripts/mvn27 -o -B -ntp clean verify` 和明确启用的隔离 MySQL 用例。记录请求方法、状态、相对跳转、脱敏账号代号和必要的数据库数值。实验报告记录实际偏差、修正和复验结果。
