# Team 7: Hao Yang, Zexuan Li, Haolin Chen.
MIA PARKING MANAGEMENT — INSTALLATION AND OPERATION
Chinese version: README_zh.txt. Feature guide: Project Introduction.md.

1. Requirements and extraction
Java 21 or newer and a graphical desktop are required. Check java -version.
Only rebuilding sources needs the full JDK (javac and jar). MySQL Server 8.0+
is needed only for SQL mode. No Maven or Gradle is required.

Extract files.zip once. Its top-level files/ folder is the submission and
application folder, containing project.jar, db.sql, sources.zip, the report,
the four guides and config/. Required runtime paths are:
  project.jar
  config/mia.xml
  config/regional.xml
  config/database.properties
  config/lib/mysql-connector-j-9.7.0.jar
No second resource ZIP needs extracting. Do not run from inside the ZIP or
move project.jar into config/. The external JDBC driver is referenced by
the JAR manifest; keep config/lib/ in place. Open a terminal in files/, next
to project.jar, for the commands below. A runtime/ sibling is created on use.

2. Memory mode — no database setup
Start MIA:
  java -jar project.jar
Start the second airport:
  java -jar project.jar --demo-airport=regional
For separate demonstrations, choose separate checkpoint directories:
  java -jar project.jar --demo-airport=mia --data-dir=runtime-memory-mia
  java -jar project.jar --demo-airport=regional --data-dir=runtime-memory-regional
Memory mode uses code-defined sample layouts and flights. The matching XML
supplies tariffs and initial memberships, so both XML files must be kept.
Existing checkpoints restore the layout and active operations. Membership
edits and completed-visit history are run-only; active visits and employee
monthly bills have checkpoint recovery. Memory mode is not a SQL export.
Both modes start in English. Use the upper-right dropdown to switch to 中文.

3. SQL mode — first MIA deployment
3.1 Start MySQL Server. Open a terminal here and log in with an administrator:
  mysql -u root -p
Inside that SAME MySQL client session, execute:
  SET @mia_seed_demo = 0;
  SOURCE db.sql;
  EXIT;
The variable prevents legacy demo rows from being seeded into the empty site.
Do not run SOURCE in a different session or omit the SET. db.sql creates or
upgrades the mia_parking schema; it does not create application login accounts.

3.2 Decide which local MySQL account the application will use. You may use an
existing authorized account. Alternatively, in the administrator's MySQL
session create a dedicated local account (replace YOUR_CHOSEN_PASSWORD first):
  CREATE USER 'mia_app'@'localhost' IDENTIFIED BY 'YOUR_CHOSEN_PASSWORD';
  GRANT SELECT, INSERT, UPDATE, DELETE ON mia_parking.* TO 'mia_app'@'localhost';
If mia_app already exists, use its actual password or choose another account;
CREATE USER does not reset it. The administrator runs the schema script; the
runtime account needs access to all application tables but not schema DDL.

3.3 Edit config/database.properties in a text editor:
  jdbc.url=jdbc:mysql://localhost:3306/mia_parking?serverTimezone=UTC
  jdbc.username=mia_app
  jdbc.password=YOUR_CHOSEN_PASSWORD
Use your actual host, port, account and password. These are Java properties,
not quoted strings: do not add quotation marks around the password. Escape
literal backslashes as \\ according to Java .properties syntax. Use an ASCII
password or Java Unicode escapes for non-ASCII characters. Keep this local
file private. The supplied file contains placeholders, not working credentials.

3.4 Start the application:
  java -jar project.jar --mysql --site=config/mia.xml --data-dir=runtime-mysql-mia
The first successful start imports the XML transactionally. Later starts load
the airport, tariffs, memberships and business history from the database.
Use the same database and data directory on subsequent starts. Stop the
application before changing connection settings; SQL connection failure
reports an error and exits. There is no automatic memory fallback and no
in-window database configuration or mode switch. To use memory mode, restart
without --mysql and use a separate memory data directory.

4. Which XML should I use? How do I deploy Regional Airport?
Memory MIA: --demo-airport=mia (default), uses mia.xml tariffs/memberships.
Memory Regional: --demo-airport=regional, uses regional.xml tariffs/memberships.
SQL MIA first deployment: --mysql --site=config/mia.xml (the default XML).
SQL Regional first deployment: --mysql --site=config/regional.xml.
--demo-airport does not select the SQL airport. --site does not select a
memory layout and does not overwrite a previously imported SQL airport.

For a separate Regional installation, make a COPY of db.sql named
db-regional.sql. Change its CREATE DATABASE IF NOT EXISTS mia_parking and
USE mia_parking statements to regional_parking. In one administrator session:
  SET @mia_seed_demo = 0;
  SOURCE db-regional.sql;
  GRANT SELECT, INSERT, UPDATE, DELETE ON regional_parking.* TO 'mia_app'@'localhost';
Copy config/database.properties to config/database-regional.properties;
set its URL to jdbc:mysql://localhost:3306/regional_parking?serverTimezone=UTC
and fill your actual credentials. Then run:
  java -jar project.jar --mysql-config=config/database-regional.properties --site=config/regional.xml --data-dir=runtime-mysql-regional
--mysql-config=PATH enables SQL directly; adding --mysql is unnecessary.
For MIA and Regional, use different databases and checkpoint directories.
Changing --site alone on a deployed database leaves its existing airport
unchanged. To redeploy, use a new empty database; do not delete business data.

5. Why do some example READMEs include a database username and password?
Those are shared local demonstration credentials when their db.sql explicitly
creates that account. They are not mandatory MySQL credentials. This project's
db.sql creates no login account. You choose an authorized local account and
configure it in database.properties; no personal password is distributed.
The password is the database login password, not a parking membership ID.

6. Normal use and checkpoint recovery
See Project Introduction.md for a guided visit and all ten navigation pages.
Start or pause simulated traffic from Dashboard/Simulation; Vehicle Flow lets
you register a car and manually confirm parking, departure and exit. Fees &
Settlement provides quotes and settlement. Payment and devices are simulated.
Close the window normally to save a final checkpoint.

Default checkpoint directory: runtime/ next to the JAR. A --data-dir
overrides it. Business files are MIA-01.snapshot / REG-02.snapshot in memory,
and mysql-MIA-01.snapshot / mysql-REG-02.snapshot in SQL. Independent device
files have the same names prefixed with devices-. Maintenance saves business
checkpoints every five real seconds; device evidence is saved synchronously
for relevant physical changes. Backup & Recovery shows save/recovery status.
Restart with the same airport/database and data directory to recover; the
simulation starts paused. SQL committed business records remain authoritative.
Snapshots are machine-generated runtime data, not configuration, and none
are shipped. A damaged checkpoint is reported rather than treated as empty.
For a fresh MEMORY demo use a new --data-dir. To reset an old memory demo,
stop first, back up and move both its business and device snapshots together.
A new SQL data directory does NOT clear SQL history. Do not discard device
evidence for an active SQL installation; preserve it with its database.
Do not run multiple instances against the same database/data directory.

7. Paths and troubleshooting
Default resources are found beside the JAR, independent of the terminal's
current directory. Explicit relative --site, --mysql-config and --data-dir
paths are resolved against the terminal's CURRENT working directory. Quote
the whole argument when a path contains spaces, e.g. "--data-dir=D:/Demo Data/mia".
- UnsupportedClassVersionError: install Java 21+ and check java -version.
- Missing XML/driver: check config/ is directly beside project.jar after extraction.
- Missing configuration/access denied/communications error: check the file,
  MySQL service, URL, permissions and actual password. Retry SQL explicitly.
- Missing tables/columns: stop, back up, then run the current db.sql with
  SET @mia_seed_demo = 0 in the same administrator session. Ensure CREATE
  DATABASE and USE match the database in your URL. Restart afterwards.
- XML deployment needs an empty site / previous TSV importer: use a fresh
  schema initialized with demo seeding disabled. Do not drop an existing site.
- Unexpected airport: an already deployed SQL site or saved memory layout is
  being restored; use the separate database/data-directory steps above.
- Device self-test does not repair hardware. Restart the simulated faulty
  device, verify occupancy, then explicitly re-enable the affected space.

8. Submission and source files
README.txt / README_zh.txt: English and Chinese installation instructions.
Project Introduction.md / Project Introduction_zh.md: feature/architecture guide.
project.jar: executable; main class mia.parking.app.ParkingApplication.
sources.zip: Java source files under src/, preserving all package directories.
config/: two XML files, placeholder database.properties and the JDBC driver.
runtime/: automatically generated business/device snapshots; not shipped.
files.zip: the complete top-level files/ submission folder, with no nested
  resource ZIP, scripts, tests, migration scripts, old snapshots or real passwords.
The old migrations/ script only added MEMBERSHIP.enabled. db.sql already
includes this upgrade, so no separate migration file is required.
db.sql: unified MySQL schema creation/upgrade and optional legacy demo seed.
project-report.docx: unchanged team-supplied document, NOT a completed PDF.
The assignment requests project-report.pdf and a Youku demonstration URL in
the report. The team must complete/export that PDF before final submission.
The outer ZIP is a convenient transport bundle. Upload the named required
items separately if required by the course upload interface.

To rebuild, extract sources.zip in this same application folder, keeping
src/ and config/ as siblings. With JDK 21+ in Windows PowerShell, run:
  New-Item -ItemType Directory -Path out/classes -Force | Out-Null
  $javaSources = @(Get-ChildItem src -Recurse -Filter *.java | ForEach-Object FullName)
  javac --release 21 -encoding UTF-8 -d out/classes $javaSources
  java -cp "out/classes;config/lib/mysql-connector-j-9.7.0.jar" mia.parking.app.ParkingApplication
Append --demo-airport=regional or the SQL options above to the final command
when needed. Source compilation is not needed to run the supplied project.jar.
In IntelliJ, open this folder, mark src as Sources, choose JDK 21+, add
config/lib/mysql-connector-j-9.7.0.jar as a library, and run
mia.parking.app.ParkingApplication. The application finds the source root
containing src/ and config/, and uses its runtime/ directory by default.
