-- api_call_log.http_status_code 补齐迁移（幂等）
--
-- 背景：ApiCallLog.httpStatusCode 被误标注为 @TableField(exist = false)，
-- 导致 MyBatis-Plus 生成的 insert/select 都不含该列，网关传来的 HTTP 状态码被静默丢弃。
-- 实体修正后该列变为必需；若目标库缺列，日志落库会直接报 Unknown column，
-- 进而让整条调用日志链路失效。本脚本保证任意环境都存在该列。

SET @col_exists := (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'api_call_log'
      AND COLUMN_NAME = 'http_status_code'
);

SET @ddl := IF(
    @col_exists = 0,
    'ALTER TABLE api_call_log ADD COLUMN http_status_code INT NULL DEFAULT NULL COMMENT ''HTTP 响应状态码'' AFTER status',
    'SELECT ''skip: http_status_code already exists'''
);

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
