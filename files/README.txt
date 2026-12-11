Team 7: Hao Yang, Zexuan Li, Haolin Chen.
Runtime files for the parking management application.
运行文件：机场 XML、数据库配置示例、JDBC 驱动与自动生成的检查点。

Keep database.properties.example as an example. Fill database.properties locally
when running with --mysql or --mysql-config=PATH.
本地填写 database.properties 后用 --mysql 启用正式 JDBC 业务；密码不打包。

The JDBC driver has one source: files/lib/mysql-connector-j-9.7.0.jar.
Keep the top-level files/ directory when extracting files.zip beside project.jar.
It excludes runtime checkpoints and local database.properties from that archive.
mia.xml and regional.xml provide two airport examples. Offline demonstrations
also read XML tariffs. MySQL imports the selected XML once into an empty site;
later starts read the database without requiring that initial XML again.
Default checkpoints go to files/runtime/ beside the JAR, or below the project
root in source/IDE runs. Explicit --data-dir paths are relative to the caller.

Airport XML (UTF-8)
-------------------
mia.xml and regional.xml use the same format. The airport has an id and name.
Add terminal and gate elements with IDs and names. Gate types are ENTRY, EXIT,
or BOTH. Each zone lists its served terminal IDs separated by spaces. Each
group in a zone defines an aisle, first number (start), count and space category.
Optional longStay, accessible and charging flags accept true or false. Every
group gives the distance in metres to each served terminal (walk) and each
reachable gate (drive). Each space needs an entrance and an exit route.
airline and flight elements define demo schedules with ISO-8601 UTC times.
rate elements define the HOUR, DAY and WEEK tiers and cumulative amounts.
membership elements specify an ID, category, and ISO-8601 UTC from/until
timestamps for subscribers and staff. transportPass specifies a professional
transport membership ID, validity dates, and a positive monthlyAmount. The
from timestamp is inclusive and until is exclusive. The monthly pass amount
is charged once per UTC calendar month when first used.
See docs/parking-rate-rules.txt for pricing and settlement examples.

Membership management / 会员管理
--------------------------------
Offline edits are run-only. MySQL edits update MEMBERSHIP without changing the
category stored on admitted visits. IDs cannot be renamed or physically deleted.
Existing databases: stop the app and back up, check the database name at the top
of db.sql matches your connection, then SET @mia_seed_demo=0; SOURCE db.sql;
the same script creates or upgrades without resetting existing records.
中文：初始化及旧库升级统一使用项目根目录 db.sql，不重建数据库或重导机场 XML。
Optional test credentials belong in
files/database-test.properties and are excluded from files.zip.
Professional transport monthly charges are created only with successful entry;
preview and eligibility queries never charge. A member is charged once per UTC month.
Airport employee membership (DEMO-EMP) instead accumulates actual parking fees
and fines in the UTC exit month, with collection after that month closes.
中文：员工月结按实际出场月份归集整次费用；transportPass 的固定月包并非员工月结费率。
