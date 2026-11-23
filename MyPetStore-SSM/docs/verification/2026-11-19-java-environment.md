# 2026-11-19 Java 环境固定安装与切换验证记录

范围：按用户指令固定安装JDK27，保留Java21，配置本项目的IDE SDK、Maven和启动入口。只处理环境，不变更业务代码、POM依赖、课程SQL或数据库结构，不推进业务模块。

## 已执行的安装与配置

- JDK27.0.1.0.3从原官方安装包重新校验SHA-256后解压到用户目录：`/Users/liurenjie/Library/Java/JavaVirtualMachines/jdk-27.0.1.0.3.jdk/Contents/Home`。
- 安装包SHA-256：`1bdff19b9042d693ec18c6623387ffa9945e3a34fe5ba24b9598aad2ffc5d82e`，与2026-11-18保存的官方校验值一致。
- 保留JDK21及原登录默认设置。在`/Users/liurenjie/.config/java/versions.zsh`定义java21/java27，由`.zshrc`加载；加载本身不选择27。
- 原`.zshrc`及IDE SDK表、项目配置变更前的副本保存于`/Users/liurenjie/Desktop/软件开发架构平台/MyPetStore-SSM/.local/config-backups/20261119-172745`，目录权限700，备份文件权限600。
- 新增项目脚本：[java27-env.sh](/Users/liurenjie/Desktop/软件开发架构平台/MyPetStore-SSM/scripts/java27-env.sh)、[mvn27](/Users/liurenjie/Desktop/软件开发架构平台/MyPetStore-SSM/scripts/mvn27)、[run-local](/Users/liurenjie/Desktop/软件开发架构平台/MyPetStore-SSM/scripts/run-local)。构建和启动使用同一固定JDK路径。
- 新增IDE运行配置，调用相同的run-local脚本。本机数据库密码仍由启动脚本读取。
- 项目SDK名配置为oracle-27，Maven导入器及Runner配置使用它；项目语言级别为27，POM中的java.version保持27。

## 实际检查结果

| 检查 | 实际结果 |
| --- | --- |
| `/usr/libexec/java_home -V` | 登记17、21、25、27；27位于用户固定目录 |
| 新登录zsh执行`java -version` | 默认21.0.11 |
| `java27`后执行`java -version`、`mvn -v` | 均使用27.0.1.0.3，JAVA_HOME为用户固定目录 |
| 同终端`java21`后执行Java与Maven版本检查 | 均恢复21.0.11 |
| `./scripts/mvn27 -v` | 即使父终端使用21，脚本内Maven使用固定JDK27 |
| `./scripts/mvn27 -B -ntp clean verify` | BUILD SUCCESS；4测试、0失败、0错误、0跳过；编译release27并生成可执行JAR |
| 日常Maven仓库 | 本次实际使用原有`/Users/liurenjie/maven-repo`；未再依赖临时Maven仓库，未修改用户Maven settings |
| `./scripts/run-local --server.port=18080` | 用固定JDK27成功启动；真实商品请求HTTP200；测试后停止本次进程，不占用原8080服务 |
| 三个项目脚本的zsh语法检查 | 通过 |
| JAVA_HOME未设置时执行java27 | 已先复现路径清理会误移除/bin的问题，再修正空值判断并复测；系统/bin路径保留 |
| 原PRD、指导书、两份SQL、原有源码/资源/测试、POM | 15份文件哈希保持一致；JAR因重新构建更新，classfile仍为Java27的major71 |

启动检查结果保存在本机`.local/java27-startup-check.json`，启动日志为`.local/java27-startup-check.log`。这些文件不含密码明文，不作为共享配置。Lombok Unsafe与Mockito动态agent警告仍出现；本轮没有修改依赖或屏蔽警告。

## IDEA升级与验证

检查发现原IDEA2026.1.5仅包含到Java26的语言级别支持。用户明确选择升级到支持Java27的正式版后，从[JetBrains官方发布API](https://data.services.jetbrains.com/products/releases?code=IIU&type=release&latest=true)取得2026.3正式版、构建263.7307.200的Apple Silicon安装包。

- 安装包SHA-256为`6de6512375736915faec6166026a7572dd03a03fa7e8c87bb51f8fef3d5cc5aa`，与官方校验文件一致；安装前后通过codesign深度及严格验证，发布者TeamIdentifier与原已安装IDE一致。
- 新版位于`/Applications/IntelliJ IDEA.app`；旧版保留于`/Users/liurenjie/Library/Application Support/MyPetStore/backups/IntelliJ IDEA-2026.1.5.app`。
- 原设置目录`/Users/liurenjie/Library/Application Support/JetBrains/IntelliJIdea2026.1`保留；新版已读取设置并建立`IntelliJIdea2026.3`目录，SDK表保留17/21/25并包含oracle-27。
- 新版Java语言支持中存在JDK_27；实际界面“项目结构”显示SDK为oracle-27、版本27.0.1.0.3，语言级别为SDK默认值。
- 实际Maven设置界面显示主路径`/usr/local/libexec/apache-maven-3.9.16`、版本3.9.16；导入程序的JDK与Runner的JRE均为oracle-27，指向固定用户目录。
- 11月19日已将`MyPetStore local (JDK27)`设为当前启动项。当日通过终端验证脚本，11月23日补做了IDE运行按钮验收。

没有安装新的第三方智能体集成、发送消息、修改IDE自身启动JBR或更改其他工程的SDK。未验证其他工程及全部第三方插件在新版IDE中的行为；旧版应用和设置保留以供需要时恢复。新版当前日志没有ERROR级别条目。

## 2026-11-23 IDEA 启动验收

- 复核 IntelliJ IDEA 2026.3 的项目 SDK、Maven 导入器和 Runner 均为 `oracle-27`。在新登录 zsh 中实测默认 Java21.0.11，`java27` 将 Java 与 Maven 切至27.0.1.0.3，`java21` 将 Java 切回21.0.11。
- 8080 由11月18日验收时创建的临时 JDK 实例占用。核对 PID 47707、JAR 路径和监听端口后，正常停止该实例，让 IDEA 启动的实例接管8080。
- 原启动项的脚本文件模式在运行时报告“无法确定 shell 脚本的父目录”。改为脚本文本模式，从项目目录执行 `exec /bin/zsh ./scripts/run-local`。IDEA 保存了[修正后的运行配置](</Users/liurenjie/Desktop/软件开发架构平台/MyPetStore-SSM/.run/MyPetStore local (JDK27).run.xml>)。旧配置移入客户端 `.local/config-backups/20261119-172745`，备份文件名为 `MyPetStore local.run.xml.before-2026-11-23`。
- 从 IDEA 点击运行后，控制台显示 Spring Boot 启动成功并监听8080。用进程命令核对 PID 76801 使用固定用户目录中的 JDK27。请求 [GET /demo/product](http://127.0.0.1:8080/demo/product) 返回 HTTP 200，页面显示商品52「金毛寻回犬」、¥2200.00、库存8。应用留在 IDEA 中运行。
- 本次补验使用11月19日通过4项测试后打包的 JAR，验收请求只读取商品。业务测试和数据导入未在11月23日重复执行。

## 实际文件和环境变化

- 用户目录新增固定JDK27；原JDK21保持可用。
- 修改`/Users/liurenjie/.zshrc`，新增`/Users/liurenjie/.config/java/versions.zsh`。
- IDEA SDK登记新增oracle-27；本项目`.idea/misc.xml`、`.idea/workspace.xml`保存SDK、语言级别、Maven路径与JDK设置；`.idea`为已忽略的本机配置。
- 新增上述三个scripts文件和一个共享.run启动配置；更新客户端README、上级课程工程说明，并新增本验证记录。
- Maven下载/使用原有用户仓库，target为本轮重建产物；没有改POM版本、原有Java源码、模板、测试、YAML或SQL。
- 本机安装、启动和备份元数据放在已忽略的`.local`目录；没有在共享配置或文档保存数据库连接密码。

## 使用方式与边界

新终端执行java27或java21即可切换；已打开的终端先执行`source ~/.zshrc`加载新增函数。普通Maven使用当前终端JAVA_HOME；项目脚本始终选择27。切换不改变其他终端、已启动进程或IDE中的项目SDK。

MyPetStore编译目标仍为Java27，切回Java21不会让它成为Java21工程。不要用Java21直接运行本工程的Java27产物；Java21供其他相应版本项目使用。

本记录仅验证本轮环境变更。2026-11-18的业务验收日志与临时路径保留为历史证据，不重写；数据库首次初始化、恢复和其他业务模块没有在本轮执行。
