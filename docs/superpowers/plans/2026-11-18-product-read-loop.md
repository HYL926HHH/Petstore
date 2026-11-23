# 一条上架商品查询 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 真实MySQL的一条ON_SALE商品通过分层调用和Thymeleaf显示，明确区分空结果和访问失败。

**Architecture:** 按用户已确认的设计，使用构造器注入串联Controller、Service与Mapper。Mapper只读现有product表；Thymeleaf只负责展示；不执行应用启动初始化。

**Tech Stack:** Java/JDK27、Maven、Spring Boot4.1.2、JAR、YAML、MyBatis-Plus Boot4 starter3.5.18、Lombok、DevTools、Spring MVC、Thymeleaf、Boot管理的MySQL驱动和测试依赖。

**Spec:** ../specs/2026-11-18-product-read-loop-design.md（用户已确认按设计和版本实现）

## Global Constraints

- 仅客户端MyPetStore-SSM；不修改配套SQL或已有数据库结构；不扩展业务模块。
- 8080、PETSTORE_USER_SESSION；SQL初始化never；数据源由明确的环境变量提供。
- Service不依赖页面或HttpSession；金额BigDecimal；所有查询限定一条并使用固定排序。
- 不以模拟测试替代真实MySQL/HTTP证据；缺少条件时明确标未验证。

## Review Focus

- 数据库故障必须500，不能变成“暂无商品”。
- 无结果时不显示假商品或空表字段。
- 名称中的HTML必须转义，价格保持两位小数，库存0可显示。
- 只查询ON_SALE，固定sort_order/id排序，不加载全表。
- 正常启动与验收查询不改库；首次初始化仅在已确认的空库进行。

### Task 1: 最小客户端闭环与行为测试

**Files:** MyPetStore-SSM/pom.xml、.gitignore、src/main/resources/application.yaml、两个templates；com/mypetstore下启动类及product包的ProductSummary、ProductMapper、ProductService、ProductController；ProductReadLoopTest。

**Interfaces:** ProductMapper.selectFirstByStatus(String): ProductSummary；ProductService.findFirstOnSale(): Optional<ProductSummary>；GET /demo/product。

- [x] 准备Java27，验证依赖来源；创建Maven/YAML构建配置。
- [x] 先写并运行失败的HTTP+真实模板行为测试：非固定商品值正确渲染、空结果、数据库异常500、名称转义和零库存。
- [x] 实现映射、参数化Mapper查询、Service规则、Controller响应及两个模板。
- [x] 运行完整测试与JAR构建，确认Java27和依赖实际解析版本。

### Task 2: 真实数据库对应验收与说明

**Files:** MyPetStore-SSM/README.md、docs/verification/2026-11-18-product-read-loop.md；必要的本机实例使用说明（仅用户选择创建实例时）。

**Interfaces:** 明确的PETSTORE_DB_URL、PETSTORE_DB_USERNAME、PETSTORE_DB_PASSWORD环境变量；现有product表SQL。

- [x] 用户确定数据库实例后，核对实际DDL；目标库已有课程七表及数据，未重新导入或初始化。
- [x] 实际启动JAR，连续两次GET /demo/product，保存HTTP结果，与同库同条件SQL逐字段对照：id52、金毛寻回犬、2200.00、库存8一致。
- [x] 保持共享业务数据不变；前后七表行数与商品快照一致；隔离测试验证空与失败分支，真实失败验证未关闭他人服务。
- [x] 记录实际命令、环境、检查结果、未验证项和修改文件；解释各层职责及注入点，停止本轮。正确配置的本机8080应用保留供用户查看。

当前目录不是Git仓库；本轮不捏造提交、工作树或已有测试基线。计划按用户的“按这份设计和版本实现”指令在当前会话执行。
