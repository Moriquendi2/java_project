Team 7: Hao Yang, Zexuan Li, Haolin Chen.
MIA 机场停车管理系统 —— A 部分完成版，与现有 C 模块集成

1. 交付范围
本版本完成 divide.docx 中 A 的停车核心与恢复，并接入原有 Swing 控制台、
设备模拟和统一时钟。默认启动正式 DefaultParkingControlService。
MySQL 模式已接入 JDBC 运营持久化、XML 首次导入和历史统计。
停车结算读取 XML 费率，应用用户折扣、罚款及专业运输月包规则。支付与扣款通过设备模拟。
英文计算规则见 docs/parking-rate-rules.txt。
完整 A 说明及共享接口约定见 docs/A_实现与交接说明.txt。

2. 环境与快速运行
需要 JDK 21 或更高版本，java、javac、jar 命令须在 PATH 中。
本机使用 OpenJDK 25.0.4.1，全部源码使用 --release 21 编译；未在本机安装 JDK 21
单独运行。使用 Swing、JDBC 标准 API，无 Spring、Hibernate 等应用框架。
默认 A/C 演示无需 MySQL。

解压完整项目，在项目目录执行：
  java -jar project.jar
第二机场：
  java -jar project.jar --demo-airport=regional
为某次演示使用独立恢复目录：
  java -jar project.jar --data-dir=files/runtime-demo
相对 --data-dir 按启动命令的当前目录解析；未指定时始终使用 JAR 所在目录的
files/runtime。项目解压到新的目录后再运行，不要直接从 ZIP 内运行。

从源码编译运行：
  .\build.ps1
  .\run.ps1
  .\run.ps1 --demo-airport=regional
IntelliJ IDEA：打开项目文件夹，SDK 选择 21 或以上，入口为
mia.parking.app.ParkingApplication。IDE 下可用 --data-dir 明确指定检查点目录。

3. 验收和重新打包
  .\check.ps1
检查依次执行 A 核心验收、真正的 JVM 强制终止/第二 JVM 恢复，以及原有 C 场景
和 Swing 离屏检查。测试只强制结束自己创建的测试子进程，不操作其他 Java 程序。
测试日志、检查点和页面预览位于 out/checks，打包时不会带入。
  .\package.ps1
在 dist 中生成 project.jar、sources.zip、files.zip、db.sql、readme。
这是 A/C 联调材料；最终 project-report.pdf、视频链接和 B 完成后的内容由小组整合。

4. 正常演示与 A 功能
车辆出入场：选择汽车/摩托车/商用车、用户类别、航站楼、闸口、预计停留和设施。
登记后车位为待停入，推进至入位后开始实际计时，离位后停止计时，出口数字支付后
开闸。运行中的车位分配、实际占位和会话均通过同一个核心服务读写。
分区与车位：查看空闲、预留、占用、错停、超时及停用状态，查看会话详情。
仿真配置：保留原有正常、高峰、错停、无障碍违规、两段行驶超时、停车超时及故障演练。
错停整改：在车辆列表选中已错停车辆，点击“巡逻引导移回原车位”。使用离位和入位
设备事件确认后，原违规变为已解决，实际占用历史仍保留；移车时间不计入停车时长。
安全管理：实时查看核心异常及巡逻消息。手工标记跟进状态仍沿用 C 的控制台行为。
区域达到 80% 发布告警；达到 90% 停止新分配并改分其他可用区域，低于阈值后恢复。
车流集中时分散相邻车辆。员工专用位、车型、无障碍、充电及超过三天长停均参与筛选。
示例航班 DEMO208 为临近出发、DEMO-LATE 为较晚出发、DEMO-ARR 为接机；可在登记中
填入这些航班号，并选择机场第一个航站楼，比较合适车位的距离偏好。

5. 备份、意外终止与恢复
每 5 秒真实时间自动检查超时并写一个完整检查点，正常关闭时再写一次。
备份与恢复页面显示最近保存时间、启动恢复会话数、文件位置和保存错误，也可立即保存。
MIA 使用 files/runtime/MIA-01.snapshot，第二机场使用 REG-02.snapshot。
检查点包含完整布局、未结束会话、多段实际占用、异常、模拟时间和模拟设备状态。
写入临时文件并完成同步后再替换主文件；未完成的临时文件不会被当作有效检查点。

人工演示崩溃：登记车辆并入位，在备份页确认保存完成；记录该演示进程 PID；
仅终止该进程，然后用同一机场和目录重启。车辆和时间恢复后，自动车流保持暂停，
可在车辆出入场页继续推进至出场。最后完整检查点之后的操作最多可能损失一个周期。
不要用结束所有 java.exe 的方式做演示。
模拟器从已保存的硬件报告恢复；真实设备适配器接入后应查询现场当前状态。
若报告与缓存不一致，核心保留会话、停用相关车位并告警，不能直接清空车辆后继续分配。
设备故障：自检不修复，重启故障设备后还需手动启用车位；现场占用冲突须先核实并
确认正确的入位或离位事件。停用车位上的车辆离开不会自动重新启用车位。

要开始完全独立的新演示，使用新的 --data-dir。要重置原目录，在停止应用后先备份
对应 .snapshot，再将该文件移出运行目录。更换机场 XML/数据库的正式部署流程属 B。
布局编辑仍要求暂停且没有活动车辆；编辑后的布局随检查点保留，下一次启动会恢复。

6. MySQL 与机场 XML
使用 MySQL 8.4 和项目自带的 Connector/J。从空数据库部署时，在 MySQL 客户端
的同一会话设置 SET @mia_seed_demo = 0;，然后 SOURCE db.sql。
复制 files/database.properties.example 为 files/database.properties 并填写本机凭据。
从项目目录运行：
  .\run.ps1 --mysql
  .\run.ps1 --mysql --site=files/regional.xml
也可在打包目录运行：
  java -jar project.jar --mysql
默认导入 files/mia.xml。导入成功后，从 MySQL 读取配置和历史数据，XML 可移除。
已部署的数据库继续使用其中保存的费率。要试用新版样例阶梯费率和 DEMO-TRN 月包，
请按下述方式部署到独立库。样例月包在模拟时间 2026 年 12 月内有效。
更换机场需停止应用，并部署到新库或在备份后重建旧库。重建会清空旧库的布局、
停车会话、结算和告警。切换时请用单独的 --data-dir=PATH 保存设备检查点。
旧版 TSV 或 SQL 演示数据可保留在原库，XML 部署使用独立的空库。
如需使用其他库名，请同步修改 db.sql 开头的 CREATE DATABASE、USE 和连接 URL。
XML 结构见 files/README.txt。默认 A/C 内存演示仍可用：
  .\run.ps1
  .\run.ps1 --demo-airport=regional

7. 目录
src/：纯 Java 源码，按 package 保留结构。
tests/：无第三方测试框架的 A/C 验收与跨进程崩溃验收。
lib/：原 MySQL JDBC 驱动。
files/：运行配置、示例及运行时自动创建的检查点目录。
docs/：原始要求、原 C 模块说明，以及新增 A 实现说明和逐文件变更清单。
project.jar：可执行 A/C 原型；sources.zip：只有 Java 源码；files.zip：运行文件。
build.ps1、run.ps1、check.ps1、package.ps1：编译、启动、验收和打包。
out/、dist/：本地生成内容，不作为源码。

8. 验证边界
自动验收覆盖核心行为、两套机场的真实双 JVM 恢复、继续出场，以及中英文 Swing
离屏渲染。当前电脑窗口工具未返回可操作的停车窗口，原生鼠标点击验收尚未完成；
原生进程启动并产生了检查点。离屏渲染不能替代另一台电脑上的最终人工操作验收。
