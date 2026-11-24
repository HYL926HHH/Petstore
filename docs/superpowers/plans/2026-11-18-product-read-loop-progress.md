# SDD ledger — plan: docs/superpowers/plans/2026-11-18-product-read-loop.md

- Pre-flight: Task1提供GET /demo/product和环境变量配置，Task2用同一入口与真实MySQL验证；接口一致。
- Ruling: 当前目录没有Git仓库，无法运行依赖Git提交的工作树/进度脚本；在用户指定目录创建独立客户端子目录并保留本进度记录，不初始化仓库或伪造提交。代价是本轮没有Git提交记录。
- 用户确认最小设计与MyBatis-Plus3.5.18；用户选择使用已有MySQL，当时连接配置待补充，不创建其他数据库实例。
- Task1 in progress: 已先编写4个真实Controller/Service/Thymeleaf行为测试；只替换Mapper数据库边界。准备Java27与独立临时Maven仓库，避免修改系统默认Java或用户的Maven仓库。
- Java27.0.1.0.3已按Oracle官方SHA-256校验；Maven依赖解析成功。实际由Boot管理：Lombok1.18.48、MySQL Connector/J9.7.0、Thymeleaf3.1.5.RELEASE；MyBatis-Plus为用户确认的3.5.18。
- RED: red-test.log中4个缺失生产类型导致编译失败；补齐结构后，behavior-red.log中4测试、3失败、0错误，未接通查询导致正常商品/转义显示失败、数据库失败被错误当200；空结果测试通过。
- 已用真实Mapper调用替换Service临时空返回，准备完整clean verify；没有以配置错误或依赖下载失败冒充行为RED。
- Task1 complete: JDK27运行mvn clean verify退出0，4测试、0失败、0错误、0跳过；可执行JAR已生成。Lombok的Unsafe弃用警告和Mockito动态agent警告已如实记录，没有隐藏或视作失败。
- Task2 partial: 实际JAR启动于8080，等待Started日志后真实GET /demo/product返回500，“商品加载失败”，无“暂无上架商品”或JDBC/堆栈泄露；本机专用的不可达端口仅为故障夹具，不是真实课程连接。只停止本轮验证进程，未改变MySQL服务。
- 首次HTTP探测过早，在应用启动日志出现前收到503；按systematic-debugging检查后改为等待明确启动条件，重新请求500通过，没有修改生产行为。
- Code review: 独立只读审查未发现Critical/Important代码问题；审查当时MySQL成功读取与真实字段对应因缺少连接配置未作判断，后续另行真实验收。
- 文档事实修正：删除README“无需动态agent”的不实断言，改为记录实际警告。这是证据准确性修正，不是增加运行时功能；生产代码与测试未因审查改变。
- Task2 pending（当时）: 用户选择已有MySQL且说明尚未初始化，等待主机/端口/用户名/密码本地配置位置及服务状态；当时未建立真实数据库连接或执行成功SELECT。
- Task2 complete: 用户补充3306、root@localhost并在`.local/mysql-password`保存密码后，实际连接本机MySQL8.4.10。发现`MyPetStore`已有课程七表及数据，因此没有初始化或重复导入SQL。
- 实际DDL核对通过；只读SQL选中id52、金毛寻回犬、价格2200.00、库存8。使用同库配置启动JDK27/Boot4.1.2 JAR，连续两次HTTP200，HTML的id、名称、价格、库存均与SQL一致；证据保存于客户端docs/verification。
- 请求前后七表行数及全部商品关键字段快照相同，没有数据库写入；保留正确配置的本机8080应用供用户查看。README及最终验证记录已更新，未验证项和工具目录临时性已列明。本轮停止，不进入下一模块。
