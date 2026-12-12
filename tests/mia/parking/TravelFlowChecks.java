/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking;

import java.lang.reflect.Method;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import mia.parking.core.DefaultParkingControlService;
import mia.parking.core.domain.*;
import mia.parking.core.port.DeviceSpaceStatus;
import mia.parking.infrastructure.persistence.InMemoryParkingRepository;
import mia.parking.infrastructure.recovery.InMemorySnapshotStore;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;
import mia.parking.simulation.scenario.*;

/** Regression checks for orphaned arrivals, paused clocks and retryable physical-device failures.
 * 中文：回归检查缺失入位事件、暂停时钟及可重试的物理设备故障。
 */
public final class TravelFlowChecks {
    private static int assertions;
    private static final Instant START=Instant.parse("2026-12-11T10:00:00Z");
    /** Utility test. 中文：测试工具不创建实例。 */
    private TravelFlowChecks() { }

    /** Counts successful physical events, independently of the view or trip flags.
     * 中文：独立于界面和流程标志统计真实成功设备事件。
     */
    private static final class Hardware extends SimulatedDeviceGateway {
        int arrivals, departures, paymentAttempts, payments;
        boolean declinePayment;
        @Override public synchronized SpaceEvent detectDeparture(String space,String plate){
            SpaceEvent result=super.detectDeparture(space,plate);if(result!=null)departures++;return result;
        }
        @Override public synchronized boolean capturePayment(String gate,String method){
            paymentAttempts++;
            boolean accepted=!declinePayment&&super.capturePayment(gate,method);
            if(accepted)payments++;
            return accepted;
        }
        /** Counts confirmed sensor arrivals only. 中文：仅统计传感器确认成功的入位。 */
        @Override public synchronized SpaceEvent detectArrival(String space,String plate){
            SpaceEvent result=super.detectArrival(space,plate);if(result!=null)arrivals++;return result;
        }
    }

    /** An isolated fixture with no disk snapshots or wall-clock progression.
     * 中文：隔离样例，不使用磁盘快照或真实时钟推进。
     */
    private static final class Fixture implements AutoCloseable {
        final SimulationClock clock=new SimulationClock(START);
        final Hardware devices=new Hardware();
        final AirportLayout layout;
        final InMemoryParkingRepository repository;
        final DefaultParkingControlService service;
        ScenarioSimulator simulator;
        /** Wires the supplied airport. 中文：装配指定机场。 */
        Fixture(AirportLayout airport){
            layout=airport;repository=new InMemoryParkingRepository(layout,clock);devices.configure(layout,clock);
            service=new DefaultParkingControlService(repository,new InMemorySnapshotStore(),clock,devices);
            simulator=new ScenarioSimulator(service,devices,clock);configure(2);
        }
        /** Disables new arrivals while two manual visits remain active. 中文：手动车辆占满并发名额时不生成额外车辆。 */
        void configure(int maximum){simulator.configure(new SimulationSettings(maximum,3600,30,3,1,Map.of(layout.zones().getLast().id(),1),0,SimulationSettings.Anomaly.NONE));}
        /** Enters a vehicle bound for the final configured zone. 中文：登记前往最后一个配置分区的车辆。 */
        EntryResult enter(String plate){return enter(plate,Duration.ofHours(3));}
        EntryResult enter(String plate,Duration stay){
            var gate=layout.gates().stream().filter(AirportLayout.Gate::entryAllowed).findFirst().orElseThrow();
            var result=simulator.registerVehicle(new EntryRequest(plate,"CAR",UserCategory.OCCASIONAL,null,gate.id(),null,
                    layout.terminals().getFirst().id(),null,stay,false,false,layout.zones().getLast().id()));
            require(result.accepted(),"entry accepted");return result;
        }
        /** Reads the authoritative core session. 中文：读取核心维护的真实会话。 */
        ParkingSession session(String id){return service.getActiveSessions().stream().filter(s->s.id().equals(id)).findFirst().orElseThrow();}
        /** Reads the current view projection. 中文：读取当前展示流程。 */
        ScenarioSimulator.VehicleTrip trip(String id){return simulator.activeTrips().stream().filter(t->t.sessionId().equals(id)).findFirst().orElseThrow();}
        /** Rebuilds the simulator as on application restart, preserving physical/core state.
         * 中文：按应用重启方式重建模拟器，保留物理和核心状态。
         */
        void restart(){simulator.close();simulator=new ScenarioSimulator(service,devices,clock);configure(2);simulator.restoreActiveTrips();}
        /** Stops its scheduler. 中文：停止调度器。 */
        @Override public void close(){simulator.close();}
    }

    /** Runs both airports through manual, recovery, fault and delayed-travel cases.
     * 中文：对两套机场检查手动、恢复、故障与延迟行驶流程。
     */
    public static int run() throws Exception {
        assertions=0;
        for(AirportLayout layout:List.of(DemoAirports.mia(),DemoAirports.regional())){
            recoveredPair(layout);runningAndManual(layout);blockedDevices(layout);occupiedSpace(layout);automaticRetry(layout);recoveredExit(layout);
            recoveredParking(layout);recoveredFailures(layout);recoveredPayment(layout);correctedParkingRemainder(layout);
        }
        System.out.println("PASS: "+assertions+" travel/recovery/device retry assertions");return assertions;
    }

    /** Reproduces two sixty-minute pending vehicles and verifies no old-time parking is invented.
     * 中文：复现两辆等待六十分钟的车辆，确认不会补造过去的停车时间。
     */
    private static void recoveredPair(AirportLayout layout) throws Exception {
        try(Fixture f=new Fixture(layout)){
            var first=f.enter("OLD-ONE");var second=f.enter("OLD-TWO");f.clock.advance(Duration.ofMinutes(60));f.restart();
            Instant resumed=f.clock.now();require(f.trip(first.sessionId()).entryTravelMinutes()>0,"restored duration recomputed");
            require(f.trip(first.sessionId()).movementEndsAt()==null,"recovery remains paused and unscheduled");
            synchronized(f.simulator){f.simulator.start();Instant due=f.trip(first.sessionId()).movementEndsAt();
                f.simulator.start();require(due.equals(f.trip(first.sessionId()).movementEndsAt()),"repeated start preserves one travel event");f.simulator.pause();}
            tick(f.simulator);require(f.devices.arrivals==0&&f.session(first.sessionId()).parkedAt()==null,"paused overdue event cannot park");
            f.simulator.step();
            for(var result:List.of(first,second)){
                require(f.trip(result.sessionId()).stage()==ScenarioSimulator.TripStage.PARKED,"old pending vehicle actually parks");
                require(!f.session(result.sessionId()).parkedAt().isBefore(resumed),"no backdated recovery parking");
                require(f.service.getSpaceDetails(result.assignedSpaceId()).orElseThrow().status()==ParkingSpaceStatus.OCCUPIED,"core occupancy confirmed");
            }
            f.simulator.step();require(f.devices.arrivals==2,"each recovered vehicle enters once");
            require(f.simulator.activeTrips().stream().allMatch(t->t.stage()==ScenarioSimulator.TripStage.PARKED),"recovered vehicles retain their original three-hour allowance");
        }
    }

    /** Tests registration during running traffic and manual confirmation before a queued arrival.
     * 中文：检查运行时登记及计划到达前手动确认，避免重复入位。
     */
    private static void runningAndManual(AirportLayout layout){
        try(Fixture f=new Fixture(layout)){
            f.configure(1);EntryResult result;
            synchronized(f.simulator){f.simulator.start();result=f.enter("LIVE-ENTRY");f.simulator.pause();}
            require(f.trip(result.sessionId()).movementEndsAt()!=null,"running manual registration has a deadline");
            require(f.simulator.confirmArrival(result.sessionId()),"manual button remains available");
            require(!f.simulator.confirmArrival(result.sessionId()),"duplicate manual arrival rejected");
            f.simulator.step();require(f.devices.arrivals==1&&f.session(result.sessionId()).stays().size()==1,"queued arrival cancelled after manual confirmation");
        }
        try(Fixture f=new Fixture(layout)){
            f.configure(1);var result=f.enter("AUTO-MANUAL");f.simulator.step();
            require(f.trip(result.sessionId()).stage()==ScenarioSimulator.TripStage.PARKED&&f.devices.arrivals==1,"single-step adopts unscheduled manual trip");
        }
    }

    /** Keeps fault and disabled-space waits explicit; repairs never implicitly enable a space.
     * 中文：明确显示故障和停用等待；设备修复不隐式启用车位。
     */
    private static void blockedDevices(AirportLayout layout) throws Exception {
        try(Fixture f=new Fixture(layout)){
            f.configure(1);var result=f.enter("FAULT-WAIT");String space=result.assignedSpaceId();
            f.service.handleSpaceEvent(f.devices.failDevice(space,"SNR-"+space,null));f.simulator.step();
            require(f.trip(result.sessionId()).waitReason()==ScenarioSimulator.TravelWaitReason.DEVICE_OFFLINE,"device wait reason");
            f.simulator.step();require(f.devices.arrivals==0&&f.session(result.sessionId()).parkedAt()==null,"failed device cannot invent parking");
            f.devices.restartDevice("SNR-"+space);f.simulator.step();
            require(f.trip(result.sessionId()).waitReason()==ScenarioSimulator.TravelWaitReason.SPACE_UNAVAILABLE,"restart still requires space enable");
            f.service.setSpaceEnabled(space,true);Instant repaired=f.clock.now();tick(f.simulator);
            require(f.session(result.sessionId()).parkedAt()==null,"repair while paused does not resume a blocked car");
            f.simulator.step();
            require(f.devices.arrivals==1&&f.trip(result.sessionId()).stage()==ScenarioSimulator.TripStage.PARKED,"retry succeeds after repair and enable");
            require(!f.session(result.sessionId()).parkedAt().isBefore(repaired),"retry uses current sensor timestamp");
        }
    }

    /** Retries a real hardware occupancy conflict rather than moving only the animation.
     * 中文：重试真实硬件占用冲突，不仅移动动画。
     */
    private static void occupiedSpace(AirportLayout layout){
        try(Fixture f=new Fixture(layout)){
            f.configure(1);var result=f.enter("BUSY-WAIT");String space=result.assignedSpaceId();
            f.devices.reportSpaceStatus(new DeviceSpaceStatus(space,true,true,"OTHER-CAR"));f.simulator.step();
            require(f.trip(result.sessionId()).waitReason()==ScenarioSimulator.TravelWaitReason.SPACE_UNAVAILABLE,"busy hardware wait");
            require(f.session(result.sessionId()).parkedAt()==null,"busy hardware preserves pending session");
            f.devices.reportSpaceStatus(new DeviceSpaceStatus(space,true,false,null));f.simulator.step();
            require(f.devices.arrivals==1&&f.session(result.sessionId()).parkedAt()!=null,"cleared conflict resumes automatically");
        }
    }

    /** Preserves the full automatic lifecycle after a temporary arrival fault and anomaly deadlines.
     * 中文：临时入位故障恢复后保留完整自动流程，并核对异常演练截止时刻。
     */
    private static void automaticRetry(AirportLayout layout){
        try(Fixture f=new Fixture(layout)){
            require(f.simulator.startScenario(SimulationSettings.Anomaly.NONE),"automatic scenario starts");f.simulator.pause();
            var trip=f.simulator.activeTrips().getFirst();String space=trip.assignedSpaceId();
            f.service.handleSpaceEvent(f.devices.failDevice(space,"CAM-"+space,null));
            for(int i=0;i<3;i++)f.simulator.step();
            require(f.trip(trip.sessionId()).waitReason()==ScenarioSimulator.TravelWaitReason.DEVICE_OFFLINE,"automatic arrival retained for retry");
            f.devices.restartDevice("CAM-"+space);f.service.setSpaceEnabled(space,true);
            for(int i=0;i<30&&f.simulator.activeVehicleCount()>0;i++)f.simulator.step();
            require(f.repository.findSessionById(trip.sessionId()).orElseThrow().exitedAt()!=null,"automatic retry retains departure/payment chain");
            require(f.devices.arrivals==1,"automatic retry produces one arrival");
        }
        try(Fixture f=new Fixture(layout)){
            require(f.simulator.startScenario(SimulationSettings.Anomaly.NONE),"manual override of automatic journey");f.simulator.pause();
            var trip=f.simulator.activeTrips().getFirst();require(f.simulator.confirmArrival(trip.sessionId()),"manual early sensor arrival");
            for(int i=0;i<30&&f.simulator.activeVehicleCount()>0;i++)f.simulator.step();
            require(f.devices.arrivals==1&&f.repository.findSessionById(trip.sessionId()).orElseThrow().exitedAt()!=null,
                    "manual override cancels stale arrival and keeps automatic follow-up");
        }
        try(Fixture f=new Fixture(layout)){
            require(f.simulator.startScenario(SimulationSettings.Anomaly.DRIVING_TIMEOUT),"driving timeout scenario");f.simulator.pause();
            var trip=f.simulator.activeTrips().getFirst();
            require(Duration.between(trip.stageStartedAt(),trip.movementEndsAt()).toMinutes()==trip.entryTravelMinutes()*2L,"animation deadline includes planned anomaly delay");
        }
    }

    /** Continues a restored exit journey through automatic payment.
     * 中文：恢复出口行驶并自动完成结算。
     */
    private static void recoveredExit(AirportLayout layout) throws Exception {
        try(Fixture f=new Fixture(layout)){
            f.configure(1);var result=f.enter("EXIT-RESTORE");require(f.simulator.confirmArrival(result.sessionId()),"park before exit recovery");
            require(f.simulator.departVehicle(result.sessionId()),"depart before exit recovery");f.clock.advance(Duration.ofMinutes(60));f.restart();f.configure(1);
            Instant resumed=f.clock.now();
            advanceRunning(f,Duration.ZERO);
            ParkingSession completed=f.repository.findSessionById(result.sessionId()).orElseThrow();
            require(completed.exitedAt()!=null&&!completed.exitedAt().isBefore(resumed),"restored exit auto-pays without backdating");
            require(f.devices.payments==1,"recovered exit captures one payment");
        }
    }

    /** Rebuilds deadlines, keeps recovery paused, and preserves live configuration.
     * 中文：重建截止时间，保持恢复暂停，并保留本次运行配置。
     */
    private static void recoveredParking(AirportLayout layout) throws Exception {
        require(SimulationSettings.defaults().maxConcurrentVehicles()==100,"default preset allows 100 vehicles");
        try(Fixture f=new Fixture(layout)){
            try(var defaults=new ScenarioSimulator(f.service,f.devices,f.clock,layout)){
                require(defaults.settings().maxConcurrentVehicles()==100,"airport constructor allows 100 vehicles");
            }
            f.configure(1);var result=f.enter("PARK-REMAIN",Duration.ofMinutes(30));
            require(f.simulator.confirmArrival(result.sessionId()),"park before restart");
            Instant parked=f.session(result.sessionId()).parkedAt();
            f.clock.advance(Duration.ofMinutes(10));f.restart();f.configure(1);
            var settings=f.simulator.settings();f.simulator.restoreActiveTrips();f.simulator.restoreActiveTrips();
            tick(f.simulator);
            require(f.devices.departures==0&&f.devices.payments==0&&f.clock.rate()==0,"recovery and paused ticks do not move or pay");
            require(f.simulator.activeTrips().size()==1&&f.simulator.settings().equals(settings),"repeated recovery is idempotent and retains applied limit");
            advanceRunning(f,Duration.ofMinutes(19));
            require(f.session(result.sessionId()).leftSpaceAt()==null,"remaining parking allowance is honored");
            advanceRunning(f,Duration.ofMinutes(1));
            require(f.session(result.sessionId()).leftSpaceAt().equals(parked.plus(Duration.ofMinutes(30))),"departure uses original deadline");
            advanceRunning(f,Duration.ofHours(1));
            require(f.repository.findSessionById(result.sessionId()).orElseThrow().exitedAt()!=null&&f.devices.payments==1,"recovered parking auto-exits once");
        }
        try(Fixture f=new Fixture(layout)){
            f.configure(1);var result=f.enter("PARK-OVERDUE",Duration.ofMinutes(30));
            f.simulator.confirmArrival(result.sessionId());f.clock.advance(Duration.ofHours(4));f.restart();f.configure(1);
            Instant resumed=f.clock.now();advanceRunning(f,Duration.ZERO);
            require(f.session(result.sessionId()).leftSpaceAt().equals(resumed),"overdue recovered vehicle leaves at resume time");
            advanceRunning(f,Duration.ofHours(1));
            require(f.devices.departures==1&&f.devices.payments==1,"overdue recovery completes one departure and payment");
        }
        try(Fixture f=new Fixture(layout)){
            f.configure(1);var result=f.enter("DEFAULT-STAY",null);f.simulator.confirmArrival(result.sessionId());f.restart();f.configure(1);
            Instant parked=f.session(result.sessionId()).parkedAt();advanceRunning(f,Duration.ofMinutes(1438));
            require(f.session(result.sessionId()).leftSpaceAt()==null,"missing duration preserves business default");
            advanceRunning(f,Duration.ofMinutes(1));
            require(f.session(result.sessionId()).leftSpaceAt().equals(parked.plus(Duration.ofMinutes(1439))),"missing duration leaves at default deadline");
        }
    }

    /** Tests departure-device waits, exit waits and failed payment retries without repeated charges.
     * 中文：检查离位设备、出口及支付受阻后的重试，不重复扣款。
     */
    private static void recoveredFailures(AirportLayout layout) throws Exception {
        try(Fixture f=new Fixture(layout)){
            f.configure(1);var result=f.enter("BLOCKED-DEPART",Duration.ofMinutes(1));f.simulator.confirmArrival(result.sessionId());
            String space=result.assignedSpaceId();f.devices.failDevice(space,"SNR-"+space,null);
            f.clock.advance(Duration.ofMinutes(10));f.restart();f.configure(1);
            advanceRunning(f,Duration.ZERO);advanceRunning(f,Duration.ZERO);
            require(f.trip(result.sessionId()).waitReason()==ScenarioSimulator.TravelWaitReason.DEVICE_OFFLINE&&f.devices.departures==0,"blocked departure retains retry and cause");
            f.devices.restartDevice("SNR-"+space);Instant repaired=f.clock.now();tick(f.simulator);
            require(f.devices.departures==0,"repair while paused does not depart");
            advanceRunning(f,Duration.ZERO);
            require(f.devices.departures==1&&f.session(result.sessionId()).leftSpaceAt().equals(repaired),"repaired departure uses current timestamp");
            String gate=f.trip(result.sessionId()).exitGateId();f.devices.failDevice(null,"BAR-"+gate,null);
            advanceRunning(f,Duration.ofHours(1));
            require(f.trip(result.sessionId()).waitReason()==ScenarioSimulator.TravelWaitReason.EXIT_UNAVAILABLE&&f.devices.payments==0,"offline exit preserves unsettled vehicle");
            f.devices.restartDevice("BAR-"+gate);f.devices.declinePayment=true;
            advanceRunning(f,Duration.ZERO);
            require(f.trip(result.sessionId()).waitReason()==ScenarioSimulator.TravelWaitReason.PAYMENT_FAILED,"payment rejection reports retryable state");
            int attempts=f.devices.paymentAttempts;advanceRunning(f,Duration.ZERO);
            require(f.devices.paymentAttempts==attempts+1&&f.devices.payments==0,"one failed payment attempt per scheduler cycle");
            f.devices.declinePayment=false;advanceRunning(f,Duration.ZERO);advanceRunning(f,Duration.ZERO);
            require(f.devices.departures==1&&f.devices.payments==1,"repair completes departure and charge exactly once");
            require(f.repository.findSessionById(result.sessionId()).orElseThrow().exitedAt()!=null,"failed settlement eventually completes");
            require(!f.simulator.payAndExit(result.sessionId(),gate,"CARD").gateAllowed()&&f.devices.payments==1,"stale manual payment cannot charge again");
        }
    }

    /** Payment-stage snapshots use the departed session and resume settlement after starting.
     * 中文：待支付快照通过已离位会话恢复，并在启动后结算。
     */
    private static void recoveredPayment(AirportLayout layout) throws Exception {
        try(Fixture f=new Fixture(layout)){
            f.configure(1);var result=f.enter("PAY-RESTORE");f.simulator.confirmArrival(result.sessionId());
            f.simulator.departVehicle(result.sessionId());f.simulator.arriveAtExit(result.sessionId());
            f.clock.advance(Duration.ofHours(1));f.restart();f.configure(1);
            require(f.devices.payments==0&&!f.simulator.isRunning(),"restoring payment does not charge while paused");
            advanceRunning(f,Duration.ZERO);advanceRunning(f,Duration.ZERO);
            require(f.repository.findSessionById(result.sessionId()).orElseThrow().exitedAt()!=null&&f.devices.payments==1,"restored payment closes exactly once");
        }
    }

    /** Corrections and repeated restarts retain the cumulative allowance instead of resetting it.
     * 中文：整改和重复重启保留累计停车期限，不重新计算完整停车时长。
     */
    private static void correctedParkingRemainder(AirportLayout layout) throws Exception {
        try(Fixture f=new Fixture(layout)){
            f.configure(1);var result=f.enter("CORRECT-RESTORE",Duration.ofMinutes(30));
            var wrong=f.service.getSpaces(null).stream().filter(space->space.enabled()&&space.status()==ParkingSpaceStatus.FREE&&!space.id().equals(result.assignedSpaceId())).findFirst().orElseThrow();
            f.service.handleSpaceEvent(f.devices.detectArrival(wrong.id(),"CORRECT-RESTORE"));f.restart();f.configure(1);
            Instant parked=f.session(result.sessionId()).parkedAt();f.clock.advance(Duration.ofMinutes(10));
            require(f.simulator.correctMisparking(result.sessionId()),"manual correction of recovered vehicle succeeds");
            f.restart();f.configure(1);advanceRunning(f,Duration.ofMinutes(19));
            require(f.session(result.sessionId()).leftSpaceAt()==null,"correction does not shorten allowance");
            advanceRunning(f,Duration.ofMinutes(1));
            require(f.session(result.sessionId()).leftSpaceAt().equals(parked.plus(Duration.ofMinutes(30))),"correction and second restart preserve total stay allowance");
            advanceRunning(f,Duration.ofHours(1));
            require(f.devices.payments==1,"corrected recovered vehicle completes once");
        }
    }

    /** Advances the real running scheduler with wall time frozen and automatic arrivals isolated.
     * 中文：冻结真实时间并隔离自动入场，推进实际运行调度器。
     */
    private static void advanceRunning(Fixture fixture,Duration duration) throws Exception {
        synchronized(fixture.simulator){
            Instant frozen=fixture.clock.now();
            fixture.simulator.start();fixture.simulator.start();fixture.clock.restore(frozen);
            var next=ScenarioSimulator.class.getDeclaredField("nextArrival");next.setAccessible(true);next.set(fixture.simulator,Instant.MAX);
            fixture.clock.advance(duration);tick(fixture.simulator);fixture.simulator.pause();
        }
    }

    /** Invokes the regular scheduler while paused without sleeping. 中文：不等待真实时间，在暂停状态调用正常调度器。 */
    private static void tick(ScenarioSimulator simulator) throws Exception {Method method=ScenarioSimulator.class.getDeclaredMethod("tickSafely");method.setAccessible(true);method.invoke(simulator);}
    /** Reports a behavioural failure. 中文：报告行为检查失败。 */
    private static void require(boolean condition,String message){assertions++;if(!condition)throw new AssertionError(message);}
}
