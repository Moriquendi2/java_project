Team 7: Hao Yang, Zexuan Li, Haolin Chen.
Runtime files for the A/C integrated demonstration.
运行文件：数据库凭据示例；默认检查点自动写入 runtime/。

Keep database.properties.example as an example. Fill database.properties locally
only when running the standalone JDBC demo or integrating B's repository.
本地数据库密码不打包；配置数据库不会自动启用正式 JDBC 业务。

The package script includes the original driver in files/lib inside files.zip.
It excludes runtime checkpoints and local database.properties from that archive.
正式机场 XML 初始化资料由 B 模块补齐后加入本目录。
