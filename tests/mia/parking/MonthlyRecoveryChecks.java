/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking;

import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.math.BigDecimal;
import mia.parking.app.ParkingRuntime;
import mia.parking.core.*;
import mia.parking.core.domain.*;
import mia.parking.core.port.*;
import mia.parking.infrastructure.persistence.*;
import mia.parking.infrastructure.recovery.*;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.*;

/** Employee receivables, durable physical evidence and unified self-test acceptance.
 * 中文：员工应收、独立物理证据及统一自检验收。 */
public final class MonthlyRecoveryChecks {
    private static int checks;
    /** Utility entry. 中文：测试入口不实例化。 */
    private MonthlyRecoveryChecks() { }
    /** Limits assertions to this run's member. 中文：仅核验本次运行独有会员的数据。 */
    private static List<EmployeeMonthlyBill> bills(DefaultParkingControlService service,String member){return service.getEmployeeMonthlyBills().stream().filter(b->b.membershipId().equals(member)).toList();}
    /** Runs both XML layouts, optionally against an explicit isolated database.
     * 中文：覆盖两套 XML，可显式指定独立测试库。 */
    public static void main(String[] args) throws Exception {
        if(args.length==4&&args[0].equals("physical-worker")){physicalWorker(Path.of(args[1]),Path.of(args[2]),args[3]);return;}
        if(args.length==1){Path config=Path.of(args[0]);validateTest(config);run(null,config);sqlCrash(config);}
        else for(String name:List.of("mia","regional"))run(Path.of("config/"+name+".xml"),null);
        System.out.println("PASS: "+checks+" employee monthly, physical recovery and self-test assertions");
    }
    /** Refuses business schemas. 中文：拒绝在业务库写入测试数据。 */
    private static void validateTest(Path config)throws Exception{
        Properties p=new Properties();try(var in=Files.newInputStream(config)){p.load(in);}
        if(!p.getProperty("jdbc.url","").matches("jdbc:mysql://[^/]+/[A-Za-z0-9_]+_test(?:\\?.*)?"))throw new IllegalArgumentException("Explicit _test schema required");
    }
    /** Exercises real service methods with either repository. 中文：使用同一业务接口验收两种仓库。 */
    private static void run(Path xml,Path config)throws Exception{
        Path dir=Files.createTempDirectory(Path.of("out/checks"),"monthly-").toAbsolutePath();
        var clock=new SimulationClock(Instant.parse("2026-01-30T22:00:00Z"));
        ParkingRepository repo;AirportLayout layout;
        if(config==null){layout=AirportXmlFixture.read(xml);repo=new InMemoryParkingRepository(layout,clock);}
        else{repo=new JdbcParkingRepository(config,clock);layout=repo.loadAirportLayout();}
        var hardware=new EvidenceGateway();hardware.configure(layout,clock);
        Path evidence=dir.resolve("physical.snapshot");hardware.attachStateStore(new DeviceStateStore(evidence));
        var snapshots=new FileSnapshotStore(dir.resolve("business.snapshot"));
        if(config==null)hardware.beforeMonthly=(id,amount)->{
            var saved=snapshots.load().orElseThrow().employeeBills().stream().filter(b->b.id().equals(id)).findFirst().orElseThrow();
            if(saved.total().compareTo(amount)!=0)throw new AssertionError("Exact memory receivable must be checkpointed before debit");
        };
        var policy=config==null?SiteLayoutImporter.offlineTariff(xml,(InMemoryParkingRepository)repo):((JdbcParkingRepository)repo).loadTariff();
        var service=new DefaultParkingControlService(repo,snapshots,clock,hardware,policy);
        String member="EMP-"+UUID.randomUUID().toString().substring(0,8);
        service.createMembership(new Membership(member,UserCategory.AIRPORT_EMPLOYEE,clock.now().minusSeconds(1),null,true));
        var first=park(service,hardware,member,"EMP-FIRST");
        clock.advance(Duration.ofMinutes(90));var firstQuote=service.getBillingQuote(first.id());
        var employee=first.entry();
        var ordinaryEntry=new EntryRequest(employee.plate(),employee.vehicleType(),UserCategory.OCCASIONAL,null,employee.entryGateId(),null,employee.terminalId(),null,Duration.ofHours(3),false,false);
        var ordinary=new ParkingSession(first.id(),ordinaryEntry,first.assignedSpaceId(),first.actualSpaceId(),first.enteredAt(),first.parkedAt(),null,null,null);
        require(firstQuote.parkingFee().compareTo(policy.quote(ordinary,List.of(),clock.now()).parkingFee().multiply(new BigDecimal("0.50")))==0,"under 24h discount");
        var exit=leave(service,hardware,layout,first);
        require(exit.gateAllowed()&&!exit.paid(),"employee released but not paid");
        require(!service.handleExit(new ExitRequest(first.entry().plate(),layout.gatesFor(first.actualSpaceId(),false).getFirst().id(),"AUTO")).gateAllowed(),"duplicate exit rejected");
        require(bills(service,member).size()==1,"one January bill");
        service.processEmployeeMonthlyBills();require(bills(service,member).getFirst().status()==EmployeeMonthlyBill.Status.OPEN,"current month not collected");
        var second=park(service,hardware,member,"EMP-SECOND");clock.advance(Duration.ofMinutes(90));leave(service,hardware,layout,second);
        var january=bills(service,member).getFirst();
        require(january.items().size()==2&&january.total().compareTo(exit.total().multiply(BigDecimal.valueOf(2)))==0,"multiple visits grouped once");
        var cross=park(service,hardware,member,"EMP-CROSS");clock.advance(Duration.ofDays(2));
        service.reportPatrolFinding(new PatrolReport(cross.actualSpaceId(),cross.entry().plate(),Incident.Type.ACCESSIBLE_SPACE_VIOLATION,"employee fine",clock.now()));
        service.updateMembership(new Membership(member,UserCategory.AIRLINE_STAFF,Instant.parse("2026-01-01T00:00:00Z"),null,false));
        service.handleSpaceEvent(hardware.detectDeparture(cross.actualSpaceId(),cross.entry().plate()));
        var crossQuote=service.getBillingQuote(cross.id());var crossExit=service.handleExit(new ExitRequest(cross.entry().plate(),layout.gatesFor(cross.actualSpaceId(),false).getFirst().id(),"AUTO"));
        require(crossExit.gateAllowed()&&!crossExit.paid()&&crossExit.total().compareTo(crossQuote.total())==0,"admitted employee rights survive member edit: "+crossExit+" versus "+crossQuote);
        var february=bills(service,member).stream().filter(b->b.month().equals(LocalDate.of(2026,2,1))).findFirst().orElseThrow();
        require(february.items().size()==1&&february.fine().signum()>0,"whole cross-month visit and fine assigned to exit month");
        hardware.setMonthlyDebitApproved(false);service.processEmployeeMonthlyBills();
        var failed=bills(service,member).stream().filter(b->b.month().equals(january.month())).findFirst().orElseThrow();
        require(failed.status()==EmployeeMonthlyBill.Status.FAILED&&failed.failure()!=null,"failed debit retained");
        var attempted=failed.attemptedAt();clock.advance(Duration.ofSeconds(1));service.processEmployeeMonthlyBills();
        require(bills(service,member).stream().filter(b->b.month().equals(january.month())).findFirst().orElseThrow().attemptedAt().equals(attempted),"failed bills require explicit retry");
        require(service.retryEmployeeMonthlyBill(member,january.month()).status()==EmployeeMonthlyBill.Status.FAILED,"failed explicit retry retained");
        hardware.setMonthlyDebitApproved(true);
        boolean rolledBack=false;
        try{repo.collectEmployeeBill(member,january.month(),clock.now(),bill->{hardware.captureMonthlyDebit(bill.id(),member,bill.total());throw new IllegalStateException("forced interruption after durable bank receipt");});}
        catch(IllegalStateException expected){rolledBack=true;}
        require(rolledBack&&bills(service,member).stream().filter(b->b.month().equals(january.month())).findFirst().orElseThrow().status()==EmployeeMonthlyBill.Status.FAILED,"bank approval before failed commit leaves receivable unpaid");
        var recoveredBank=new SimulatedDeviceGateway();recoveredBank.configure(layout,clock);recoveredBank.attachStateStore(new DeviceStateStore(evidence));recoveredBank.setMonthlyDebitApproved(false);
        var paid=repo.collectEmployeeBill(member,january.month(),clock.now(),bill->recoveredBank.captureMonthlyDebit(bill.id(),member,bill.total()));
        require(paid.status()==EmployeeMonthlyBill.Status.PAID&&paid.paidAt()!=null,"retry records successful debit");
        require(service.retryEmployeeMonthlyBill(member,january.month()).paidAt().equals(paid.paidAt()),"repeat paid request does not debit again");
        boolean refused=false;try{service.retryEmployeeMonthlyBill(member,february.month());}catch(IllegalArgumentException expected){refused=true;}require(refused,"current month retry refused");
        require(service.getSettlements(Instant.parse("2026-01-01T00:00:00Z"),clock.now().plusSeconds(1)).stream().filter(r->r.result().sessionId().equals(first.id())).allMatch(r->r.result().paid()),"settlement payment state follows collection");
        service.saveSnapshot();require(snapshots.load().orElseThrow().employeeBills().stream().filter(b->b.membershipId().equals(member)).count()==2,"checkpoint contains ledger and items");
        if(config==null){var recovered=new InMemoryParkingRepository(layout,clock);var restarted=new DefaultParkingControlService(recovered,snapshots,clock,hardware,policy);restarted.restoreSnapshot();require(bills(restarted,member).equals(bills(service,member)),"memory bill checkpoint restored");}
        else require(new JdbcParkingRepository(config,clock).loadEmployeeBills().stream().filter(b->b.membershipId().equals(member)).count()==2,"SQL ledger survives repository restart");
        var bankRestart=new SimulatedDeviceGateway();bankRestart.configure(layout,clock);bankRestart.attachStateStore(new DeviceStateStore(evidence));bankRestart.setMonthlyDebitApproved(false);
        require(bankRestart.captureMonthlyDebit(paid.id(),member,paid.total()),"durable bank receipt survives failure setting and restart");
        clock.advance(Duration.ofDays(90));service.processEmployeeMonthlyBills();
        require(bills(service,member).stream().allMatch(b->b.status()==EmployeeMonthlyBill.Status.PAID),"offline historical months collected together");
        selfTests(service,hardware,layout,member,clock);
        var conflict=park(service,hardware,member,"CONFLICT-OCCUPANT");var parkedAt=conflict.parkedAt();
        service.reconcileDeviceState();require(service.getSpaceDetails(conflict.actualSpaceId()).orElseThrow().enabled(),"consistent recovery keeps availability");
        hardware.reportSpaceStatus(new DeviceSpaceStatus(conflict.actualSpaceId(),true,true,"OTHER-PLATE"));service.reconcileDeviceState();
        require(!service.getSpaceDetails(conflict.actualSpaceId()).orElseThrow().enabled()&&service.getActiveSessions().getFirst().parkedAt().equals(parkedAt),"plate conflict preserves original visit and parking time");
        hardware.reportSpaceStatus(new DeviceSpaceStatus(conflict.actualSpaceId(),false,true,conflict.entry().plate()));service.setSpaceEnabled(conflict.actualSpaceId(),true);
        hardware.missing=conflict.actualSpaceId();service.reconcileDeviceState();require(!service.getSpaceDetails(conflict.actualSpaceId()).orElseThrow().enabled(),"missing physical report quarantines occupied space");
        hardware.missing=null;service.setSpaceEnabled(conflict.actualSpaceId(),true);
        var physicalDeparture=hardware.detectDeparture(conflict.actualSpaceId(),conflict.entry().plate());service.reconcileDeviceState();
        require(!service.getSpaceDetails(conflict.actualSpaceId()).orElseThrow().enabled()&&service.getActiveSessions().getFirst().leftSpaceAt()==null,"uncommitted physical departure does not invent business time");
        service.handleSpaceEvent(physicalDeparture);service.handleExit(new ExitRequest(conflict.entry().plate(),layout.gatesFor(conflict.actualSpaceId(),false).getFirst().id(),"AUTO"));
        service.setSpaceEnabled(conflict.actualSpaceId(),true);
        Path broken=dir.resolve("broken.snapshot");Files.writeString(broken,"broken");refused=false;try{new DeviceStateStore(broken).load();}catch(IllegalStateException expected){refused=true;}require(refused,"corrupt device file is never treated as empty");
        var unknown=service.getSpaces(null).stream().filter(s->s.enabled()&&s.status()==ParkingSpaceStatus.FREE).findFirst().orElseThrow();
        hardware.detectArrival(unknown.id(),"UNKNOWN-PHYSICAL");service.reconcileDeviceState();
        require(!service.getSpaceDetails(unknown.id()).orElseThrow().enabled()&&service.getActiveSessions().isEmpty(),"unknown occupancy quarantined without invented session");
        long count=service.getDashboardSnapshot().recentIncidents().size();service.reconcileDeviceState();require(service.getDashboardSnapshot().recentIncidents().size()==count,"repeat reconciliation does not duplicate fault");
        service.handleSpaceEvent(hardware.detectDeparture(unknown.id(),"UNKNOWN-PHYSICAL"));service.setSpaceEnabled(unknown.id(),true);
        startupCatchup(layout,config);
    }
    /** Verifies a stopped application crosses months and never re-debits on restart.
     * 中文：验证停机跨月启动补扣及再次启动不重复扣款。 */
    private static void startupCatchup(AirportLayout layout,Path config)throws Exception{
        Path dir=Files.createTempDirectory(Path.of("out/checks"),"monthly-startup-").toAbsolutePath();
        var clock=new SimulationClock(Instant.parse("2026-03-01T00:00:00Z"));
        JdbcParkingRepository database=config==null?null:new JdbcParkingRepository(config,clock);
        String member="BOOT-"+UUID.randomUUID().toString().substring(0,8);LocalDate month;
        try(var runtime=new ParkingRuntime(layout,dir,false,clock,database)){
            runtime.service().createMembership(new Membership(member,UserCategory.AIRPORT_EMPLOYEE,clock.now().minusSeconds(1),null,true));
            var visit=park(runtime.service(),runtime.devices(),member,"BOOT-CAR");clock.advance(Duration.ofMinutes(90));leave(runtime.service(),runtime.devices(),layout,visit);
            month=bills(runtime.service(),member).getFirst().month();require(bills(runtime.service(),member).getFirst().status()==EmployeeMonthlyBill.Status.OPEN,"current month stays open before shutdown");
        }
        Instant later=clock.now().atZone(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1).plusMonths(2).atStartOfDay(ZoneOffset.UTC).toInstant();
        var nextClock=new SimulationClock(later);Instant paidAt;
        try(var runtime=new ParkingRuntime(layout,dir,true,nextClock,config==null?null:new JdbcParkingRepository(config,nextClock))){
            var bill=bills(runtime.service(),member).getFirst();require(bill.status()==EmployeeMonthlyBill.Status.PAID&&bill.month().equals(month),"startup collects overdue month after downtime");paidAt=bill.paidAt();
        }
        var againClock=new SimulationClock(later.plus(Duration.ofDays(40)));
        try(var runtime=new ParkingRuntime(layout,dir,true,againClock,config==null?null:new JdbcParkingRepository(config,againClock))){require(bills(runtime.service(),member).getFirst().paidAt().equals(paidAt),"second restart retains paid receipt without re-debit");}
    }
    /** Models a genuinely absent hardware response. 中文：模拟现场缺失的设备报告。 */
    private static final class EvidenceGateway extends SimulatedDeviceGateway {
        String missing;
        java.util.function.BiConsumer<String,BigDecimal> beforeMonthly=(id,amount)->{};
        /** Checks the pre-debit checkpoint at the actual hardware boundary. 中文：在真实设备调用边界检查扣款前快照。 */
        @Override public synchronized boolean captureMonthlyDebit(String id,String member,BigDecimal amount){beforeMonthly.accept(id,amount);return super.captureMonthlyDebit(id,member,amount);}
        /** Omits just the unavailable report. 中文：仅省略缺失车位的报告。 */
        @Override public synchronized List<DeviceSpaceStatus> querySpaceStatus(){return super.querySpaceStatus().stream().filter(s->!s.spaceId().equals(missing)).toList();}
    }
    /** Checks continuous and recurrent failures, occupied spaces and gate equipment.
     * 中文：验证持续/再次故障、占用车位及闸口设备。 */
    private static void selfTests(DefaultParkingControlService service,SimulatedDeviceGateway hardware,AirportLayout layout,String member,SimulationClock clock){
        service.updateMembership(new Membership(member,UserCategory.AIRPORT_EMPLOYEE,Instant.parse("2026-01-01T00:00:00Z"),null,true));
        var visit=park(service,hardware,member,"SELF-TEST-OCCUPIED");String id="SNR-"+visit.actualSpaceId();
        hardware.failDevice(visit.actualSpaceId(),id,visit.entry().plate());
        require(!service.selfTestDevice(id),"single device test fails");long alerts=service.getDashboardSnapshot().recentIncidents().size();
        service.selfTestDevice(id);require(service.getDashboardSnapshot().recentIncidents().size()==alerts,"persistent fault not duplicated");
        require(service.getActiveSessions().size()==1&&hardware.querySpaceStatus().stream().anyMatch(s->s.spaceId().equals(visit.actualSpaceId())&&s.occupied()),"self-test keeps real occupant and session");
        hardware.restartDevice(id);require(service.selfTestDevice(id)&&!service.getSpaceDetails(visit.actualSpaceId()).orElseThrow().enabled(),"restart/pass still requires manual enable");
        hardware.failDevice(visit.actualSpaceId(),id,visit.entry().plate());service.selfTestDevice(id);
        require(service.getDashboardSnapshot().recentIncidents().size()==alerts+1,"recurrent fault alerts again");
        hardware.restartDevice(id);service.selfTestDevice(id);service.setSpaceEnabled(visit.actualSpaceId(),true);leave(service,hardware,layout,visit);
        String gate=layout.gates().stream().filter(AirportLayout.Gate::entryAllowed).findFirst().orElseThrow().id();String terminal="TERM-ENTRY-"+gate;
        hardware.failDevice(null,terminal,null);for(var device:hardware.queryDevices())service.selfTestDevice(device.id());
        require(service.getDashboardSnapshot().recentIncidents().stream().anyMatch(i->i.message().contains(terminal)),"full test reports terminal identifier");
        var request=request(layout,member,"BLOCKED-DEVICE");require(hardware.captureEntry(request)==null&&!service.handleEntry(request).accepted(),"offline terminal blocks entrance");
        hardware.restartDevice(terminal);service.selfTestDevice(terminal);
    }
    /** Makes valid configured employee entry. 中文：创建符合机场配置的员工入场请求。 */
    private static EntryRequest request(AirportLayout layout,String member,String plate){return new EntryRequest(plate,"CAR",UserCategory.AIRPORT_EMPLOYEE,member,layout.gates().stream().filter(AirportLayout.Gate::entryAllowed).findFirst().orElseThrow().id(),null,layout.terminals().getFirst().id(),null,Duration.ofHours(3),false,false);}
    /** Parks via physical events. 中文：通过物理事件确认入位。 */
    private static ParkingSession park(DefaultParkingControlService service,SimulatedDeviceGateway hardware,String member,String plate){var entry=service.handleEntry(request(service.getAirportLayout(),member,plate));require(entry.accepted(),"employee entry "+plate);service.handleSpaceEvent(hardware.detectArrival(entry.assignedSpaceId(),plate));return service.getActiveSessions().stream().filter(s->s.id().equals(entry.sessionId())).findFirst().orElseThrow();}
    /** Leaves the space and configured exit. 中文：先确认离位再通过合法出口。 */
    private static SettlementResult leave(DefaultParkingControlService service,SimulatedDeviceGateway hardware,AirportLayout layout,ParkingSession visit){service.handleSpaceEvent(hardware.detectDeparture(visit.actualSpaceId(),visit.entry().plate()));return service.handleExit(new ExitRequest(visit.entry().plate(),layout.gatesFor(visit.actualSpaceId(),false).getFirst().id(),"AUTO"));}
    /** Kills an actual process between physical persistence and SQL event submission.
     * 中文：在物理保存与 SQL 业务提交之间强制终止真实进程。 */
    private static void sqlCrash(Path config)throws Exception{
        Path dir=Files.createTempDirectory(Path.of("out/checks"),"sql-physical-").toAbsolutePath();
        String javaCommand=Path.of(System.getProperty("java.home"),"bin/java.exe").toString();
        Process child=new ProcessBuilder(javaCommand,"-Dstdout.encoding=UTF-8","-Dstderr.encoding=UTF-8","-cp",System.getProperty("java.class.path"),MonthlyRecoveryChecks.class.getName(),"physical-worker",config.toAbsolutePath().toString(),dir.toString(),"arrival").redirectErrorStream(true).redirectOutput(dir.resolve("worker.log").toFile()).start();
        try{long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(20);while(!Files.exists(dir.resolve("ready"))&&child.isAlive()&&System.nanoTime()<deadline)Thread.sleep(50);
            require(Files.exists(dir.resolve("ready")),"physical writer ready: "+Files.readString(dir.resolve("worker.log")));child.destroyForcibly();require(child.waitFor(5,java.util.concurrent.TimeUnit.SECONDS),"physical writer killed");
        }finally{if(child.isAlive())child.destroyForcibly();}
        var clock=new SimulationClock(Instant.parse("2026-12-11T08:00:00Z"));var repo=new JdbcParkingRepository(config,clock);
        try(var runtime=new ParkingRuntime(repo.loadAirportLayout(),dir,true,clock,repo)){
            String space=Files.readString(dir.resolve("ready"));require(!runtime.service().getSpaceDetails(space).orElseThrow().enabled(),"SQL restart quarantines uncommitted physical arrival");
            require(runtime.service().getActiveSessions().stream().noneMatch(s->"CRASH-PHYSICAL".equals(s.entry().plate())),"SQL recovery does not invent parking time");
            int before=runtime.service().getDashboardSnapshot().recentIncidents().size();runtime.service().restoreSnapshot();require(runtime.service().getDashboardSnapshot().recentIncidents().size()==before,"SQL recovery ignores stale business snapshot replay");
            runtime.service().handleSpaceEvent(runtime.devices().detectDeparture(space,"CRASH-PHYSICAL"));runtime.service().setSpaceEnabled(space,true);
        }
    }
    /** Writes only a physical change then waits for forcible termination.
     * 中文：仅写入物理变化后等待父进程强制终止。 */
    private static void physicalWorker(Path config,Path dir,String mode)throws Exception{
        var clock=new SimulationClock(Instant.parse("2026-12-11T08:00:00Z"));var repo=new JdbcParkingRepository(config,clock);
        var runtime=new ParkingRuntime(repo.loadAirportLayout(),dir,false,clock,repo);String space=runtime.service().getSpaces(null).stream().filter(s->s.enabled()&&s.status()==ParkingSpaceStatus.FREE).findFirst().orElseThrow().id();
        runtime.devices().detectArrival(space,"CRASH-PHYSICAL");Files.writeString(dir.resolve("ready"),space);
        new java.util.concurrent.CountDownLatch(1).await();
    }
    /** Counts meaningful behavioral assertions. 中文：统计业务行为断言。 */
    private static void require(boolean condition,String message){checks++;if(!condition)throw new AssertionError(message);}
}
