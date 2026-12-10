## Framework Plan - List of Tasks and Task Assignment

> **Team 7:** Hao Yang, Zexuan Li, Haolin Chen  



## 1. List of Tasks

| ID | Task | Requirements to implement |
| --- | --- | --- |
| T01 | Shared framework | Define domain models, parking states, events, and replaceable service interfaces. Keep core logic separate from devices and simulation. |
| T02 | Airport XML configuration and initialization | Define and document a simple XML format for airport layout and base rates. At first deployment, parse zones, hall/terminal links, gates and their types, space counts/categories/features, distances, and hourly/daily/weekly rate tiers into Java data and MySQL. Do not hard-code airport-specific values. Do not re-import on ordinary restarts; switching airports requires stopping the app, resetting/rebuilding the current airport data, and initializing from another XML. |
| T03 | Flight and user lookup | Resolve destinations from current flights, terminals, or airlines; identify subscriptions and user categories; verify accessibility eligibility; and provide a fallback when information is missing. |
| T04 | Allocation and routes | Match vehicle type, dimensions, and special needs; use flight urgency and duration; direct stays over 3 days to long-term spaces; spread arrivals; and return entry and exit routes. |
| T05 | Sessions and live cache | Reserve spaces atomically; track assigned versus actual spaces and state changes; record physical parking intervals separately from gate travel. |
| T06 | Billing and payment | Read configured hourly, daily, and weekly base-rate tiers from the initialized airport data; implement applicable tariff selection, discounts, fines, and monthly plans in the billing rules. Support digital payment and automatic debit; charge only for occupied time and accept no cash. |
| T07 | Anomalies and capacity | Detect misparking, accessible-space violations, driving and parking timeouts, and device faults; alert control and patrol staff; warn at 80%; suspend zone allocation at 90%; and support space enable and disable. |
| T08 | Persistence and statistics | Store traffic, assignments, physical stays, incidents, and settlements. Provide occupancy over time, daily and monthly terminal visits, and average entry-to-space and space-to-exit times. |
| T09 | Backup and recovery | Periodically save live cache state; restore sessions and spaces after restart; reconcile device reports; and support recovery after an abrupt JVM stop. |
| T10 | Device simulation | Simulate gates, cameras, sensors, and payment terminals; report arrivals, departures, and self-test faults; and receive open, enable, and disable commands through replaceable adapters. |
| T11 | Scenarios and time | Configure concurrent users, arrival frequency, zone distribution, stay lengths, and incident frequency. Drive scenarios with one shared, adjustable clock. |
| T12 | Native Swing console | Show live occupancy and space states: gray for free, flashing green for reserved, green for occupied, red for misparked, orange for overdue, and black for disabled. Build the overview, zone selector, and space view from the initialized airport data so the number and names of zones/spaces are not fixed in code. Add details, patrol messages, and controls. |
| T13 | Integration and testing | Connect all modules and verify the complete visit flow, concurrent allocation, billing boundaries, abnormal scenarios, time acceleration, and crash recovery. Also verify first-run XML import, restart without duplicate initialization, invalid-config handling without partial airport data, and airport switch by resetting and loading a structurally different XML; confirm the overview reflects the new layout without code changes. |
| T14 | Documentation and delivery | Prepare the plain-text `readme`, source and resource ZIPs, executable JAR, MySQL script, and final PDF report. Include member names and IDs, video link, requested project statistics, individual time spent, collaboration/division of work, AI use, personal difficulty/course feedback, and honest reflections. Produce a 15–18 minute Youku demo in English, with each member speaking about 5–6 minutes and at least about 10 minutes of live product demonstration; review audio and screen clarity before submission. |

**Required discount rules:** Subscribers receive 20% off. Airport employees receive 50% off for stays under 24 hours. Airline staff receive 50% off at any duration. Professional transport users pay a monthly flat fee, with each stay limited to 24 hours.



## 2. Task Assignment

Implementation work is divided into three modules. All members coordinate shared interfaces and integration.

| Member | Task IDs | Primary responsibility |
| --- | --- | --- |
| A - Zexuan Li | T01, T04, T05, T07, T09 | **Parking core and recovery.** Define shared contracts; implement allocation, routes, sessions, live cache, anomaly and capacity rules, checkpoints, and restart reconciliation. |
| B - Haolin Chen | T02, T03, T06, T08 | **Billing and data.** Implement airport XML parsing and first-deployment initialization, MySQL/JDBC, flight and user lookup, configured base rates and billing rules, history, statistics, and the statistics panel. Coordinate database reset/reinitialization behavior with A. |
| C - Hao Yang | T10, T11, T12 | **Simulation and live console.** Implement device adapters, configurable scenarios, the shared adjustable clock, Swing screens whose zone/space overview is generated from loaded airport data, live alerts, patrol messages, and space controls. |
| All three members | T13, T14 | Agree on interface changes, integrate modules, carry out end-to-end tests, document the project, and prepare each member's demo segment. |

### Coordination Rules

- **A / B:** A supplies actual parking intervals and anomaly records. B calculates charges, discounts, and fines and returns the settlement decision. A controls exit authorization based on that result.
- **A / C:** C sends device events to A; A returns allocation results and state updates. The device simulator and business core communicate through shared interfaces.
- **Time:** C provides one `Clock` interface implementation for core rules, billing, and scenarios. Modules use this shared time source for all simulated business deadlines.
- **Interface and UI ownership:** A maintains shared domain and service contracts after team agreement. B provides the statistics panel; C integrates it into the main Swing window.
- **Airport configuration:** B owns the XML format, parser, and first-deployment database import. A and B agree on the persisted airport-data contract; C consumes the loaded data through shared service/repository types and builds the variable overview from it. Airport switching in this prototype means an explicit stop, database reset/rebuild, and import of a different XML, not an in-session switch.
- **Configured rates:** XML supplies airport-specific base-rate tiers and amounts. B implements how those rates combine with required discounts, fines, and user categories; those business rules are not encoded as airport XML policy.

### Planned Verification Responsibilities

| Member | Acceptance target |
| --- | --- |
| A - Zexuan Li | Concurrent requests cannot reserve the same space; physical parking duration is correct; anomalies and zone limits work; sessions and spaces can be restored after a crash. |
| B - Haolin Chen | XML layout and base-rate values are imported correctly; repeat startup does not duplicate airport data; invalid XML fails clearly without partial initialization; rate/discount boundaries and payment outcomes are correct; history and statistics match known sample records. |
| C - Hao Yang | Normal and abnormal scenarios are repeatable; devices obey commands; accelerated time is shared consistently; console states and controls reflect core events; a second airport XML changes the visible zones/spaces without code edits. |

**Joint integration target:** Entry - allocation - parking - leaving the space - settlement - exit, followed by a crash and restart demonstration.

**Planned small refinements:** A can explain allocation choices; C can provide scenario presets and Chinese/English interface text.
