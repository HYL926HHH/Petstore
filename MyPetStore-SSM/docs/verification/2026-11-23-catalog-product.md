# 商品浏览阶段3 Product 验收记录

2026-11-23。依据 PRD FR-G-03、第13、14章和课程 SQL。继续使用固定 JDK 27、Spring Boot 4.1.2、MyBatis-Plus 3.5.18、MySQL 8.4.10。

| 检查 | 预期 | 实际结果与证据 | 状态 |
| --- | --- | --- | --- |
| JDK 27 构建、测试 | 详情与现有首页、列表、演示测试通过 | 新增测试先确认实现前的404缺少商品不可用提示。实现后执行 `./scripts/mvn27 -o -B -ntp clean verify`，新增12项、原有28项均通过，0失败、0错误、0跳过。MVC 在 Mapper 使用替身 | 通过 |
| ID、SKU、金额和库存 | ID 定位单 SKU，切换 ID 显示对应数据库记录，价格保留两位 | 共享库与 HTTP 对照，`3` 返回 `K9-RTV-11`、金毛犬养护套装、`¥168.00`、库存25。`52` 返回 `DOG-GOLDEN-26`、金毛寻回犬、`¥2200.00`、库存8。零库存商品 `8` 返回200和“售罄” | 通过 |
| 参数与不可用商品 | 缺失、无效格式、溢出400，下架和不存在404，有返回入口 | 实发8类非法请求，包括只传 SKU、空字符串、重复 ID 和两端溢出，均返回400。课程库下架商品 `12` 和不存在的合法 BIGINT `9223372036854775807` 均返回404，无详情和数量框，可回列表 | 通过 |
| 分类路径和列表链接 | 显示真实的首页、一级、二级、商品路径，两级分类链接可用 | 商品 `3` 的路径为 首页／犬类 `1`／用品 `102`／金毛犬养护套装。共享库同字段对照通过，Chrome 实点二级和返回商品列表都返回200 | 通过 |
| 封面、相册、排序 | 优先展示可用封面，有相册按排序值和 ID，无相册用封面，缺位统一占位 | 商品 `3` 的相册 ID 顺序 `9、10、11、12`，图片请求均200。商品 `52` 的源文件缺位，封面和相册使用 `/images/logo.png`。隔离库同值样例顺序 `38、9、44、20`，无相册时分别验证了实际封面与占位回退。页面无图片错误回调 | 通过 |
| 文本和换行 | 名称、简介、描述、分类名和图片替代文本转义，普通换行保留 | 用隔离数据 `<教学>`、`<宠物分类>` 等核对解析后的纯文本，描述的换行在 DOM 文本中保留，带标签的描述没有生成内联脚本；Thymeleaf 只加载站内相册脚本 | 通过 |
| 数量和未接入加购 | 默认1，仅1—99整数合法，加购不可操作 | 两个 Chrome 尺寸的原生数值输入均接受1和99，拒绝0、100、1.5和空值。步进从1到2。真实点击禁用加购按钮无页面跳转，原型购买链接已移除 | 通过 |
| 技术故障 | 连接失败500，有返回入口，不泄露 SQL、堆栈及凭据 | 启动独立应用指向未监听的本地端口，`/product?id=3` 返回通用500和列表入口，页面未包含 JDBC 地址或技术细节。相册 Mapper 抛异常也由 MVC 测试验证500 | 通过 |
| 浏览器与回归 | 两种桌面尺寸详情可用，已有入口仍返回200 | Chrome 157.0.8103.79 的 `1366×768`、`1920×1080` 实际点击首页、列表商品与详情链接。每个尺寸检查13个关键控件，无遮挡，6张图片加载成功，无横向溢出。实际切换到图片 ID `10`，再返回封面。`/main`、`/category`、`/demo/product` HTTP 200 | 通过 |
| 只读 | 浏览、切换相册、刷新详情不会写入共享课程业务数据 | 对 `category`、`product`、`product_image`、`cart_item`、`sales_order`、`sales_order_item` 按 ID 读取完整行。真实 HTTP、多次刷新与 Chrome 操作前后，三份 SHA-256 摘要完全相同 | 通过 |

## 请求与数据对应

`GET /product?id=3` 由 `ProductDetailController` 校验并转换 ID。`CatalogService.loadProduct` 在同一只读快照中由 Mapper 查商品、两级分类和有序相册。查询的关键条件如下。

```sql
SELECT p.id, p.sku, p.name, p.price, p.stock, root.id AS root_id, child.id AS child_id
FROM product p JOIN category child ON child.id = p.category_id
LEFT JOIN category root ON root.id = child.parent_id AND root.parent_id IS NULL
WHERE p.id = 3 AND p.status = 'ON_SALE';

SELECT id, image_path, alt_text FROM product_image
WHERE product_id = 3 ORDER BY sort_order ASC, id ASC;
```

`Product.html` 用 `th:text` 和 `th:alt` 显示结果。图片解析组件确认站内资源并选择占位。浏览器脚本只切换 Thymeleaf 已渲染的站内图片及替代文本。无相册时保留封面，页面没有切换脚本依赖。

原型 `Product.html` 的 SKU 定位、模拟商品、收藏、服务选项、直接购买和相关推荐属于本轮排除范围，正式详情按 PRD 取数。课程样例 `DOG-GOLDEN-26` 的 `images/pets/…` 缺位沿用已确认的站内占位规则。隔离数据在独立 MySQL 中执行，验收后已停止实例并清理临时数据目录。

实际 HTTP 响应、比较结果、浏览器截图和只读快照保存在本机忽略目录 `.local/product-stage3/`。完整跨页回归与交付整理留到阶段4。购物车后端数量校验随购物车任务接入。
