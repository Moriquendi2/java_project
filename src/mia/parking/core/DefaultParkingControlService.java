/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import mia.parking.core.domain.*;
import mia.parking.core.port.*;
import mia.parking.core.port.Clock;

/** A-module coordinator. One service owns the cache and serializes whole business transitions.
 * 中文：A 模块协调器；一个服务持有运行缓存，并串行完成完整的业务状态变更。
 */
public class DefaultParkingControlService implements ParkingControlService {
    @Override public List<SettlementRecord> getRecentSettlements(int limit) {
        return repository.loadSettlements(limit);
    }

    @Override public List<Membership> getMemberships() {
        return repository.loadMemberships();
    }

    @Override public boolean isPersistent() { return repository.isPersistent(); }
    @Override public synchronized void createMembership(Membership member) { validateMembership(member); repository.createMembership(member); }
    @Override public synchronized void updateMembership(Membership member) { validateMembership(member); repository.updateMembership(member); }
    private void validateMembership(Membership member) {
        Objects.requireNonNull(member);
        if (member.category() == UserCategory.PROFESSIONAL_TRANSPORT && getTransportMonthlyFee().signum() <= 0)
            throw new IllegalArgumentException("No transport monthly rate is configured for this airport.");
    }
    @Override public List<MembershipCharge> getMembershipCharges(String id) { return repository.loadMembershipCharges(id); }
    @Override public BigDecimal getTransportMonthlyFee() { return billing.transportMonthlyFee(); }
    @Override public synchronized BillingQuote getBillingQuote(String id) {
        ParkingSession session = cache.sessions().stream().filter(s -> s.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Active session not found."));
        return billing.quote(session, cache.incidents().stream().filter(i -> belongsTo(i, session)).toList(), clock.now());
    }
    @Override public List<SettlementRecord> getSettlements(Instant from, Instant to) {
        if (from == null || to == null || !to.isAfter(from)) throw new IllegalArgumentException("Invalid history interval.");
        return repository.loadSettlements(from, to);
    }

    private final ParkingRepository repository;
    private final SnapshotStore snapshots;
    private final Clock clock;
    private final DeviceGateway devices;
    private final SettlementPolicy billing;
    private final AirportLayout layout;
    private final ParkingStateCache cache;
    private final SpaceAllocator allocator = new SpaceAllocator();
    private final Map<String, Integer> capacityBands = new HashMap<>();
    private Instant lastSavedAt;
    private Instant restoredAt;
    private int restoredSessions;
    private String backupError;

    /** Reads durable monthly receivables; this query never collects money. 中文：查询持久化月账单，不触发扣款。 */
    @Override public synchronized List<EmployeeMonthlyBill> getEmployeeMonthlyBills(){return repository.loadEmployeeBills();}

    /** Processes OPEN bills in completed UTC months only; failed bills need explicit retry.
     * 中文：仅自动处理已结束 UTC 月份的 OPEN 账单；失败须明确重试。
     */
    @Override public synchronized void processEmployeeMonthlyBills(){
        var current=clock.now().atZone(java.time.ZoneOffset.UTC).toLocalDate().withDayOfMonth(1);
        for(var bill:repository.loadEmployeeBills())if(bill.month().isBefore(current)&&bill.status()==EmployeeMonthlyBill.Status.OPEN)
            collectEmployeeBill(bill.membershipId(),bill.month());
    }

    /** Retries a closed month without reopening any parking visit. 中文：重试已结束月账单，不重新打开停车会话。 */
    @Override public synchronized EmployeeMonthlyBill retryEmployeeMonthlyBill(String member,java.time.LocalDate month){
        if(month==null||!month.isBefore(clock.now().atZone(java.time.ZoneOffset.UTC).toLocalDate().withDayOfMonth(1)))
            throw new IllegalArgumentException("Only completed UTC months may be collected.");
        return collectEmployeeBill(member,month);
    }

    /** Uses the bill identifier for idempotent collection, independently of exit terminals.
     * 中文：按账单编号幂等扣款，与出口终端独立。
     */
    private EmployeeMonthlyBill collectEmployeeBill(String member,java.time.LocalDate month){
        // Preserve the exact receivable before the independent bank receipt can outlive a crash.
        // 中文：独立银行凭证可能先于崩溃存活，因此扣款前先保存完整内存应收，避免恢复后金额变化。
        if(!repository.isPersistent())saveSnapshot();
        var result=repository.collectEmployeeBill(member,month,clock.now(),bill->bill.total().signum()==0||
                devices.captureMonthlyDebit(bill.id(),bill.membershipId(),bill.total()));
        if(!repository.isPersistent())saveSnapshot();
        return result;
    }

    /** Runs device self-test and routes failures into business alerts and quarantine.
     * 中文：执行设备自检，将失败接入业务告警和车位隔离。
     */
    @Override public synchronized boolean selfTestDevice(String id){
        var device=devices.findDevice(id)
                .orElseThrow(()->new IllegalArgumentException("Unknown device: "+id));
        boolean healthy=devices.selfTest(id);String message="SELF_TEST_FAILED:"+id;
        var prior=cache.incidents().stream().filter(i->i.type()==Incident.Type.DEVICE_FAILURE&&message.equals(i.message())&&!i.resolved()).toList();
        if(healthy){
            for(var incident:prior)commit(null,List.of(),List.of(new Incident(incident.id(),incident.type(),incident.message(),incident.zoneId(),
                    incident.spaceId(),incident.plate(),incident.occurredAt(),true,incident.sessionId())));
            return true;
        }
        ParkingSpace space=device.spaceId()==null?null:cache.space(device.spaceId());
        if(!prior.isEmpty()&&(space==null||!space.enabled()))return false;
        List<ParkingSpace> changes=space==null?List.of():List.of(withState(space,ParkingSpaceStatus.DISABLED,space.assignedPlate(),false));
        var alerts=prior.isEmpty()?List.of(incident(Incident.Type.DEVICE_FAILURE,message,space,space==null?null:space.assignedPlate(),clock.now())):List.<Incident>of();
        commit(null,changes,alerts);
        if(space!=null)devices.setSpaceEnabled(space.id(),false);
        updateCapacityAlerts();return false;
    }

    /** Wires the existing demonstration payment policy for A/C integration.
     * 中文：接入已有演示计费替身，供 A/C 联调。
     */
    public DefaultParkingControlService(ParkingRepository repository, SnapshotStore snapshots,
                                         Clock clock, DeviceGateway devices) {
        this(repository, snapshots, clock, devices, new DemoSettlementPolicy());
    }

    /** Accepts B's replacement fee/payment policy through the shared contract.
     * 中文：通过共享契约接入 B 的正式收费和支付策略。
     */
    public DefaultParkingControlService(ParkingRepository repository, SnapshotStore snapshots,
                                         Clock clock, DeviceGateway devices, SettlementPolicy billing) {
        this.repository = Objects.requireNonNull(repository);
        this.snapshots = Objects.requireNonNull(snapshots);
        this.clock = Objects.requireNonNull(clock);
        this.devices = Objects.requireNonNull(devices);
        this.billing = Objects.requireNonNull(billing);
        layout = repository.loadAirportLayout();
        cache = new ParkingStateCache(repository.loadSpaces(), repository.loadActiveSessions(),
                repository.loadRecentIncidents(Integer.MAX_VALUE));
        initializeCapacityBands();
    }

    /** Returns the current immutable reference layout. 中文：返回当前不可变机场资料。 */
    @Override public AirportLayout getAirportLayout() { return layout; }
    /** Returns all unfinished visits, including restored/manual visits. 中文：返回全部未结束会话。 */
    @Override public synchronized List<ParkingSession> getActiveSessions() { return cache.sessions(); }

    /** Validates entrance data and reserves a qualified space before opening the barrier.
     * 中文：校验入口资料，预留合适车位后再开启闸机。
     */
    @Override public synchronized EntryResult handleEntry(EntryRequest raw) {
        if (raw == null || text(raw.plate()) == null || raw.userCategory() == null || text(raw.vehicleType()) == null)
            return rejected("Provide a plate, vehicle type and user category.");
        if (raw.expectedDuration() != null && (raw.expectedDuration().isNegative() || raw.expectedDuration().isZero()))
            return rejected("Expected duration must be positive.");
        if (layout.gates().stream().noneMatch(g -> g.id().equals(raw.entryGateId()) && g.entryAllowed()))
            return rejected("Select a valid entrance gate.");
        if (!gateOnline(raw.entryGateId(), true)) return rejected("The entrance equipment is offline.");
        if (text(raw.flightNumber()) == null && text(raw.terminalId()) == null && text(raw.airline()) == null)
            return rejected("Provide a flight number, terminal or airline.");
        String plate = raw.plate().trim().toUpperCase(Locale.ROOT);
        if (cache.byPlate(plate).isPresent()) return rejected("This vehicle already has an active visit.");
        FlightInfo flight = text(raw.flightNumber()) == null ? null : repository.findFlight(raw.flightNumber().trim()).orElse(null);
        if (flight == null && text(raw.airline()) != null)
            flight = repository.findFlightsByAirline(raw.airline().trim()).stream()
                    .min(Comparator.comparing(f -> f.scheduledAt() == null ? Instant.MAX : f.scheduledAt())).orElse(null);
        String terminal = text(raw.terminalId()) != null ? raw.terminalId().trim()
                : flight == null ? null : flight.terminalId();
        if (terminal != null && layout.terminals().stream().noneMatch(t -> t.id().equals(terminal)))
            return rejected("The destination terminal is unknown.");
        EntryRequest request = new EntryRequest(plate, raw.vehicleType().trim().toUpperCase(Locale.ROOT),
                raw.userCategory(), text(raw.subscriptionId()), raw.entryGateId(), text(raw.flightNumber()), terminal,
                text(raw.airline()) != null ? raw.airline().trim() : flight == null ? null : flight.airline(),
                raw.expectedDuration(), raw.accessibleSpaceRequired(), raw.chargingSpaceRequired(), text(raw.preferredZoneId()));
        Instant enteredAt = clock.now();
        if (!billing.permitsEntry(request, enteredAt)) {
            return rejected("An active membership matching the selected user category is required.");
        }
        Optional<ParkingSpace> candidate = allocator.choose(layout, cache.spaces(), zoneSnapshots(), request, flight, clock.now());
        if (candidate.isEmpty()) return rejected("No qualified space is available; try another area or wait.");
        ParkingSpace space = candidate.get();
        ParkingSession session = new ParkingSession(UUID.randomUUID().toString(), request, space.id(), null,
                enteredAt, null, null, null, null);
        ParkingSpace reserved = withState(space, ParkingSpaceStatus.RESERVED, plate, true);
        repository.saveAdmission(session, List.of(reserved), billing.transportMonthlyFee());
        cache.put(session); cache.put(reserved);
        updateCapacityAlerts();
        String route = "Gate " + request.entryGateId() + " -> Zone " + space.zoneId() + " -> Aisle "
                + layout.space(space.id()).aisleCode() + " -> Space " + layout.space(space.id()).number()
                + (terminal == null ? "" : " -> Terminal " + terminal);
        devices.displayRoute(session.id(), route);
        devices.setGateOpen(request.entryGateId(), true);
        return new EntryResult(true, session.id(), space.id(), route,
                terminal == null ? "Assigned using available entrance routes; confirm the destination if known." : "Assigned.");
    }

    /** Applies sensor reports idempotently; reports of another car cannot erase an occupant.
     * 中文：幂等应用传感器报告；另一车牌的事件不能抹掉已占用车辆。
     */
    @Override public synchronized void handleSpaceEvent(SpaceEvent event) {
        if (event == null || event.type() == null) return;
        ParkingSpace space = cache.space(event.spaceId());
        if (space == null) return;
        Instant at = event.occurredAt() == null ? clock.now() : event.occurredAt();
        if (at.isAfter(clock.now())) return;
        if (event.type() == SpaceEvent.Type.DEVICE_FAILURE) {
            var failedDevices=devices.queryDevices().stream().filter(d->space.id().equals(d.spaceId())&&!d.online()).toList();
            if(!failedDevices.isEmpty()){for(var device:failedDevices)selfTestDevice(device.id());return;}
            List<Incident> alerts = new ArrayList<>();
            if (space.enabled()) alerts.add(incident(Incident.Type.DEVICE_FAILURE,
                    "Space device reported a failure.", space, space.assignedPlate(), at));
            commit(null, List.of(withState(space, ParkingSpaceStatus.DISABLED, space.assignedPlate(), false)), alerts);
            devices.setSpaceEnabled(space.id(), false);
            updateCapacityAlerts();
            return;
        }
        if (text(event.plate()) == null) return;
        String plate = event.plate().trim().toUpperCase(Locale.ROOT);
        ParkingSession session = cache.byPlate(plate).orElse(null);
        if (session == null) { handleUnknownVehicle(event.type(), space, plate, at); return; }
        if (at.isBefore(session.enteredAt())) return;
        if (event.type() == SpaceEvent.Type.ARRIVAL) arrive(session, space, at);
        else depart(session, space, at);
        updateCapacityAlerts();
    }

    /** Confirms an actual space, retaining the original reservation while a vehicle is misparked.
     * 中文：确认实际停车位置；错停期间保留原分配车位供整改。
     */
    private void arrive(ParkingSession session, ParkingSpace space, Instant at) {
        if (session.parkedAt() != null && session.leftSpaceAt() == null) return;
        if (session.leftSpaceAt() != null && at.isBefore(session.leftSpaceAt())) return;
        boolean occupiedByOther = cache.sessions().stream().anyMatch(s -> s.parkedAt() != null && s.leftSpaceAt() == null
                && space.id().equals(s.actualSpaceId()) && !s.id().equals(session.id()));
        if (occupiedByOther || space.assignedPlate() != null && cache.byPlate(space.assignedPlate()).isEmpty()) {
            publishOnce(session, Incident.Type.MISPARKING, "Vehicle reported a busy space.", space, at);
            return;
        }
        List<ParkingStay> stays = new ArrayList<>(session.stays());
        stays.add(new ParkingStay(space.id(), at, null));
        ParkingSession changed = new ParkingSession(session.id(), session.entry(), session.assignedSpaceId(), space.id(),
                session.enteredAt(), session.parkedAt() == null ? at : session.parkedAt(), null, null, null, stays, false);
        List<Incident> alerts = new ArrayList<>();
        if (!space.id().equals(session.assignedSpaceId()) || !SpaceAllocator.permitted(session.entry(), space))
            alerts.add(incident(Incident.Type.MISPARKING, "Vehicle parked in an unassigned or ineligible space.",
                    space, session.entry().plate(), at));
        if (space.accessible() && !session.entry().accessibleSpaceRequired())
            alerts.add(incident(Incident.Type.ACCESSIBLE_SPACE_VIOLATION,
                    "Vehicle occupied an accessible space without permission.", space, session.entry().plate(), at));
        if (session.relocating() && space.id().equals(session.assignedSpaceId())) {
            cache.incidents().stream().filter(i -> !i.resolved() && belongsTo(i, session)
                    && (i.type() == Incident.Type.MISPARKING || i.type() == Incident.Type.ACCESSIBLE_SPACE_VIOLATION))
                    .map(i -> new Incident(i.id(), i.type(), i.message(), i.zoneId(), i.spaceId(), i.plate(), i.occurredAt(), true, i.sessionId()))
                    .forEach(alerts::add);
        }
        commitSession(changed, alerts);
    }

    /** Stops the measured stay and releases reservations unless a correction is in progress.
     * 中文：停止实际停车计时；除正在整改外释放预留车位。
     */
    private void depart(ParkingSession session, ParkingSpace space, Instant at) {
        if (session.parkedAt() == null || session.leftSpaceAt() != null || !space.id().equals(session.actualSpaceId())) return;
        ParkingStay current = session.stays().getLast();
        if (at.isBefore(current.parkedAt())) return;
        if (session.parkingDurationUntil(at).compareTo(allowedStay(session)) > 0)
            publishOnce(session, Incident.Type.PARKING_TIMEOUT, "PARKING_TIMEOUT", space, at);
        List<ParkingStay> stays = new ArrayList<>(session.stays());
        stays.set(stays.size() - 1, new ParkingStay(current.spaceId(), current.parkedAt(), at));
        ParkingSession changed = new ParkingSession(session.id(), session.entry(), session.assignedSpaceId(), space.id(),
                session.enteredAt(), session.parkedAt(), at, null, null, stays, session.relocating());
        commitSession(changed, List.of());
        var exit = layout.gatesFor(space.id(), false).stream()
                .min(Comparator.comparingInt(g -> layout.gateDistances().get(space.id()).get(g.id())));
        exit.ifPresent(g -> devices.displayRoute(session.id(), "Space " + space.label() + " -> Gate " + g.id()));
    }

    /** Records unknown cars without creating fabricated entrance or billing timestamps.
     * 中文：记录未登记车辆，不虚构入场或计费时间。
     */
    private void handleUnknownVehicle(SpaceEvent.Type type, ParkingSpace space, String plate, Instant at) {
        if (type == SpaceEvent.Type.ARRIVAL && (space.status() == ParkingSpaceStatus.FREE
                || space.status() == ParkingSpaceStatus.RESERVED)) {
            commit(null, List.of(withState(space, ParkingSpaceStatus.MISPARKED, plate, space.enabled())),
                    List.of(incident(Incident.Type.MISPARKING, "Unregistered vehicle occupied a space.", space, plate, at)));
        } else if (type == SpaceEvent.Type.DEPARTURE && plate.equalsIgnoreCase(space.assignedPlate())) {
            ParkingSpace cleared = withState(space, space.enabled() ? ParkingSpaceStatus.FREE : ParkingSpaceStatus.DISABLED,
                    null, space.enabled());
            commit(null, List.of(projectSpace(cleared, cache.sessions())), List.of());
        }
        updateCapacityAlerts();
    }

    /** Authorizes a patrol-guided move back to the assigned space before the sensor events.
     * 中文：在传感器上报移车事件之前，确认可以移回原分配车位。
     */
    @Override public synchronized EntryResult requestParkingCorrection(String sessionId) {
        ParkingSession session = cache.session(sessionId);
        if (session == null || session.parkedAt() == null || session.leftSpaceAt() != null
                || session.assignedSpaceId().equals(session.actualSpaceId())) return rejected("Select a misparked vehicle.");
        ParkingSpace target = cache.space(session.assignedSpaceId());
        if (target == null || !target.enabled() || target.status() != ParkingSpaceStatus.RESERVED
                || !session.entry().plate().equals(target.assignedPlate())) return rejected("The assigned space is unavailable.");
        ParkingSession changed = new ParkingSession(session.id(), session.entry(), session.assignedSpaceId(), session.actualSpaceId(),
                session.enteredAt(), session.parkedAt(), null, null, null, session.stays(), true);
        commit(changed, List.of(), List.of());
        String route = "Space " + session.actualSpaceId() + " -> assigned space " + target.id();
        devices.displayRoute(session.id(), route);
        return new EntryResult(true, session.id(), target.id(), route, "Move after patrol guidance.");
    }

    /** Settles only departed visits; failed or refused payment leaves the visit available to retry.
     * 中文：只结算已离位会话；支付失败或拒绝时保留会话供重试。
     */
    @Override public synchronized SettlementResult handleExit(ExitRequest request) {
        if (request == null || text(request.plate()) == null) return refused(null);
        ParkingSession session = cache.byPlate(request.plate().trim()).orElse(null);
        if (session == null) return refused(null);
        if (session.leftSpaceAt() == null || session.relocating()
                || !layout.reachable(request.exitGateId(), session.actualSpaceId(), false)
                || !gateOnline(request.exitGateId(), false))
            return refused(session.id());
        Instant now = clock.now();
        if (now.isBefore(session.leftSpaceAt())) return refused(session.id());
        List<Incident> incidents = cache.incidents().stream().filter(i -> belongsTo(i, session)).toList();
        String requested = text(request.paymentMethod());
        if (requested == null) return refused(session.id());
        requested = requested.toUpperCase(Locale.ROOT);
        if (!Set.of("CARD", "MOBILE", "SUBSCRIPTION", "AUTO").contains(requested)) {
            SettlementResult refusal = refused(session.id());
            repository.saveSettlementAttempt(refusal, requested.equals("CASH") ? "CASH" : "INVALID", now);
            return refusal;
        }
        SettlementResult result = billing.settle(session, incidents, requested, now);
        if (result == null || !session.id().equals(result.sessionId())) return refused(session.id());
        String method = billing.settlementMethod(session, requested);
        boolean automaticDebit = Set.of("AUTO_DEBIT", "MONTHLY_DEBIT", "MONTHLY_PASS").contains(method);
        boolean deferred = "MONTHLY_DEBIT".equals(method)&&session.entry().userCategory()==UserCategory.AIRPORT_EMPLOYEE;
        if ((!result.paid()&&!deferred) || !result.gateAllowed()
                || !automaticDebit && !devices.capturePayment(request.exitGateId(), method)) {
            SettlementResult failure = new SettlementResult(result.sessionId(), result.parkingFee(),
                    result.fine(), result.total(), false, false);
            repository.saveSettlementAttempt(failure, method, now);
            return failure;
        }
        ParkingSession finished = new ParkingSession(session.id(), session.entry(), session.assignedSpaceId(), session.actualSpaceId(),
                session.enteredAt(), session.parkedAt(), session.leftSpaceAt(), now,
                session.parkingDurationUntil(now), session.stays(), false);
        List<ParkingSpace> updates = changedSpaces(finished);
        repository.saveExit(finished, result, request.exitGateId(), method, updates, List.of());
        cache.put(finished);
        updates.forEach(cache::put);
        updateCapacityAlerts();
        devices.setGateOpen(request.exitGateId(), true);
        return result;
    }

    /** Returns an immutable dashboard projection. 中文：返回不可变的仪表盘视图。 */
    @Override public synchronized DashboardSnapshot getDashboardSnapshot() {
        return new DashboardSnapshot(clock.now(), zoneSnapshots(), cache.spaces(), cache.incidents().stream()
                .sorted(Comparator.comparing(Incident::occurredAt).reversed()).toList(), cache.sessions().size());
    }
    /** Filters running spaces by zone; null selects all. 中文：按区查询运行车位，null 表示全部。 */
    @Override public synchronized List<ParkingSpace> getSpaces(String zoneId) {
        return cache.spaces().stream().filter(s -> zoneId == null || zoneId.equals(s.zoneId())).toList();
    }
    /** Finds a space without exposing a mutable cache entry. 中文：查询车位，不暴露可变缓存。 */
    @Override public synchronized Optional<ParkingSpace> getSpaceDetails(String id) { return Optional.ofNullable(cache.space(id)); }

    /** Changes availability while preserving the physical occupant and unfinished visit.
     * 中文：变更可用性，同时保留实际占用车辆和未结束会话。
     */
    @Override public synchronized void setSpaceEnabled(String id, boolean enabled) {
        ParkingSpace space = cache.space(id);
        if (space == null) return;
        if (enabled) {
            boolean healthy=true;
            for(var device:devices.queryDevices())if(id.equals(device.spaceId()))healthy=selfTestDevice(device.id())&&healthy;
            if(!healthy)throw new IllegalStateException("Restart the failed camera or sensor before enabling this space.");
            DeviceSpaceStatus report = devices.querySpaceStatus().stream().filter(s -> id.equals(s.spaceId())).findFirst().orElse(null);
            boolean occupied = hasPhysicalOccupant(space);
            if (report == null || report.occupied() != occupied || occupied && !samePlate(report.plate(), space.assignedPlate()))
                throw new IllegalStateException("The sensor and recovered visit disagree. Confirm arrival/departure before enabling this space.");
        }
        ParkingSpace changed = projectSpace(withState(space, enabled ? ParkingSpaceStatus.FREE : ParkingSpaceStatus.DISABLED,
                space.assignedPlate(), enabled), cache.sessions());
        devices.setSpaceEnabled(id, enabled);
        commit(null, List.of(changed), List.of());
        checkTimeouts();
        updateCapacityAlerts();
    }

    /** Persists patrol messages, deduplicating an already reported anomaly in this visit.
     * 中文：保存巡逻消息，对本次会话已经发布的同类异常去重。
     */
    @Override public synchronized void reportPatrolFinding(PatrolReport report) {
        if (report == null || report.type() == null) return;
        ParkingSession session = cache.byPlate(report.plate()).orElse(null);
        ParkingSpace space = cache.space(report.spaceId());
        Instant at = report.reportedAt() == null ? clock.now() : report.reportedAt();
        if (report.type() != Incident.Type.PATROL_REPORT && session != null)
            publishOnce(session, report.type(), report.note(), space, at);
        else commit(null, List.of(), List.of(incident(report.type(), report.note(), space, report.plate(), at)));
    }

    /** Delegates reporting to B's repository/statistics adapter. 中文：将统计查询交给 B 的仓库适配器。 */
    @Override public synchronized ParkingStatistics getStatistics(Instant from, Instant to) { return repository.loadStatistics(from, to); }

    /** Checks both travel phases and measured parking against the shared clock.
     * 中文：依据统一时钟检查两段行驶和实际停车的超时。
     */
    @Override public synchronized void checkTimeouts() {
        Instant now = clock.now();
        for (ParkingSession session : cache.sessions()) {
            if (session.parkedAt() == null) {
                int expected = layout.travelMinutes(session.entry().entryGateId(), session.assignedSpaceId(), 10);
                if (now.isAfter(session.enteredAt().plus(Duration.ofMinutes(expected * 2L + 2))))
                    publishOnce(session, Incident.Type.DRIVING_TIMEOUT, "DRIVING_TIMEOUT_ENTRY", cache.space(session.assignedSpaceId()), now);
            } else if (session.leftSpaceAt() != null) {
                int expected = layout.gatesFor(session.actualSpaceId(), false).stream()
                        .mapToInt(g -> layout.travelMinutes(g.id(), session.actualSpaceId(), 10)).min().orElse(10);
                if (now.isAfter(session.leftSpaceAt().plus(Duration.ofMinutes(expected * 2L + 2))))
                    publishOnce(session, Incident.Type.DRIVING_TIMEOUT, "DRIVING_TIMEOUT_EXIT", cache.space(session.actualSpaceId()), now);
            } else if (session.parkingDurationUntil(now).compareTo(allowedStay(session)) > 0) {
                ParkingSpace space = cache.space(session.actualSpaceId());
                if (space != null && space.enabled() && space.status() != ParkingSpaceStatus.OVERDUE)
                    commit(null, List.of(withState(space, ParkingSpaceStatus.OVERDUE, space.assignedPlate(), true)), List.of());
                publishOnce(session, Incident.Type.PARKING_TIMEOUT, "PARKING_TIMEOUT", space, now);
            }
        }
    }

    /** Defines the prototype stay limit, including the professional-transport 24-hour ceiling.
     * 中文：定义原型允许停留时间，包括专业运输用户单次 24 小时上限。
     */
    private Duration allowedStay(ParkingSession session) {
        Duration requested = session.entry().expectedDuration() == null ? Duration.ofMinutes(1439) : session.entry().expectedDuration();
        return session.entry().userCategory() == UserCategory.PROFESSIONAL_TRANSPORT && requested.compareTo(Duration.ofHours(24)) > 0
                ? Duration.ofHours(24) : requested;
    }

    /** Derives all affected space values before writing one transition to persistence.
     * 中文：写入一次业务变更前，先推导全部受影响车位的状态。
     */
    private void commitSession(ParkingSession changed, List<Incident> alerts) {
        commit(changed, changedSpaces(changed), alerts);
    }

    private List<ParkingSpace> changedSpaces(ParkingSession changed) {
        List<ParkingSession> sessions = new ArrayList<>(cache.sessions());
        sessions.removeIf(s -> s.id().equals(changed.id()));
        if (changed.exitedAt() == null) sessions.add(changed);
        Set<String> affected = new LinkedHashSet<>();
        affected.add(changed.assignedSpaceId()); affected.add(changed.actualSpaceId());
        List<ParkingSpace> updates = new ArrayList<>();
        for (String id : affected) {
            ParkingSpace previous = cache.space(id);
            if (previous == null) continue;
            if (changed.entry().plate().equals(previous.assignedPlate()))
                previous = withState(previous, previous.enabled() ? ParkingSpaceStatus.FREE : ParkingSpaceStatus.DISABLED, null, previous.enabled());
            updates.add(projectSpace(previous, sessions));
        }
        return updates;
    }

    /** Distinguishes physical occupancy, reservations and disabled spaces in the cache.
     * 中文：在缓存中区分实际占用、预留和停用状态。
     */
    private ParkingSpace projectSpace(ParkingSpace base, List<ParkingSession> sessions) {
        ParkingSession occupant = sessions.stream().filter(s -> base.id().equals(s.actualSpaceId())
                && s.parkedAt() != null && s.leftSpaceAt() == null).findFirst().orElse(null);
        ParkingSession reservation = sessions.stream().filter(s -> base.id().equals(s.assignedSpaceId())
                && (s.leftSpaceAt() == null || s.relocating())).findFirst().orElse(null);
        String plate = occupant != null ? occupant.entry().plate() : base.assignedPlate();
        if (plate == null && reservation != null) plate = reservation.entry().plate();
        ParkingSpaceStatus status = ParkingSpaceStatus.FREE;
        if (occupant != null) status = !base.id().equals(occupant.assignedSpaceId())
                || !SpaceAllocator.permitted(occupant.entry(), base) ? ParkingSpaceStatus.MISPARKED : ParkingSpaceStatus.OCCUPIED;
        else if (base.assignedPlate() != null && sessions.stream().noneMatch(s -> s.entry().plate().equals(base.assignedPlate())))
            status = ParkingSpaceStatus.MISPARKED;
        else if (reservation != null) status = ParkingSpaceStatus.RESERVED;
        return withState(base, base.enabled() ? status : ParkingSpaceStatus.DISABLED, plate, base.enabled());
    }

    /** Writes persistence first and publishes the complete change to the cache second.
     * 中文：先写仓库，再向运行缓存发布完整变更。
     */
    private void commit(ParkingSession session, List<ParkingSpace> spaces, List<Incident> incidents) {
        repository.saveTransition(session, spaces, incidents);
        if (session != null) cache.put(session);
        spaces.forEach(cache::put); incidents.forEach(cache::put);
    }

    /** Counts reserved/occupied places and blocked places containing a vehicle.
     * 中文：统计待停入和已占用车位，也统计停用但仍有车辆的车位。
     */
    private List<ZoneSnapshot> zoneSnapshots() {
        var grouped = cache.spaces().stream().collect(Collectors.groupingBy(ParkingSpace::zoneId));
        return layout.zones().stream().map(zone -> {
            List<ParkingSpace> spaces = grouped.getOrDefault(zone.id(), List.of());
            int used = (int) spaces.stream().filter(s -> s.status() != ParkingSpaceStatus.FREE
                    && (s.status() != ParkingSpaceStatus.DISABLED || s.assignedPlate() != null)).count();
            return new ZoneSnapshot(zone.id(), spaces.size(), used);
        }).toList();
    }

    /** Records threshold bands without generating duplicate startup alerts.
     * 中文：记录初始阈值档位，避免启动时重复告警。
     */
    private void initializeCapacityBands() {
        for (ZoneSnapshot zone : zoneSnapshots()) capacityBands.put(zone.zoneId(), band(zone));
    }

    /** Publishes 80% and 90% crossings; falling below a threshold rearms it.
     * 中文：发布 80% 和 90% 越线告警；低于阈值后重新布防。
     */
    private void updateCapacityAlerts() {
        for (ZoneSnapshot zone : zoneSnapshots()) {
            int previous = capacityBands.getOrDefault(zone.zoneId(), 0), current = band(zone);
            ParkingSpace space = cache.spaces().stream().filter(s -> s.zoneId().equals(zone.zoneId())).findFirst().orElse(null);
            for (int threshold : new int[]{80, 90}) if (space != null && previous < threshold && current >= threshold)
                commit(null, List.of(), List.of(incident(Incident.Type.CAPACITY_WARNING, "CAPACITY_" + threshold, space, null, clock.now())));
            capacityBands.put(zone.zoneId(), current);
        }
    }

    /** Calculates a capacity alert band. 中文：计算容量告警档位。 */
    private int band(ZoneSnapshot zone) { return zone.occupancyPercent() >= 90 ? 90 : zone.occupancyPercent() >= 80 ? 80 : 0; }

    /** Emits at most one anomaly of a phase/type for the current vehicle visit.
     * 中文：对当前会话的同阶段同类异常只发布一次。
     */
    private void publishOnce(ParkingSession session, Incident.Type type, String message, ParkingSpace space, Instant at) {
        boolean exists = cache.incidents().stream().anyMatch(i -> type == i.type() && belongsTo(i, session)
                && (type != Incident.Type.DRIVING_TIMEOUT || Objects.equals(message, i.message())));
        if (!exists) commit(null, List.of(), List.of(incident(type, message, space, session.entry().plate(), at)));
    }

    /** Constructs a timestamped operational incident. 中文：构造带时间戳的运营异常。 */
    private Incident incident(Incident.Type type, String message, ParkingSpace space, String plate, Instant at) {
        return new Incident(UUID.randomUUID().toString(), type, message, space == null ? null : space.zoneId(),
                space == null ? null : space.id(), plate, at, false, cache.byPlate(plate).map(ParkingSession::id).orElse(null));
    }
    /** Associates repeat visits by session ID, with timestamp fallback for older adapters.
     * 中文：按会话编号区分重复来访；旧适配器没有编号时才按时间兜底。
     */
    private boolean belongsTo(Incident incident, ParkingSession session) {
        return incident.sessionId() != null ? incident.sessionId().equals(session.id())
                : session.entry().plate().equalsIgnoreCase(incident.plate()) && !incident.occurredAt().isBefore(session.enteredAt());
    }
    /** Copies the mutable operational fields of a space record. 中文：复制车位记录并替换运行字段。 */
    private ParkingSpace withState(ParkingSpace space, ParkingSpaceStatus status, String plate, boolean enabled) {
        return new ParkingSpace(space.id(), space.zoneId(), space.label(), space.category(), space.accessible(), space.charging(), enabled, status, plate);
    }
    /** Normalizes optional user input. 中文：统一处理可选用户输入。 */
    private String text(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    /** Returns a rejected entrance without identifiers. 中文：返回不含分配编号的拒绝入场结果。 */
    private EntryResult rejected(String message) { return new EntryResult(false, null, null, null, message); }
    /** Returns a closed-barrier settlement result. 中文：返回禁止出口放行的结算结果。 */
    private SettlementResult refused(String id) { return new SettlementResult(id, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false, false); }

    /** Checks only equipment relevant to the gate direction. 中文：只检查相应通行方向使用的设备。 */
    private boolean gateOnline(String id, boolean entry) {
        return devices.queryDevices().stream().noneMatch(d -> Objects.equals(id, d.gateId()) && !d.online()
                && d.kind() != DeviceSnapshot.Kind.PAYMENT_TERMINAL
                && (entry || d.kind() != DeviceSnapshot.Kind.ENTRY_TERMINAL));
    }

    /** Compares camera plates using the same normalization as entrance checks.
     * 中文：按入口相同的归一化方式比较摄像头车牌。
     */
    private boolean samePlate(String first, String second) {
        return first == null ? second == null : second != null && first.trim().equalsIgnoreCase(second.trim());
    }

    /** Distinguishes disabled reservations from disabled physical occupants.
     * 中文：区分停用车位上的预留车辆和实际占用车辆。
     */
    private boolean hasPhysicalOccupant(ParkingSpace space) {
        return cache.sessions().stream().anyMatch(s -> space.id().equals(s.actualSpaceId())
                && s.parkedAt() != null && s.leftSpaceAt() == null)
                || space.assignedPlate() != null && cache.byPlate(space.assignedPlate()).isEmpty();
    }

    /** Saves an immutable cache and simulator-device checkpoint through the configured store.
     * 中文：通过配置的存储器保存不可变缓存和模拟设备检查点。
     */
    @Override public synchronized void saveSnapshot() {
        try {
            Instant now = clock.now();
            snapshots.save(new ParkingStateSnapshot(now, cache.spaces(), cache.sessions(), cache.incidents(),
                    devices.querySpaceStatus().stream().map(s -> new SpaceSensorState(s.spaceId(), s.enabled(), s.occupied(), s.plate())).toList(),
                    layout, devices.queryDevices(),repository.loadEmployeeBills()));
            lastSavedAt = now; backupError = null;
        } catch (RuntimeException failure) { backupError = failure.getMessage(); throw failure; }
    }

    /** Validates the checkpoint before recovery and compares it with current device reports.
     * 中文：恢复前校验检查点，再核对设备当前报告。
     */
    @Override public synchronized void restoreSnapshot() {
        if(repository.isPersistent()) {
            cache.replace(repository.loadSpaces(),repository.loadActiveSessions(),repository.loadRecentIncidents(Integer.MAX_VALUE));
            restoredAt=clock.now();restoredSessions=cache.sessions().size();
            initializeCapacityBands();reconcileDeviceState();return;
        }
        snapshots.load().ifPresent(saved -> {
            validateSnapshot(saved);
            repository.restoreState(saved);
            cache.replace(saved.spaces(), saved.sessions(), saved.incidents());
            lastSavedAt = saved.savedAt(); restoredAt = clock.now(); restoredSessions = saved.sessions().size();
            initializeCapacityBands();
            reconcileDeviceState();
        });
    }

    /** Refuses a checkpoint whose airport or active references no longer match.
     * 中文：拒绝机场资料或活动引用不匹配的检查点。
     */
    private void validateSnapshot(ParkingStateSnapshot saved) {
        Set<String> expected = layout.spaces().stream().map(AirportLayout.Space::id).collect(Collectors.toSet());
        Set<String> actual = saved.spaces().stream().map(ParkingSpace::id).collect(Collectors.toSet());
        if (!expected.equals(actual) || saved.spaces().size() != expected.size()
                || saved.airportLayout() != null && (!layout.id().equals(saved.airportLayout().id())
                    || !layout.spaces().equals(saved.airportLayout().spaces())
                    || !layout.gateDistances().equals(saved.airportLayout().gateDistances())))
            throw new IllegalStateException("The snapshot belongs to a different airport layout.");
        for (ParkingSpace s : saved.spaces()) {
            AirportLayout.Space definition = layout.space(s.id());
            if (!definition.zoneId().equals(s.zoneId()) || definition.category() != s.category()
                    || definition.accessible() != s.accessible() || definition.charging() != s.charging())
                throw new IllegalStateException("Snapshot space definitions do not match the current airport.");
        }
        Set<String> plates = new HashSet<>(), ids = new HashSet<>();
        for (ParkingSession s : saved.sessions()) {
            if (s.exitedAt() != null || !expected.contains(s.assignedSpaceId())
                    || s.actualSpaceId() != null && !expected.contains(s.actualSpaceId())
                    || !plates.add(s.entry().plate().toUpperCase(Locale.ROOT)) || !ids.add(s.id()))
                throw new IllegalStateException("Invalid active-session references in the snapshot.");
        }
    }

    /** Quarantines discrepancies rather than guessing a parking time or discarding a visit.
     * 中文：状态冲突时停用并告警，不猜测停车时间或丢弃会话。
     */
    @Override public synchronized void reconcileDeviceState() {
        for(var device:devices.queryDevices())if(!device.online())selfTestDevice(device.id());
        Map<String, DeviceSpaceStatus> reported = devices.querySpaceStatus().stream()
                .collect(Collectors.toMap(DeviceSpaceStatus::spaceId, s -> s, (a, b) -> b));
        Set<String> parked = cache.sessions().stream().filter(s -> s.parkedAt() != null && s.leftSpaceAt() == null)
                .map(ParkingSession::actualSpaceId).collect(Collectors.toSet());
        Set<String> activePlates = cache.sessions().stream().map(s -> s.entry().plate()).collect(Collectors.toSet());
        Set<String> failed = devices.queryDevices().stream().filter(d -> d.spaceId() != null && !d.online())
                .map(DeviceSnapshot::spaceId).collect(Collectors.toSet());
        for (ParkingSpace space : cache.spaces()) {
            DeviceSpaceStatus report = reported.get(space.id());
            boolean physical = parked.contains(space.id()) || space.assignedPlate() != null && !activePlates.contains(space.assignedPlate());
            if (report != null && report.enabled() == space.enabled() && report.occupied() == physical
                    && (!space.enabled() || !failed.contains(space.id()))
                    && (!physical || samePlate(report.plate(), space.assignedPlate()))) continue;
            String evidence = !physical && report != null && report.occupied() && text(report.plate()) != null
                    ? report.plate().trim().toUpperCase(Locale.ROOT) : space.assignedPlate();
            String message="RECOVERY_DEVICE_MISMATCH: verify vehicle and sensor.";
            boolean already=cache.incidents().stream().anyMatch(i->i.type()==Incident.Type.DEVICE_FAILURE&&space.id().equals(i.spaceId())
                    &&message.equals(i.message())&&!i.resolved());
            commit(null, List.of(withState(space, ParkingSpaceStatus.DISABLED, evidence, false)),
                    already?List.of():List.of(incident(Incident.Type.DEVICE_FAILURE,message,space,evidence,clock.now())));
            devices.setSpaceEnabled(space.id(), false);
        }
        updateCapacityAlerts();
    }

    /** Reports backup health to the native console. 中文：向原生控制台提供备份健康信息。 */
    @Override public synchronized RecoveryStatus getRecoveryStatus() {
        return new RecoveryStatus(lastSavedAt, restoredAt, restoredSessions, snapshots.description(), backupError);
    }
}
