/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import mia.parking.core.DemoParkingControlService;
import mia.parking.core.domain.*;
import mia.parking.core.port.DeviceSnapshot;
import mia.parking.infrastructure.persistence.InMemoryParkingRepository;
import mia.parking.infrastructure.recovery.InMemorySnapshotStore;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;
import mia.parking.simulation.scenario.*;

/** Multi-airport contract, direction, timing and device integration checks.
 * 中文：不同机场的契约、方向、时间及设备集成检查。
 */
final class AirportChecks {
    private static int assertions;
    /** Prevents utility construction. 中文：禁止创建检查工具实例。 */
    private AirportChecks() { }
    /** Runs all additional airport checks. 中文：执行新增机场检查。 */
    static int run(){
        for(AirportLayout layout:List.of(DemoAirports.mia(),DemoAirports.regional())){
            manualVisit(layout);for(SimulationSettings.Anomaly anomaly:SimulationSettings.Anomaly.values())scenario(layout,anomaly);
        }
        referencesAndEmptyZones();return assertions;
    }
    /** Owns one independent airport and frozen clock. 中文：管理独立机场及冻结时钟。 */
    private static final class Context implements AutoCloseable {
        final SimulationClock clock=new SimulationClock(Instant.parse("2026-12-05T00:00:00Z"));
        final SimulatedDeviceGateway devices=new SimulatedDeviceGateway();
        final InMemoryParkingRepository repository;
        final DemoParkingControlService service;
        final ScenarioSimulator simulator;
        /** Wires explicit reference data. 中文：装配明确的基础资料。 */
        Context(AirportLayout layout){repository=new InMemoryParkingRepository(layout,clock);service=new DemoParkingControlService(repository,new InMemorySnapshotStore(),clock,devices);simulator=new ScenarioSimulator(service,devices,clock);}
        /** Releases its scheduler. 中文：释放调度器。 */
        @Override public void close(){simulator.close();}
    }
    /** Exercises normal visits, digital payment failure and device semantics. 中文：验证正常停车、数字支付失败与设备语义。 */
    private static void manualVisit(AirportLayout layout){
        try(Context c=new Context(layout)){
            String entry=layout.gates().stream().filter(AirportLayout.Gate::entryAllowed).findFirst().orElseThrow().id();
            EntryRequest request=new EntryRequest("SHARED-PLATE","CAR",UserCategory.SUBSCRIBER,"SUB-REAL-42",entry,"FL100",layout.terminals().getFirst().id(),"Demo Airline",Duration.ofMinutes(30),false,false);
            EntryResult result=c.simulator.registerVehicle(request);require(result.accepted(),"manual entry "+layout.id());
            require(c.service.getActiveSessions().getFirst().entry().subscriptionId().equals("SUB-REAL-42"),"actual subscription reaches business service");
            require(c.devices.queryDevices().stream().filter(d->d.kind()==DeviceSnapshot.Kind.SENSOR).count()==layout.spaces().size(),"dynamic sensor inventory");
            c.clock.advance(Duration.ofSeconds(3));require(!c.devices.isGateOpen(entry),"barrier closes on shared time");
            require(c.simulator.confirmArrival(result.sessionId()),"sensor confirms arrival");c.clock.advance(Duration.ofMinutes(5));
            require(c.simulator.departVehicle(result.sessionId())&&c.simulator.arriveAtExit(result.sessionId()),"sensor departure and exit stage");
            String exit=layout.gatesFor(result.assignedSpaceId(),false).getFirst().id();
            c.devices.failDevice(null,"TERM-PAY-"+exit,null);
            require(!c.simulator.payAndExit(result.sessionId(),exit,"CARD").gateAllowed()&&c.service.getActiveSessions().size()==1,"failed payment preserves visit");
            require(!c.devices.selfTest("TERM-PAY-"+exit),"self-test cannot repair payment terminal");c.devices.restartDevice("TERM-PAY-"+exit);
            require(!c.simulator.payAndExit(result.sessionId(),exit,"CASH").gateAllowed(),"cash not accepted");
            require(c.simulator.payAndExit(result.sessionId(),exit,"MOBILE").gateAllowed()&&c.service.getActiveSessions().isEmpty(),"successful digital exit");
            require(c.repository.findSessionById(result.sessionId()).orElseThrow().actualParkingDuration().equals(Duration.ofMinutes(5)),"driving excluded from parked interval");
            for(var gate:layout.gates()){
                if(!gate.entryAllowed())require(c.devices.captureEntry(new EntryRequest("INVALID","CAR",UserCategory.OCCASIONAL,null,gate.id(),"FL100",layout.terminals().getFirst().id(),null,Duration.ofMinutes(1),false,false))==null,"exit-only gate rejects entry");
                if(!gate.exitAllowed())require(!c.devices.capturePayment(gate.id(),"CARD"),"entry-only gate rejects payment");
            }
            c.simulator.configure(new SimulationSettings(20,2,20,3,4,Map.of(layout.zones().getLast().id(),100),0,SimulationSettings.Anomaly.NONE));
            c.simulator.step();require(c.simulator.activeTrips().getFirst().preferredZoneId().equals(layout.zones().getLast().id()),"arbitrary zone weight reaches simulation");
            var flight=new ScenarioSimulator.DemoFlight("CUSTOM",layout.terminals().getLast().id(),"Airline");c.simulator.configureDemoFlight(flight);
            require(c.simulator.demoFlight().terminalId().equals(layout.terminals().getLast().id()),"arbitrary terminal accepted");
            boolean rejected=false;try{c.simulator.configureDemoFlight(new ScenarioSimulator.DemoFlight("BAD","UNKNOWN","Airline"));}catch(IllegalArgumentException expected){rejected=true;}
            require(rejected,"unknown terminal rejected");
        }
    }
    /** Runs all abnormal flows with either airport's real identifiers. 中文：使用两套机场的真实编号执行全部异常流程。 */
    private static void scenario(AirportLayout layout,SimulationSettings.Anomaly anomaly){
        try(Context c=new Context(layout)){
            require(c.simulator.startScenario(anomaly),"scenario starts "+layout.id()+" "+anomaly);c.simulator.pause();
            String session=c.simulator.activeTrips().getFirst().sessionId();
            for(int step=0;step<40&&c.simulator.activeVehicleCount()>0;step++)c.simulator.step();
            require(c.simulator.activeVehicleCount()==0&&c.service.getActiveSessions().isEmpty(),"scenario completes "+layout.id()+" "+anomaly);
            var visit=c.repository.findSessionById(session).orElseThrow();require(visit.exitedAt()!=null&&visit.parkedAt()!=null&&visit.leftSpaceAt()!=null,"complete event chain");
            if(anomaly==SimulationSettings.Anomaly.DEVICE_FAILURE)require(c.service.getSpaces(null).stream().anyMatch(s->s.status()==ParkingSpaceStatus.DISABLED),"failed space remains disabled after exit");
        }
    }
    /** Checks empty zones, partial geometry and presentation-independent business distances. 中文：检查空分区、部分几何及展示与距离独立。 */
    private static void referencesAndEmptyZones(){
        AirportLayout base=DemoAirports.regional();var zones=new java.util.ArrayList<>(base.zones());zones.add(new AirportLayout.Zone("EMPTY","Empty Zone",List.of("DOM")));
        var geometry=Map.of("terminal:DOM",new AirportLayout.MapNode(List.of(),new AirportLayout.Point(.2,.15)));
        var changed=new AirportLayout(base.id(),base.name(),base.terminals(),zones,base.gates(),base.spaces(),base.terminalDistances(),base.gateDistances(),geometry,List.of());
        require(changed.travelMinutes("IN-NORTH",base.spaces().getFirst().id(),10)==base.travelMinutes("IN-NORTH",base.spaces().getFirst().id(),10),"geometry cannot change travel estimates");
        try(Context c=new Context(changed)){
            require(c.service.getDashboardSnapshot().zones().stream().anyMatch(z->z.zoneId().equals("EMPTY")&&z.totalSpaces()==0&&z.occupancyPercent()==0),"empty configured zone remains visible");
        }
        boolean rejected=false;try{new AirportLayout(base.id(),base.name(),base.terminals(),List.of(new AirportLayout.Zone("INVALID","Invalid",List.of("MISSING"))),base.gates(),base.spaces(),base.terminalDistances(),base.gateDistances(),Map.of(),List.of());}catch(IllegalArgumentException expected){rejected=true;}
        require(rejected,"dangling references rejected");
        var empty=new AirportLayout("EMPTY","Empty Airport",List.of(),List.of(new AirportLayout.Zone("Z","No Spaces",List.of())),List.of(),List.of(),Map.of(),Map.of(),Map.of(),List.of());
        try(Context c=new Context(empty)){require(c.service.getDashboardSnapshot().totalSpaces()==0,"empty airport can be queried");}
    }
    /** Counts and reports meaningful behaviour failures. 中文：统计断言并报告具体行为失败。 */
    private static void require(boolean condition,String message){assertions++;if(!condition)throw new AssertionError(message);}
}
