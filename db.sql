-- Team 7: Hao Yang, Zexuan Li, Haolin Chen.
-- MySQL schema and repeatable initial data for MIA Parking.
-- Also upgrades existing installations without resetting airport or business records.
-- 中文：统一初始化与无损升级入口，可重复执行；已有机场不会重新导入演示资料。

-- Create and select the database used by the example.
CREATE DATABASE IF NOT EXISTS mia_parking
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_0900_ai_ci;

USE mia_parking;

-- Site layout and routing distances.
CREATE TABLE IF NOT EXISTS PARKING_ZONE (
    zone_id VARCHAR(20) NOT NULL,
    zone_name VARCHAR(100) NOT NULL,
    description VARCHAR(255) NOT NULL DEFAULT '',
    capacity INT UNSIGNED NOT NULL DEFAULT 0,
    PRIMARY KEY (zone_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS TERMINAL (
    terminal_id VARCHAR(20) NOT NULL PRIMARY KEY,
    terminal_name VARCHAR(100) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS GATE (
    gate_id VARCHAR(20) NOT NULL PRIMARY KEY,
    gate_type ENUM('ENTRY', 'EXIT', 'BOTH') NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS PARKING_SPACE (
    space_id VARCHAR(32) NOT NULL PRIMARY KEY,
    zone_id VARCHAR(20) NOT NULL,
    aisle_code VARCHAR(20) NOT NULL,
    space_number VARCHAR(20) NOT NULL,
    label VARCHAR(100) NOT NULL,
    space_type ENUM('GENERAL', 'MOTORCYCLE', 'EMPLOYEE_RESERVED',
                    'AIRLINE_RESERVED', 'COMMERCIAL', 'PROFESSIONAL_TRANSPORT') NOT NULL,
    long_stay BOOLEAN NOT NULL DEFAULT FALSE,
    `accessible` BOOLEAN NOT NULL DEFAULT FALSE,
    ev_charging BOOLEAN NOT NULL DEFAULT FALSE,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    UNIQUE KEY uq_space_location (zone_id, aisle_code, space_number),
    KEY idx_space_allocation (zone_id, enabled, space_type, long_stay),
    FOREIGN KEY (zone_id) REFERENCES PARKING_ZONE (zone_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS SPACE_TERMINAL (
    space_id VARCHAR(32) NOT NULL,
    terminal_id VARCHAR(20) NOT NULL,
    walking_distance_m INT UNSIGNED NOT NULL,
    PRIMARY KEY (space_id, terminal_id),
    KEY idx_terminal_distance (terminal_id, walking_distance_m),
    FOREIGN KEY (space_id) REFERENCES PARKING_SPACE (space_id),
    FOREIGN KEY (terminal_id) REFERENCES TERMINAL (terminal_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS SPACE_GATE (
    space_id VARCHAR(32) NOT NULL,
    gate_id VARCHAR(20) NOT NULL,
    driving_distance_m INT UNSIGNED NOT NULL,
    PRIMARY KEY (space_id, gate_id),
    FOREIGN KEY (space_id) REFERENCES PARKING_SPACE (space_id),
    FOREIGN KEY (gate_id) REFERENCES GATE (gate_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Flight occurrences, vehicle identification and subscription eligibility.
CREATE TABLE IF NOT EXISTS AIRLINE (
    airline_id VARCHAR(20) NOT NULL PRIMARY KEY,
    airline_name VARCHAR(100) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS FLIGHT (
    flight_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    airline_id VARCHAR(20) NOT NULL,
    terminal_id VARCHAR(20) NOT NULL,
    flight_number VARCHAR(20) NOT NULL,
    direction ENUM('ARRIVAL', 'DEPARTURE') NOT NULL,
    scheduled_at DATETIME(6) NOT NULL,
    UNIQUE KEY uq_flight_occurrence (flight_number, direction, scheduled_at),
    KEY idx_airline_schedule (airline_id, scheduled_at),
    FOREIGN KEY (airline_id) REFERENCES AIRLINE (airline_id),
    FOREIGN KEY (terminal_id) REFERENCES TERMINAL (terminal_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS VEHICLE (
    vehicle_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    license_plate VARCHAR(32) NOT NULL,
    vehicle_type VARCHAR(32) NOT NULL,
    UNIQUE KEY uq_vehicle_plate (license_plate)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS MEMBERSHIP (
    membership_id VARCHAR(50) NOT NULL PRIMARY KEY,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    customer_category ENUM('SUBSCRIBER', 'AIRPORT_EMPLOYEE', 'AIRLINE_STAFF',
                           'PROFESSIONAL_TRANSPORT') NOT NULL,
    valid_from DATETIME(6) NOT NULL,
    valid_until DATETIME(6) NULL,
    CHECK (valid_until IS NULL OR valid_until > valid_from)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Timestamp columns store UTC. Releasing an assignment leaves its history intact.
-- Upgrade older memberships once. 中文：兼容旧库缺少会员启停字段的情况。
SET @mia_membership_upgrade = IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'MEMBERSHIP' AND COLUMN_NAME = 'enabled'),
    'SELECT 1',
    'ALTER TABLE MEMBERSHIP ADD COLUMN enabled BOOLEAN NOT NULL DEFAULT TRUE'
);
PREPARE mia_upgrade_statement FROM @mia_membership_upgrade;
EXECUTE mia_upgrade_statement;
DEALLOCATE PREPARE mia_upgrade_statement;

CREATE TABLE IF NOT EXISTS PARKING_SESSION (
    session_id VARCHAR(36) NOT NULL PRIMARY KEY,
    vehicle_id BIGINT UNSIGNED NOT NULL,
    membership_id VARCHAR(50) NULL,
    allocated_space_id VARCHAR(32) NOT NULL,
    destination_terminal_id VARCHAR(20) NOT NULL,
    declared_terminal_id VARCHAR(20) NULL,
    declared_airline_id VARCHAR(20) NULL,
    entry_gate_id VARCHAR(20) NOT NULL,
    exit_gate_id VARCHAR(20) NULL,
    customer_category ENUM('OCCASIONAL', 'SUBSCRIBER', 'AIRPORT_EMPLOYEE',
                           'AIRLINE_STAFF', 'PROFESSIONAL_TRANSPORT') NOT NULL,
    assigned_at DATETIME(6) NOT NULL,
    entered_at DATETIME(6) NULL,
    exited_at DATETIME(6) NULL,
    assignment_released_at DATETIME(6) NULL,
    canceled_at DATETIME(6) NULL,
    expected_stay_minutes INT UNSIGNED NOT NULL DEFAULT 1439,
    needs_accessible BOOLEAN NOT NULL DEFAULT FALSE,
    needs_charging BOOLEAN NOT NULL DEFAULT FALSE,
    active_vehicle_id BIGINT UNSIGNED GENERATED ALWAYS AS
        (CASE WHEN exited_at IS NULL AND canceled_at IS NULL THEN vehicle_id END) VIRTUAL,
    active_assignment VARCHAR(32) GENERATED ALWAYS AS
        (CASE WHEN assignment_released_at IS NULL THEN allocated_space_id END) VIRTUAL,
    UNIQUE KEY uq_active_vehicle (active_vehicle_id),
    UNIQUE KEY uq_active_assignment (active_assignment),
    KEY idx_vehicle_visits (vehicle_id, entered_at, session_id),
    KEY idx_terminal_visits (destination_terminal_id, entered_at),
    KEY idx_entry_time (entered_at),
    KEY idx_exit_time (exited_at),
    FOREIGN KEY (vehicle_id) REFERENCES VEHICLE (vehicle_id),
    FOREIGN KEY (membership_id) REFERENCES MEMBERSHIP (membership_id),
    FOREIGN KEY (allocated_space_id) REFERENCES PARKING_SPACE (space_id),
    FOREIGN KEY (destination_terminal_id) REFERENCES TERMINAL (terminal_id),
    FOREIGN KEY (declared_terminal_id) REFERENCES TERMINAL (terminal_id),
    FOREIGN KEY (declared_airline_id) REFERENCES AIRLINE (airline_id),
    FOREIGN KEY (entry_gate_id) REFERENCES GATE (gate_id),
    FOREIGN KEY (exit_gate_id) REFERENCES GATE (gate_id),
    CHECK (expected_stay_minutes > 0),
    CHECK (entered_at IS NULL OR entered_at >= assigned_at),
    CHECK (assignment_released_at IS NULL OR assignment_released_at >= assigned_at),
    CHECK ((exit_gate_id IS NULL) = (exited_at IS NULL)),
    CHECK (exited_at IS NULL OR
           (entered_at IS NOT NULL AND exited_at >= entered_at
            AND assignment_released_at IS NOT NULL AND assignment_released_at <= exited_at)),
    CHECK (canceled_at IS NULL OR
           (exited_at IS NULL AND canceled_at >= assigned_at
            AND assignment_released_at IS NOT NULL AND assignment_released_at <= canceled_at))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS SESSION_FLIGHT (
    session_id VARCHAR(36) NOT NULL,
    flight_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (session_id, flight_id),
    FOREIGN KEY (session_id) REFERENCES PARKING_SESSION (session_id),
    FOREIGN KEY (flight_id) REFERENCES FLIGHT (flight_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Sensor-confirmed stays preserve wrong-space parking and relocations.
CREATE TABLE IF NOT EXISTS SPACE_STAY (
    stay_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id VARCHAR(36) NOT NULL,
    actual_space_id VARCHAR(32) NOT NULL,
    parked_at DATETIME(6) NOT NULL,
    vacated_at DATETIME(6) NULL,
    occupied_space VARCHAR(32) GENERATED ALWAYS AS
        (CASE WHEN vacated_at IS NULL THEN actual_space_id END) VIRTUAL,
    parked_session VARCHAR(36) GENERATED ALWAYS AS
        (CASE WHEN vacated_at IS NULL THEN session_id END) VIRTUAL,
    UNIQUE KEY uq_occupied_space (occupied_space),
    UNIQUE KEY uq_parked_session (parked_session),
    UNIQUE KEY uq_stay_event (session_id, parked_at),
    KEY idx_space_occupancy (actual_space_id, parked_at, vacated_at),
    FOREIGN KEY (session_id) REFERENCES PARKING_SESSION (session_id),
    FOREIGN KEY (actual_space_id) REFERENCES PARKING_SPACE (space_id),
    CHECK (vacated_at IS NULL OR vacated_at >= parked_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Settlement attempts distinguish payment failures from exit authorization.
CREATE TABLE IF NOT EXISTS SETTLEMENT (
    settlement_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id VARCHAR(36) NOT NULL,
    settlement_method VARCHAR(32) NOT NULL,
    parking_fee DECIMAL(12, 2) NOT NULL,
    fine_amount DECIMAL(12, 2) NOT NULL DEFAULT 0,
    status ENUM('PENDING', 'SUCCEEDED', 'FAILED') NOT NULL,
    payment_state ENUM('PAID', 'DEFERRED', 'FAILED') NOT NULL,
    gate_allowed BOOLEAN NOT NULL DEFAULT FALSE,
    recorded_at DATETIME(6) NOT NULL,
    authorized_session VARCHAR(36) GENERATED ALWAYS AS
        (CASE WHEN gate_allowed THEN session_id END) VIRTUAL,
    UNIQUE KEY uq_exit_authorization (authorized_session),
    KEY idx_session_settlements (session_id, recorded_at),
    FOREIGN KEY (session_id) REFERENCES PARKING_SESSION (session_id),
    CHECK (parking_fee >= 0 AND fine_amount >= 0),
    CHECK (NOT gate_allowed OR status = 'SUCCEEDED')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Alerts and patrol reports can exist without an identified vehicle or session.
-- Preserve old successful payments and distinguish new deferred exit authorizations.
-- 中文：旧成功付款保持已付，新挂账放行使用独立付款状态；只回填尚未赋值的旧记录。
SET @mia_payment_upgrade = IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'SETTLEMENT' AND COLUMN_NAME = 'payment_state'),
    'SELECT 1',
    'ALTER TABLE SETTLEMENT ADD COLUMN payment_state ENUM(''PAID'',''DEFERRED'',''FAILED'') NULL'
);
PREPARE mia_upgrade_statement FROM @mia_payment_upgrade;
EXECUTE mia_upgrade_statement;
DEALLOCATE PREPARE mia_upgrade_statement;
UPDATE SETTLEMENT SET payment_state = IF(status = 'SUCCEEDED', 'PAID', 'FAILED')
WHERE payment_state IS NULL;
SET @mia_payment_constraint = IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'SETTLEMENT'
              AND COLUMN_NAME = 'payment_state' AND IS_NULLABLE = 'YES'),
    'ALTER TABLE SETTLEMENT MODIFY payment_state ENUM(''PAID'',''DEFERRED'',''FAILED'') NOT NULL',
    'SELECT 1'
);
PREPARE mia_upgrade_statement FROM @mia_payment_constraint;
EXECUTE mia_upgrade_statement;
DEALLOCATE PREPARE mia_upgrade_statement;

CREATE TABLE IF NOT EXISTS INCIDENT (
    incident_id VARCHAR(36) NOT NULL PRIMARY KEY,
    session_id VARCHAR(36) NULL,
    space_id VARCHAR(32) NULL,
    zone_id VARCHAR(20) NULL,
    reported_plate VARCHAR(32) NULL,
    incident_type ENUM('CAPACITY_WARNING', 'MISPARKING', 'ACCESSIBLE_SPACE_VIOLATION',
                       'DRIVING_TIMEOUT', 'PARKING_TIMEOUT', 'DEVICE_FAILURE', 'PATROL_REPORT') NOT NULL,
    message VARCHAR(1000) NOT NULL,
    detected_at DATETIME(6) NOT NULL,
    resolved BOOLEAN NOT NULL DEFAULT FALSE,
    KEY idx_recent_incidents (detected_at, incident_id),
    FOREIGN KEY (session_id) REFERENCES PARKING_SESSION (session_id),
    FOREIGN KEY (space_id) REFERENCES PARKING_SPACE (space_id),
    FOREIGN KEY (zone_id) REFERENCES PARKING_ZONE (zone_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Demonstration layout and reference data. Reimports preserve existing settings.
CREATE TABLE IF NOT EXISTS SITE_IMPORT (
    import_id TINYINT NOT NULL PRIMARY KEY,
    imported_at DATETIME(6) NOT NULL,
    CHECK (import_id = 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS SITE_CONFIGURATION (
    config_id TINYINT NOT NULL PRIMARY KEY,
    layout_xml MEDIUMTEXT NOT NULL,
    CHECK (config_id = 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS SPACE_RUNTIME (
    space_id VARCHAR(32) NOT NULL PRIMARY KEY,
    space_status VARCHAR(20) NOT NULL,
    assigned_plate VARCHAR(32) NULL,
    FOREIGN KEY (space_id) REFERENCES PARKING_SPACE (space_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS SESSION_RUNTIME (
    session_id VARCHAR(36) NOT NULL PRIMARY KEY,
    relocating BOOLEAN NOT NULL,
    declared_flight VARCHAR(20) NULL,
    declared_airline VARCHAR(100) NULL,
    subscription_code VARCHAR(50) NULL,
    preferred_zone VARCHAR(20) NULL,
    FOREIGN KEY (session_id) REFERENCES PARKING_SESSION (session_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS TRANSPORT_MONTHLY_RATE (
    rate_id TINYINT NOT NULL PRIMARY KEY,
    monthly_fee DECIMAL(12, 2) NOT NULL,
    CHECK (rate_id = 1 AND monthly_fee > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS MEMBERSHIP_CHARGE (
    membership_id VARCHAR(50) NOT NULL,
    period_start DATE NOT NULL,
    amount DECIMAL(12, 2) NOT NULL,
    status ENUM('PAID', 'FAILED') NOT NULL,
    recorded_at DATETIME(6) NOT NULL,
    PRIMARY KEY (membership_id, period_start),
    FOREIGN KEY (membership_id) REFERENCES MEMBERSHIP (membership_id),
    CHECK (amount > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Employee credit exits and frozen monthly bill items (UTC exit month).
-- 中文：员工挂账出场及冻结的月账单明细，按 UTC 出场月归集。
CREATE TABLE IF NOT EXISTS EMPLOYEE_MONTHLY_BILL (
    membership_id VARCHAR(50) NOT NULL,
    period_start DATE NOT NULL,
    status ENUM('OPEN','PAID','FAILED') NOT NULL DEFAULT 'OPEN',
    attempted_at DATETIME(6) NULL,
    paid_at DATETIME(6) NULL,
    failure_reason VARCHAR(100) NULL,
    PRIMARY KEY (membership_id,period_start),
    FOREIGN KEY (membership_id) REFERENCES MEMBERSHIP(membership_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS EMPLOYEE_MONTHLY_ITEM (
    session_id VARCHAR(36) NOT NULL PRIMARY KEY,
    membership_id VARCHAR(50) NOT NULL,
    period_start DATE NOT NULL,
    plate VARCHAR(32) NOT NULL,
    parking_fee DECIMAL(12,2) NOT NULL,
    fine_amount DECIMAL(12,2) NOT NULL,
    exited_at DATETIME(6) NOT NULL,
    FOREIGN KEY (session_id) REFERENCES PARKING_SESSION(session_id),
    FOREIGN KEY (membership_id,period_start) REFERENCES EMPLOYEE_MONTHLY_BILL(membership_id,period_start),
    CHECK (parking_fee >= 0 AND fine_amount >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

SET @mia_load_demo = COALESCE(@mia_seed_demo, 1)
    AND NOT EXISTS (SELECT 1 FROM SITE_IMPORT WHERE import_id = 1)
    AND NOT EXISTS (SELECT 1 FROM PARKING_SPACE);
START TRANSACTION;

INSERT INTO PARKING_ZONE (zone_id, zone_name, description, capacity)
SELECT * FROM (VALUES
    ROW('A', 'Zone A', 'Near Terminal A', 4),
    ROW('B', 'Zone B', 'Near Terminal B', 4),
    ROW('C', 'Zone C', 'Long-stay and remote parking', 4)
) AS demo
WHERE @mia_load_demo
ON DUPLICATE KEY UPDATE
    zone_id = PARKING_ZONE.zone_id;

INSERT INTO TERMINAL (terminal_id, terminal_name)
SELECT * FROM (VALUES
    ROW('A', 'Terminal A'),
    ROW('B', 'Terminal B')
) AS demo
WHERE @mia_load_demo
ON DUPLICATE KEY UPDATE terminal_id = TERMINAL.terminal_id;

INSERT INTO GATE (gate_id, gate_type)
SELECT * FROM (VALUES
    ROW('EAST', 'BOTH'),
    ROW('WEST', 'BOTH'),
    ROW('SOUTH', 'BOTH')
) AS demo
WHERE @mia_load_demo
ON DUPLICATE KEY UPDATE gate_id = GATE.gate_id;

INSERT INTO PARKING_SPACE (space_id, zone_id, aisle_code, space_number, label, space_type, long_stay, `accessible`, ev_charging)
SELECT * FROM (VALUES
    ROW('A01', 'A', 'X', '01', 'A01', 'GENERAL', FALSE, FALSE, TRUE),
    ROW('A02', 'A', 'X', '02', 'A02', 'GENERAL', FALSE, TRUE, FALSE),
    ROW('A03', 'A', 'X', '03', 'A03', 'MOTORCYCLE', FALSE, FALSE, FALSE),
    ROW('A04', 'A', 'X', '04', 'A04', 'EMPLOYEE_RESERVED', FALSE, TRUE, FALSE),
    ROW('B01', 'B', 'X', '01', 'B01', 'GENERAL', FALSE, FALSE, TRUE),
    ROW('B02', 'B', 'X', '02', 'B02', 'GENERAL', FALSE, TRUE, FALSE),
    ROW('B03', 'B', 'X', '03', 'B03', 'AIRLINE_RESERVED', FALSE, FALSE, FALSE),
    ROW('B04', 'B', 'X', '04', 'B04', 'COMMERCIAL', FALSE, FALSE, FALSE),
    ROW('C01', 'C', 'X', '01', 'C01', 'GENERAL', TRUE, FALSE, TRUE),
    ROW('C02', 'C', 'X', '02', 'C02', 'GENERAL', TRUE, TRUE, FALSE),
    ROW('C03', 'C', 'X', '03', 'C03', 'MOTORCYCLE', TRUE, FALSE, FALSE),
    ROW('C04', 'C', 'X', '04', 'C04', 'PROFESSIONAL_TRANSPORT', FALSE, FALSE, FALSE)
) AS demo
WHERE @mia_load_demo
ON DUPLICATE KEY UPDATE space_id = PARKING_SPACE.space_id;

INSERT INTO SPACE_TERMINAL (space_id, terminal_id, walking_distance_m)
SELECT * FROM (VALUES
    ROW('A01', 'A', 100),
    ROW('A02', 'A', 80),
    ROW('A03', 'A', 140),
    ROW('A04', 'A', 90),
    ROW('B01', 'B', 100),
    ROW('B02', 'B', 80),
    ROW('B03', 'B', 140),
    ROW('B04', 'B', 160),
    ROW('C01', 'A', 550),
    ROW('C02', 'A', 500),
    ROW('C03', 'A', 580),
    ROW('C04', 'A', 450),
    ROW('C01', 'B', 560),
    ROW('C02', 'B', 510),
    ROW('C03', 'B', 590),
    ROW('C04', 'B', 440)
) AS demo
WHERE @mia_load_demo
ON DUPLICATE KEY UPDATE walking_distance_m = SPACE_TERMINAL.walking_distance_m;

INSERT INTO SPACE_GATE (space_id, gate_id, driving_distance_m)
SELECT s.space_id, g.gate_id,
       CASE
           WHEN (s.zone_id = 'A' AND g.gate_id = 'EAST')
             OR (s.zone_id = 'B' AND g.gate_id = 'WEST')
             OR (s.zone_id = 'C' AND g.gate_id = 'SOUTH') THEN 200
           ELSE 650
       END + 20 * CAST(RIGHT(s.space_id, 2) AS UNSIGNED)
FROM PARKING_SPACE s CROSS JOIN GATE g
WHERE @mia_load_demo
  AND s.space_id IN ('A01', 'A02', 'A03', 'A04', 'B01', 'B02', 'B03', 'B04',
                     'C01', 'C02', 'C03', 'C04')
  AND g.gate_id IN ('EAST', 'WEST', 'SOUTH')
ON DUPLICATE KEY UPDATE driving_distance_m = SPACE_GATE.driving_distance_m;

INSERT INTO AIRLINE (airline_id, airline_name)
SELECT * FROM (VALUES
    ROW('MA', 'MIA Air'),
    ROW('ST', 'Sky Transport')
) AS demo
WHERE @mia_load_demo
ON DUPLICATE KEY UPDATE airline_id = AIRLINE.airline_id;

INSERT INTO FLIGHT (airline_id, terminal_id, flight_number, direction, scheduled_at)
SELECT * FROM (VALUES
    ROW('MA', 'A', 'MA101', 'DEPARTURE', '2026-11-26 10:00:00'),
    ROW('MA', 'B', 'MA102', 'ARRIVAL', '2026-11-26 12:30:00'),
    ROW('ST', 'B', 'ST201', 'DEPARTURE', '2026-11-26 16:00:00'),
    ROW('ST', 'A', 'ST202', 'ARRIVAL', '2026-11-26 18:30:00')
) AS demo
WHERE @mia_load_demo
ON DUPLICATE KEY UPDATE flight_id = FLIGHT.flight_id;

INSERT INTO MEMBERSHIP (membership_id, customer_category, valid_from)
SELECT * FROM (VALUES
    ROW('DEMO-SUB', 'SUBSCRIBER', '2026-01-01 00:00:00'),
    ROW('DEMO-EMP', 'AIRPORT_EMPLOYEE', '2026-01-01 00:00:00'),
    ROW('DEMO-AIR', 'AIRLINE_STAFF', '2026-01-01 00:00:00'),
    ROW('DEMO-TRN', 'PROFESSIONAL_TRANSPORT', '2026-01-01 00:00:00')
) AS demo
WHERE @mia_load_demo
ON DUPLICATE KEY UPDATE membership_id = MEMBERSHIP.membership_id;

COMMIT;
