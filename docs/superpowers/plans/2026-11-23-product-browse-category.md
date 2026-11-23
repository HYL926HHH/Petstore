# 商品浏览阶段2 Category 实现计划

目标是完成游客 `GET /category`。业务依据为 PRD FR-G-02（第11—12页）、第13、14章、用户确认的四种排序，以及课程 SQL 两级分类和商品字段。JDK 27、Spring Boot 4.1.2、MyBatis-Plus 3.5.18 与现有 MySQL 配置照用。

```text
GET /category → CategoryController（绑定和校验）
 → CatalogService（分类、类型及有效筛选）
 → CategoryMapper / CatalogProductMapper（MySQL SELECT）
 → CategoryPage → Thymeleaf Category.html
```

| 改动 | 规则 |
| --- | --- |
| `catalog/CategoryController.java`、`CategoryQuery.java`、`CatalogRequestException.java` | 接收 categoryId、productType、keyword、sort、page、pageSize。按带符号十进制整数解析 ID、页码和页大小，缺省与显式非法输入分别处理。去除搜索词两端空白后按 Unicode 字符计数。 |
| `catalog/CatalogService.java`、`CategoryPage.java`、`CatalogProductFilter.java` | 按实际父子 ID 和父编码解析分类。认出父编码加 `_PETS`／`_SUPPLIES`，其他编码的类型待定。二级直接访问保留精确范围，选另一类型时回到所属一级。事务只读，在同一快照读总数和记录。 |
| `CatalogProductMapper.java`、`resources/mapper/CatalogProductMapper.xml` | COUNT 和数据查询共用 WHERE。名称模式全程参数绑定，显式 ESCAPE。排序用四个静态分支。LIMIT 绑定页大小和 long 偏移。 |
| `templates/Category.html`、`catalog/fragments.html`、`static/css/catalog.css` | 复用原型的左侧分类、右侧条目和蓝金品牌区。一个 GET 表单选择类型和排序，搜索独立提交。链接携带有效筛选，翻页保留 pageSize。这三类切换都返回第1页。 |
| `CatalogErrorHandler.java`、`templates/catalog/request-error.html`、`templates/error/500.html` | 区分具体400、分类404、空集200与通用500。提供返回入口。 |
| `CategoryPageMvcTest.java`、`MyPetStore-SSM/docs/verification/`、客户端 README | 使用真实 Spring MVC、Service 和模板及 Mapper 替身固定 HTTP 行为。另取真实 MySQL 和浏览器证据，记录每项状态。 |

- [x] 新增入口测试在实现前实际收到404，实现后验证格式、整数边界、枚举、120字符和不存在的分类。
- [x] 核对默认、一级、二级、全局类型、类型切换和未约定编码，用真实库验证筛选与总数。
- [x] 核对四种排序、同值决胜、字面 `%`、`_`、`!`、`\\`、默认6条和1／50边界。
- [x] 核对后端 GET、浏览器参数编码及有效页恢复。两个视口实测分类、类型、搜索、排序和翻页。
- [x] 回归首页和演示入口，确认共享库只读并清理隔离数据库。阶段2作为独立提交保存，Product 等待阶段3。[阶段2实际验收记录](../../../MyPetStore-SSM/docs/verification/2026-11-23-catalog-category.md)
