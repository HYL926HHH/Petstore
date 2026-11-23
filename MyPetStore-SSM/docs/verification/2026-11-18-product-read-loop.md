# 2026-11-18 一条上架商品读取闭环：实际验证记录

**当前状态：本轮最小闭环验收通过。代码、隔离行为测试、JAR构建、真实数据库成功查询与HTTP字段对应、数据库故障HTTP500均已检查。本轮未作为完整商品模块交付。**

## 对应需求与调用关系

用户明确要求：真实上架商品的一条名称、价格和库存，由Controller → Service → Mapper → MySQL读取，再交给Thymeleaf展示；区分空结果与数据库失败。本轮不实现完整首页/列表/详情，也不实现登录、购物车、订单或管理员端。

```text
GET /demo/product
  ProductController.showProduct(Model)
    ProductService.findFirstOnSale()
      ProductMapper.selectFirstByStatus("ON_SALE")
        SELECT id, name, price, stock FROM product
        WHERE status = ? ORDER BY sort_order ASC, id ASC LIMIT 1
  → ProductSummary → Model.product → product-demo.html → HTML
```

Controller负责请求、Model与页面/状态码；Service负责只读取上架商品的规则，并让数据库异常继续向Web边界传播；Mapper负责绑定参数和执行SQL；Thymeleaf负责转义、两位小数价格和库存展示。`ProductSummary`只是本轮所需的只读投影，字段类型按配套SQL映射，未扩展结构。

Spring通过`@SpringBootApplication`扫描、创建`@Controller`及`@Service`；两者唯一构造器分别注入Service和Mapper。`@Mapper`接口由MyBatis-Plus集成生成代理Bean。Controller没有直接访问Mapper，也没有自行创建业务对象。单条只读SELECT无需额外多步写事务，Service不依赖页面或HttpSession。

## 实际环境

| 项目 | 实际值 |
| --- | --- |
| 日期与时区 | 2026-11-18，Asia/Shanghai |
| Java/JDK | Oracle JDK 27.0.1.0.3，macOS ARM64；已核对官方SHA-256 |
| 本轮JDK位置 | `/private/tmp/mypetstore-20261118-tools/jdk-27.0.1.0.3.jdk/Contents/Home`；未更改系统默认Java |
| Maven | 3.9.16 |
| Spring Boot | 4.1.2 |
| MyBatis-Plus | Boot4 starter 3.5.18，用户确认采用 |
| 由Boot实际解析的依赖 | MySQL Connector/J 9.7.0、Lombok 1.18.48、Thymeleaf 3.1.5.RELEASE |
| MySQL | 实际服务器8.4.10，TCP `127.0.0.1:3306`，账号`root@localhost`，数据库`MyPetStore` |
| 数据库配置 | 用户选择已有MySQL并将密码保存在`.local/mysql-password`，权限600；密码仅在本机读取并传入进程环境，不输出到证据或源码 |
| 实际库状态 | 已有课程七表及数据；本轮未执行初始化、导入或任何业务数据写入 |

所有Maven依赖下载到独立临时仓库`/private/tmp/mypetstore-20261118-m2`；未修改用户Maven配置。课程工程说明、数据库README仍未提供；本轮依赖来源是用户指定版本、用户确认的MyBatis-Plus官方示例和Spring Boot父POM。

## 已实际执行的检查

| 检查 | 结果 | 能证明什么 |
| --- | --- | --- |
| 两份SQL公共七表结构与原资料哈希复核 | 一致，原资料未改 | 字段依据一致；不是已运行DDL证明 |
| 先写行为测试，再用未接通查询的Service运行 | 4项中3失败、0错误 | 错误空返回无法满足正常商品、转义和失败500要求；见behavior-red.log |
| JDK27执行`mvn clean verify` | 退出0；4测试、0失败、0错误、0跳过；BUILD SUCCESS | 本轮代码可编译，真实模板行为通过，可执行JAR可打包；见clean-verify.log |
| 实际启动可执行JAR | Boot4.1.2、Java27，8080启动成功 | 真实启动与Spring/MyBatis-Plus对象配置可加载 |
| 连接现有MySQL，读取服务器信息与实际DDL | 服务器8.4.10；本轮查询所用id/name/price/stock/status/sort_order字段及约束与课程SQL一致 | Mapper使用的实际字段存在，未根据猜测修改结构 |
| 同库SQL与连续两次真实GET对照 | 两次HTTP200；id52、金毛寻回犬、2200.00、库存8逐项匹配 | Controller → Service → Mapper → MySQL → Thymeleaf真实链路可运行 |
| 请求前后只读核对 | 七表行数及商品关键字段快照SHA-256均一致 | 本轮验收没有重建、清空或改变已核对的商品数据 |
| 真实GET请求，数据库地址为专门构造的本机不可达端口 | HTTP500；显示“商品加载失败”；不含“暂无上架商品”、JDBC或异常堆栈 | 数据库失败分支确实经实际应用返回，不只是MockMvc断言 |
| 独立只读源码审查 | 未发现Critical/Important问题 | 层间职责、SQL、注入、异常与范围经过独立检查；实际数据库验收另有上列证据 |

构建实际使用JDK27，等价命令为：

```sh
JAVA_HOME=/private/tmp/mypetstore-20261118-tools/jdk-27.0.1.0.3.jdk/Contents/Home \
PATH=/private/tmp/mypetstore-20261118-tools/jdk-27.0.1.0.3.jdk/Contents/Home/bin:$PATH \
mvn -B -ntp \
  -s /private/tmp/mypetstore-20261118-tools/maven-settings.xml \
  -Dmaven.repo.local=/private/tmp/mypetstore-20261118-m2 \
  clean verify
```

真实故障请求证据见同名子目录的`failure-request.json`、`failure-response.html`、`failure-http-app.log`。首次探测在应用启动前收到503，不能视作应用结果；改为等待`Started MyPetStoreApplication`明确出现后，重新请求得到500。没有为此修改生产代码。

故障测试只占用一个未监听的本机端口作为不可达数据库夹具，没有访问、创建、初始化或停止用户的MySQL。检查后仅停止故障测试应用进程。随后使用正确数据库配置启动的应用保留在`http://127.0.0.1:8080/demo/product`，供用户查看。

## 测试输入与真实数据库证据的边界

隔离测试输入包括名称“查询返回的商品甲”、价格23.40、库存17，以及脚本样式名称/库存0；它们只存在测试代码中，用于证明页面使用返回值和转义，不是生产模板中的硬编码商品，也不是已读取的数据库记录。

实际连接后发现数据库已经有课程表和数据，未重复执行01或02脚本。执行以下只读SQL后，以同库配置启动本轮JAR并连续两次请求`GET /demo/product`：

```sql
SELECT id, name, price, stock
FROM MyPetStore.product
WHERE status = 'ON_SALE'
ORDER BY sort_order ASC, id ASC
LIMIT 1;
```

| 字段 | 真实数据库结果 | 两次HTTP200页面结果 |
| --- | --- | --- |
| id | 52 | 行属性`data-product-id="52"` |
| name | 金毛寻回犬 | 名称：金毛寻回犬 |
| price | 2200.00 | 价格：¥2200.00 |
| stock | 8 | 库存：8 |

原始查询与响应见同名子目录的`success-query.sql`、`success-query.tsv`、`success-response.html`、`success-request.json`、`success-app.log`；实际DDL见`product-ddl.txt`，查询前状态见`database-before.json`。

前后行数均为：store_user=4、category=15、product=60、product_image=100、cart_item=10、sales_order=10、sales_order_item=20。商品全部记录的id/name/price/stock/status/sort_order/version有序快照在请求前后SHA-256均为`205fafcf1eb83996f438cf6fd6e30cdcc9c1954c989e02f70f48db329292be62`。这些是已核对范围的证据，不把行数相同当成所有表所有字段均相同的证明。

无结果分支已在隔离测试验证；没有为了验证它而下架或删除共享库商品。

## 数据变化、问题与本轮决策

- 本轮建立真实数据库连接，仅执行SELECT/SHOW等只读核对；没有初始化、修改表结构或写入业务数据。七表行数和商品快照前后一致；原PRD、指导书和两份SQL保持原样。
- 真实成功查询、Mapper到实际表的运行映射、商品与HTTP字段对应均已验证；无结果分支只在隔离测试中验证，没有通过改动共享库制造空结果。
- 页面HTML及可见字段经过实际请求解析核对；未进行浏览器人工视觉检查。课程工程说明和数据库README仍缺失。
- Java27编译时Lombok发出`sun.misc.Unsafe`弃用警告；测试时Mockito/Byte Buddy仍发出动态agent加载警告。当前构建通过，未隐藏警告，也没有擅自升级或覆盖依赖版本。
- 当前目录不是Git仓库，不能创建基于已有提交的工作树或提供Git提交号；仅在指定工作目录新增独立客户端子目录，未初始化仓库、推送或伪造历史。这使本轮没有Git提交记录。
- JDK27和Maven临时依赖目录可能被系统清理。用户日常运行仍需在本机配置JDK27和数据库环境变量，README给出了构建与启动步骤。
- 已确认设计固定最小入口与取数规则；没有新增完整商品功能或推进下一模块。审查中对README的动态agent陈述已按实际日志更正，未改变生产行为。

## 实际新增文件清单

客户端工程全部位于`MyPetStore-SSM/`：

- `pom.xml`、`.gitignore`、`README.md`
- `src/main/java/com/mypetstore/MyPetStoreApplication.java`
- `src/main/java/com/mypetstore/product/ProductSummary.java`
- `src/main/java/com/mypetstore/product/ProductMapper.java`
- `src/main/java/com/mypetstore/product/ProductService.java`
- `src/main/java/com/mypetstore/product/ProductController.java`
- `src/main/resources/application.yaml`
- `src/main/resources/templates/product-demo.html`
- `src/main/resources/templates/database-error.html`
- `src/test/java/com/mypetstore/product/ProductReadLoopTest.java`
- `src/test/resources/mockito-extensions/org.mockito.plugins.MockMaker`
- `docs/verification/2026-11-18-product-read-loop.md`（本记录）
- `docs/verification/2026-11-18-product-read-loop/`下13份原始证据：clean-verify.log、behavior-red.log、failure-http-app.log、failure-response.html、failure-request.json、jdk27.sha256、product-ddl.txt、success-query.sql、success-query.tsv、database-before.json、success-response.html、success-request.json、success-app.log

工作目录另新增：

- `docs/superpowers/specs/2026-11-18-product-read-loop-design.md`
- `docs/superpowers/plans/2026-11-18-product-read-loop.md`
- `docs/superpowers/plans/2026-11-18-product-read-loop-progress.md`

`target/`是忽略的构建产物，内含可运行`mypetstore-ssm-0.0.1-SNAPSHOT.jar`；`.local/mysql-password`由用户保存，`.local/app.log`和`.local/app.pid`是本轮启动产生的本机文件，均已忽略，不包含在源码清单中。临时JDK、Maven仓库和验证脚本位于`/private/tmp/`，没有改动系统默认Java、管理员工程或课程SQL。
