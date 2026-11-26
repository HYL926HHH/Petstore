# 用户端认证阶段1登录验收

2026-11-24。依据 PRD FR-U-01、NFR-02 至 NFR-04 及第14章，本阶段交付 `GET /login`、`POST /login`、MySQL 验密、Session ID 更新和登录 CSRF。运行环境沿用 JDK 27、Spring Boot 4.1.2、MyBatis-Plus 3.5.18 和 MySQL 8.4.10。Maven 实际解析 `spring-boot-starter-security` 4.1.2、Spring Security 7.1.2 与同版本的测试依赖。

| 验收项 | 操作与预期 | 实际结果与证据 | 状态 |
| --- | --- | --- | --- |
| 登录入口 | GET 返回真实表单，包含当前 Session token 并保留「先逛逛」 | 实现前入口测试收到404。实现后返回200，表单生成一个隐藏 CSRF 字段，密码输入无 `value`，无验证码和模拟脚本 | 通过 |
| 真实验密 | 用课程库启用的普通账号登录，用户名首尾空白清理并按库比较 | 同库 HTTP 使用大写账号加首尾空白，实际返回302到 `/main`。Chrome 直接填真实表单、验证失败提示再成功提交 | 通过 |
| 身份与轮换 | 有效登录后 Session ID 改变，旧 ID 无身份，新会话无密码和散列 | 真实 Tomcat 和 Chrome 都核对 ID 更新。HTTP 用旧 ID 请求被拒绝并跳转登录。MockMvc 用同一新会话访问 `/main`，其 principal 是 `CustomerIdentity` 中的已验证 ID，凭据和请求详情均为空 | 通过 |
| 失败边界 | 未知账号、错密码、禁用、管理员同一提示，无已认证身份 | 共享库实发四种请求，都返回登录页和「账号或密码错误，或账号不可用」。隔离库另以已知匹配密码验证禁用和管理员仍拒绝 | 通过 |
| 字段与原样密码 | 必填和超长在数据库前拒绝，支持50字符，密码空格保留 | MVC 验证字段错误没有 Mapper 调用。隔离库50个 Unicode 字符的用户名和两端带空格的密码可通过，裁剪密码后失败。51字符和空字段返回400 | 通过 |
| 服务端 CSRF | 当前 token 可验证，缺失、错误或另一会话 token 先返回403 | MVC 验证三种无效请求均无验密调用。真实 HTTP 三种均403，原会话保持匿名且同一个有效 token 仍能登录。登录前 token 在成功后失效 | 通过 |
| 数据库故障 | GET 登录页可用，实际验密遇到数据库故障返回通用500 | 独立应用指向未监听的数据库端口，带合法 token 提交得到500，未建立身份，响应不显示 SQL、内部异常或连接信息 | 通过 |
| 游客与布局 | 商品入口和静态资源继续公开，两个桌面尺寸可完成登录 | 新 JAR 的 `/main`、`/category`、`/product?id=3`、`/demo/product` 和抽查资源均200。Chrome 158 在 `1366×768`、`1920×1080` 各实点4个关键控件，均无遮挡，两张图片正常加载 | 通过 |
| 写入及输出边界 | 不产生共享课程业务写入，证据不保存有效票据或凭据 | 浏览前、HTTP 后及 Chrome 后，六张相关业务表摘要相同。核对登录响应与5份应用及测试日志，未发现所用密码、完整散列或框架生成的默认密码。截图在输入前采集，证据 JSON 只保留状态和是否轮换 | 通过 |
| 完整回归 | 现有商品断言保留，使用生产安全链 | `./scripts/mvn27 -o -B -ntp clean verify` 成功，新增登录11项与原有40项，共51项通过。商品 MVC 切片补导入安全配置及账号查询替身，原有断言保持不变 | 通过 |

## 请求链

`GET /login` 由 `LoginController` 返回 `Login.html`，Thymeleaf 表单通过 Spring MVC 集成输出 CSRF 字段。`POST /login` 先经 Spring Security 的 `CsrfFilter`，再由表单过滤器交给 `CustomerAuthenticationProvider`。Provider 校验字段并调用 `UserAuthService`。`StoreUserAuthMapper` 只按参数化用户名读取 `id`、`password_hash`、`role`、`status`，Service 校验 BCrypt 和启用 CUSTOMER 条件。成功主体只含用户 ID，框架用 `changeSessionId()` 更新会话并保存认证上下文，然后重定向 `/main`。失败处理器只把允许的用户名和提示传入视图。

阶段1关闭了框架默认退出处理。真实 HTTP 用被拒绝的 `/logout` 请求观察前后身份差异，当前登录会话为403，旧 ID 按匿名处理为302到 `/login`，两者都没有执行退出。当前登录成功固定返回首页，客户端传入的返回 URL 不参与跳转。

## 验收调整与待验证

- 初次 MockMvc 轮换用例只挂载了 Session，未模拟容器收到有效会话 ID，Spring Security 因此没有轮换。补齐请求的有效 Session 标记后原轮换断言通过。另用真实 Tomcat 与 Chrome 验证浏览器 Cookie 对应的 ID 确实变化。
- 初次 HTTP 脚本将静态图片尝试按 UTF-8 解码，隔离日志也落在历史助手默认目录。调整脚本只解码 HTML，并将本轮运行日志写入专用目录后，重跑共享库、隔离库和不可达场景通过。业务实现无需因此调整。
- 受保护请求的实时账号复查、正常退出、安全返回和登录状态导航留到阶段2。AC-06 同浏览器跨端实测待管理员端可用。

脱敏证据在客户端忽略目录 `.local/user-auth-stage1/`，包括构建日志、`shared-http.json`、`isolated-http.json`、`unavailable-http.json`、两种视口截图与 `browser.json`。校验用密码、完整 Cookie 与 CSRF token 只在试验进程内使用。隔离 MySQL 已停止并清理临时数据目录。
