<!-- Team 7: Hao Yang, Zexuan Li, Haolin Chen. -->
# 项目交付与路径约定

以下为用户于 2026-12-12 确认的最新结构；有关交付目录、打包与资源路径，以本文件为准。
桌面 `C:/Users/mori/Desktop/files` 是用户选定的交付结构基准。

## 开发与运行路径

- 使用 Java 21、Swing 与 JDBC。入口为 `mia.parking.app.ParkingApplication`。
- 项目根目录使用 `src/`、`tests/`、`config/` 与 `runtime/`；脚本与测试留在开发目录。
- 所有 XML、数据库配置和外部驱动从应用根目录的 `config/` 读取；驱动为
  `config/lib/mysql-connector-j-9.7.0.jar`，JAR 清单、脚本和 IDE 库引用必须一致。
- JAR 运行时，应用根目录为 JAR 所在目录；源码运行时，根据 `src/` 与 `config/`
  查找项目根目录，不依赖终端当前目录。不提供旧 `files/` 资源路径回退。
- 默认快照目录为应用根目录的 `runtime/`，与 `config/` 平级；运行时自动创建。
  `--data-dir` 可覆盖；显式相对路径按调用者当前目录解析。
- 业务与 `devices-` 设备快照配套保留。迁移本机目录时保留已有配置和快照，不覆盖数据。
- `--demo-airport=mia|regional` 选择内存样例；`--site` 只选择 SQL 首次部署 XML。
  SQL 已部署机场以数据库为准；不同数据库应使用独立快照目录。

## 最终交付

```text
files/
├── config/
│   ├── mia.xml
│   ├── regional.xml
│   ├── database.properties
│   └── lib/mysql-connector-j-9.7.0.jar
├── README.txt
├── README_zh.txt
├── Project Introduction.md
├── Project Introduction_zh.md
├── project.jar
├── sources.zip
├── db.sql
└── project-report.docx
```

- 总包名 `files.zip`，顶层为 `files/`，不再嵌套资源 ZIP。
- `sources.zip` 只包含 `src/` 中 Java 源码，保留包结构；不含 `.ps1`、`tests/` 或生成文件。
- 按“不影响运行就不需要”的用户要求精简交付；不带开发说明、配置示例、测试或 migrations。
- `database.properties` 只提供占位账号密码；真实凭据和全部已有快照不得进入交付包。
  运行后快照位于 `files/runtime/`，不应生成 `files/files/` 或 `config/runtime/`。
- `config/migrations/001-membership-enabled.sql` 仅为历史启停字段升级；统一 `db.sql`
  已覆盖该升级。历史脚本可保留开发目录，不作为部署步骤或交付依赖。
- 四份交付说明必须中英文内容一致，使用 `config/` 和 `runtime/` 路径；不提供已删除的
  打包脚本或测试操作步骤。源码构建用 JDK 命令或 IDE 说明。
- 团队报告按用户指定原样复制，不填写、不修改。DOCX 不应声称满足课程 PDF 要求。
- 自编写的文本、源码、配置在顶部保留三名成员署名；不改写第三方二进制和原样报告。

## 验证

运行开发目录的 `check.ps1`；从中文及带空格的新目录解压交付包，验证两套机场的内存和
独立测试库 SQL 启动、关闭、重启恢复及驱动加载。验证默认同级 `runtime/` 和显式
`--data-dir`。核查源码完整性、干净配置、无旧快照、报告哈希一致。
