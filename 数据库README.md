# MyPetStore 数据库 README（项目补充草案）

版本：v0.1。编写日期：2026-11-19。状态：待用户审核。

本文说明课程 SQL、已有数据库的使用、首次导入条件和最小商品查询验收。它根据现有 SQL 与实际验收记录补写，不代表老师另行发布的数据库说明；不创建新的表结构版本。完整工程约定见[课程工程说明](/Users/liurenjie/Desktop/软件开发架构平台/课程工程说明.md)。

## 1. 先区分三件事

- **MySQL 服务**：运行数据库的程序，本机连接地址为127.0.0.1:3306。
- **MyPetStore 数据库**：MySQL 服务里的一个库，客户端与管理端共享它。
- **课程 SQL 文件**：首次建表或填入演示数据的脚本。它们不是每次启动都要执行的程序，也不会自动配置 Spring Boot 的连接密码。

2026-11-18 已实际确认本机 `MyPetStore` 中有课程七表和数据，因此当前实例应跳过第4节的首次导入，直接检查连接及查询。这个结论是上轮验收记录，不替代以后重装或换实例后的核对。

## 2. 两份 SQL 的区别

| 文件 | 包含内容 | 适用场景 |
| --- | --- | --- |
| [01-schema.sql](/Users/liurenjie/Desktop/软件开发架构平台/01-schema.sql) | 完整七表结构，不含业务数据 | 明确需要空数据的首次初始化 |
| [02-schema-with-demo.sql](/Users/liurenjie/Desktop/软件开发架构平台/02-schema-with-demo.sql) | 同一套完整七表结构，加课程教学数据 | 需要演示商品和教学账号的首次初始化 |

两份脚本头部都注明 MySQL 8.0.16+ / 8.4、InnoDB、utf8mb4，使用 `utf8mb4_0900_ai_ci`；角色与状态等枚举字段单独使用区分大小写的 ASCII 排序规则。脚本设置执行会话时区为 `+08:00`，这不等于替其他数据库连接或整个服务器设置了时区。

01和02的公共七表结构已经逐字核对一致。**两份二选一，不按编号先后执行；02不是给01追加数据的脚本。** `CREATE DATABASE IF NOT EXISTS` 只对建库语句生效，不代表重复运行整份脚本安全；已有同名表时建表会报错。

正常启动由[application.yaml](/Users/liurenjie/Desktop/软件开发架构平台/MyPetStore-SSM/src/main/resources/application.yaml)中的 `spring.sql.init.mode=never` 禁用自动 SQL 初始化。不要把这两份脚本挂到应用启动流程。

## 3. 连接已有数据库：当前应使用的流程

在终端执行以下命令，MySQL 会另行提示输入数据库密码。密码输入时通常不回显，不要把密码接在参数后面：

```sh
mysql --protocol=TCP --host=127.0.0.1 --port=3306 --user=root --password --default-character-set=utf8mb4
```

登录后先执行只读检查：

```sql
SELECT VERSION() AS mysql_version, CURRENT_USER() AS authenticated_account;
SHOW DATABASES LIKE 'MyPetStore';

SELECT TABLE_NAME
FROM information_schema.tables
WHERE TABLE_SCHEMA = 'MyPetStore'
  AND TABLE_TYPE = 'BASE TABLE'
ORDER BY TABLE_NAME;
```

如果查到课程表，不执行初始化。接着使用已有数据库：

```sql
USE MyPetStore;
SHOW CREATE TABLE product;

SELECT id, name, price, stock
FROM product
WHERE status = 'ON_SALE'
ORDER BY sort_order ASC, id ASC
LIMIT 1;
```

MySQL 查询客户端中的 `root@localhost` 表示账号和主机范围。Spring Boot 的用户名填写 `root`，主机和端口写在 JDBC URL 中，不把 `root@localhost` 整体填成用户名。

若终端提示找不到 mysql，说明当前 PATH 中没有客户端命令；应使用已安装客户端的真实路径或在现有数据库工具中执行同样的 SQL，不能据此认定数据库没有启动，也不要重新初始化数据库。

## 4. 仅在新实例或确认空库时首次导入

**当前已验收实例不需要执行本节。以下是未在本轮重新执行的操作说明。**

1. 用第3节确认主机、端口、账号和库名，确保目标确实是准备首次使用的课程库。
2. 数据库不存在时，两份脚本均可创建 `MyPetStore`。如果库已经存在，必须确认其中没有表或视图等已有对象；不能只因 product 没有数据就认定为空库。
3. 选择一种初始化方式。本项目最小真实商品展示需要数据，首次演示通常选02；明确需要空业务数据时才选01。
4. 在刚才登录的 MySQL 命令行中执行所选文件。以下示例仅为02，不要接着执行01：

```sql
SOURCE /Users/liurenjie/Desktop/软件开发架构平台/02-schema-with-demo.sql;
```

5. 等待脚本结束并检查所有输出；再执行第3节的表结构与商品 SELECT 核对，不能只凭界面出现数据库名称就认定导入成功。脚本里的只读核对和锁定语句可能返回结果集，不能把所有结果集都当成错误。

使用01后，商品查询返回零条是正常的；不能直接再运行含建表的02补数据。若需要改成演示数据，应先明确现有库的保留与初始化方案，不自行删除或覆盖。

发生 `Table already exists`、外键、CHECK 或重复键错误时停止，保留报错和已执行进度，核对目标库与脚本版本。不要加 `--force` 跳过错误，不通过关闭外键/CHECK、删表、清空数据来强行完成。MySQL 的建库、建表等 DDL 会造成隐式提交；脚本后半段的事务不能保证整份文件包含 DDL 的导入整体回滚，见[MySQL 8.4 隐式提交说明](https://dev.mysql.com/doc/refman/8.4/en/implicit-commit.html)。

## 5. 表与关键约束

以下概览直接来自课程 SQL，完整定义以 SQL 为准，不用本文反向生成新 DDL。本轮代码只读取 product；描述其他表仅为解释共享数据库，不表示本轮实现相应业务。

| 表 | 作用 | SQL 中的关键约束 |
| --- | --- | --- |
| store_user | 普通用户及管理员教学账号 | username唯一；password_hash保存BCrypt散列；role为CUSTOMER/ADMIN；status为ENABLED/DISABLED |
| category | 两级分类资料 | code唯一；同父级名称唯一；parent_id自关联；parent_key为生成列，不由应用写入 |
| product | 单SKU商品、售价、可销售库存 | sku唯一；关联category；price>0、stock≥0；status仅DRAFT/ON_SALE；sort_order和version非负 |
| product_image | 商品相册 | 关联product；图片路径非空；sort_order非负 |
| cart_item | 用户持久购物车条目 | user_id/product_id组合唯一；quantity为1—99；version非负；不保存成交单价 |
| sales_order | 订单、收货与模拟支付信息 | order_no唯一；payment_no可空唯一；总额>0；状态、支付字段与时间具有CHECK约束 |
| sales_order_item | 成交时商品与价格快照 | order_id/product_id组合唯一；quantity为1—99；line_amount=unit_price×quantity且>0 |

七表均使用自增 BIGINT 主键，Java 映射为 Long；金额为 DECIMAL(12,2)，Java 使用 BigDecimal。外键的删除和更新动作为 RESTRICT，不通过级联删除清理交易资料。

部分业务规则不会仅靠这些外键和 CHECK 自动完成。例如二级分类归属、购物车最多20种、归属权限、库存与版本更新、订单合计、状态迁移和下单原子性仍需按 PRD 在 Service 中实现。SQL 末尾对此已有说明；本轮不提前实现这些业务。

### 本轮 product 查询字段

| 字段 | SQL 类型与空值 | 默认值或约束 | 本轮用途 |
| --- | --- | --- | --- |
| id | BIGINT NOT NULL | AUTO_INCREMENT，主键 | 与HTML的data-product-id核对 |
| name | VARCHAR(120) NOT NULL | 去空白后不能空 | 页面转义显示名称 |
| price | DECIMAL(12,2) NOT NULL | >0，无默认值 | BigDecimal，显示人民币两位小数 |
| stock | INT NOT NULL | 默认0，≥0 | 显示实际库存，0也合法 |
| status | VARCHAR(16) NOT NULL | 默认DRAFT；仅DRAFT/ON_SALE，区分大小写 | WHERE限定ON_SALE |
| sort_order | INT NOT NULL | 默认0，≥0 | 与id组成稳定排序 |

ProductSummary只映射前四项；status和sort_order用于SQL条件及排序，不要求为此扩展投影。SQL还含sku、category_id、summary、description、cover_image、version和时间字段；不因当前页面暂时不用而删除或修改它们。

## 6. 两类账号和密码不能混用

| 类型 | 本项目说明 |
| --- | --- |
| MySQL连接账号 | 本机验收使用root@localhost，应用用户名为root；实际密码由用户在本机提供，不写入本文 |
| 商城教学账号 | 02脚本提供alice、bob、disabled、admin，属于store_user中的业务数据，不是MySQL账号 |

02脚本第222—234行说明教学演示密码统一为 `PetStore123!`，保存为各自独立盐的 BCrypt 散列、cost=10；alice与bob是启用的普通用户，disabled是禁用的普通用户，admin是启用的管理员。这里说明的是脚本初始化约定，不声称已有库中的密码从未被其他人修改，也不声称本轮已经有可用登录页面。

不要用商城教学密码去替换 MySQL root 密码，也不要在 SQL 中用 MD5/SHA2 替代既定 BCrypt 校验。本轮未实现登录或密码校验。

## 7. Spring Boot 连接方式

本机已验收的连接为：

```text
PETSTORE_DB_URL=jdbc:mysql://127.0.0.1:3306/MyPetStore
PETSTORE_DB_USERNAME=root
PETSTORE_DB_PASSWORD=从本机私有配置读入，不在这里填写
```

这是变量说明，不是让应用自动读取的配置文件。客户端没有硬编码数据库地址或密码；具体启动命令见[客户端 README](/Users/liurenjie/Desktop/软件开发架构平台/MyPetStore-SSM/README.md)。本机密码保存于客户端 `.local/mysql-password`，该目录被忽略，权限600；不要上传或在排障截图中显示内容。

两端共享数据库，但各用自己的进程配置、端口和 Session Cookie。管理端连接配置由其负责人维护；本会话不写入管理员工程，也不代替管理员端验收。

## 8. 真实商品查询验收

使用第3节的 SELECT，然后请求 [GET /demo/product](http://127.0.0.1:8080/demo/product)，逐项核对：

| 核对项 | 2026-11-18 实际SQL结果 | 同日实际HTTP页面 |
| --- | --- | --- |
| id | 52 | data-product-id="52" |
| name | 金毛寻回犬 | 金毛寻回犬 |
| price | 2200.00 | ¥2200.00 |
| stock | 8 | 8 |

两次真实请求均返回HTTP200。该结果是当时已有库的数据，不是应硬编码到模板或今后永远不变的验收常量。若其他人合法改变商品状态、排序、价格或库存，应重新用同库同条件 SQL 对照当前页面，而不是把数据库改回52号商品来凑结果。

同日请求前后，七表行数均为：store_user=4、category=15、product=60、product_image=100、cart_item=10、sales_order=10、sales_order_item=20；全部商品关键字段快照也相同。这些是历史验收证据，不要求以后所有业务操作后仍维持该行数，也不能凭行数相同证明所有表的每个字段均未变化。

原始SQL、结果、HTML、HTTP记录、实际DDL和前后快照见[验证记录及证据目录](/Users/liurenjie/Desktop/软件开发架构平台/MyPetStore-SSM/docs/verification/2026-11-18-product-read-loop.md)。本次补写文档没有重新连接或写入数据库。

## 9. 空结果、访问失败与常见问题

| 现象 | 排查方向 | 预期页面 |
| --- | --- | --- |
| 查询成功但没有ON_SALE记录 | 核对库名和status；使用01空库时尤其可能出现 | HTTP200，“暂无上架商品” |
| Access denied | 核对MySQL账号、密码来源和连接主机范围 | 数据访问失败时HTTP500，不能当空结果 |
| Unknown database / 表不存在 | 核对实例、库名、已导入脚本及实际表；先查现状，不直接重跑02 | 数据访问失败时HTTP500 |
| 连接被拒绝或超时 | 检查原MySQL服务是否启动、3306是否正确、目标是否本机 | 数据访问失败时HTTP500 |
| 页面价格或名称与SQL不同 | 确认两个检查使用同一库、同一筛选排序，并排除期间数据变化 | 以实际一致性证据判断，不写死商品 |

真实无结果场景只在隔离测试中验证过，没有为了验收而删除或下架共享库商品。真实数据库不可达的500场景已通过专用不可达端口验证，没有停止用户的MySQL服务。错误页面不输出连接信息、密码、SQL或异常堆栈。

## 10. 备份、恢复与变更边界

已有数据需要重装、修复或迁移时，先确认目标实例、备份文件和保留范围，再单独制定恢复步骤；不能把重新运行02当作恢复。备份文件也可能含账号散列和业务资料，应放在本机私有目录，不作为普通源码分享。

本轮没有新建备份、执行恢复或验证恢复流程，因此本文不提供已验证恢复成功的承诺，也不交付删除现有库后重建的命令。新增字段或结构迁移需要单独任务与明确依据；继续以现有课程 SQL 为字段和约束依据，不复制出另一套互相冲突的DDL。

## 11. 本轮检查与待审核事项

本轮只读核对原SQL、PRD、指导书、现有配置、构建日志和验收证据；确认01/02公共结构一致、表名及本轮字段有来源。检查新增文档链接及原始资料/源码哈希，不执行初始化、写库或账号变更。

请审核这份数据库使用说明是否清楚，尤其是“当前实例不重导入”“01/02二选一”“MySQL密码与商城教学密码分开”。尚未执行的首次导入与恢复说明没有被写成已完成验证；老师原版数据库README仍未提供。
