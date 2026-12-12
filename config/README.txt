# Team 7: Hao Yang, Zexuan Li, Haolin Chen.
Development resource notes / 开发资源说明

config/ contains the airport XML files, local connection settings, examples
and the external driver in lib/. The delivery includes only mia.xml,
regional.xml, placeholder database.properties and lib/mysql-connector-j-9.7.0.jar.
README.txt / README_zh.txt in the project root are the current operation guide.
Both memory airports read their matching XML tariffs and initial memberships.
SQL imports the chosen XML once into an empty site, then reads the database.
Default checkpoints are in runtime/ at the application root, not in config/.
Explicit --data-dir, --site and --mysql-config paths use the caller's directory.

Development scripts and tests stay in the checkout; sources.zip contains only src/.
check-jdbc.ps1 accepts an explicitly configured isolated _test database.
Personal database*.properties and runtime snapshots must never enter delivery.
The historical migrations/001-membership-enabled.sql adds MEMBERSHIP.enabled;
the current root db.sql already covers that upgrade, so migrations/ is not shipped.

中文：资源在 config/，运行快照在应用根目录 runtime/；开发配置示例和历史脚本不交付。
首次 SQL 部署在同一 MySQL 会话执行 SET @mia_seed_demo=0; SOURCE db.sql;
已有数据库先备份，再执行统一 db.sql 无损升级；不重导 XML 或重建运营库。
