# 一条上架商品查询最小闭环设计

本轮需求依据：用户 2026-11-18 的任务说明；PRD V1.1 的分层、真实数据、ON_SALE 与异常/空结果约束。本轮不交付完整商品模块。

## 已明确的约束

- 只创建客户端 `MyPetStore-SSM`，不修改管理员端或配套 SQL。
- JDK/Java 27、Maven、JAR、YAML、Spring Boot 4.1.2。
- 引入 Lombok、DevTools、Spring MVC Web、Thymeleaf、MyBatis-Plus；MySQL 驱动为真实查询所必需。
- Controller → Service → Mapper → MySQL，Spring 管理并注入各对象；Service 不依赖页面或 HttpSession。
- 正常启动不执行建表或数据初始化，不添加登录、购物车、订单、管理员端及其他商品功能。

## 实现方式（待确认）

- `GET /demo/product` 是本轮验证入口，明确区别于完整商城页面。
- Service 决定只读 `ON_SALE` 商品；Mapper 使用参数绑定，按 `sort_order, id` 升序取一条，仅读取既有 `id/name/price/stock` 字段。
- 使用只读商品映射 `ProductSummary`，金额为 `BigDecimal`；不推测其他实体字段，不修改表结构。
- Controller 通过构造器注入 Service，Service 通过构造器注入 Mapper；Mapper 接口由 MyBatis-Plus 集成生成代理并注入。
- 成功：HTTP 200，Thymeleaf 转义显示真实名称、人民币两位小数价格、库存。
- 没有上架商品：HTTP 200，显示“暂无上架商品”，不填充假商品。
- 数据库访问失败：HTTP 500，显示“商品加载失败，请稍后重试”；页面不暴露 SQL、密码或异常堆栈，不转成空结果。
- 数据源通过环境变量配置，客户端端口8080、Cookie名 `PETSTORE_USER_SESSION`，SQL初始化明确禁用。

## 方案取舍

采用一条固定、带LIMIT的Mapper查询：容易将SQL、数据库结果和页面对应起来，也不需要引入分页插件。本轮不使用完整商品CRUD、列表筛选或首页布局，避免越出最小闭环。

## 预计文件

`MyPetStore-SSM/pom.xml`、`.gitignore`、`README.md`；`src/main/resources/application.yaml`、`templates/product-demo.html`、`templates/database-error.html`；启动类、ProductSummary、ProductMapper、ProductService、ProductController；一个覆盖真实模板渲染、空结果及失败区分的测试文件；验收记录。

## 验收

先运行失败的行为测试，再实现并运行完整测试与JAR构建；以Java27实际启动后，使用真实GET请求对照同一MySQL的SELECT结果。成功查询只读数据；空结果与数据库失败优先用隔离测试验证，不更改共享库状态。不以模拟测试代替真实连接证据。

## 缺失资料与待确认项

- 没有课程工程说明、数据库README，也没有已存在的客户端工程。
- MyBatis-Plus的课程版本未指定。官方当前Boot4安装示例是 `com.baomidou:mybatis-plus-spring-boot4-starter:3.5.18`；只有经确认后才写入依赖。其余受Spring Boot管理的依赖沿用4.1.2的BOM，不另猜版本。
- 尚需可读取的课程MySQL主机、端口、库名、用户名及密码所在的本地配置/环境变量位置；不在源码或聊天记录中写入密码。
- 本机尚未发现JDK27。实际构建前需准备JDK27；不以Java21/25的运行冒充Java27验证。

版本依据：https://docs.spring.io/spring-boot/system-requirements.html 、https://baomidou.com/getting-started/install/ 。
