# 商品浏览阶段3 Product 实现计划

依据 PRD FR-G-03（PDF 第13页）、第13、14章和课程 SQL。目标是让游客通过商品 ID 访问单 SKU 的只读详情，保留原型的相册、商品信息栏和详情区布局。

```text
GET /product?id=… → ProductDetailController → CatalogService.loadProduct
 → CatalogProductMapper：取上架商品和两级分类 / 取有序相册 → MySQL
 → ProductDetailPage → Thymeleaf Product.html
```

| 预计文件 | 改动与验收 |
| --- | --- |
| `catalog/ProductDetailController.java`、`CatalogRequestException.java`、`CatalogErrorHandler.java` | ID 缺失、格式非法及 BIGINT 溢出返回400。合法 ID 不存在或下架返回同一商品不可用404。运行错误继续使用共享500页。 |
| `CatalogService.java`、`ProductDetailRow.java`、`ProductImageRow.java`、`ProductDetailPage.java` | 同一只读快照加载商品和相册。封面先选定可服务资源或占位图，按数据库相册顺序映射路径、替代文本。无相册时仅展示封面。 |
| `CatalogProductMapper.java` 及 `resources/mapper/CatalogProductMapper.xml` | 按绑定的 BIGINT ID 和 `ON_SALE` 查询商品、联结二级与一级；图片按 product_id、sort_order、id 查询。金额使用 BigDecimal。 |
| `templates/Product.html`、`static/css/catalog.css` 和 `static/js/product-gallery.js` | 展示分类路径、单 SKU、名称、价格、库存、简介和纯文本详情。相册交互只切换已渲染的本地资源，不发送业务请求。数量默认1、范围1—99。加购禁用，返回列表使用普通链接。 |
| `ProductDetailMvcTest.java`、客户端 README 与当轮验收记录 | 单独验证状态、转义、数量、链接、封面及相册。使用真实 MySQL、隔离实例和两个浏览器视口独立取证。 |

- [x] 实现前确认已有404缺少商品不可用提示。实现后验证缺 ID、合法不存在、换 ID、零库存及技术失败。
- [x] 对照真实库的 SKU、名称、价格、库存、分类和相册，隔离验证排序同值、无相册、缺图、空简介及文本转义。
- [x] Chrome 两个桌面尺寸验证详情相册、数量、禁用加购和返回列表。真实库浏览及刷新前后只读摘要一致。
- [x] 回归已有测试，阶段3独立提交保存。[阶段3实际验收记录](../../../MyPetStore-SSM/docs/verification/2026-11-23-catalog-product.md)

审核使用原 Gitee PR，三页联合回归和最终交付留到阶段4。
