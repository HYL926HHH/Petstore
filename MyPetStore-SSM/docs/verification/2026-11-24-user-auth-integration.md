# 用户端认证联合验收

2026-11-24，客户端 `feat/user-auth`。依据 [MyPetStore PRD V1.1](../../../MyPetStore-PRD.pdf) FR-U-01、FR-U-02、NFR-01 至 NFR-04、第 14 章及 AC-05 至 AC-07。环境为 JDK 27、Spring Boot 4.1.2、Spring Security 7.1.2、MyBatis-Plus 3.5.18、MySQL 8.4.10 和 Chrome 158.0.8127.88。

| Git 节点 | 提交 |
| --- | --- |
| 商品浏览基线，标签 `backup-before-user-auth-20200a7` | `20200a7c4a3429ed8d47f2f5c1383749e7276570` |
| 登录、最小会话与登录 CSRF | `ba16045e0412f90c8f9d8f13b15c9c973a005c84` |
| 状态复查、安全退出、返回及导航 | `375e072b3499ca27653182fc8980563d4c277c77` |
| 登录及分类返回的 Unicode 空白修正，本轮回归所用代码 | `aea1b04340b9b7edfb83c282fc8dd5d57b24d9af` |

以下证据来自阶段 3 重新执行，文件位于客户端忽略目录 `.local/user-auth-stage3/`。请求使用临时本机实例。记录包含状态码、跳转地址、业务调用计数和数据摘要，验收进程只在内存中使用登录凭据、完整 Cookie 和 CSRF token。验收文档的提交可从仓库根目录运行 `git log -1 -- MyPetStore-SSM/docs/verification/2026-11-24-user-auth-integration.md` 查询。

| 操作与需求 | 预期 | 实际结果与证据 | 关联代码提交 |
| --- | --- | --- | --- |
| 用启用普通账号从详情页登录（FR-U-01、AC-05） | 去掉用户名首尾空白，认证成功并更新 Session ID，回到合法目标 | 通过。真实 HTTP 和 Chrome 使用首尾带 U+00A0、U+202F 的用户名登录，POST 302 至 `/product?id=3`，导航显示名与课程数据库用户 ID 1 的记录一致。登录前及退出前的旧会话均无身份。详见 `shared-http.json` | `ba16045`、`375e072`、`aea1b04` |
| 尝试错误密码、未知账号、禁用账号和管理员（AC-05） | 登录失败，统一提示且无认证身份，密码不回显 | 通过。真实 HTTP 四项均返回 200 的失败表单，后续首页仍为游客。MockMvc 另覆盖空字段、50/51 字符边界、用户名空白和密码原样校验。详见 `shared-http.json`、`maven-verify.log` | `ba16045` |
| 比较登录、退出和受保护测试 POST 的 token（NFR-04） | 缺失、错误或其他会话 token 返回 403，有效 token 才能继续身份检查 | 通过。真实登录、退出 HTTP 均核对三类 403 和有效 302。MockMvc 中受保护 POST 的三类无效请求均未查账号状态、未调用业务，匿名持有效 token 跳转登录。详见 `shared-http.json`、`maven-verify.log` | `ba16045`、`375e072` |
| 登录后禁用、改变角色或删除账号（FR-U-02、AC-07） | 最新状态使旧会话失效，保护入口不执行 | 通过。隔离 MySQL 三项均 302 到登录，业务调用次数停在首次有效读取的 1 次。测试库的临时账号清理后为 0 行。详见 `isolated-mysql-mvc.log`、`isolated-mysql.json` | `375e072` |
| 退出且继续使用退出前的会话（AC-07） | 只有有效 POST 退出，本端 Session 失效 | 通过。GET 为 405 且保持身份。有效 POST 302 至首页，旧 Cookie 访问首页只见游客导航。测试专用保护 GET 与 POST 由同一安全链拦截，探针类不进入 JAR。详见 `shared-http.json`、`maven-verify.log` | `375e072` |
| 在真实容器中登录后保持空闲（FR-U-02） | 超时的 Session 无身份，旧 token 不能提交退出 | 通过。临时客户端设置 60 秒空闲超时，63 秒内未发送请求。携带旧 Cookie 访问首页返回 200 的游客导航，旧 token 退出返回 403。获取匿名会话的新 token 再提交，返回 302 至登录，未进入退出处理。详见 `idle-http.json` | `375e072` |
| 使用站内或非法返回地址，登录前尝试受保护写请求（FR-U-02、第 14 章） | 仅返回许可的站内 GET，写请求不重放 | 通过。真实商品详情保留 ID，分类导航保留中文和特殊字符编码。MockMvc 核对 120 字加首尾不间断空格仍可返回、121 字回首页、权限不足目标被拒绝、写请求调用计数为 0。详见 `shared-http.json`、`maven-verify.log` | `375e072`、`aea1b04` |
| 登录和状态复查遇到不同数据库故障（第 14 章） | 通用 500，页面无 SQL 或连接详情，拒绝进入业务 | 通过。仅临时实例使用不可达的数据源，登录得到 500。隔离库制造状态查询故障，得到 500，业务计数为 0，隔离表已复原。详见 `unavailable-db.json`、`isolated-mysql-mvc.log` | `ba16045`、`375e072` |
| 游客商品浏览及 Chrome 登录、退出（AC-01、桌面可用性） | 四个商品入口和资源继续公开，两个视口能完成主流程 | 通过。四个商品入口和抽查的三项静态资源均为 200。1366×768 和 1920×1080 均从详情登录、返回原详情并退出到首页，关键控件可点击。详见 `shared-http.json`、`browser.json` | `375e072` |
| 比较认证流程前后的课程数据库 | 登录和退出只改变 Web 会话，购物车等业务数据保持 | 通过。真实 HTTP 和 Chrome 流程前后只读摘要一致，核对范围含购物车、分类、商品、相册、订单和订单明细，以及账号的非凭据选定字段。详见 `shared-http.json` | `ba16045`、`375e072` |
| 同一浏览器分别登录并退出客户端、管理端（AC-06） | 两端 Cookie 与身份各自保留 | 待实测。客户端配置为 `PETSTORE_USER_SESSION`，真实退出响应只使该 Cookie 过期，MockMvc 检查未清理 `PETSTORE_ADMIN_SESSION`。本机 8081 无运行中的管理端 | `375e072` |

## 如何复跑

- 在客户端运行 `./scripts/mvn27 -o -B -ntp clean verify`。本轮构建成功，35 项认证测试和原有 40 项商品测试通过，0 失败、0 错误。默认跳过隔离 MySQL 测试类的两个测试声明。单独按[阶段 2 隔离库说明](2026-11-24-user-access.md)运行后，4 个实际用例通过。
- 使用当前课程数据源运行 `./scripts/run-local`，按[客户端 README](../../README.md)从商品详情进入登录并退出。浏览器和真实 HTTP 验证容器会话、Thymeleaf、数据库与导航联动。MockMvc 用于确认进入业务前的请求拦截和会话内容。
- 空闲超时实验在临时实例运行 `SERVER_SERVLET_SESSION_TIMEOUT=1m ./scripts/run-local --server.port=18080`。用独立浏览器会话登录并记下登录状态，保持该会话无请求超过 60 秒后再访问 `/main`，应为游客。临时超时参数只传给这一进程。
- 查看[登录阶段记录](2026-11-24-user-login.md)和[访问控制阶段记录](2026-11-24-user-access.md)，其中记录了探针重复注册、Mapper 投影可见性、Cookie 过期格式等联调修正的前后结果。

## 独立审查发现与修正

`String.strip()` 保留不间断空格，导致带这类首尾空格的合法账号无法登录，全是此类空格的用户名缺少必填提示。分类页原来的 Unicode 匹配规则会移除这些空格，登录返回页却会误将同一合法关键词判为超长。修正前针对这三种行为运行了 3 项测试，全部失败，见 `unicode-red.log`。

登录、分类查询和分类返回校验现在共用 `TextInput.stripWhitespace`，密码仍按原样校验。修正后完整构建通过，课程账号在 Chrome 与真实 HTTP 均能带这些边界空格登录。用 JDK 27 对照了 1,114,112 个代码点，新函数和分类原先正则对单个边界字符的处理结果完全一致，见 `whitespace-comparison.log`。

## 待联动验收

购物车、订单归属由对应模块验收。接入方在安全配置中登记 `ProtectedCustomerRoute`，用 `@AuthenticationPrincipal CustomerIdentity` 获取服务端身份，并在业务请求内校验目标记录归属。
