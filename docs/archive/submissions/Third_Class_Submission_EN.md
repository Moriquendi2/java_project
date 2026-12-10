## Framework Plan — Task Checklist and Assignment

**Team 7:** Hao Yang, Zexuan Li, Haolin Chen  
**Date:** 29 November 2026  
**Stage:** Framework stage — planned work

> **Planning baseline:** The package structure, class skeletons, shared data models, and interface signatures are in place. Feature implementation and testing remain to be completed.

**Technical requirements:** Use pure Java, a native Swing interface, and JDBC to access MySQL. Use meaningful package names and add comments to the code.



## 1. Task Checklist

- [ ] **T01 Shared framework:** Define domain models, parking states, events, and replaceable service interfaces. Keep core business logic separate from device and simulation modules.
  > **Implementation idea:** Use `core.domain` for domain records and define interfaces such as `ParkingRepository`, `DeviceGateway`, and `Clock` in `core.port`. Have the business service depend on these interfaces, then wire concrete implementations in the application entry point.
- [ ] **T02 Initial data import:** On first deployment, import zones, terminals, gates, spaces, categories, special attributes, and distance data from a structured text file, then write them to MySQL.
  > **Implementation idea:** Choose a simple JSON or XML format and parse it with JDK facilities. Validate required fields and counts, write the data in JDBC batches, and use a database marker to detect completed initialization so the import does not run again on every start.
- [ ] **T03 Flight and user lookup:** Resolve the destination from the current flight, terminal, or airline; identify subscriptions and user categories; verify eligibility for accessible spaces; provide a fallback when information is missing.
  > **Implementation idea:** Put flight, user, and subscription lookups behind repository methods. Look up the category and eligibility by license plate or subscription card. Try the flight, terminal, and airline details in order; if all are missing, use an explainable fallback such as an occasional user and a default zone.
- [ ] **T04 Space allocation and routes:** Match spaces to vehicle type, size, and special needs; consider flight urgency and length of stay; assign stays over 3 days to long-stay spaces; spread out arriving vehicles; provide routes from the entrance and to the exit.
  > **Implementation idea:** First filter for enabled, free spaces that match category, accessibility, and charging needs. Rank the candidates by long-stay needs, flight urgency, and zone load. Use configured adjacency data or route tables to produce routes from the gate to a space and from the space to an exit.
- [ ] **T05 Sessions and live cache:** Reserve spaces atomically; track the allocated space, the space actually occupied, and state changes; record actual parking time separately from gate travel time.
  > **Implementation idea:** Use a `synchronized` critical section in the core service around the full “check space — reserve — save session” operation, so concurrent requests cannot allocate the same space. For a small system, locking the allocation method is enough. Use `ParkingSession` to record entry, actual parking, vacating, and exit times separately.
- [ ] **T06 Billing and payment:** Implement tiered hourly rates (under 24 hours), daily rates (1 to 3 days), a fixed weekly rate, and combined rates beyond one week, along with discounts, fines, and monthly plans. Support digital payment and automatic charges. Charge only for the time a space is actually occupied; do not accept cash.
  > **Implementation idea:** Pass actual parking duration, user category, subscription details, and fines to the billing service. Calculate the hourly, daily, and weekly parts before applying discounts. Use a payment adapter with a single success/failure result; allow the gate to open only after successful settlement, and save a fee breakdown for review.
- [ ] **T07 Incidents and capacity management:** Detect misparking, accessible-space violations, driving and parking timeouts, and device failures; notify the control center and patrol staff; issue an alert at 80% occupancy and stop allocating spaces in that zone at 90%; support enabling and disabling spaces.
  > **Implementation idea:** Send device events and scheduled checks through the core service, which creates and saves incidents with the relevant details. Calculate each zone’s occupied share; at the thresholds, raise an alert or remove that zone from allocation candidates. Update both the repository and device gateway when a space is enabled or disabled.
- [ ] **T08 Persistence and statistics:** Save traffic, allocations, actual parking, incidents, and settlement records. Provide time-based occupancy, daily and monthly terminal visits, and average travel times from entrance to space and from space to exit.
  > **Implementation idea:** Use parameterized SQL in the JDBC implementation of `ParkingRepository` to save sessions, incidents, and settlements. Aggregate records within the requested time range using consistent counting rules, then return a statistics object for the control center to display.
- [ ] **T09 Backup and recovery:** Save the live cache regularly; restore sessions and space states after restart; reconcile device reports; recover after an unexpected JVM stop.
  > **Implementation idea:** Package spaces, active sessions, and unresolved events in a `ParkingStateSnapshot`, then have `SnapshotStore` write it to a file on a schedule. On startup, restore the snapshot first, query device states, and record any mismatches.
- [ ] **T10 Device simulation:** Simulate gates, cameras, sensors, and payment terminals; report arrivals, departures, and self-check failures; receive gate-open and space enable/disable commands through a replaceable adapter.
  > **Implementation idea:** Use `DeviceGateway` as the device boundary and provide an in-memory adapter that stores simulated gate and space states. Have scenarios send events to the business service; let the adapter apply commands returned by the service.
- [ ] **T11 Scenarios and time:** Configure concurrent user count, arrival rate, zone distribution, stay duration, and incident rate. Use one adjustable clock to drive scenarios.
  > **Implementation idea:** Store scenario settings as configuration and use one `ExecutorService` to schedule vehicle requests. Avoid creating a separate thread for each vehicle. Shut down the executor when a scenario ends, and inject the shared `Clock` to support accelerated time.
- [ ] **T12 Native Swing control center:** Show occupancy and space states in real time: gray for free, flashing green for reserved, green for occupied, red for misparked, orange for overdue, and black for disabled. Provide details, patrol messages, and controls.
  > **Implementation idea:** Build map controls from the space model and use a state-to-color mapping. Refresh data in the background, but apply all UI changes through `SwingUtilities.invokeLater` on the event dispatch thread (EDT) so background threads do not modify Swing components directly.
- [ ] **T13 Integration and testing:** Integrate all modules and verify the full parking flow, concurrent allocation, billing boundaries, incident scenarios, time acceleration, and crash recovery.
  > **Implementation idea:** First integrate with the in-memory repository, simulated devices, and a fixed clock, then connect JDBC. Cover the entry-to-exit flow, multiple requests competing for the last space, the 24-hour and weekly billing boundaries, and state before and after recovery.
- [ ] **T14 Documentation and delivery:** Prepare the README, source and resource ZIP files, executable JAR, MySQL script, and final PDF report. Plan a 15–18 minute Youku presentation, with each member speaking for 5–6 minutes.
  > **Implementation idea:** Document the JDK, MySQL, driver, database import, and launch command in the README. Package source and runtime resources separately, confirm the JAR starts and the SQL imports, and assign presentation sections in advance.

**Required discount rules:** Subscribers receive a 20% discount. Airport employees receive a 50% discount for stays under 24 hours. Airline staff receive a 50% discount for all stay durations. Professional transport users pay a fixed monthly fee and may not stay longer than 24 hours per visit.



## 2. Task Assignment

Implementation is divided into three modules. All members coordinate shared interfaces and module integration.

| Member | Task IDs | Main responsibilities |
| --- | --- | --- |
| A — Zexuan Li | T01, T04, T05, T07, T09 | **Parking core and recovery.** Define shared contracts; implement space allocation, routes, sessions, live cache, incident and capacity rules, checkpoints, and state reconciliation after restart. |
| B — Haolin Chen | T02, T03, T06, T08 | **Billing and data.** Implement rates, discounts, fines, and settlement; handle MySQL/JDBC, initial data import, flight and user lookups, history, statistics, and the statistics panel. |
| C — Hao Yang | T10, T11, T12 | **Simulation and live control center.** Implement device adapters, configurable scenarios, the shared adjustable clock, Swing UI, live alerts, patrol messages, and space controls. |
| All members | T13, T14 | Agree on interface changes, integrate modules, complete end-to-end checks, write project documents, and prepare each member’s presentation section. |

### Coordination Rules

- **A / B:** A provides actual parking periods and incident records. B calculates fees, discounts, and fines, then returns a settlement decision. A uses that result to decide whether the vehicle may exit.
- **A / C:** C sends device events to A; A returns allocation results and state updates. The device simulator communicates with the business core through shared interfaces.
- **Time:** C provides the shared `Clock` implementation for core rules, billing, and scenarios. All modules use this time source for simulated deadlines.
- **Interface and UI ownership:** By team agreement, A maintains shared domain models and service contracts. B provides the statistics panel, and C integrates it into the Swing main window.

### Planned Validation Responsibilities

| Member | Acceptance goals |
| --- | --- |
| A — Zexuan Li | Concurrent requests never reserve the same space; actual parking duration is correct; incident and zone capacity rules work; sessions and spaces recover after a crash. |
| B — Haolin Chen | Rate and discount boundaries and payment results are correct; imported data and history can be read back; statistics match known sample data. |
| C — Hao Yang | Normal and incident scenarios can be replayed; devices follow commands; all modules use accelerated time consistently; the control center reflects core events and operations. |

**Joint integration goal:** Entry → space allocation → parking → vacating the space → settlement → exit, followed by a crash and restart recovery demonstration.

**Planned small improvements:** A can explain why a space was allocated; C can provide scenario presets and Chinese/English UI text.

## 3. Class Structure

The Java domain model and data access interfaces are backed by the relational tables in `db.sql`. The database has 15 tables, grouped by purpose:

- **Site layout:** `PARKING_ZONE`, `PARKING_SPACE`, `TERMINAL`, and `GATE` describe the parking site and its facilities. `SPACE_TERMINAL` and `SPACE_GATE` store distances from spaces to terminals and gates.
- **Flights and users:** `AIRLINE` and `FLIGHT` store airline and flight data. `VEHICLE` and `MEMBERSHIP` store vehicles and subscription or user eligibility.
- **Parking records:** `PARKING_SESSION` is the main record for each visit. `SESSION_FLIGHT` links related flights, `SPACE_STAY` records sensor-confirmed periods in actual spaces, `SETTLEMENT` stores payments, and `INCIDENT` stores incidents and patrol reports.

Primary and foreign keys connect the tables. `SPACE_TERMINAL`, `SPACE_GATE`, and `SESSION_FLIGHT` use composite primary keys for many-to-many relationships. A session keeps its allocated space separate from actual stays, which allows the system to track misparking, relocation, and billable parking time. Unique and check constraints prevent duplicate active vehicle/space assignments and prevent gate authorization after an unsuccessful settlement.

```mermaid
erDiagram
    PARKING_ZONE ||--o{ PARKING_SPACE : contains
    PARKING_SPACE ||--o{ SPACE_TERMINAL : distance_to
    TERMINAL ||--o{ SPACE_TERMINAL : walking_route
    PARKING_SPACE ||--o{ SPACE_GATE : distance_to
    GATE ||--o{ SPACE_GATE : driving_route
    AIRLINE ||--o{ FLIGHT : operates
    TERMINAL ||--o{ FLIGHT : scheduled_at
    VEHICLE ||--o{ PARKING_SESSION : visits
    MEMBERSHIP o|--o{ PARKING_SESSION : qualifies
    PARKING_SPACE ||--o{ PARKING_SESSION : allocated_to
    TERMINAL ||--o{ PARKING_SESSION : destination
    AIRLINE o|--o{ PARKING_SESSION : declared_airline
    GATE ||--o{ PARKING_SESSION : entry_gate
    GATE o|--o{ PARKING_SESSION : exit_gate
    PARKING_SESSION ||--o{ SESSION_FLIGHT : linked_flight
    FLIGHT ||--o{ SESSION_FLIGHT : linked_session
    PARKING_SESSION ||--o{ SPACE_STAY : actual_stays
    PARKING_SPACE ||--o{ SPACE_STAY : occupied_by
    PARKING_SESSION ||--o{ SETTLEMENT : charged
    PARKING_SESSION o|--o{ INCIDENT : reported_for
    PARKING_SPACE o|--o{ INCIDENT : occurs_at
    PARKING_ZONE o|--o{ INCIDENT : occurs_in
```
