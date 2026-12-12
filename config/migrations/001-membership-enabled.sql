-- Team 7: Hao Yang, Zexuan Li, Haolin Chen.
-- Select your existing parking database before running this additive upgrade.
-- 中文：先 USE 已有停车数据库；只新增启停字段，不重建表或删除记录。可重复执行。
SET @membership_upgrade = IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'MEMBERSHIP' AND COLUMN_NAME = 'enabled'),
    'SELECT ''Membership enabled column already present'' AS result',
    'ALTER TABLE MEMBERSHIP ADD COLUMN enabled BOOLEAN NOT NULL DEFAULT TRUE'
);
PREPARE membership_upgrade_statement FROM @membership_upgrade;
EXECUTE membership_upgrade_statement;
DEALLOCATE PREPARE membership_upgrade_statement;
