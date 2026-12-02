-- 创建管理员操作审计表（可重复执行）。
-- 记录由 AuditLogFilter 写入；内部高频请求通过 audit.exclude-paths 排除。
-- request_params 写入前脱敏并截断至 2000 字符。审计记录只增不改。

CREATE TABLE IF NOT EXISTS `admin_audit_log` (
    `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `operator_id`     BIGINT       NULL     DEFAULT NULL COMMENT '操作人用户 ID；匿名/系统为 NULL',
    `role`            VARCHAR(16)  NULL     DEFAULT NULL COMMENT '操作人角色：ADMIN / USER / ANON',
    `module`          VARCHAR(32)  NULL     DEFAULT NULL COMMENT '业务模块，由请求路径推导',
    `action`          VARCHAR(16)  NULL     DEFAULT NULL COMMENT '动作：CREATE / UPDATE / DELETE / EXECUTE',
    `uri`             VARCHAR(255) NULL     DEFAULT NULL COMMENT '请求路径（不含 query）',
    `http_method`     VARCHAR(10)  NULL     DEFAULT NULL COMMENT 'HTTP 方法',
    `request_params`  VARCHAR(2000) NULL    DEFAULT NULL COMMENT '请求参数快照（已脱敏、已截断）',
    `response_status` INT          NULL     DEFAULT NULL COMMENT 'HTTP 响应状态码',
    `result`          TINYINT      NULL     DEFAULT 1 COMMENT '结果：1 成功 0 失败',
    `error_msg`       VARCHAR(500) NULL     DEFAULT NULL COMMENT '失败原因（截断）',
    `client_ip`       VARCHAR(64)  NULL     DEFAULT NULL COMMENT '客户端 IP（取 X-Forwarded-For 首段）',
    `user_agent`      VARCHAR(500) NULL     DEFAULT NULL COMMENT 'User-Agent（截断）',
    `duration_ms`     INT          NULL     DEFAULT NULL COMMENT '处理耗时（毫秒）',
    `create_time`     DATETIME     NULL     DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
    PRIMARY KEY (`id`),
    KEY `idx_audit_create_time` (`create_time`),
    KEY `idx_audit_operator` (`operator_id`),
    KEY `idx_audit_module` (`module`),
    KEY `idx_audit_result` (`result`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT = '管理端操作审计日志（只增不改）';
