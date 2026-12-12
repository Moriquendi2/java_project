<!-- Team 7: Hao Yang, Zexuan Li, Haolin Chen. -->
# MIA Parking Management System

## 1. Purpose and architecture

A plain Java 21 and Swing prototype for assigning airport parking spaces,
following vehicles and devices, settling visits, and recovering operations.
Installation commands, MySQL credentials and airport selection are in
[README.txt](README.txt). This guide describes the implemented application;
it is separate from the team's unchanged project-report.docx.

| Package | Responsibility |
| --- | --- |
| `mia.parking.app` | Application startup, mode selection, runtime and shutdown |
| `core`, `core.domain` | Allocation, sessions, actual stays, billing and recovery coordination |
| `core.port` | Repository, device, clock, snapshot and settlement contracts |
| `infrastructure.persistence` | Airport XML, JDBC operations, memberships and reports |
| `infrastructure.recovery`, `infrastructure.time` | Checkpoints and shared time implementations |
| `simulation.device`, `simulation.scenario` | Simulated sensors, gates, payments, traffic and airport fixtures |
| `ui` | Ten Swing pages and immediate English/Chinese switching |

The core communicates through interfaces. Simulated devices and traffic are
separate from business rules; a real deployment would need real device/payment
adapters and an appropriate clock. MySQL Connector/J is the external dependency.

## 2. Airports, modes and initialization

MIA (`MIA-01`) has six halls, three zones, 144 spaces and three shared entry/exit
gates. Regional (`REG-02`) has two terminals, four zones, 96 spaces, two entry
gates, two exit gates and one shared gate. Served terminals and walking/driving
distances associate spaces with destinations and gates.

Memory mode starts with a code-defined airport fixture and reads its matching
XML for tariffs and memberships. Active state can be recovered from a local
checkpoint. SQL mode creates tables through db.sql, then imports the selected
airport XML once into an empty site. Later starts use the stored layout and
business records, so changing --site does not change an existing installation.
There is no automatic SQL-to-memory fallback. See README for separate databases
and checkpoint directories when trying both airports.

## 3. Allocation and a guided visit

Allocation checks user/space category, routes, vehicle needs, accessibility,
charging and long-stay requirements. It uses flight/destination information
and spreads simultaneous arrivals. A zone warns at 80% occupancy and stops
new allocations at 90%, resuming when capacity becomes available.

For a first manual demonstration:

1. Start memory mode with a new --data-dir and leave automatic traffic paused.
2. Open Vehicle Flow. Enter a unique plate, choose an occasional user, vehicle
   type, an available terminal, entry/exit gates and expected stay. Leave the
   membership ID empty. In memory mode, DEMO208, DEMO-LATE and DEMO-ARR are
   sample flight references; their destination is the first terminal.
3. Submit the entry request and note the assigned space and route. Confirm
   parking in that space using the vehicle controls. The sensor confirmation
   begins billable parking time; assignment alone does not.
4. Advance simulated time with the simulation controls. Pause again to inspect
   the dashboard, selected vehicle and current quote in Fees & Settlement.
5. Confirm leaving the space and arrival at the exit. Leaving the space stops
   parking time. In Fees & Settlement select the vehicle, exit gate and a
   supported payment method, then settle and exit. A failed simulated payment
   retains the visit for retry and does not open the barrier.
6. Inspect settlement/history and statistics. Use a new plate for the next
   visit; an already active plate cannot start another concurrent visit.

Start automatic traffic from Dashboard or Simulation for larger demonstrations.
Recovered/manual inbound trips can continue travelling when simulation runs;
manual visits still require their manual departure/settlement actions. A paused
simulation permits deliberate manual events and stepping. The single-car
exercise can change simulator parameters/pause state; check the current status
before continuing an automatic demonstration.

## 4. Pages and operations

| Page | Operations |
| --- | --- |
| Dashboard | Airport map, vehicle movement, occupancy, alerts, traffic controls and selected-space details |
| Zones & Spaces | Space inventory, filters, activation and idle memory-layout editing |
| Cameras & Sensors | Device status, faults, self-tests and restart controls |
| Simulation | Traffic, time speed, anomaly settings and simulated payment outcomes |
| Vehicle Flow | Entry registration and manual parking/travel/exit events |
| Security | Incidents, patrol reports, investigation and correction |
| Backup & Recovery | Save status, immediate checkpoint and recovery/device checks |
| Fees & Settlement | Quotes, exit settlement, records and employee monthly bills/details/retries |
| Users & Subscriptions | Create/edit memberships, validity and enable/disable status |
| Logs & Statistics | Operational events, occupancy, terminal visits and driving-time reports |

The language dropdown switches all pages without restarting. Layout changes
require paused traffic and no active visits; interactive layout editing is
available in memory mode. Membership IDs cannot be renamed/deleted: disable
instead. Changes affect future entries, retaining an admitted visit's category.
Memory membership changes and completed history are run-only; SQL retains them.

## 5. Billing and memberships

Only sensor-confirmed occupied intervals are charged, including time in a
wrong space; driving and gaps between occupied intervals are excluded.
XML tariffs give cumulative hourly/daily tiers and a weekly price. Under 24
hours, round up to a started hour; exactly 24 hours uses the daily tariff.
Up to three days uses daily tiers. Above three days and below a week uses the
three-day amount plus started extra days, capped at the week price. Complete
weeks and the remaining short stay are then combined.

MIA base examples: 90 minutes = 20.00; 24 hours = 50.00; four days = 160.00;
one week = 180.00; two weeks plus two days = 440.00. Regional has its own rates.

| User | Settlement policy |
| --- | --- |
| Occasional | Full base fee; card, mobile or subscription-card payment at exit |
| Subscriber | 20% base-fee discount, automatic simulated debit |
| Airport employee | 50% base-fee discount strictly below 24 hours; monthly accounting |
| Airline staff | 50% base-fee discount for any duration; automatic simulated debit |
| Professional transport | Active pass required; visits up to 24 billable hours covered; monthly simulated pass debit |

Professional passes are charged once per membership and UTC calendar month,
only after successful admission, not when previewing eligibility. Sample monthly
amounts are 300.00 (MIA) and 240.00 (Regional). Above 24 hours, the visit loses
included parking and pays the full tariff plus the applicable overstay fine.
Use membership IDs and validity dates in the matching XML or create a membership
in Users & Subscriptions. Sample memberships are time limited; check the current
simulation time. Preview is not payment and never creates a monthly charge.

Prototype fines: unresolved wrong-space parking 75.00; unauthorized accessible
use 150.00 (even after correction); overstay 100.00. Each category is applied at
most once per visit; categories may add together. Discounts do not reduce fines.
Cash is refused. Device faults and driving-time alerts do not themselves add
these parking fines. Tariff values are in config/mia.xml and config/regional.xml.

Airport employees leave with a monthly receivable. Each visit's entire fee and
fines belong to its UTC exit month, without splitting a cross-month stay. The
current month accumulates; startup and five-second maintenance collect closed
months through simulated debit. Failed bills retain their frozen visit details
and failure reason for manual retry in Fees & Settlement. Paid bills are not
charged again. Changing a membership does not recalculate old charges.

## 6. Reliability and persistence

Business checkpoints are saved every five real seconds and on normal close.
Independent simulated-device snapshots preserve physical evidence before
related business events. On restart the system reconciles sessions, occupancy
and devices; conflicts retain evidence, disable affected spaces and raise alerts.
SQL recovery uses committed records rather than overwriting them from a stale
cache. Restarted automatic traffic is paused for operator inspection.

Self-test detects trouble; it does not repair a failed device or automatically
re-enable its spaces. Restart the device, confirm the physical situation and
explicitly enable a safe space. A corrupted snapshot is an error, not an empty
car park. Keep the business and devices- snapshots together with their site.
Snapshots are written to runtime/ directly beside project.jar, separate from
config/. --data-dir can select an independent directory. The clean submission
has no runtime snapshots or real database credentials.

## 7. Prototype boundaries

Payments, plate reading, gates and sensors are simulated. The prototype is a
single application instance per site/database and recovery directory. It does
not migrate memory history into SQL or provide an in-window database switch.
The report document and final PDF/video submission are the team's responsibility;
this guide does not claim those deliverables are complete.
