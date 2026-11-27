# 用户端订单任务 2 · 原子下单与本人查询验收

2026-11-27 在 `feat/client-order` 上验收。起点是已审查通过的结算确认提交 `2b2da0bcc92847a806adcabd95fdbc5d3869faf2`。本记录与「原子创建订单并查询本人快照」提交一并保存。

## 实现与调用链

1. `POST /orders/create` 经过 `ProtectedCustomerRoute`、CSRF 和账号复查，到达 `CheckoutController.createOrder`。当前用户 ID 来自 `@AuthenticationPrincipal CustomerIdentity`。Controller 先检查 `confirmationId` 单值且非空，再匹配该账号和会话的确认，最后检查收货字段。冲突时重读本人购物车并提示重新确认。只回显通过校验的输入，重新渲染的徽标取该次整车读取。事务成功后按提交的确认 ID 清理并返回 `303` 到详情。 [提交入口](../../src/main/java/com/mypetstore/order/CheckoutController.java)
2. Spring 事务代理进入 `OrderCreateService.create` 后，先锁本人 `store_user` 行并复查账号，再读取本人全车，与确认的条目 ID、商品 ID、数量及版本比对。随后按商品 ID 升序锁商品，用锁内读取的价格逐项比较。任一单价变动即返回 `409`，总额相等也需要重新确认。下架、库存不足和金额超限按商品规则拒绝整单。 [创建事务](../../src/main/java/com/mypetstore/order/OrderCreateService.java) · [商品锁定和扣减](../../src/main/java/com/mypetstore/order/OrderProductMapper.java)
3. 同一事务插入一条 `PENDING_PAYMENT` 主记录和全部明细快照，扣减库存并递增商品版本，最后用 `(userId, itemId, expectedVersion)` 删除本次结算条目。每次写入必须影响一行，订单主键须回填成功。任一步骤抛出异常均回滚订单、明细、库存及版本、购物车。 [订单 SQL](../../src/main/java/com/mypetstore/order/OrderMapper.java) · [购物车条件删除](../../src/main/java/com/mypetstore/cart/CartMapper.java)
4. `OrderController` 把经过校验的筛选或详情参数与认证用户 ID 交给 `OrderQueryService`。列表计数、分页、详情主记录和明细均限定本人。历史明细读成交快照，封面应用站内图片回退规则。有效登录回跳可从受保护的详情 GET 记录规范化的 `id`。匿名下单 POST 清理旧回跳地址，登录后到 `/main`。 [查询入口](../../src/main/java/com/mypetstore/order/OrderController.java) · [查询服务](../../src/main/java/com/mypetstore/order/OrderQueryService.java) · [登录回跳](../../src/main/java/com/mypetstore/auth/LoginReturnTargets.java)

## 实库预期与结果

使用 MySQL 8.4.10 临时实例。初始化时执行原版 `01-schema.sql`。测试在夹具写入前断言 schema、端口和数据目录符合隔离实例配置。以下金额、库存、状态与行数均来自隔离夹具。 [真实 HTTP、回滚和并发用例](../../src/test/java/com/mypetstore/order/ClientOrderMySqlTest.java)

| 操作 | 预期 | 实测 |
| --- | --- | --- |
| 打开确认页 | 当前整车和 ¥83.00，业务表无变化 | `200`，两条车行、库存、订单及明细前后快照一致。协调连接持商品主键写锁时，GET 仍完成。 |
| 空、超长、重复的收货字段与无效表单防护 | 字段错误 `400`，防护失败 `403`，四张表均保持 | 三种字段错误均 `400`，缺失和错误 CSRF 各 `403`。MVC 核对合法值回显、重复和超长字段留空，以及已登录页头和本人徽标。 |
| 新开确认页、退出再登录、另会话改量、新增、删除或同商品删后重加 | 旧表单 `409`，可结算时给新确认 | 所有旧确认均 `409`，新页面展示当前整车，拒绝前后业务行一致。 |
| A 单价由 32.50 变为 31.50，B 由 18.00 变为 20.00，合计仍为 83.00 | 逐项价格不符，先拒绝，再由用户提交更新后的确认 | 得 `409`，更新页显示 31.50 和 20.00，合计仍为 83.00。拒绝时四张表不变，重新提交才得 `303`。 |
| 确认后商品下架或可用库存降到 1 | 整单 `422`，显示具体商品及原因，清理本次确认 | 两种情况均 `422`，保留正确的收货输入和返回购物车入口，无提交表单。重发旧确认得 `409`。失败前后的四张表快照一致。 |
| 成交 A 32.50×2、B 18.00×1，并伪造表单用户、角色、状态、价格和数量 | 认证本人得到待支付订单，服务器计算 83.00 | `303` 至本人新详情。主表一行，明细两行，小计 65.00、18.00，支付字段为空，创建与更新时间为同一整秒。本次车行清除，另一买家的车行保持。 |
| 主表插入后、首项扣库存后、最后一项车行删除后分别注入异常 | 任一次故障均无部分提交 | 3 项均观察到已成功执行相应 JDBC 写入后的注入异常。另一连接读到 `sales_order`、`sales_order_item`、`product` 和 `cart_item` 前后相同。 |
| 五状态、完整单号、前后页及超末页 | 本人范围内精确匹配，排序和参数稳定 | 12 笔夹具默认分为 10 和 2 条，同秒按 ID 倒序，创建较早的订单排最后。五类筛选与单号联查正确，部分单号为空结果，超末页返回有效页链接且保留参数。 |
| 另一买家查看详情，或商品资料改变后查看历史 | 归属拒绝一致，历史展示成交快照 | 他人订单与未知 ID 都是同响应体的 `403`，按完整他人单号查询无结果。商品改名、改价、换封面和下架后，页面与数据库订单快照一致。已支付、发货、完成和取消时间及历史支付凭证来自数据库。 |

故障注入由 `src/test` 的 MyBatis 拦截器在 `Executor.update` 返回影响一行之后抛出异常。测试通过 Spring 注入的真实事务代理调用创建服务。观察连接在服务调用前已单独借出，测试本身使用自动提交查询。注入规则在 `finally` 清除。 [故障注入](../../src/test/java/com/mypetstore/order/OrderFaultConfiguration.java)

### 并发取证

独立会话发起真实 HTTP POST。协调连接加锁后，以 `performance_schema.data_lock_waits`、`data_locks` 和 `threads` 联查证明两个不同事务、不同线程同时以 `X,REC_NOT_GAP` 等待同库同一 `store_user` 主键记录，阻塞方是协调连接。释放前响应未完成且四张表保持初始状态。

| 场景 | 实测响应 | 最终数据库状态 |
| --- | --- | --- |
| 同车两个会话同时下单 | A `409`、B `303` | 一单、两明细、本人车空。A 商品库存和版本为 10 / 8，B 为 7 / 4。后到响应提示车已变化及购物车为空。 |
| 加购先进锁队列，下单随后进入 | 加购 `303`、下单 `409` | 原两行及新 SKU 都在车内，共三行。订单、明细和商品库存及版本保持。 |
| 下单先进锁队列，加购随后进入 | 下单 `303`、加购 `303` | 一单、两明细，原商品各扣一次。新 SKU 保留为车内唯一一行。 |

## Chrome 与数据库对照

Chrome 原生无痕窗口访问另一套临时实例。先从首页打开游客商品详情，看到商品 A 的当前库存 12。点击购物车到登录，登录后回车页，徽标为 3。点击「去结算」，确认页两行小计为 ¥65.00、¥18.00，总额 ¥83.00。用测试收货数据提交，详情显示「待支付」和「模拟支付尚未开放」，页头徽标为 0。点击「返回我的订单」看到一条 ¥83.00 待支付订单，退出后恢复游客导航。

| 观测 | 提交前 | 提交后 |
| --- | --- | --- |
| 本人购物车 | A 2 件 v0、B 1 件 v0 | 0 行 |
| 商品 A | 库存 12、v7、¥32.50、上架 | 库存 10、v8、¥32.50、上架 |
| 商品 B | 库存 8、v3、¥18.00、上架 | 库存 7、v4、¥18.00、上架 |
| 本人订单 | 0 行 | 1 行待支付，83.00 |
| 本人订单明细 | 0 行 | A 2×32.50＝65.00，B 1×18.00＝18.00 |

脱敏访问记录包含 `GET /product 200`、游客 `GET /cart 302`、`POST /login 302`、`GET /cart 200`、`GET /checkout 200`、`POST /orders/create 303`、`GET /orders/detail 200`、`GET /orders 200`、`POST /logout 302`。浏览器前后快照由本次临时库独立查询采集。

## 复跑与偏差

客户端目录使用原构建脚本。JDK 27 常规构建 **125 项通过，0 失败、0 错误，27 个实库测试声明默认跳过**。隔离 MySQL 启用后，**订单 22 项、购物车 15 项，共 37 项通过**。

```sh
env -u PETSTORE_AUTH_REAL_DB -u PETSTORE_CART_REAL_DB -u PETSTORE_ORDER_REAL_DB ./scripts/mvn27 -o -B -ntp clean verify
env -u PETSTORE_AUTH_REAL_DB PETSTORE_ORDER_REAL_DB=true PETSTORE_CART_REAL_DB=true ./scripts/mvn27 -o -B -ntp -Dtest=ClientOrderMySqlTest,CartMySqlTest test
```

实库命令使用启用 `performance_schema` 的临时 MySQL，独立回环端口和数据目录，空库一次导入课程 DDL。配置 `PETSTORE_DB_URL`、`PETSTORE_DB_USERNAME`、`PETSTORE_DB_PASSWORD` 指向该实例，并设置 `PETSTORE_ORDER_TEST_PORT`、`PETSTORE_ORDER_TEST_DATADIR`、`PETSTORE_CART_TEST_PORT`、`PETSTORE_CART_TEST_DATADIR`。两套测试可使用同一临时实例，均拒绝 3306。Chrome 复跑可另起临时实例，准备一名启用客户及表中的两款上架商品与购物车数量，启动打包后的客户端并执行上述路径。 [隔离实例准备](2026-11-26-cart-read.md#复跑)

- 新建 MVC 用例先在旧实现上跑出 4 个预期失败，创建路由仍为 `403` 且确认页缺少提交表单。接入后复跑通过。
- AI 编写的首版 MVC 测试试图替换具体 Service，仓库的 Mockito 接口代理因此拒绝启动上下文。改为替换 Mapper 与事务管理器接口，保留真实 Controller、Service 和模板。复跑 MVC 20 项与全量构建通过，真实 MySQL 仍使用真实事务。
- 任务 1 审查指出不可结算页的「商品合计」与购物车口径易混淆。结算页现显示「全部商品小计（含不可结算条目）」，隔离实库的库存不足和下架场景均核对了文案与金额。

取消与库存恢复、包含取消的浏览器全链路和指定桌面视口验收留待任务 3。支付、发货、确认收货、支付与取消竞争属于后续阶段。
