Team 7: Hao Yang, Zexuan Li, Haolin Chen.
Runtime files for the A/C integrated demonstration.
运行文件：数据库凭据示例；默认检查点自动写入 runtime/。

Keep database.properties.example as an example. Fill database.properties locally
only when running the standalone JDBC demo or integrating B's repository.
本地数据库密码不打包；配置数据库不会自动启用正式 JDBC 业务。

The package script includes the original driver in files/lib inside files.zip.
It excludes runtime checkpoints and local database.properties from that archive.
正式机场 XML 初始化资料由 B 模块补齐后加入本目录。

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
