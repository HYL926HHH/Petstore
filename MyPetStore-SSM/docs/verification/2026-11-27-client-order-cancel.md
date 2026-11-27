# 用户端订单任务 3 · 取消与联合验收

2026-11-27 在 `feat/client-order` 上验收。起点为任务 2 审查通过的 `aa00e0be86cb9178312a45f98a970a118af8d74d`。本记录随「取消待支付订单并恢复库存」提交保存。 [任务 1 验收](2026-11-26-client-checkout.md) · [任务 2 验收](2026-11-27-client-order-create-query.md) · [阶段计划](../../../docs/superpowers/plans/2026-11-26-client-order.md)

## 取消调用链

1. 本人待支付详情的「取消订单」先展开说明，再提交带 CSRF 的 `orderId`。`POST /orders/cancel` 注册为受保护客户路由，经过安全链复查账号，`OrderController.cancelOrder` 从 `@AuthenticationPrincipal CustomerIdentity` 取用户 ID。没有有效登录的写请求清理旧回跳，登录后到首页。首次取消或重复提交均 `303` 至本人详情，读取到数据库状态 `CANCELLED` 后显示「取消已处理」及首次取消时间。 [订单入口](../../src/main/java/com/mypetstore/order/OrderController.java) · [详情模板](../../src/main/resources/templates/ViewOrder.html)
2. `OrderCancellationService.cancel` 由 Spring 代理开启独立事务。首条业务 SQL 用 `(id, user_id)` 锁本人 `sales_order` 行。本人范围查无记录统一 `403`。已取消直接返回，连明细和商品都无需读取。已支付、已发货、已完成返回 `409`。后续模拟支付也应先锁订单行，再判断最新状态。 [取消事务](../../src/main/java/com/mypetstore/order/OrderCancellationService.java) · [订单锁及条件写入](../../src/main/java/com/mypetstore/order/OrderMapper.java)
3. 待支付订单从本人已存明细读取购买数量，按商品 ID 升序锁商品。先以 `long` 检查库存加应返数量，超过 `2147483647` 返回 `422`。与下单共用 `Asia/Shanghai` 时钟，截断整秒后，取当前时间与原创建时间的较晚值，同时写入 `cancelled_at` 和 `updated_at`。订单 UPDATE 限定本人、订单 ID 和 `PENDING_PAYMENT`。商品 UPDATE 限定 ID、锁定版本及可表示的库存上限，基于当前库存执行加法并递增版本，下架状态保持。任一写入影响行数异常即抛出事务入口。 [时钟](../../src/main/java/com/mypetstore/order/OrderTimeConfiguration.java) · [库存 SQL](../../src/main/java/com/mypetstore/order/OrderProductMapper.java)

## 隔离 MySQL 8.4.10

每次实库夹具写入前核对 schema、非 3306 回环端口与规范临时数据目录。实例只在空库初始化时导入原版 `01-schema.sql`。 [真实 HTTP 与事务测试](../../src/test/java/com/mypetstore/order/ClientOrderMySqlTest.java)

| 场景 | 预期 | 实测 |
| --- | --- | --- |
| 取消两明细待支付单，期间后台夹具改变库存并下架 B | 基于当前库存按明细返还 2 和 1，两商品版本各加一 | A 库存/版本 `21/v20 → 23/v21`，下架 B `9/v11 → 10/v12` 且仍为 `DRAFT`。订单进入 `CANCELLED`，快照、金额和已有购物车行保持。 |
| 首次取消后，隔 4 秒的应用时钟再次提交 | 已处理，保持第一次的时间及库存 | 再次 `303`，四张业务表全字段快照相同，详情仍显示首次取消时间。 |
| 两个独立会话并发取消同一订单 | 仅一次状态迁移及库存恢复 | 两请求都在不同事务和线程等待同一 `sales_order` 的主键记录锁，释放后均 `303`。A `10/v8 → 12/v9`，B `7/v4 → 8/v5`。时钟夹具每次取值前进 1 秒，最终时间仍为首值。 |
| 首项库存写入成功后抛异常 | 订单和所有库存写入回滚 | 另借数据库连接核对仍为 `PENDING_PAYMENT`，取消时间为空，A `10/v8`、B `7/v4`，明细与购物车保持。 |
| 另一买家持真实登录及有效 CSRF 提交订单 ID，无效 CSRF 或 GET | 拒绝写入 | 他人和未知 ID 都是同响应体的 `403`，缺失与错误 CSRF 及 GET 均 `403`，实际业务行保持。 |
| 已支付、已发货、已完成历史单 | 无取消入口，拒绝直接 POST | 三种状态均 `409`，返回本人订单列表入口，业务表保持。 |
| 恢复会超过有符号 INT，或恢复恰好到达上限 | 溢出整笔拒绝，等于上限可恢复 | B 已达 `2147483647` 时响应 `422`，两商品与订单均保持。将 B 库存设为上限减一后可取消，B 最终 `2147483647/v7`。 |
| 时间在同一秒内或回拨 10 秒 | 取消时间为整秒，且不早于创建时间 | 两种均 `303`，验证 `created_at`、`cancelled_at`、`updated_at` 等于同一创建秒。 |
| 隔离夹具缺少全部订单明细 | 技术故障返回订单页入口 | `500`，未展示内部异常内容，订单及库存前后相同。 |

并发证据来自 `performance_schema.data_lock_waits`、`data_locks` 与 `threads` 同次联查。计数验证两个不同事务、两个不同线程在等待协调连接持有的同库 `sales_order.PRIMARY` 记录锁，锁模式为 `X,REC_NOT_GAP`。释放前，两个请求都未返回，四张表保持原快照。

回滚用例直接调用注入的真实 Spring Service 代理。测试拦截器在第一项 `restoreStock` 已返回影响一行后抛出异常。测试用另一条自动提交连接查询正式提交状态，规则在 `finally` 清理。时钟测试替换仅注册在实库测试上下文。 [测试故障拦截器](../../src/test/java/com/mypetstore/order/OrderFaultConfiguration.java) · [隔离时钟夹具](../../src/test/java/com/mypetstore/order/OrderTestClockConfiguration.java)

## Chrome 全链路

Chrome 无痕窗口的 DevTools 视口分别设为 `1366×768` 和 `1920×1080`。两轮各使用一个临时数据库及应用，均实际走通「登录 → 购物车 → 结算确认 → 提交订单 → 我的订单 → 打开详情 → 展开取消说明 → 确认取消」。结算提交和取消确认均可用键盘完成。下单及取消各为 `303`，返回的详情与列表 GET 为 `200`。两轮都独立采集了提交前、下单后及取消后的数据库结果。

| 观测 | 提交订单前 | 下单后 | 取消后 |
| --- | --- | --- | --- |
| 本人购物车 | A 2 件、B 1 件 | 0 行 | 0 行 |
| 商品 A 库存及版本 | `12/v7` | `10/v8` | `12/v9` |
| 商品 B 库存及版本 | `8/v3` | `7/v4` | `8/v5` |
| 本人订单 | 0 行 | 一笔 `PENDING_PAYMENT`，83.00，取消时间为空 | 原订单为 `CANCELLED`，83.00，写入取消时间 |
| 订单明细 | 0 行 | A 32.50×2＝65.00，B 18.00×1＝18.00 | 两条明细及金额保持 |

- `1366×768` 从游客购物车登录后读到两行夹具。确认页合计 ¥83.00，提交后徽标归 0，列表中显示待支付。展开「取消订单」后，先看到关闭订单与返还库存说明，再通过「确认取消」完成。数据库首次取消为 `10:51:34`，创建为 `10:49:53`，取消时更新时间等于取消时间。
- `1920×1080` 从空车开始。首页、商品分类和详情均为 `200`。游客从商品详情发起登录，回详情后徽标仍为 0。实际加购 A、改为 2 件、加购 B、移除 B 后再次加入。三个加购 POST、改量和移除均为 `303`。结算前数据库车行分别为 A 2 件 v1、B 1 件 v0，两个商品的库存及版本保持初始值。下单后通过「我的订单」再次进详情并取消，数据库首次取消为 `10:57:32`，创建为 `10:56:52`。列表显示已取消，空车仍有选购入口，退出 `302` 回游客首页。

## 发现与复验

- 首次跑新增 MVC 用例时，旧版本的待支付详情缺少取消表单，缺参 POST 因路由未登记返回 `403`。接入受保护 POST 后，详情有二次确认与 CSRF，缺参为 `400`。
- 任务 2 审查指出，取消路径应进入订单错误页。取消 DB 故障的 MVC 和实库用例均核对 `500` 提供 `/orders` 入口。另补下单锁内账号失效的 MVC 覆盖，观察到 Session 失效、Cookie 过期、`302 /login`，且未继续读车或写订单。
- DevTools 模拟视口中，按可访问性索引点击登录输入框后焦点仍在设备高度框。改用截图确认光标，再用键盘填写。两轮访问日志均只有一次登录提交。宽视口的首次改量点击未提交，改用页面保存按钮后收到唯一一次 `POST /cart/items/update 303`，最终为 2 件 v1。
- 首轮截图中长订单号压缩了「订单号」标签。保留标签宽度并让值换行后，在 `1920×1080` 待支付详情及 `1366×768` 已取消详情截图复核，标签保持一行，金额和操作区可正常使用。

## 复跑

JDK 27 常规构建 136 项通过、0 失败、0 错误，默认跳过 35 个实库测试声明。显式启用隔离 MySQL 后订单 33 项、购物车 15 项，共 48 项通过。订单集含任务 2 的下单并发与三种写后回滚。

```sh
env -u PETSTORE_AUTH_REAL_DB -u PETSTORE_CART_REAL_DB -u PETSTORE_ORDER_REAL_DB ./scripts/mvn27 -o -B -ntp clean verify
env -u PETSTORE_AUTH_REAL_DB PETSTORE_ORDER_REAL_DB=true PETSTORE_CART_REAL_DB=true ./scripts/mvn27 -o -B -ntp -Dtest=ClientOrderMySqlTest,CartMySqlTest test
```

实库需在独立端口与数据目录启动并开启 `performance_schema`，将应用数据源及两套实库守卫的端口、目录环境变量指向临时实例。浏览器复跑可在另一临时库准备启用客户、两种上架商品，按表中数量从商品详情加购，执行完整链路。 [在隔离库复跑的配置](2026-11-27-client-order-create-query.md#复跑与偏差)

支付成功、发货、确认收货和支付与取消竞争留给后续阶段验收。
