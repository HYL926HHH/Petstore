# MyPetStore-SSM 客户端

- `GET /main` 是商品浏览阶段1的正式入口。游客可查看数据库驱动的两级分类、“新品上架”和“精选推荐”，并使用搜索入口。
- `GET /demo/product` 保留为一条上架商品的最小读取闭环。下文记录该示例的分层和验证方式。
- `GET /category` 是阶段2的商品列表。支持两级分类范围、类型筛选、商品名称搜索、四种排序和后端分页。
- `GET /product?id=…` 是阶段3的单 SKU 详情，从首页或列表的商品卡片进入。展示上架商品、分类路径、封面相册、价格、库存和文本详情。
- `GET /login` 是用户端登录页。商品页导航显示当前账号的显示名，并提供退出入口。客户端认证联合验收见[验收记录](docs/verification/2026-11-24-user-auth-integration.md)。
- `GET /cart` 显示本人数据库购物车。车页保留下架、售罄和库存不足条目，金额按商品当前价计算，导航徽标统计本人全部件数。阶段 1 的实库验证见[购物车读取验收](docs/verification/2026-11-26-cart-read.md)。
- `POST /cart/items/add` 支持从商品详情加购。同一账号重复加入同一商品时累加数量，成功后回到车页并定位该商品。 [购物车加购验收](docs/verification/2026-11-26-cart-add.md)
- 购物车可保存绝对数量并移除条目。整车具备结算条件时，车页提供「去结算」入口。 [购物车改量与移除验收](docs/verification/2026-11-26-cart-edit.md)
- 购物车三组真实 MySQL 并发、Chrome 和 Safari 持久化、应用重启及回归结果见[购物车联合验收](docs/verification/2026-11-26-cart-integration.md)。
- `GET /checkout` 重新读取本人整车，展示当前单价、数量、小计与总额。页面确认绑定本人会话。 [整车结算确认验收](docs/verification/2026-11-26-client-checkout.md)
- `POST /orders/create` 按已确认的整车和单价创建待支付订单。订单、明细、库存及版本、结算条目一起提交。
- `GET /orders` 与 `GET /orders/detail?id=…` 提供本人订单列表、筛选分页和成交快照。待支付详情提供「去模拟支付」与「取消订单」入口。 [下单和查询验收](docs/verification/2026-11-27-client-order-create-query.md)
- `GET /orders/payment?id=…` 与 `POST /orders/payment` 提供教学模拟支付页以及「模拟支付成功」「模拟支付失败」两个明确动作，金额只取 `sales_order.total_amount`，与取消订单共用 `sales_order` 主键行锁。 [模拟支付验收](docs/verification/2026-11-27-client-mock-payment.md)
- `POST /orders/cancel` 取消本人待支付订单。同一事务写入取消时间并按明细返还库存，重复请求保留首次取消结果。 [取消和联合验收](docs/verification/2026-11-27-client-order-cancel.md)
- 商品浏览联合验收见 [阶段4交付记录](docs/verification/2026-11-24-catalog-integration.md)。[Main](docs/verification/2026-11-23-catalog-main.md)、[Category](docs/verification/2026-11-23-catalog-category.md) 和 [Product](docs/verification/2026-11-23-catalog-product.md) 保留各阶段当时的实测记录。

## 技术与来源

- 用户指定：JDK/Java 27、Maven、JAR、YAML、Spring Boot 4.1.2。
- 用户确认：`mybatis-plus-spring-boot4-starter:3.5.18`，来自[官方Boot4安装说明](https://baomidou.com/getting-started/install/)。
- Spring Web使用Boot4的`spring-boot-starter-webmvc`。Thymeleaf、DevTools、Lombok、MySQL JDBC驱动、测试依赖及构建插件的版本由Spring Boot 4.1.2父POM管理，不另行指定版本。
- MySQL驱动是访问真实MySQL所需的运行时依赖；Web MVC测试starter只用于测试。
- `spring-boot-starter-security` 提供表单认证、安全过滤链、Session 和 CSRF。Spring Boot 4.1.2 管理 Spring Security 7.1.2，`spring-security-test` 仅用于测试。
- 老师另行发布的精确版本工程说明和数据库README尚未提供。2026-11-19已补写[课程工程说明（待审核）](/Users/liurenjie/Desktop/软件开发架构平台/课程工程说明.md)和[数据库README（待审核）](/Users/liurenjie/Desktop/软件开发架构平台/数据库README.md)，依据用户确认事项、课程SQL与实际验收记录，不冒充老师原版。运行要求可参考[Spring官方说明](https://docs.spring.io/spring-boot/system-requirements.html)。

## 构建与启动

本机已固定安装JDK27。项目构建和启动脚本会显式使用它，终端保持Java21也可以调用：

```sh
cd "/Users/liurenjie/Desktop/软件开发架构平台/MyPetStore-SSM"
./scripts/mvn27 clean verify
./scripts/run-local
```

若直接运行普通的`mvn`或`java`，先确保`java -version`和`mvn -v`都使用Java27。

应用需要以下环境变量，没有默认账号、密码或数据库地址：

| 变量 | 内容 |
| --- | --- |
| `PETSTORE_DB_URL` | 已确认的MySQL JDBC URL，数据库名为`MyPetStore` |
| `PETSTORE_DB_USERNAME` | 对该课程库有查询、所需事务行锁及购物车、订单和库存写入权限的实际账号 |
| `PETSTORE_DB_PASSWORD` | 该账号的实际密码；从本机环境配置提供，不写入Git |

`application.yaml`不自动读取`.env`。请在IDE运行配置或启动进程环境中设置以上变量；不要把密码放进命令参数、源码或验收截图。

本机`run-local`脚本设置已验收的本机连接地址和用户名；没有提供`PETSTORE_DB_PASSWORD`时，从`.local/mysql-password`读入。它不打印密码，也不改变应用YAML的数据源配置方式。

启动后访问 [商城首页](http://localhost:8080/main)、[商品列表](http://localhost:8080/category) 或 [最小查询示例](http://localhost:8080/demo/product)。客户端端口为8080，Session Cookie名为`PETSTORE_USER_SESSION`。这些页面都允许游客访问。

`spring.sql.init.mode=never`，正常启动不会初始化、重建或清空数据库。若数据库尚未初始化，应先确认实例、账号与空库状态，再手动选择上级目录的`01-schema.sql`或`02-schema-with-demo.sql`之一执行一次；不得依次执行两份脚本。已经有课程数据时不要重复执行02。

## 用户端登录与退出

1. 启动客户端，打开 [商品详情](http://localhost:8080/product?id=3) 或 [登录页](http://localhost:8080/login)。使用已有课程演示账号时，可用启用的普通账号 `alice`，账号和密码说明见[数据库 README](../数据库README.md)。
2. 从商品页点击「会员登录」并提交表单。成功后应回到该商品，页头应显示当前账号的显示名。直接打开登录页时，成功后默认进入首页。
3. 点击页头的「退出登录」，应返回游客首页。直接在地址栏请求 `/logout` 会得到 HTTP 405，正在登录的会话仍有效。账号或密码错误时页面显示统一提示，用户名按字段规则校验，密码框留空。

| 请求 | 访问规则 |
| --- | --- |
| `GET /main`、`/category`、`/product`、`/demo/product` 及页面静态资源 | 游客可以访问。 |
| `GET /login`、`POST /login` | GET 展示表单。POST 先检查当前 Session 的 CSRF token，只允许启用的 CUSTOMER 登录。 |
| `GET /cart` | 只读本人购物车。需要数据库中仍启用的 CUSTOMER。游客先登录，认证后返回 `/cart`。 |
| `GET /checkout` | 要求启用的 CUSTOMER。游客登录后返回本页。购物车为空、任一条目不可买或金额超出订单字段范围时返回 `422`。 |
| `POST /cart/items/add` | 需要有效 CSRF 和仍启用的 CUSTOMER。接受商品 ID 与本次加购数量，成功后 `303` 到购物车。 |
| `POST /cart/items/update` | 需要有效 CSRF 和仍启用的 CUSTOMER。提交本人条目 ID、绝对数量 `1–99` 和页面版本，成功后 `303 /cart`。 |
| `POST /cart/items/remove` | 需要有效 CSRF 和仍启用的 CUSTOMER。提交本人条目 ID 和页面版本，成功后 `303 /cart`。 |
| `POST /orders/create` | 需要有效 CSRF、仍启用的 CUSTOMER、本会话的 `confirmationId` 和收货信息。成功后 `303` 至新订单详情。整车或任一单价变化时返回 `409` 并提示重新确认。 |
| `GET /orders` | 本人订单。支持 `status`（默认 `ALL`）、`orderNo`（完整订单号）、`page`（默认 1）、`pageSize`（默认 10，范围 1–50）。 |
| `GET /orders/detail?id=…` | 本人成交快照。本人范围查无记录统一返回 `403`。 |
| `GET /orders/payment?id=…` | 只读展示本人待支付订单的订单号、固定订单总额与教学模拟支付说明。查无本人订单返回 `403`，非待支付状态返回 `409`。游客登录后规范化回跳该地址。 |
| `POST /orders/payment` | 需要有效 CSRF 和仍启用的 CUSTOMER。提交本人订单 ID `orderId` 与明确动作 `outcome`（`SUCCESS` 或 `FAILURE`），忽略额外金额或状态字段。待支付失败不写库，待支付成功写入 `PAID`/`MOCK`/唯一凭证/首次时间，已支付重复成功保留首次凭证与时间，均 `303` 至本人详情并附一次性 `notice` 提示键；非法状态或对已支付模拟失败返回 `409`。 |
| `POST /orders/cancel` | 需要有效 CSRF 和仍启用的 CUSTOMER。提交本人订单 ID `orderId`。首次及重复取消均 `303` 到本人详情，已支付及后续状态返回 `409`，恢复库存超过上限返回 `422`。 |
| `POST /logout` | 要求有效 CSRF token、服务端身份以及数据库中仍启用的 CUSTOMER。成功时失效客户端 Session 并返回 `/main`。 |
| 其他未登记请求 | 由安全配置默认拒绝。 |

浏览器提交登录表单时，`CustomerAuthenticationProvider` 经 `UserAuthService` 和 `StoreUserAuthMapper` 验密。认证成功后由框架更新 Session ID，已认证主体只携带 `CustomerIdentity.userId()`。受保护写请求先校验 CSRF。受保护请求进入业务处理前，`CustomerAccessFilter` 按此 ID 复查数据库中的角色和状态。浏览页导航也以复查结果显示用户身份。

购物车通过 `ProtectedCustomerRoute` 接入，控制器用 `@AuthenticationPrincipal CustomerIdentity` 读取已验证的 ID，查询按此限定归属。后续受保护入口沿用同一机制。新增带参数的登录返回目标时，在 `LoginReturnTargets` 中明确允许的地址和参数。写入表单沿用 Thymeleaf 和 Spring Security 的 CSRF 机制。

所有购物车写操作在事务中先锁本人 `store_user` 行。改量和移除按条目 ID、本人 ID 和表单版本条件写入。本人现有条目版本变化返回 `409` 并提示刷新，本人范围查无记录返回带刷新入口的 `403`。失效条目可移除，上架且有库存的条目可降至库存允许的数量。

认证回归可在客户端运行 `./scripts/mvn27 clean verify`。隔离 MySQL 的状态变化和故障用例、真实 HTTP、Chrome 与空闲超时的验证步骤及结果见[客户端认证联合验收](docs/verification/2026-11-24-user-auth-integration.md)。管理端联动验收 AC-06 待管理端可用。

## 商品列表参数

| 参数 | 允许值与默认值 |
| --- | --- |
| `categoryId` | 可选，一、二级分类 ID。格式合法但分类不可用时返回404。 |
| `productType` | `ALL`（默认）、`PETS`、`SUPPLIES`。直接访问识别到类型的二级分类时，界面选中对应类型。 |
| `keyword` | 商品名称包含匹配，去掉首尾空白，空值等同全量名称，最多120字符。`%` 和 `_` 等特殊字符按字面匹配。 |
| `sort` | `DEFAULT`（默认）、`PRICE_ASC`、`PRICE_DESC`、`NEWEST`。 |
| `page` | 默认1，合法整数小于1时归一为1，超过末页显示空结果和返回有效页链接。 |
| `pageSize` | 默认6，只接受1—50。 |

类型和排序选好后点击“查询”，搜索由“搜索”按钮提交。切换条件回到第1页，翻页保留当前条件。

## 商品详情参数

`id` 为必填的商品 ID，对应 `product.id`。课程演示数据中 [商品 3](http://localhost:8080/product?id=3) 有可切换的相册。ID 缺失、格式错误或超出 BIGINT 范围返回 400。不存在或下架返回 404。有库存的上架商品可加购，数量框默认 1，可选择 1–99 的整数。游客经登录返回原详情，重新确认数量后提交。

## 商品浏览验收步骤

1. 用已配置的 JDK 27 在客户端目录运行 `./scripts/mvn27 clean verify`。用现有课程库环境运行 `./scripts/run-local` 后打开 `/main`。
2. 在首页搜索“猫”，进入列表后翻页。关键词、类型、排序和每页数量应保留。改变排序并点击“查询”后回到第1页。
3. 从首页点「犬类 → 宠物」，再选择「用品」与「价格从高到低」并提交。打开任意商品，核对卡片和详情的商品 ID、名称和价格。通过详情分类路径返回列表。
4. 使用课程演示数据访问 `/product?id=3`，切换相册并返回封面。访问 `/demo/product` 核对原一条商品演示，数据库取数与边界验证方法见[联合验收](docs/verification/2026-11-24-catalog-integration.md)。

## 最小查询示例的调用和职责

```text
GET /demo/product
  → ProductController.showProduct(Model)
  → ProductService.findFirstOnSale()
  → ProductMapper.selectFirstByStatus("ON_SALE")
  → MySQL.MyPetStore.product
  → ProductSummary → Model → product-demo.html → HTML响应
```

| 组件 | 本轮职责 |
| --- | --- |
| Controller | 调用Service，将查询结果放入Model，选择页面；数据库访问异常返回独立500页面 |
| Service | 决定只查询ON_SALE商品；返回Optional区分存在与不存在；不吞掉数据库异常 |
| Mapper | 参数绑定与SQL读取，固定排序和LIMIT；由MyBatis-Plus集成提供Mapper代理 |
| ProductSummary | 只读投影：id为Long，name为String，price为BigDecimal，stock为Integer；并非完整商品实体 |
| Thymeleaf | 转义展示名称、将价格格式化为两位小数、显示库存和空状态；不查询数据库或计算业务库存 |

`@SpringBootApplication`启动组件扫描；`@Controller`和`@Service`由Spring创建。Controller的唯一构造器注入Service，Service的唯一构造器注入Mapper；`@Mapper`使Mapper接口注册为代理Bean。Controller没有`new ProductService`或Mapper依赖。`ProductSummary`由MyBatis映射查询结果，不是Spring单例业务组件。

单条SELECT不需要多步写事务，因此本轮Service没有额外开启写事务；后续业务需要事务时仍由Service负责，本轮不预先增加。

## 查询和三种结果

Mapper执行的等价核对SQL：

```sql
SELECT id, name, price, stock
FROM MyPetStore.product
WHERE status = 'ON_SALE'
ORDER BY sort_order ASC, id ASC
LIMIT 1;
```

| 数据库结果 | HTTP | 页面 |
| --- | --- | --- |
| 返回一条 | 200 | 显示这一条的name、price、stock；行的data-product-id对应数据库id |
| 零条 | 200 | “暂无上架商品”，不补造商品 |
| 数据库访问异常 | 500 | “商品加载失败”，不显示空结果，不输出SQL、连接信息或堆栈 |

真实验收时先执行上面SQL，再请求页面，逐字段对照；固定排序保证在数据未变化时选择同一条。正常页面请求只有SELECT，不改变商品、库存或其他业务数据。

## 测试边界

`ProductReadLoopTest`使用真实Controller、Service、Spring注入和Thymeleaf，只在外部数据库边界使用Mapper替身，覆盖非固定商品值、空结果、失败500、异常信息不泄露、名称转义和零库存。测试资源选择Mockito的接口代理MockMaker；实际运行日志仍出现Mockito动态附加agent警告，因此不承诺无需agent或未来JDK行为不变。

这些测试不证明数据库可连接、Mapper SQL正确或真实数据库含有商品。真实构建、请求与数据库对应证据，以及未验证部分，另见本轮`docs/verification`中的记录。

2026-11-18已使用JDK27通过4项测试和JAR构建，并实际验证数据库不可达时HTTP500。连接现有MySQL 8.4.10后，SQL查到id=52的“金毛寻回犬”，价格2200.00、库存8；连续两次真实请求均返回200，页面字段与SQL结果一致。本轮最小闭环验收通过，详细证据见[验证记录](docs/verification/2026-11-18-product-read-loop.md)。

## 本机已验证的运行配置

本次使用`127.0.0.1:3306/MyPetStore`、`root@localhost`。库中已有课程七表及数据，因此没有重新导入SQL。密码由用户保存在忽略目录的`.local/mysql-password`（权限600），运行时读入环境变量，不写入源码或命令参数。

2026-11-18验收时应用曾保留在8080运行，这不代表以后每次打开项目时都在运行。需要重新启动时，先确保8080没有其他应用占用，再在本目录运行：

```sh
./scripts/run-local
```

2026-11-19已将JDK27固定安装到`/Users/liurenjie/Library/Java/JavaVirtualMachines/jdk-27.0.1.0.3.jdk/Contents/Home`。上述项目脚本通过`scripts/java27-env.sh`统一使用此路径，已不依赖临时JDK。旧的`.local/app.log`和`.local/app.pid`只是上轮运行记录，不能作为当前进程状态的依据。

## 按需切换Java21与Java27

新登录终端默认仍为Java21。在新终端中使用：

```sh
java27
java -version
mvn -v
java21
```

已有终端第一次使用前可执行`source ~/.zshrc`。切换只影响当前终端，普通Maven随`JAVA_HOME`切换；不同终端可同时使用不同版本。IDE项目SDK独立设置，终端切换不会改变已打开工程的SDK，也不会改变已启动的Java进程。

本项目POM的编译版本仍是27；Java21不能直接编译或运行本项目的Java27产物。`./scripts/mvn27`及`./scripts/run-local`始终为本项目选择27，不修改父终端的Java版本。Lombok/Mockito警告的解释见课程工程说明，本轮没有变更依赖或屏蔽警告。

IDEA 已升级到官方正式版2026.3，项目 SDK、Maven 导入器和 Runner 均使用 `oracle-27`。构建完成后，在 IDEA 中选择 `MyPetStore local (JDK27)` 并点击运行。启动项会调用同一启动脚本。2026-11-23 已实测该入口能使用固定 JDK27 启动，商品页返回 HTTP 200。安装备份位置和验收结果见[Java 环境验证记录](/Users/liurenjie/Desktop/软件开发架构平台/MyPetStore-SSM/docs/verification/2026-11-19-java-environment.md)。
