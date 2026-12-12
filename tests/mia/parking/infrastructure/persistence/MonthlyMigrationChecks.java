/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.persistence;

import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import mia.parking.core.*;
import mia.parking.core.domain.*;
import mia.parking.infrastructure.recovery.InMemorySnapshotStore;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;

/** Creates fresh isolated databases and verifies repeatable migration, never resets existing data.
 * 中文：仅创建全新隔离库，验证可重复增量升级，绝不重置已有数据库。 */
public final class MonthlyMigrationChecks {
    /** Utility entry. 中文：测试工具不实例化。 */
    private MonthlyMigrationChecks() { }
    /** Explicit credentials and output directory are mandatory. 中文：必须显式指定凭据与输出目录。 */
    public static void main(String[] args)throws Exception {
        if(args.length!=2)throw new IllegalArgumentException("Supply local credentials and output directory");
        Properties original=new Properties();try(var input=Files.newInputStream(Path.of(args[0]))){original.load(input);}
        Path output=Path.of(args[1]);Files.createDirectories(output);
        String url=original.getProperty("jdbc.url");int slash=url.indexOf('/',"jdbc:mysql://".length());
        String base=url.substring(0,slash+1),query=url.contains("?")?url.substring(url.indexOf('?')):"";
        String stamp=java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        for(String airport:List.of("mia","regional")){
            String schema="codex_monthly_"+airport+"_"+stamp+"_test";
            try(Connection c=DriverManager.getConnection(base+"mysql"+query,original.getProperty("jdbc.username"),original.getProperty("jdbc.password",""));Statement s=c.createStatement()){
                s.execute("CREATE DATABASE `"+schema+"` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");s.execute("USE `"+schema+"`");s.execute("SET @mia_seed_demo=0");
                execute(s,Files.readString(Path.of("db.sql")).replace("CREATE DATABASE IF NOT EXISTS mia_parking","CREATE DATABASE IF NOT EXISTS "+schema).replace("USE mia_parking","USE "+schema));
            }
            Properties p=new Properties();p.putAll(original);p.setProperty("jdbc.url",base+schema+query);Path config=output.resolve(airport+"-test.properties");try(var out=Files.newOutputStream(config)){p.store(out,"Isolated monthly acceptance only");}
            var clock=new SimulationClock(Instant.parse("2025-12-10T08:00:00Z"));var repo=new JdbcParkingRepository(config,clock);repo.verifySchema();SiteLayoutImporter.importOnce(repo,Path.of("config/"+airport+".xml"));
            var layout=repo.loadAirportLayout();var gateway=new SimulatedDeviceGateway();gateway.configure(layout,clock);
            var service=new DefaultParkingControlService(repo,new InMemorySnapshotStore(),clock,gateway,repo.loadTariff());
            service.createMembership(new Membership("LEGACY-EMP",UserCategory.AIRPORT_EMPLOYEE,clock.now().minusSeconds(1),null,true));
            var entry=service.handleEntry(new EntryRequest("LEGACY-PAID","CAR",UserCategory.AIRPORT_EMPLOYEE,"LEGACY-EMP",layout.gates().stream().filter(AirportLayout.Gate::entryAllowed).findFirst().orElseThrow().id(),null,layout.terminals().getFirst().id(),null,Duration.ofHours(2),false,false));
            if(!entry.accepted())throw new AssertionError("Legacy fixture entry");service.handleSpaceEvent(gateway.detectArrival(entry.assignedSpaceId(),"LEGACY-PAID"));clock.advance(Duration.ofMinutes(90));service.handleSpaceEvent(gateway.detectDeparture(entry.assignedSpaceId(),"LEGACY-PAID"));
            service.handleExit(new ExitRequest("LEGACY-PAID",layout.gatesFor(entry.assignedSpaceId(),false).getFirst().id(),"AUTO"));
            try(Connection c=DatabaseConnection.open(config);Statement s=c.createStatement()){
                // Only these newly created schemas are downgraded to reproduce the old structure.
                // 中文：仅在本进程新建的隔离库中复原旧表结构，保留已付款历史样例。
                s.execute("DROP TABLE EMPLOYEE_MONTHLY_ITEM");s.execute("DROP TABLE EMPLOYEE_MONTHLY_BILL");s.execute("ALTER TABLE SETTLEMENT DROP COLUMN payment_state");
                s.execute("ALTER TABLE MEMBERSHIP DROP COLUMN enabled");
                boolean rejected=false;
                try{repo.verifySchema();}catch(IllegalStateException expected){rejected=expected.getMessage().contains("db.sql")&&expected.getMessage().contains("SETTLEMENT.PAYMENT_STATE");}
                if(!rejected)throw new AssertionError("Old schema must fail early with a db.sql instruction");
                var before=counts(s);
                String migration=Files.readString(Path.of("db.sql")).replace("CREATE DATABASE IF NOT EXISTS mia_parking","CREATE DATABASE IF NOT EXISTS "+schema).replace("USE mia_parking","USE "+schema);
                execute(s,migration);repo.verifySchema();
                if(!before.equals(counts(s)))throw new AssertionError("Upgrade changed existing business row counts");
                try(var r=s.executeQuery("SELECT payment_state FROM SETTLEMENT")){if(!r.next()||!r.getString(1).equals("PAID"))throw new AssertionError("Legacy successful payments must remain paid");}
                try(var r=s.executeQuery("SELECT COUNT(*) FROM EMPLOYEE_MONTHLY_ITEM")){r.next();if(r.getInt(1)!=0)throw new AssertionError("No retrospective employee debt");}
                if(!repo.loadAirportLayout().spaces().equals(layout.spaces()))throw new AssertionError("Upgrade changed XML layout");
                // A second run must preserve new deferred payments and explicit disabled memberships.
                // 中文：第二次执行须保留新挂账状态及人工停用会员，不按旧成功状态重新回填。
                var deferred=service.handleEntry(new EntryRequest("NEW-DEFERRED","CAR",UserCategory.AIRPORT_EMPLOYEE,"LEGACY-EMP",layout.gates().stream().filter(AirportLayout.Gate::entryAllowed).findFirst().orElseThrow().id(),null,layout.terminals().getFirst().id(),null,Duration.ofHours(2),false,false));
                if(!deferred.accepted())throw new AssertionError("Post-upgrade employee entry");
                service.handleSpaceEvent(gateway.detectArrival(deferred.assignedSpaceId(),"NEW-DEFERRED"));clock.advance(Duration.ofMinutes(90));
                service.handleSpaceEvent(gateway.detectDeparture(deferred.assignedSpaceId(),"NEW-DEFERRED"));
                service.handleExit(new ExitRequest("NEW-DEFERRED",layout.gatesFor(deferred.assignedSpaceId(),false).getFirst().id(),"AUTO"));
                s.execute("UPDATE MEMBERSHIP SET enabled=FALSE WHERE membership_id='LEGACY-EMP'");
                before=counts(s);s.execute("SET @mia_seed_demo=1");execute(s,migration);repo.verifySchema();
                if(!before.equals(counts(s)))throw new AssertionError("Repeat db.sql changed business records or added demo layout");
                try(var r=s.executeQuery("SELECT payment_state FROM SETTLEMENT WHERE session_id='"+deferred.sessionId()+"'")){if(!r.next()||!r.getString(1).equals("DEFERRED"))throw new AssertionError("Deferred payment overwritten");}
                if(repo.loadMemberships().stream().filter(m->m.id().equals("LEGACY-EMP")).findFirst().orElseThrow().enabled())throw new AssertionError("Membership enablement overwritten");
                if(repo.loadEmployeeBills().size()!=1||repo.loadEmployeeBills().getFirst().items().size()!=1)throw new AssertionError("New receivable changed by repeat upgrade");
                s.execute("ALTER TABLE SETTLEMENT DROP COLUMN payment_state");rejected=false;
                try{repo.verifySchema();}catch(IllegalStateException expected){rejected=expected.getMessage().contains("SETTLEMENT.PAYMENT_STATE");}
                if(!rejected)throw new AssertionError("Payment-only schema mismatch must also block startup");
                // Restore the isolated fixture after verifying partial upgrades. 中文：部分升级检查后恢复独立测试现场。
                execute(s,migration);
                try(var restore=c.prepareStatement("UPDATE SETTLEMENT SET payment_state='DEFERRED' WHERE session_id=?")){
                    restore.setString(1,deferred.sessionId());restore.executeUpdate();
                }
            }
            System.out.println("PASS: "+schema+"; complete db.sql upgrades old schema; repeat preserves visits, layout, deferred bills and disabled members; early schema errors");
        }
    }
    /** Executes the project's semicolon-separated DDL with line comments removed.
     * 中文：去掉行注释后执行项目的分号分隔 SQL。 */
    private static void execute(Statement statement,String sql)throws Exception{
        sql=sql.replace("\uFEFF","").replaceAll("(?m)^--[^\\r\\n]*","");
        for(String command:sql.split(";"))if(!command.isBlank())statement.execute(command);
    }
    /** Counts existing business entities before and after the full script. 中文：比较完整脚本前后的业务记录数量。 */
    private static Map<String,Long> counts(Statement statement)throws Exception{
        Map<String,Long> counts=new LinkedHashMap<>();
        for(String table:List.of("PARKING_SPACE","MEMBERSHIP","PARKING_SESSION","SPACE_STAY","SETTLEMENT","INCIDENT","SITE_CONFIGURATION"))
            try(var rows=statement.executeQuery("SELECT COUNT(*) FROM "+table)){rows.next();counts.put(table,rows.getLong(1));}
        return counts;
    }
}
