# 用户端认证阶段 2 验收记录

2026-11-24 验证于 JDK 27、Spring Boot 4.1.2、Spring Security 7.1.2 和 MySQL 8.4.10。阶段 1 登录基线为 `ba16045e0412f90c8f9d8f13b15c9c973a005c84`。本记录与阶段 2 功能代码同次提交，使用 `git log -1 -- MyPetStore-SSM/docs/verification/2026-11-24-user-access.md` 查阅关联提交。

## 请求规则与接入位置

- `UserAuthSecurityConfig` 集中列出公共 GET、静态资源及生产保护入口 `POST /logout`。新增模块通过 `ProtectedCustomerRoute` 注册方法、路径和所需权限，默认拒绝未登记请求。测试 GET、POST 控制器仅由 `CustomerAccessProbes` 测试配置注册。
- `CustomerAccessFilter` 位于 Spring Security 的 CSRF 检查之后、退出及业务处理之前。它从认证上下文的 `CustomerIdentity` 取 ID，调用 `UserAuthService`，由 `StoreUserAuthMapper` 按 ID 查询角色、状态和显示名。账号失效时清理本端会话，受保护请求跳转登录。账号有效且权限不足返回 403，数据库读取故障返回通用 500。
- `LoginReturnTargets` 在服务器 Session 暂存经校验的目标。实际受保护 GET 只暂存登记路径，检查目标权限后才返回。浏览页可提示返回已登记的公开 GET，校验路径及该页面的允许参数后才写入 Session。目标与发送的 `Location` 均为站内路径。登录 POST 携带的 `returnTo` 不参与跳转。没有有效目标时返回 `/main`。目标只使用一次，受保护 POST 不保存、不重放。
- 购物车、订单等后续模块可以通过 `@AuthenticationPrincipal CustomerIdentity` 获取本端确认的 ID，并在自身业务入口校验记录归属。共享导航用 `th:text` 渲染请求内的显示名，退出表单由 Thymeleaf 生成 CSRF 字段。框架退出会清除本端 Session、认证上下文及 Cookie，会话内的临时结算确认随会话失效。

## 实际证据

本地脱敏证据在客户端忽略目录 `.local/user-auth-stage2/`。记录 HTTP 状态、相对跳转地址、业务调用计数、是否失效和数据库摘要，凭据、散列以及完整 Cookie 和 token 只用于内存检查。

| 操作 | 预期 | 实际结果与证据 | 结论 |
| --- | --- | --- | --- |
| 执行 `./scripts/mvn27 -o -B -ntp clean verify` | 登录用例、访问规则、浏览回归通过 | `maven-verify.log` 中 74 项通过，0 失败、0 错误。默认运行跳过隔离 MySQL 测试类的 2 个测试声明，下面以专门运行补验其 4 个实际用例 | 通过 |
| 请求四个商品浏览入口及样式、图片、脚本 | 游客均可访问，未建立登录会话 | `shared-http.json` 中七个入口均为 200。产品详情 ID 为 3，普通浏览未创建 Session；打包后测试入口返回 403，JAR 中无探针类 | 通过 |
| 启用账号从商品详情进入登录，确认返回和导航 | Session ID 更新，返回同一商品，显示名与数据库一致 | `shared-http.json` 中登录 POST 302 至 `/product?id=3`，后续 GET 200，显示名匹配数据库。原 ID 访问仍为游客。MockMvc 确认已认证 principal 仅含 ID，凭据及详情为空，含尖括号的显示名经模板转义 | 通过 |
| 失败凭据和登录 CSRF | 错误密码、未知账号、禁用、管理员外显一致，非法 token 403 | 构建重新运行阶段 1 登录测试，覆盖四种失败、字段限制、密码空格及当前／缺失／错误／其他会话 token。真实凭据边界详见[阶段 1 证据](2026-11-24-user-login.md) | 通过 |
| 游客、模拟过期会话和缺少权限的已登录账号请求测试 GET | 游客和过期会话跳转，已登录但缺少权限返回 403 | `UserLoginIntegrationTest` 中游客和过期 ID 均 302 至 `/login`，业务未执行。合法登录返回已登记的测试 GET，下一次有效请求才执行。额外权限不足返回 403，保留身份 | 通过 |
| 测试 POST 带无效 token、有效匿名 token 和有效已认证 token | 无效 token 先被拒绝；授权的请求只使用服务端 ID | MockMvc 中缺失、错误、其他会话 token 均 403，未查状态，业务未执行。有效匿名 token 得到 302，登录后无重放。有效已认证 POST 返回服务端 ID 431，提交的 `user_id`、`role` 未改变身份 | 通过 |
| 先登录测试账号，再禁用、改角色或删除账号 | 下一次受保护请求重新读库，旧会话失效 | `isolated-mysql-mvc.log` 和 `isolated-mysql.json` 中三种状态变化均 302 至 `/login`。每项的调用计数停在首次有效请求的 1 次，旧 Session 均无效。隔离实例结束前测试账号剩余 0 行 | 通过 |
| 切换登录数据源至不可连接的本机端口，用隔离表故障验证保护入口 | 两种数据库故障均安全返回 500 | `unavailable-db.json` 中登录 POST 返回通用 500。隔离 MySQL 中临时重命名专用表后，保护入口 500、业务调用 0 次、随后恢复隔离表。响应没有 SQL 或连接细节 | 通过 |
| 测试站内 GET、站外或非法目标、写请求 | 只返回受支持的 GET，非法目标回首页，写请求无重放 | MockMvc 覆盖合法商品／分类 GET、站外和协议相对地址、非法路径、控制字符、重复参数及非法页大小。真实分类页登录链接保留了中文、`&` 和 `+` 的编码 | 通过 |
| 用真实 Cookie 请求退出，随后携带旧 ID 访问 | GET 405，非法 token 403，合法 POST 302 至首页且旧 ID 失效，只处理客户端 Cookie | `shared-http.json` 记录真实 HTTP 的 405、三项 403 及有效 POST 302。用旧 ID 访问首页只见游客导航。客户端 Cookie 被设置为过期。MockMvc 额外核对管理端 Cookie 未被清理、临时属性所在 Session 已失效 | 通过 |
| 用 Chrome 点击详情页登录、提交、返回详情、再退出 | 两种桌面尺寸下可操作，退出后显示游客导航 | `browser.json` 和 `signed-in-*.png`、`signed-out-*.png` 记录 1366×768 与 1920×1080 均跑通。登录前后 ID 不同，登录后显示数据库中的显示名，退出后客户端 Cookie 消失 | 通过 |
| 比较真实流程前后课程库摘要 | 登录、导航、退出无业务写入，购物车记录保持 | `shared-http.json` 的操作前后只读快照摘要相同，覆盖账号选定字段及商品、分类、相册、购物车、订单与订单明细数据 | 通过 |
| 在同一浏览器分别登录、退出两端 | 两端 Session 各自独立 | 客户端 Cookie 名称与清理响应已核对。本机 8081 未监听，缺少可用管理端 | AC-06 待实测 |

普通构建不访问实际数据库。需要复跑数据库用例时，在临时 MySQL 实例的 `MyPetStoreAuthStage2` 库使用课程 `01-schema.sql` 中的 `store_user` 建表语句，配置该实例的 `PETSTORE_DB_URL`、`PETSTORE_DB_USERNAME`、`PETSTORE_DB_PASSWORD`，再执行 `PETSTORE_AUTH_REAL_DB=true ./scripts/mvn27 -o -B -ntp -Dtest=CustomerAccessMySqlTest test`。用例会校验目标库名，临时改动仅作用于隔离实例。

## 联调修正与未验证项

- 最初的退出测试期望 405，阶段 1 实际返回 403。接好 GET 的方法提示及框架 POST 退出后，MockMvc 和真实 HTTP 均验证 GET 405 且会话仍有效，有效 POST 302 且旧会话失效。
- 初次整合测试中的探针重复注册，导致应用测试上下文启动失败，已改成通过测试配置导入一次。MyBatis 代理访问包内投影时报错，投影改为公开类型后，模拟及真实数据库用例均通过。
- 首次 HTTP 验收脚本要求退出 Cookie 必须有 `Max-Age=0`。实际 Tomcat 用过去的 `Expires` 表示立即过期，改用 Cookie 语义和浏览器 Cookie 移除结果验证。隔离库名在本机 MySQL 中返回为小写，校验改为对比小写后的完整库名，仍拒绝课程共享库。
- 会话超时覆盖服务端已无有效会话的行为，未等待实际容器空闲超时。管理端联动及后续购物车、订单记录归属均留待对应验收。
