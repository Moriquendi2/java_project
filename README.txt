MIA AIRPORT PARKING MANAGEMENT — C MODULE DEMONSTRATION
Team 7: Hao Yang, Zexuan Li, Haolin Chen.

Purpose
-------
This is the native Swing starter for the MIA parking project. The dashboard is
connected to an in-memory development service. Zones/spaces, vehicle flow,
security/patrol, devices, simulation, layout editing and current-run statistics
are connected. Fees, users and backup pages remain placeholders. Allocation
and billing are demonstration rules, to be replaced by their module owners.
XML initialization, JDBC operational persistence and cross-process recovery
are deferred; configuring mia_parking does not switch the Swing demo to JDBC.

Requirements
------------
- JDK 21. The current project module is configured for Java 21.
- MySQL Server 8.0 or newer when database features are enabled.
- IntelliJ IDEA (optional; command-line compilation also works).
- Swing and JDBC API (`java.sql`) are included in the JDK; no UI framework is used.
- MySQL Connector/J 9.7.0 is in lib/mysql-connector-j-9.7.0.jar.
- No application framework or build tool is required.

Run from IntelliJ IDEA
----------------------
1. Open this project folder. IDEA registers java_project.iml as the single module.
2. Set the project and module SDK to JDK 21.
3. Create an Application run configuration:
   Main class: mia.parking.app.ParkingApplication
   Working directory: the project root
4. Run the configuration.

Run from PowerShell
-------------------
Open PowerShell in the project root and run:

  .\build.ps1
  .\run.ps1

The scripts compile all sources with the JDK 21 compiler into the ignored out\
directory. The run script launches the Swing application using the in-memory
repository, snapshot store, and simulated device adapter. MySQL is not needed
for this development mode.

Run the MySQL connection demo
-----------------------------
1. Start MySQL Server 8.0 or newer and import db.sql. From a MySQL command-line
   client, run `source db.sql`, or open db.sql in MySQL Workbench and execute it.
2. Copy the example settings and enter your local account details:

   Copy-Item .\files\database.properties.example .\files\database.properties

3. From the project root, compile and run the standalone database demo:

   .\build.ps1
   java -cp ".\out;.\lib\mysql-connector-j-9.7.0.jar" mia.parking.infrastructure.persistence.DatabaseDemo

The demo lists rows from PARKING_ZONE. It reads connection settings from
files/database.properties. That local file is ignored by Git; do not put real
credentials in the tracked example file. The main Swing app continues to use its
in-memory development repository.

Project layout
--------------
- src/mia/parking/app: Swing application entry point.
- src/mia/parking/ui: control center, layout editor, current-run statistics, and shared theme.
- src/mia/parking/core: parking-control service contract and temporary demo implementation.
- src/mia/parking/core/domain: shared records and enums used across modules.
- src/mia/parking/core/port: device, repository, snapshot, and time contracts.
- src/mia/parking/infrastructure: in-memory adapters, a standalone JDBC zone demo, and recovery/time adapters.
- src/mia/parking/simulation: simulated devices, seeded scenarios, and editable runtime layouts.
- build.ps1 / run.ps1: compile and launch the development application.
- files: reserved for runtime configuration, data, and resources as needed.
- lib: validated third-party JAR files, when required by implementation.
- docs: requirements, course instructions, and the interactive HTML design reference.

Database and delivery status
----------------------------
db.sql creates the parking schema and seeds a small layout, gates, terminal
and gate distances, flights, and memberships. It upgrades the original
zone-only schema in place. Reimporting it preserves existing rows and settings.
The flight examples use 2026-11-26 UTC. Business timestamps use DATETIME(6)
with UTC values supplied by the application.

PARKING_SESSION stores the assigned space and barrier timestamps. SPACE_STAY
stores sensor-confirmed intervals and actual spaces for billing and occupancy.
When leaving a space, write the stay's end and release its assignment in the
same transaction if the assignment is still held. Allocators must check both
active assignments and open stays before reserving an enabled space. Application
transactions also validate the declared destination (terminal, airline, or a
linked flight) and write it together with the session.

DatabaseDemo reads the zone table with JDBC. The Swing prototype uses the
in-memory repository. JDBC business integration and project.jar are later
delivery items.

Team source-file headers
------------------------
Keep the full team roster at the top of every source/resource file. Do not remove
or replace the confirmed Team 7 names without the team's agreement.

C MODULE RUN AND ACCEPTANCE GUIDE / C 模块运行与验收
--------------------------------------------------
Default / 默认：A/B/C zones, X/Y/Z/W aisles, 12 spaces per aisle (144 total),
Hall 1–6 and WEST/EAST/SOUTH gates, matching the HTML demonstration geometry.
A second fixture is available with .\run.ps1 --demo-airport=regional: two
terminals (DOM/INT), four zones (12/18/30/36 spaces), five mixed-direction gates.
These are temporary in-memory fixtures. The shared AirportLayout contract is
ready for the XML/JDBC owners; no final XML import or JDBC runtime is claimed.
This uses current-run memory data, not the 12-space seed in db.sql. No database
credentials, SQL data or XML files are changed by the C demonstration.
默认布局沿用 HTML 的 144 个车位，不使用 db.sql 的 12 位样例，也不修改本地数据库。

Run / 运行：.\run.ps1
Checks / 检查：.\check.ps1
The check script compiles with JDK 21, runs dependency-free behavioural checks,
and renders actual Swing panels at 1360x850 Chinese / 1080x700 English into
out/checks/visual-*.png. These are offscreen renders, not native window captures.
检查脚本覆盖状态和时间联动，并输出两种尺寸/语言的 Swing 离屏预览；不需要 MySQL。

Layout / 布局：Pause and finish all active visits. On Simulation, open Edit Demo
Layout. Edit terminal/zone/gate reference rows and their IDs, names, served
terminal IDs and gate directions. Add/remove aisle groups with nonnegative
counts (up to 10000 per group), then update the draft. Review space categories,
long-stay/accessibility/charging attributes and driving distances to the actual
gates (positive metres), then validate and apply. Keep at least one space.
Reference IDs must be unique and all zone/destination relationships valid. Applying replaces the complete
demo context and clears previous sessions, incidents, statistics, device states
and local alert handling; language and selected page are retained. Cancelling
or invalid input does not change the live context. Edits last for this run only.
布局仅在暂停且无活动会话时可应用。应用会重建演示现场并清空旧历史，保留语言和当前页。
车道数量为零会移除车道中的车位；已配置的空分区仍保留。新增车位默认为普通位，
长期停车、设施和闸口距离可在属性页修改。航站楼、区域、车道和闸口编号均由资料提供。

Normal / 正常：Vehicle Flow -> register -> confirm arrival -> depart -> arrive
at exit -> digital payment. Follow space colours and plate/flight details on
Zones & Spaces. Sensor-confirmed parking, not driving time, is the measured
parking interval. Demonstration fees remain simplified; this is not final billing.
正常演示按入场、入位、离位、出口、数字支付顺序推进；费用规则仍为演示版。

Seeded scenarios / 固定种子：Use a clean run for exact comparisons. On Simulation,
choose Normal, Misparking, Accessible Violation, Entry/Exit Driving Timeout,
Overstay or Device Failure. Pause and use Step to move five simulated minutes
at a time. A paused single-vehicle drill does not add extra arrivals. Inspect
Security and Zones & Spaces. Capacity alerts originate in the service even
while other pages are open; >=80% alerts, >=90% blocks new zone assignments and
diverts them, and departures reopen admission. Normal and rush presets exercise
frequency/concurrency; weights are keyed by actual zone ID. Give one zone all
the weight to target it until its admission threshold diverts new assignments.
固定种子场景建议从干净启动开始；暂停后单步可重复查看事件，车位状态由核心维护。
同刻事件顺序稳定，单步跨过多个事件仍记录各自的计划时刻。

Devices / 设备：Inject failure -> self-test fails without repairing -> restart
-> self-test passes -> manually enable the space from its map details. Restart
alone never enables a manually disabled space. A faulted occupied space retains
its vehicle/session; departure does not silently enable it. Fault drills use a
patrol-confirmed departure and leave the failed space disabled after exit.
设备自检只检查；重启修复设备后，还须手动恢复车位，故障场景离场后仍保持车位停用。

Statistics / 统计：Logs & Statistics queries current-run sessions through
ParkingControlService.getStatistics(from,to). Enter local yyyy-MM-dd HH:mm;
blank end follows the shared clock. Ranges are [from,to), at most 366 days.
Hourly occupancy is time-weighted actual parking per all/zone configured spaces;
reserved spaces do not count toward this historical measure. Live use-rate
cards count RESERVED/OCCUPIED/MISPARKED/OVERDUE, with disabled spaces separate.
Attendance counts entries by declared terminal and local day, with monthly
aggregation. Mean entry travel uses parking confirmations in range; mean exit
travel and completion count use exits in range. Empty means show zero. Queries
refresh every five seconds on that page, keeping query controls unchanged.
统计只包含本次运行：实际停车区间与实时使用率口径不同；页面按日/月统计目的航站楼到访。
组员二后续通过同一服务接口接入 JDBC 历史数据；当前页面不能作为数据库统计验收。

Shared handoff / 共享接口交接：EntryRequest adds nullable preferredZoneId and keeps
its old constructor. ParkingControlService adds checkTimeouts(); the demonstration
service owns OVERDUE and threshold incidents. ParkingStatistics keeps its original
constructor and adds occupancySeries (OccupancyPoint) and dailyTerminalVisits.
AirportLayout contains immutable terminals/zones/gates/explicit space locations,
walking/driving distances and optional normalized display contours/roads.
ParkingControlService now exposes getAirportLayout() and getActiveSessions();
ParkingRepository exposes loadAirportLayout(). DeviceGateway.queryDevices()
returns individual DeviceSnapshot records. Space metadata no longer relies on
parsing IDs. UI display geometry never changes physical route durations.
Core remains independent of Swing/JDBC/simulation. The app root applies layouts;
the UI never writes a repository directly. Snapshot/recovery contracts are unchanged.
本轮只补必要的演示联调；正式分配、订阅资格、计费/罚款和数据库业务仍由对应组员完成。

Crash/restart scenario / 强制停止后重启场景（待组员一联调）：
1. After a file-backed snapshot adapter is supplied, start a fresh run; leave
   one assigned vehicle, one parked vehicle and one departing vehicle active.
2. Save a snapshot and record plates, spaces, stage timestamps and device states.
3. Abruptly stop the JVM from IDEA or terminate only the verified app process;
   do not close normally, reset the database, or terminate unrelated Java apps.
4. Restart with the same database, snapshot path and simulated-device state source.
5. Verify no duplicate assignment, active-session continuity, original parking
   timestamps, disabled-space retention and sensor/camera reconciliation. Resume
   each visit and verify exit/settlement exactly once.
Current InMemorySnapshotStore is process-local: steps 4–5 cannot pass yet.
No C-module check claims that real JVM crash recovery is implemented or verified.
当前内存快照在 JVM 退出后消失。上述步骤已备好，跨进程恢复仍须等待组员一实现后验收。

NATIVE MAP AND CONTROL CENTRE / 原生地图与控制台
---------------------------------------------
The map mirrors the reference HTML using JDK Java2D shapes, not a browser view.
Click zones, then aisles, then individual spaces or camera/sensor pins. The
breadcrumbs return to previous levels. Open Zone enters the last selected zone
or the first configured nonempty zone; Manage Zone opens its inventory. The map
fits the viewport automatically, with ordinary scrolling for long content and
no continuous zoom or drag-to-pan. Hit testing uses the inverse drawing transform. Selected level,
scroll position, filters, device selection and input drafts survive live/language updates.
The MIA fixture supplies its polygon silhouettes and roads; missing geometry
is automatically placed for other airports. A separate paint timer animates
only the visible map. Vehicle motion reads actual simulated phases and the
shared clock; it cannot allocate spaces or alter parking/session state.
地图采用 Java2D 原生绘制，保留 HTML 的建筑轮廓、道路、车位及设备标记；
不同机场的名称、实体数量、容量和关联由同一份 AirportLayout 资料决定。
总览右上角按 HTML 提供“放大分区”、返回总览、分区管理及帮助；不再提供
加减缩放、重置视口、滚轮缩放或拖动平移。点击分区和车道仍可逐级查看。
分区与车位页面为全宽分区卡片及白色清单卡片，按实际车道排列每行最多 12 位，
超过时续行；车道旁显示总数、使用率、剩余及停用数。可按编号/车牌、状态、
实际车位类型及无障碍/充电设施筛选，不匹配车位变淡且不能点击。网格不逐位
创建 Swing 按钮，支持鼠标、方向键与回车；刷新和语言切换保留筛选、选择及滚动。
“返回拓扑地图”回到总览的当前分区；“分区管理”可从地图进入对应清单。

The device ledger lists cameras, sensors, barriers and acquisition/payment
terminals separately. Search by ID/zone/space/gate and filter by kind, zone or
health. Select a row to test, restart, inject a failure or open its related
space/gate control. Whole-network self-test reports failures without repair.
Native JTable avoids creating one Swing button per equipment record. Counters
use the actual registered inventory (300 devices in the default MIA fixture).
All barrier close deadlines use the shared clock; pausing freezes their time.
设备按单台管理，数量不再固定；自检不修复，重启不自动启用车位。

Vehicle/session details come from the business service, including visits not
created by ScenarioSimulator. The subscription field shows its real ID, with
assigned/actual space and sensor timestamps. Manual simulated exits allow
selection of an actual exit-capable gate and a digital payment method; failed
payment retains the visit. Business sessions without a simulator trip remain
visible and inspectable, with advancement owned by the core/device integration.
业务车辆与模拟车辆共用服务资料；非模拟器创建的会话也可查看订阅及完整时间线。

Validation includes both airport fixtures, all seeded abnormal flows, empty
zones, partial presentation geometry, direction constraints, failed payments,
shared-clock barrier closure, transformed map clicks, and a generated 10000-space
fixture. PNGs in out/checks include regional and large-layout pages plus map
levels. Actual native window acceptance is recorded in docs/AGENTS.md separately
from the repeatable offscreen checks.
未交付项保持明确：XML 初始化/数据库运营数据、正式历史统计、正式计费与罚款、
错停整改后的核心业务闭环、跨 JVM 恢复仍须与对应负责人联调。

Native acceptance status / 原生验收状态：
The regional fixture launched as a real JFrame using run.ps1 and its startup
argument. The current computer-control environment returned only the title bar,
a solid-colour window capture and activation failures, including a separate
software-rendering launch. Native clicking could not be verified; the task stays
unchecked in AGENTS.md. Complete the normal visit and device failure/restart/
space-enable operations manually on this machine before marking native acceptance.
本轮原生窗口可启动，但当前控制环境无法取得实际内容或激活窗口；不将此记为点击验收通过。
