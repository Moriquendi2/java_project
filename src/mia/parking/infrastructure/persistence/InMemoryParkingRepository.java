/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import mia.parking.core.domain.FlightInfo;
import mia.parking.core.domain.EmployeeMonthlyBill;
import mia.parking.core.domain.Incident;
import mia.parking.core.domain.Membership;
import mia.parking.core.domain.MembershipCharge;
import mia.parking.core.domain.ParkingSession;
import mia.parking.core.domain.ParkingSpace;
import mia.parking.core.domain.ParkingStateSnapshot;
import mia.parking.core.domain.ParkingStatistics;
import mia.parking.core.domain.SettlementRecord;
import mia.parking.core.domain.SettlementResult;
import mia.parking.core.domain.UserCategory;
import mia.parking.core.port.ParkingRepository;

/** Sample-data repository used for development without a MySQL server.
 * 中文：在内存中提供开发和界面演示所需的停车样例数据。
 */
public final class InMemoryParkingRepository implements ParkingRepository {
    private final Map<String, ParkingSpace> spaces = new LinkedHashMap<>();
    private final Map<String, ParkingSession> sessions = new LinkedHashMap<>();
    private final List<Incident> incidents = new ArrayList<>();
    private final List<SettlementRecord> settlements = new ArrayList<>();
    private List<Membership> memberships = List.of();
    private final Map<String, MembershipCharge> monthlyCharges = new LinkedHashMap<>();
    private final Map<String,EmployeeMonthlyBill> employeeBills=new LinkedHashMap<>();
    private final Map<String, FlightInfo> flights = new LinkedHashMap<>();
    private final mia.parking.core.port.Clock clock;
    private final mia.parking.core.domain.AirportLayout layout;

    /** Creates the default demonstration fixture. 中文：创建默认演示样例。 */
    public InMemoryParkingRepository() {
        this(mia.parking.simulation.scenario.DemoAirports.mia(), Instant::now);
    }

    /** Keeps legacy checks compatible at the sample boundary. 中文：在样例边界兼容旧检查入口。 */
    public InMemoryParkingRepository(List<ParkingSpace> initialSpaces, mia.parking.core.port.Clock clock) {
        this(mia.parking.simulation.scenario.DemoAirports.fromSpaces(initialSpaces, null), initialSpaces, clock);
    }

    /** Seeds an explicit airport and the shared clock. 中文：注入明确的机场布局及统一时钟。 */
    public InMemoryParkingRepository(mia.parking.core.domain.AirportLayout layout, mia.parking.core.port.Clock clock) {
        this(layout, layout.initialSpaces(), clock);
    }

    /** Copies operational records independently from reference definitions. 中文：把运行记录与静态定义分开复制。 */
    private InMemoryParkingRepository(mia.parking.core.domain.AirportLayout layout, List<ParkingSpace> initialSpaces,
                                      mia.parking.core.port.Clock clock) {
        this.layout = java.util.Objects.requireNonNull(layout);
        this.clock = java.util.Objects.requireNonNull(clock);
        initialSpaces.forEach(space -> spaces.put(space.id(), space));
    }

    @Override public synchronized void createMembership(Membership member) {
        if (memberships.stream().anyMatch(m -> m.id().equals(member.id()))) throw new IllegalArgumentException("Membership already exists.");
        var updated = new ArrayList<>(memberships); updated.add(member); memberships = List.copyOf(updated);
    }
    @Override public synchronized void updateMembership(Membership member) {
        if (memberships.stream().noneMatch(m -> m.id().equals(member.id()))) throw new IllegalArgumentException("Membership not found.");
        memberships = memberships.stream().map(m -> m.id().equals(member.id()) ? member : m).toList();
    }
    @Override public synchronized List<MembershipCharge> loadMembershipCharges(String id) {
        return monthlyCharges.values().stream().filter(c -> id == null || c.membershipId().equals(id)).toList();
    }
    @Override public synchronized void saveAdmission(ParkingSession session, List<ParkingSpace> spaces, BigDecimal monthlyFee) {
        saveTransition(session, spaces, List.of());
        if (session.entry().userCategory() == UserCategory.PROFESSIONAL_TRANSPORT) {
            var month = session.enteredAt().atZone(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1);
            String id = session.entry().subscriptionId();
            monthlyCharges.putIfAbsent(id + ":" + month, new MembershipCharge(id, month, monthlyFee, "PAID", session.enteredAt()));
        }
    }

    /** Returns this repository's immutable reference data. 中文：返回仓库的不可变基础资料。 */
    @Override public mia.parking.core.domain.AirportLayout loadAirportLayout() { return layout; }

    /** Resolves flight metadata in the development fixture. 中文：读取开发样例中的航班资料。 */
    @Override public synchronized Optional<FlightInfo> findFlight(String number) {
        return Optional.ofNullable(number == null ? null : flights.get(number.toUpperCase(java.util.Locale.ROOT)));
    }

    /** Adds an editable flight for allocation checks. 中文：为分配检查加入可编辑航班。 */
    public synchronized void putFlight(FlightInfo flight) {
        flights.put(flight.number().toUpperCase(java.util.Locale.ROOT), flight);
    }

    /** Lists the development flights belonging to an airline. 中文：查询航空公司的开发样例航班。 */
    @Override public synchronized List<FlightInfo> findFlightsByAirline(String airline) {
        return flights.values().stream().filter(flight -> flight.airline().equalsIgnoreCase(airline)).toList();
    }

    /** Applies a transition under one repository lock. 中文：在一个仓库锁内应用业务变更。 */
    @Override public synchronized void saveTransition(ParkingSession session, List<ParkingSpace> spaces,
                                                       List<Incident> incidents) {
        ParkingRepository.super.saveTransition(session, spaces, incidents);
    }

    @Override
    public synchronized List<ParkingSpace> loadSpaces() {
        return List.copyOf(spaces.values());
    }

    @Override
    public synchronized List<ParkingSession> loadActiveSessions() {
        return sessions.values().stream().filter(session -> session.exitedAt() == null).toList();
    }

    @Override
    public synchronized Optional<ParkingSession> findSessionById(String sessionId) {
        return Optional.ofNullable(sessions.get(sessionId));
    }

    @Override
    public synchronized Optional<ParkingSession> findActiveSessionByPlate(String plate) {
        return sessions.values().stream()
                .filter(session -> session.exitedAt() == null && session.entry().plate().equalsIgnoreCase(plate))
                .findFirst();
    }

    /**
     * 中文：按编号新增或更新停车会话。
     */
    @Override
    public synchronized void saveSession(ParkingSession session) {
        sessions.put(session.id(), session);
    }

    /**
     * 中文：按编号新增或更新车位记录。
     */
    @Override
    public synchronized void saveSpace(ParkingSpace space) {
        spaces.put(space.id(), space);
    }

    /**
     * 中文：创建并保存运营事件。
     */
    @Override
    public synchronized void saveIncident(Incident incident) {
        incidents.removeIf(previous -> previous.id().equals(incident.id()));
        incidents.add(incident);
    }

    /**
     * 中文：保存一条停车结算记录。
     */
    @Override
    public synchronized void saveSettlement(SettlementResult settlement) {
        saveSettlementAttempt(settlement, "UNSPECIFIED", clock.now());
    }

    @Override public synchronized void saveSettlementAttempt(SettlementResult settlement, String method, Instant at) {
        ParkingSession session = sessions.get(settlement.sessionId());
        settlements.add(new SettlementRecord(session == null ? null : session.entry().plate(), session == null ? UserCategory.OCCASIONAL : session.entry().userCategory(), method, at, settlement));
    }

    @Override public synchronized void saveExit(ParkingSession session, SettlementResult result, String gate,
                                                 String method, List<ParkingSpace> spaces, List<Incident> incidents) {
        if(sessions.get(session.id())!=null&&sessions.get(session.id()).exitedAt()!=null)return;
        if(result.gateAllowed()&&!result.paid()&&session.entry().userCategory()==UserCategory.AIRPORT_EMPLOYEE){
            var month=session.exitedAt().atZone(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1);
            String key=session.entry().subscriptionId()+"@"+month;
            var old=employeeBills.get(key);var items=new ArrayList<EmployeeMonthlyBill.Item>(old==null?List.of():old.items());
            items.add(new EmployeeMonthlyBill.Item(session.id(),session.entry().plate(),result.parkingFee(),result.fine(),session.exitedAt()));
            employeeBills.put(key,new EmployeeMonthlyBill(session.entry().subscriptionId(),month,items,EmployeeMonthlyBill.Status.OPEN,null,null,null));
        }
        saveSettlementAttempt(result, method, session.exitedAt());
        saveTransition(session, spaces, incidents);
    }

    /** Reads the immutable employee ledger. 中文：读取不可变员工月结台账。 */
    @Override public synchronized List<EmployeeMonthlyBill> loadEmployeeBills(){return List.copyOf(employeeBills.values());}

    /** Serializes bill collection, preserving paid bills and updating deferred receipts.
     * 中文：串行扣取月账单，保留已付状态并更新挂账收据。
     */
    @Override public synchronized EmployeeMonthlyBill collectEmployeeBill(String member,java.time.LocalDate month,Instant at,
            java.util.function.Predicate<EmployeeMonthlyBill> debit){
        String key=member+"@"+month;var bill=employeeBills.get(key);
        if(bill==null)throw new IllegalArgumentException("Unknown monthly bill.");
        if(bill.status()==EmployeeMonthlyBill.Status.PAID)return bill;
        boolean paid=debit.test(bill);
        var changed=new EmployeeMonthlyBill(member,month,bill.items(),paid?EmployeeMonthlyBill.Status.PAID:EmployeeMonthlyBill.Status.FAILED,
                at,paid?at:null,paid?null:"DEBIT_DECLINED");employeeBills.put(key,changed);
        if(paid){var ids=bill.items().stream().map(EmployeeMonthlyBill.Item::sessionId).collect(java.util.stream.Collectors.toSet());
            settlements.replaceAll(record->{var result=record.result();return ids.contains(result.sessionId())&&result.gateAllowed()
                    ?new SettlementRecord(record.plate(),record.category(),record.method(),record.recordedAt(),
                        new SettlementResult(result.sessionId(),result.parkingFee(),result.fine(),result.total(),true,true)):record;});}
        return changed;
    }

    @Override public synchronized List<SettlementRecord> loadSettlements(int limit) {
        return settlements.reversed().stream().limit(Math.max(0, limit)).toList();
    }

    public synchronized void setMemberships(List<Membership> memberships) {
        this.memberships = List.copyOf(memberships);
    }

    @Override public synchronized List<Membership> loadMemberships() { return memberships; }

    /**
     * 中文：使用快照恢复车位、会话和事件数据。
     */
    @Override
    public synchronized void restoreState(ParkingStateSnapshot snapshot) {
        employeeBills.clear();snapshot.employeeBills().forEach(bill->employeeBills.put(bill.id(),bill));
        spaces.clear();
        snapshot.spaces().forEach(space -> spaces.put(space.id(), space));
        // Completed database/history records are not part of the running cache being replaced.
        // 中文：已结束的历史记录不属于待恢复的运行缓存，应予以保留。
        sessions.entrySet().removeIf(entry -> entry.getValue().exitedAt() == null);
        snapshot.sessions().forEach(session -> sessions.put(session.id(), session));
        java.util.Set<String> known = incidents.stream().map(Incident::id).collect(java.util.stream.Collectors.toSet());
        snapshot.incidents().stream().filter(incident -> known.add(incident.id())).forEach(incidents::add);
    }

    @Override
    public synchronized List<Incident> loadRecentIncidents(int limit) {
        return incidents.stream()
                .sorted(Comparator.comparing(Incident::occurredAt).reversed())
                .limit(Math.max(limit, 0))
                .toList();
    }

    /**
     * 中文：统计指定时段内的停车数据。
     */
    @Override
    public synchronized ParkingStatistics loadStatistics(Instant from, Instant to) {
        return RuntimeStatistics.calculate(from, to, clock.now(), List.copyOf(spaces.values()),
                List.copyOf(sessions.values()));
    }

}
