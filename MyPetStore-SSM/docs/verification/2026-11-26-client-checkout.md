# 用户端订单任务 1 · 整车结算确认验收

2026-11-26，`feat/client-order`，起点为阶段 0 复审通过的 `e8ed09e`。任务 1 将可结算的购物车接到 `GET /checkout`，提供当前整车和会话确认。收货区域展示三个字段，当前为禁用状态，金额摘要显示「下单尚未开放」。 [实施计划](../../../docs/superpowers/plans/2026-11-26-client-order.md)

## 调用链

1. `OrderRouteConfiguration` 只登记受保护的 `GET /checkout`，要求 `ROLE_CUSTOMER`。`CustomerAccessFilter` 复查账号后给请求设置显示名。游客被跳转到登录，登录成功后回到同一个 GET。`CheckoutController` 从 `@AuthenticationPrincipal CustomerIdentity` 取得用户 ID。 [路由](../../src/main/java/com/mypetstore/order/OrderRouteConfiguration.java) · [Controller](../../src/main/java/com/mypetstore/order/CheckoutController.java)
2. `CheckoutService.prepare` 通过 `CartMapper.selectItems(userId)` 一次读取本人全部车行及当前商品。页面和徽标用这批数据。任何一行下架、售罄、库存不足或金额不合法时，后端返回 `422`，页面标出原因和返回购物车入口。`OrderAmounts` 检查行金额和总额能否不舍入地表示为两位小数并处于 `DECIMAL(12,2)` 范围。 [Service](../../src/main/java/com/mypetstore/order/CheckoutService.java) · [金额规则](../../src/main/java/com/mypetstore/order/OrderAmounts.java)
3. 有效结果生成随机确认 ID。会话只登记该 ID、当前用户 ID 和不可变的条目快照，快照包含车条目 ID、商品 ID、数量、版本和单价。同一会话重新打开确认页替换旧确认。失效读取按原用户和原 ID 清理，保护读取期间另一页面登记的新确认。`HttpSessionMutexListener` 提供会话互斥对象，临时确认属性的访问在短临界区内完成，整车数据库 SELECT 在临界区外。 [会话确认](../../src/main/java/com/mypetstore/order/CheckoutSessionConfirmations.java) · [确认模板](../../src/main/resources/templates/Checkout.html)

本阶段首次执行新增的 MVC 路由用例，实际 `403`，预期 `200`。注册受保护 GET 并实现数据读取和模板后，该用例通过。收货规则由 `ShippingInput` 校验，采用 `TextInput.stripWhitespace` 修剪首尾空白后计算 Unicode 码点。错误值留空，合法值留给响应模型回显。实际收货 POST 校验和回显在任务 2 接入。 [收货规则](../../src/main/java/com/mypetstore/order/ShippingInput.java) · [MVC 用例](../../src/test/java/com/mypetstore/order/CheckoutMvcTest.java)

## 验收证据

| 场景 | 预期 | 实际 |
| --- | --- | --- |
| 真实浏览器入口 | 可结算车可以到确认页，并返回车页。 | Chrome 无痕窗口中 `GET /cart` 跳登录，`POST /login` 回 `/cart`。点击「去结算」得到 `200 /checkout`。显示两商品共 `3` 件、`¥65.00` 和 `¥18.00` 两小计、总额 `¥83.00`、身份和退出入口、收货区域及「下单尚未开放」。点击「返回购物车」回到 `200 /cart`。 |
| 账号隔离、当前数据和显示名 | 由登录账号查整车，页面件数与该次查询一致。 | 隔离 MySQL 的甲、乙分别看到 `3` 件 `¥83.00` 和 `4` 件 `¥21.00`。甲请求传入乙的 `userId`、`ADMIN` 和伪造总额，仍显示甲的商品。MVC 验证一次 `selectItems`、无额外 `SUM(quantity)`。HTTP 有 `no-store`，商品名转义通过。 |
| 确认替换、登录失效 | 会话各自持有本次确认，退出后重新确认。 | 真实 HTTP 同账号两次独立登录得到不同确认 ID，重复读页产生新 ID，退出后 `/checkout` 回登录，重新登录生成另一确认。MVC 核对页面 ID 与会话快照一致，当前账号范围、空车清理和并发新确认保护均通过。 |
| 空车、下架与缺货 | 直接访问也阻止整车结算，给出具体原因。 | 隔离库空车为 `422`、徽标 `0`。混合四行共 `8` 件，含下架、售罄、库存不足，页面仍列出全部行和各自原因，徽标为 `8`，返回 `422`，无确认 ID，业务表前后相等。 |
| 行金额、总额边界 | 恰好上限有效，单行或合计越界拒绝。 | 单行 `9999999999.99` 得 `200`。同价买两件显示 `¥19999999999.98` 并得 `422`，两行各 `5000000000.00` 显示 `¥10000000000.00` 并得 `422`。越界页不产生提交确认，实库各表前后相等。规则测试拒绝 `1.005`、零值与负值。 |
| 只读、无锁价和无预占 | 读确认页不变更购物车、商品或订单，且普通读取不等商品写锁。 | 独立连接以 `FOR UPDATE` 持有商品 A 主键锁时，请求在释放锁前已经得到 `200`。读页、同会话重开和跨会话确认前后比对实际购物车、商品、订单主表及明细的全部字段，结果相等。 |
| 方法、CSRF、账号与查询错误 | 只开放确认 GET。数据库故障可重试。 | 真实有效 CSRF 提交 `/orders/create` 被默认拒绝为 `403`，无新订单。MVC 验证 `POST /checkout` 同样被拒，禁用客户被跳登录。读车出错返回通用 `500`，含结算和购物车链接。 |
| 收货字段 | 必填、单值和字符边界清楚，合法值保留。 | 规则用例覆盖首尾全角和不间断空白、Unicode 字符上限、非 11 位电话、缺失、空白、重复和超长。错误字段留空，合法字段保留修剪后的值。 |

实际 MySQL 前后对照使用夹具代号。库存列和版本列来自 `product`，购物车版本来自 `cart_item`。订单主表与明细表在本组起点和终点均为 `0` 行。 [实库用例](../../src/test/java/com/mypetstore/order/ClientOrderMySqlTest.java)

| 对照项 | 打开确认前 | 打开确认后 | 夹具改价并刷新后 |
| --- | --- | --- | --- |
| 甲的 A、B 车行数量与版本 | A `2/v3`、B `1/v0` | 相同 | 相同 |
| A 当前价格、库存、商品版本 | `32.50 / 12 / 7` | 相同 | `36.50 / 12 / 8` |
| B 当前价格、库存、商品版本 | `18.00 / 8 / 7` | 相同 | 相同 |
| 甲页面合计 | 待打开 | `¥83.00` | 两个独立会话均为 `¥91.00` |
| 乙页面合计 | 待打开 | `¥21.00` | `¥21.00` |

夹具改价由测试连接主动执行。刷新前后的快照再次逐字段相等，商品版本增加来自夹具改价。

## 复跑

客户端目录下的 JDK 27 `clean verify` 本轮 **116 项通过、0 失败、0 错误**，默认跳过 17 个实库测试声明，其中结算确认 3 个。实际隔离 MySQL 8.4.10 启用后共 **20 项通过**，含结算确认 5 项及原有购物车 15 项。

```sh
env -u PETSTORE_AUTH_REAL_DB -u PETSTORE_CART_REAL_DB -u PETSTORE_ORDER_REAL_DB ./scripts/mvn27 -o -B -ntp clean verify
env -u PETSTORE_AUTH_REAL_DB PETSTORE_ORDER_REAL_DB=true PETSTORE_CART_REAL_DB=true ./scripts/mvn27 -o -B -ntp -Dtest=ClientOrderMySqlTest,CartMySqlTest test
```

第二条命令只在隔离实例使用。以原版 `01-schema.sql` 初始化空库并开启 `performance_schema`。为两套测试分别设置 `PETSTORE_ORDER_TEST_PORT`、`PETSTORE_ORDER_TEST_DATADIR` 及 `PETSTORE_CART_TEST_PORT`、`PETSTORE_CART_TEST_DATADIR`。填入本次真实端口和目录，两套可指向同一个临时实例。测试在写夹具前核对库名、端口与规范目录，拒绝 3306。浏览器复跑可在另一隔离实例中准备一个启用客户与两个上架有存货商品，再从 `/cart` 登录并点击「去结算」。本次浏览器和测试证据保留脱敏结果。 [隔离实例配置](2026-11-26-cart-read.md#复跑)

任务 2 验收旧确认提交、下单写事务、回滚和本人订单查询。浏览器的下单至取消全链路随任务 3 验收。
