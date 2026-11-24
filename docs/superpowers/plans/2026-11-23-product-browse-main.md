# MyPetStore 商品浏览阶段0与 Main 实现计划

> 阶段0已完成资料核对、基线验证与本地 Git 基线。用户明确继续后，阶段1已完成实现与验收。Main、Category、Product 各自实现、验收和提交后暂停。

**目标**　实现游客可访问的 `GET /main`，用真实分类和上架商品渲染已有首页设计。

**依据**　用户本轮任务说明、PRD V1.1 的 §4.3、FR-G-00、FR-G-01、第13、14章，以及课程 SQL。课程工程说明与数据库 README 是项目补充草案。参考 HTML 提供布局和现有素材。

**技术栈**　Java/JDK27、Spring Boot 4.1.2、MyBatis-Plus 3.5.18、Spring MVC、Thymeleaf、Maven、MySQL。继续使用8080、原数据源环境变量和 `spring.sql.init.mode=never`。

## 阶段0检查记录

| 检查 | 预期 | 实际结果和证据 | 状态 |
| --- | --- | --- | --- |
| 构建与现有测试 | 固定 JDK27 可构建现有客户端，四项演示测试通过 | 在项目源码的临时副本运行 `./scripts/mvn27 -o -B -ntp clean verify`。Maven 3.9.16、JDK 27.0.1.0.3、`release 27`。BUILD SUCCESS，4项通过，0失败、0错误、0跳过。Lombok、Mockito 原有警告保留 | 通过 |
| 现有运行入口 | 真实 MySQL 商品经原有链路渲染 | 请求已有实例 `GET /demo/product` 返回 HTTP 200，行标识52、金毛寻回犬、¥2200.00、库存8，与默认排序 SELECT 的首行一致 | 通过 |
| 课程 SQL | 两份脚本共用同一七表结构 | 两脚本公共 DDL 字节一致。核对了 `category`、`product` 和 `product_image` 的字段、索引、外键与约束，原脚本未改 | 通过 |
| 原型和打包 | 已导入的原型文件完整 | 65份原型文件与原目录、临时构建 JAR 中的 `ui-reference/` SHA-256 逐项一致 | 通过 |
| 真实库首页数据 | 当前课程库足以验证两级导航、可见性与排序 | MySQL 8.4.10。只读 SELECT 查到5个一级、10个二级分类，54件 ON_SALE、6件 DRAFT，3件上架商品零库存。两个首页候选顺序列于下方 | 通过 |
| 首页或浏览器行为 | 阶段1以后按各阶段范围验收 | 现有代码只有 `/demo/product`。当前已执行请求为 HTTP 检查，未进行正式浏览页面或浏览器视口验收 | 未验证 |

现有请求由 `ProductController.showProduct` 接收，经构造器注入的 `ProductService.findFirstOnSale` 设定状态，再由 `ProductMapper.selectFirstByStatus` 执行绑定参数的只读 SQL。Controller 把返回的 `ProductSummary` 放入 Model，Thymeleaf 的 `product-demo.html` 转义并格式化输出。原四项 MVC 测试覆盖返回字段、空结果、数据访问异常和转义/零库存。它们替换 Mapper，因此真实 SQL 和数据库连接由独立的 HTTP 与 SELECT 核对提供证据。

真实 MySQL 上执行的后两条阶段0预检，以查询时数据为准。两个列表的 ID 仅作证据，不能写进代码或测试固定预期。

```sql
SELECT id, name, price, stock, cover_image, created_at
FROM product WHERE status = 'ON_SALE'
ORDER BY created_at DESC, id DESC LIMIT 3;

SELECT id, name, price, stock, cover_image, sort_order
FROM product WHERE status = 'ON_SALE'
ORDER BY sort_order ASC, id ASC LIMIT 4;
```

| 查询 | 实际 ID 顺序 |
| --- | --- |
| 新品上架 | 71、70、69，三条创建时间相同，按 ID 倒序 |
| 精选推荐 | 52、53、21、22，前两条排序值相同，按 ID 升序 |

基线使用工作区为仓库根，沿用已配置 Git 身份。系统 Git 入口提示 Xcode 许可限制，实际使用可运行的 `/Applications/Xcode.app/Contents/Developer/usr/bin/git` 2.54.0。基线提交为 `79604f5cb182a4086d99eac6612f598218623870`，附带注释标签 `backup-before-product-browse-2026-11-23`，功能分支为 `feat/product-browse`。基线按明确路径纳入94份项目文件，忽略构建产物、私有环境文件、本机日志、工作缓存、压缩包和导图。无关文档与历史验收附件留在本机工作区。没有已配置的课程远程，尚未完成远程备份。

## 资料差异与处理范围

| 位置 | 影响 | 当前口径 |
| --- | --- | --- |
| PRD §3.3 第6页与 FR-G-02 第11—12页、第13章第35页、第14章第37页 | 前者排除价格/新品排序切换，后者列出四种排序。PDF 第12页的小节标题提前出现，下面编号1—8的内容仍是列表规则，商品详情表从第13页开始 | 用户本轮明确要求 DEFAULT、PRICE_ASC、PRICE_DESC、NEWEST，按该口径实现。详情以第13页 FR-G-03 为准 |
| 原型 `Main.html` 第17—31行、第54—74行、第118—139行和第152—186行 | 固定分类、SKU搜索提示、购物车固定徽标、热卖榜、静态价格、SKU链接与直接加购 | 正式模板按 FR-G-01/第13章替换，品牌区、横幅、分类导航和卡片布局保留。游客徽标为0，未接入的入口显示“尚未开放” |
| `02-schema-with-demo.sql` 第376、432行等 | 共81个不同的字面站内图片路径，参考 UI 包匹配41个，缺40个。包括部分首页候选使用的 `images/supplies/DOG-LEASH-26.svg` 和 `images/pets/DOG-GOLDEN-26.jpg` | 直接采用 PRD 的站内占位图规则。已有文件发布到原相对路径，缺图回退统一资源，数据库路径不改 |
| `02-schema-with-demo.sql` 第237—254行，PRD §7.2 第19页、FR-G-02 和第14章 | 现有二级分类编码均有 `_PETS` 或 `_SUPPLIES` 后缀。SQL 和管理端 PRD 未规定将来新增的任意编码如何分类 | 阶段2按已核实的编码约定处理现有课程分类。新增非约定编码的类型归属缺少依据，该部分待确定，不依赖中文名；阶段1导航按真实层级列出分类 |
| 指导书“三、实验要求”和项目补充草案 §9 | 指导书要求提交到实验分组表中的仓库，当前资料没有分组表或已确定的远程地址 | 本轮完成本地版本。课程远程明确后，按范围推送功能分支与本轮标签 |

阶段1开始时，用户确认保留价格和新品排序切换、缺位素材采用统一站内图、新增非约定分类编码的类型归属待确定，并提供课程远程 [Gitee 仓库](https://gitee.com/sakura420/petstore)。功能分支和基线标签使用该远程。

后续列表参数已确定为 `categoryId`、`productType`、`keyword`、`sort`、`page`、`pageSize`，详情用 `id`。Main 的分类导航仅传 `categoryId`，搜索只传 `keyword`，两栏更多链接进入无筛选的 `/category`，商品链接传 `/product?id=...`。这些 URI 在阶段1按最终契约生成，Category 和 Product 的响应分别在阶段2、3实现，三页联动待阶段4验收。

## 阶段1请求链与文件安排

```text
GET /main
  → HomeController.showHome(Model)
  → CatalogService.loadHome()
  → CategoryMapper.selectNavigationRows()
     CatalogProductMapper.selectNewestOnSale("ON_SALE")
     CatalogProductMapper.selectFeaturedOnSale("ON_SALE")
  → MySQL category 和 product
  → 两级导航及两个商品列表放入 Model
  → Thymeleaf Main.html → HTML
```

| 预计路径（相对客户端） | 职责 |
| --- | --- |
| `src/main/java/com/mypetstore/catalog/HomeController.java` | 构造器注入 Service，映射 `GET /main`，组织 Model，返回 `Main`。 |
| `src/main/java/com/mypetstore/catalog/CatalogService.java`、`HomePage.java` | 组装两级分类，保留两个独立列表，给模板提供展示数据。无 Web 或 Session 参数。 |
| `src/main/java/com/mypetstore/catalog/CategoryMapper.java`、`CategoryRow.java` | 一次查出 `id,parent_id,name,code`，使用 `sort_order,id` 稳定排序，按真实父子 ID 组织导航。 |
| `src/main/java/com/mypetstore/catalog/CatalogProductMapper.java`、`CatalogProductRow.java` | 两条固定顺序及 LIMIT 的 SELECT，绑定 ON_SALE，映射 ID、名称、封面、价格、库存及卡片需要的简介。金额用 BigDecimal，商品 ID 用 Long。 |
| `src/main/java/com/mypetstore/catalog/CatalogImageResolver.java` | 将有效且实际存在的站内资源路径交给模板，给缺失或无效路径返回同一个站内占位。 |
| `src/main/java/com/mypetstore/catalog/CatalogErrorHandler.java`、`src/main/resources/templates/error/500.html` | 浏览页面通用失败响应。阶段1处理首页技术故障，保留重试链接及 HTTP 500。后续阶段扩展400/404。既有演示错误处理保持原约定。 |
| `src/main/resources/templates/Main.html`、`templates/catalog/fragments.html` | 由原型提取首页和通用导航。Thymeleaf 用 `th:text` 及站内 URL 表达式生成结果，价格两位小数，两栏保留独立标题与空状态。 |
| `src/main/resources/static/css/catalog.css`、`static/images/` | 保存需要的样式、品牌横幅和现有图片。图片路径保持 SQL 的 `images/...` 结构，用已存在的 `images/logo.png` 作为统一占位。保留本地字体回退，按两个指定宽度检查导航和卡片。 |
| `src/test/java/com/mypetstore/catalog/HomePageMvcTest.java` | 验证真实 Controller、Service、Thymeleaf 的 HTTP 和页面行为；替换数据库 Mapper。 |
| `README.md`、`docs/verification/` | 阶段1完成后更新首页入口、检查范围及验收证据。 |

说明：原 `ProductSummary` 只有 id、name、price、stock，继续只服务 `/demo/product`。首页视图使用自己的查询投影及展示结构。图片 URL 由受限的站内相对路径生成。模板接收已确定的图片路径，并用 Thymeleaf 处理应用上下文路径；应用端已选定占位，页面不使用重复替换的 onerror 脚本。

## 阶段1验收与提交步骤

- [x] 在实现前确认真实 `/main` 返回404，新增测试首次运行因缺少首页类型未编译。实现后覆盖200正常与空态、两栏重复、数量不足、真实分类 ID 链接、搜索入口、名称转义、游客徽标、缺图和500响应。
- [x] 接通三个只读 Mapper 查询、Service 和正式模板。核对首页无模拟商品和前端业务脚本。
- [x] 用固定 JDK27 执行现有和新增 MVC 测试，并对比共享 MySQL SELECT 与 `GET /main`，核对两栏、真实分类、封面及金额。
- [x] 验证隔离 MySQL 里的空集、少量、重复、零库存、下架和封面。用专门的不可用连接验证技术故障500。共享库保持只读。
- [x] 用 Chrome 在 1366×768、1920×1080 核对首页搜索、分类、商品和图片占位。空结果的响应通过 MVC 和隔离 MySQL 验证。浏览前后用目标表的只读摘要检查数据变化。
- [x] 记录实际证据、回归 `/demo/product` 并按阶段保存版本。[首页验收记录](../../../MyPetStore-SSM/docs/verification/2026-11-23-catalog-main.md)
