# 商品浏览阶段1验收记录

2026-11-23。范围为客户端 `GET /main`、首页所需的静态资源与错误响应，以及 `/demo/product` 回归。使用固定 JDK 27.0.1.0.3、Spring Boot 4.1.2、MyBatis-Plus 3.5.18 和 MySQL 8.4.10。

## 结果

| 检查 | 预期 | 实际结果与证据 | 状态 |
| --- | --- | --- | --- |
| Maven 构建和 MVC | 新增首页测试及原演示测试均通过，产出可启动 JAR | `./scripts/mvn27 -o -B -ntp clean verify` 输出 `BUILD SUCCESS`，`HomePageMvcTest` 与 `ProductReadLoopTest` 各4项，零失败、错误和跳过。新增测试使用真实 Controller、Service 和 Thymeleaf，Mapper 使用替身，覆盖分类链接、栏目、空状态、名称转义、库存、封面和500 | 通过 |
| 真实请求和分类 | 游客访问200，导航按库中层级与顺序生成 | 本地启动 JAR 后 `GET /main` 返回200。与共享库 `category` 同条件查询对照，5个一级、10个二级，15个链接中的 `categoryId` 与数据库对应。例如一级 1 对应二级 101、102 | 通过 |
| 两栏内容和固定排序 | 仅上架，最多3／4项，同值按 ID 稳定排序，同一记录生成名称、价格、封面和详情链接 | 用下方两条独立 SELECT 对照 HTTP 页面。新品为 71、70、69，精选为 52、53、21、22，7张卡片的名称、金额、图片 URL 和详情 ID 一一对应 | 通过 |
| 空、少量、重复、零库存和下架 | 空集200且两栏目保留，少量按实际条数，零库存显示，下架不显示 | 独立临时 MySQL 使用课程 `category`、`product` DDL。空表时两栏目各有空提示。写入2件上架、1件下架的隔离数据后，新品顺序 2、1，精选 1、2，上架零库存 ID 1 在两栏均显示“售罄”，下架 ID 3 无卡片 | 通过 |
| 图片 | 有效封面使用原图，缺位资源使用统一站内占位，资源请求成功 | 共享库本次首页7张卡片的封面资源均缺失，请求 `/images/logo.png` 返回200。隔离库 ID 2 使用存在的 `/images/products/K9-RTV-11/1.jpg`，ID 1 使用占位。图片和样式均经本地应用返回200 | 通过 |
| 技术失败 | 数据源不可达时 HTTP 500，有重试入口，页面无技术细节 | 独立应用连接未监听的本地地址。`GET /main` 返回500，显示“商品加载失败”并链接 `/main”。页面无空数据提示、JDBC URL、SQL 或异常名 | 通过 |
| 首页桌面操作 | 1366×768 和 1920×1080 下关键控件没有遮挡，图片加载成功，表单通过 GET 传词 | Chrome 157.0.8103.79 在两个尺寸分别核对搜索、分类、商品、更多等28个控件，中心命中均通过，页面无横向溢出，各加载11／11张图片。实际点击搜索提交 `英国短毛猫 %_&`，在目的 URL 解码后原值完整。两个“更多”均指向无筛选的 `/category` | 通过 |
| 首页只读与演示回归 | 共享课程库中的关键业务数据保持一致，演示入口仍然可用 | 共享库请求前后对 `category`、`product`、`cart_item`、`sales_order` 和 `sales_order_item` 的验收字段按 ID 排序取 SHA-256，摘要相同。`GET /demo/product` 返回200并展示默认排序的首件商品 ID 52 | 通过 |
| 后续页面和联动 | 阶段2完成列表，阶段3完成详情，阶段4跑三页联动 | 当前仅验收首页发出的 URL。搜索实际到达 `/category` 后返回404，等待阶段2提供该路由。`/product` 由阶段3提供 | 待后续阶段 |

截图与原始记录留在本机忽略目录 `.local/main-stage1/`，包括 `real.json`、`isolated.json`、`browser.json`、`unavailable-response.html` 和两个视口截图。MVC 测试覆盖 Spring 分层与模板，真实 MySQL 检查覆盖参数绑定、读查询和结果映射，Chrome 检查覆盖真实布局和表单提交。

## 同库查询和页面对应

```sql
SELECT id, parent_id, code, name FROM category ORDER BY sort_order, id;

SELECT id, name, price, stock, cover_image FROM product
WHERE status = 'ON_SALE' ORDER BY created_at DESC, id DESC LIMIT 3;

SELECT id, name, price, stock, cover_image FROM product
WHERE status = 'ON_SALE' ORDER BY sort_order, id LIMIT 4;
```

HTTP `GET /main` 使用 `HomeController` 注入的 `CatalogService`，Service 调用 `CategoryMapper` 和 `CatalogProductMapper`，将结果组装为 `HomePage`。Thymeleaf 在 `Main.html` 引用卡片片段，使用查询返回的 ID 生成链接，用 `BigDecimal` 的值格式化价格。

| 栏目 | MySQL 行与 HTTP 卡片顺序 |
| --- | --- |
| 新品上架 | 71 布偶猫 ¥3800.00 → 70 孔雀鱼 ¥12.00 → 69 威尔士柯基犬 ¥2800.00 |
| 精选推荐 | 52 金毛寻回犬 ¥2200.00 → 53 英国短毛猫 ¥1800.00 → 21 轻便反光牵引绳 ¥39.90 → 22 豆腐猫砂2.5kg ¥32.80 |

例如数据库返回 ID 71、布偶猫、`3800.00`，页面卡片包含 `data-product-id="71"`、`/product?id=71` 和 `¥3800.00`。同一行的封面文件缺失，因此该卡片显示统一占位。

## 验收中修正的两处检查

- 隔离数据中 `cover_image` 必须为非空，补测有效封面时为下架行传入了 `NULL`。改用 SQL 所规定的列默认值后，重新验证了空库、零库存、下架、有效封面和缺图场景。
- Chrome 的垂直滚动条占用15像素。检测改为比较文档的 `scrollWidth` 与 `clientWidth`，同时独立核对视口尺寸，两个尺寸复验均通过。

本阶段使用用户确认的站内占位图规则，保持共享库和 SQL 文件原样。价格排序和新品排序切换属于下一阶段，新增非约定分类编码的类型归属仍待确定。JDK 27 构建日志仍有原有的编译器和 Mockito 告警，构建及测试通过。
