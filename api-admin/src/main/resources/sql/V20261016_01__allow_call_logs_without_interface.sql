-- Rejected requests can reach the gateway before an interface is identified
-- (for example, an invalid accessKey). Keep those audit rows with a NULL interface_id.
-- The baseline schema already defines this column as nullable; this upgrades older databases.

SET @interface_id_type := (
    SELECT COLUMN_TYPE
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'api_call_log'
      AND COLUMN_NAME = 'interface_id'
    LIMIT 1
);

SET @interface_id_nullable := (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'api_call_log'
      AND COLUMN_NAME = 'interface_id'
      AND IS_NULLABLE = 'YES'
);

SET @ddl := IF(
    @interface_id_type IS NOT NULL AND @interface_id_nullable = 0,
    CONCAT('ALTER TABLE api_call_log MODIFY COLUMN interface_id ', @interface_id_type, ' NULL DEFAULT NULL'),
    'SELECT ''skip: api_call_log.interface_id is already nullable'''
);

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
