# Team 7: Hao Yang, Zexuan Li, Haolin Chen.
MIA 机场停车管理系统——安装与运行
英文版：README.txt；功能指南：Project Introduction_zh.md。

1. 环境与解压
需要 Java 21 或以上及图形桌面；用 java -version 检查版本。
只有重新编译才需要含 javac、jar 的完整 JDK。SQL 模式另外需要 MySQL Server
8.0 或以上。无需 Maven 或 Gradle。
直接解压 files.zip，顶层 files/ 即提交和运行目录，包含 JAR、数据库脚本、
源码归档、报告、四份说明及 config/。运行路径必须为：
  project.jar
  config/mia.xml
  config/regional.xml
  config/database.properties
  config/lib/mysql-connector-j-9.7.0.jar
无需再解压第二个资源 ZIP，不从 ZIP 内运行，不把 JAR 放进 config/。
JDBC 驱动通过 JAR 清单引用，是外部依赖，必须保留 config/lib/。
以下命令在解压后的 files/ 中，即 project.jar 所在目录执行；运行时自动生成
与 config/ 同级的 runtime/，不生成 files/files/ 或 config/runtime/。

2. 内存模式：无需安装数据库
默认 MIA：
  java -jar project.jar
第二机场：
  java -jar project.jar --demo-airport=regional
建议不同演示使用不同快照目录：
  java -jar project.jar --demo-airport=mia --data-dir=runtime-memory-mia
  java -jar project.jar --demo-airport=regional --data-dir=runtime-memory-regional
内存模式的初始布局和示例航班来自代码，匹配的 XML 提供费率和初始会员，
因此仍需保留两份 XML。有快照时恢复之前的布局和活动业务。会员修改与已完成
停车历史只在本次运行有效；活动会话及员工月账单支持快照恢复，不能视为 SQL 导出。
两种模式默认英文，右上角下拉框可切换中文，重启恢复英文。

3. SQL 模式：首次部署 MIA
3.1 启动 MySQL 服务，在当前文件夹的终端用管理员登录：
  mysql -u root -p
在同一个 MySQL 客户端会话里依次执行：
  SET @mia_seed_demo = 0;
  SOURCE db.sql;
  EXIT;
SET 用来关闭旧版演示数据插入，确保场地为空，可首次导入 XML。不能省略，也不能
在另一个客户端会话中执行 SOURCE。脚本创建或升级 mia_parking，不创建登录账号。

3.2 用户自行选择本机数据库账号，可用已有授权账号；也可以在管理员 MySQL
会话创建专用账号，先把 YOUR_CHOSEN_PASSWORD 换成自己的密码：
  CREATE USER 'mia_app'@'localhost' IDENTIFIED BY 'YOUR_CHOSEN_PASSWORD';
  GRANT SELECT, INSERT, UPDATE, DELETE ON mia_parking.* TO 'mia_app'@'localhost';
若 mia_app 已存在，使用其真实密码或换一个账号名；CREATE USER 不负责重置密码。
建表和升级由管理员执行，运行账号只需访问本项目所有表的数据，无需 DDL 权限。

3.3 用文本编辑器修改 config/database.properties：
  jdbc.url=jdbc:mysql://localhost:3306/mia_parking?serverTimezone=UTC
  jdbc.username=mia_app
  jdbc.password=YOUR_CHOSEN_PASSWORD
主机、端口、库名、账号及密码均改成实际值。属性值不用引号，不能给密码额外加
引号；按 Java .properties 规则把密码中的反斜杠写成 \\。密码建议用 ASCII，
非 ASCII 字符需写成 Java Unicode 转义。配置含明文密码，仅留本机。
交付包里的同名文件只有占位值，没有可直接登录的密码。

3.4 启动：
  java -jar project.jar --mysql --site=config/mia.xml --data-dir=runtime-mysql-mia
首次成功启动以事务导入 XML；后续读取数据库中的机场、费率、会员和业务历史。
后续启动沿用相同数据库与快照目录。修改连接设置前先关闭程序。
连接失败会报错退出，不自动转为内存模式；界面没有数据库设置或在线切换按钮。
要用内存模式，去掉 --mysql 重启，并使用独立的内存快照目录。

4. 如何选择 XML，以及部署第二机场
内存 MIA：--demo-airport=mia（默认），读取 mia.xml 的费率和会员。
内存 Regional：--demo-airport=regional，读取 regional.xml 的费率和会员。
SQL 首次 MIA：--mysql --site=config/mia.xml（默认 XML）。
SQL 首次 Regional：--mysql --site=config/regional.xml。
--demo-airport 不选择 SQL 机场；--site 不选择内存布局，也不覆盖已导入的 SQL 机场。

部署独立 Regional：复制 db.sql 为 db-regional.sql，把其中的
CREATE DATABASE IF NOT EXISTS mia_parking 和 USE mia_parking 两处库名
改为 regional_parking。在同一个管理员会话里执行：
  SET @mia_seed_demo = 0;
  SOURCE db-regional.sql;
  GRANT SELECT, INSERT, UPDATE, DELETE ON regional_parking.* TO 'mia_app'@'localhost';
复制 config/database.properties 为 config/database-regional.properties，
将 URL 改为 jdbc:mysql://localhost:3306/regional_parking?serverTimezone=UTC，
并填写真实账号密码。然后执行：
  java -jar project.jar --mysql-config=config/database-regional.properties --site=config/regional.xml --data-dir=runtime-mysql-regional
--mysql-config=PATH 本身就启用 SQL，无需再加 --mysql。
两个机场用不同数据库和快照目录。已有数据库只改 --site 不会换机场；需要重新部署
时使用新空库，不删除已有业务数据。数据库导入完成后，SQL 模式不再依赖初始化 XML；
为支持内存模式和再次部署，交付目录仍保留它们。

5. 为什么别人 README 中给了数据库用户名和密码？
另一组的 db.sql 会创建本地演示账号，README 因此写了对应演示凭据，并不代表
MySQL 必须用该账号。本项目 db.sql 不创建登录账号，由用户选择授权账号并写入
database.properties；用户名和密码由用户决定，不分发个人密码。
这里的密码是 MySQL 登录密码，与停车会员编号无关。

6. 操作与快照恢复
完整停车演练和十个页面见 Project Introduction_zh.md。总览/仿真配置可启动、暂停
车流；车辆出入场可登记并手动确认入位、离位和出场；收费结算可预览及结算。
支付和设备均为模拟。正常关闭窗口会保存最终检查点。
默认快照目录为 JAR 旁的 runtime/，可用 --data-dir 指定。
内存业务文件为 MIA-01.snapshot / REG-02.snapshot；SQL 为
mysql-MIA-01.snapshot / mysql-REG-02.snapshot；设备文件在相应文件名前加 devices-。
每 5 秒真实时间维护并保存业务快照，相关设备状态变化同步保存独立现场证据。
备份与恢复页显示保存和恢复状态。用相同机场/数据库及目录重启即可恢复，自动车流
初始保持暂停；SQL 以已提交业务记录为准，不用旧缓存覆盖数据库。
快照由程序自动生成，不是初始化配置，本包不含旧快照；损坏时会报错，不当作空场地。
独立新内存演示使用新的 --data-dir。重置旧内存演示前先停程序，备份并一起移走该
机场的业务与设备快照。新 SQL 快照目录不会清除数据库历史；活动 SQL 场地的设备
证据必须与数据库一起保留。不要对相同数据库或快照目录同时启动多个实例。

7. 路径与故障处理
默认资源按 JAR 位置查找，不受终端当前目录影响；显式填写的相对 --site、
--mysql-config、--data-dir 按终端当前目录解析。有空格时给整个参数加引号，例：
  java -jar project.jar "--data-dir=D:/Demo Data/mia"
- Java 版本不支持：安装 Java 21+，检查 java -version。
- 找不到 XML/驱动：检查解压后 config/ 是否直接位于 JAR 同级。
- 配置缺失、拒绝登录或无法连接：检查配置、服务、URL、权限及真实密码后重新启动。
- 缺表/字段：停止程序并备份，确保 db.sql 的 CREATE DATABASE、USE 与 URL
  库名一致，在同一管理员会话设置 @mia_seed_demo=0 后执行当前 db.sql，再重启。
- 提示需要空场地或旧 TSV 导入：使用关闭演示数据的新空库，不清空已有业务库。
- 机场与预期不同：可能恢复了已有 SQL 机场或内存快照，按第 4、6 节隔离部署。
- 设备自检不负责修复：重启模拟故障设备、核对实际占用后，仍需手动重新启用车位。

8. 文件说明、源码运行与课程提交
README.txt / README_zh.txt：英文及中文安装运行说明。
Project Introduction.md / Project Introduction_zh.md：功能、架构及演练说明。
project.jar：入口 mia.parking.app.ParkingApplication 的可执行程序。
sources.zip：只含 src/ 下的 Java 源码，保留包路径。
config/：两套 XML、占位 database.properties 和 JDBC 驱动。
runtime/：程序自动生成的业务及设备快照目录，交付前不包含。
files.zip：完整的顶层 files/ 提交目录；不再嵌套资源 ZIP，不带脚本、测试、
  migrations、旧快照或真实密码。
旧 migrations 脚本只补充 MEMBERSHIP.enabled，现已由 db.sql 覆盖，部署无需它。
db.sql：统一建表/升级脚本，支持可选旧版演示数据。
project-report.docx：小组提供的原始文档，未改写，不是已完成的 PDF。
图示课程要求 project-report.pdf，并在报告中提供优酷演示地址；小组须后续完成报告
及 PDF 导出。总 ZIP 用于统一传递；课程平台若要求六项独立上传，应按其要求提交。

源码：在同一运行目录解压 sources.zip，使 src/ 与 config/ 同级。
Windows PowerShell 配置 JDK 21+ 后执行：
  New-Item -ItemType Directory -Path out/classes -Force | Out-Null
  $javaSources = @(Get-ChildItem src -Recurse -Filter *.java | ForEach-Object FullName)
  javac --release 21 -encoding UTF-8 -d out/classes $javaSources
  java -cp "out/classes;config/lib/mysql-connector-j-9.7.0.jar" mia.parking.app.ParkingApplication
可在最后一条命令后追加 --demo-airport=regional 或前述 SQL 参数。
运行提供的 project.jar 无需先编译源码。
IntelliJ：打开此文件夹，将 src 标为 Sources，选择 JDK 21+，添加
config/lib/mysql-connector-j-9.7.0.jar 为库，运行 mia.parking.app.ParkingApplication。
应用从含 src/ 与 config/ 的源码根目录定位资源，默认在其 runtime/ 保存快照。
