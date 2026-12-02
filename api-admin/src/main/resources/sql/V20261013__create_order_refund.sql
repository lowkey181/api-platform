-- 创建退款记录表（可重复执行）。
-- reclaimed_count 记录退款时回收的调用额度。

CREATE TABLE IF NOT EXISTS `order_refund` (
    `id`               BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    `order_id`         BIGINT        NOT NULL COMMENT '订单 ID',
    `order_no`         VARCHAR(64)   NULL     DEFAULT NULL COMMENT '商户订单号（冗余，便于对账）',
    `user_id`          BIGINT        NULL     DEFAULT NULL COMMENT '退款方用户 ID',
    `refund_no`        VARCHAR(64)   NULL     DEFAULT NULL COMMENT '商户退款单号（out_request_no，支付宝侧幂等键）',
    `refund_amount`    DECIMAL(10,2) NULL     DEFAULT NULL COMMENT '退款金额',
    `reason`           VARCHAR(255)  NULL     DEFAULT NULL COMMENT '退款原因（管理员填写）',
    `status`           TINYINT       NOT NULL DEFAULT 0 COMMENT '0 处理中 1 成功 2 失败',
    `reclaimed_count`  BIGINT        NULL     DEFAULT 0 COMMENT '已回收的调用次数；0 表示无需回收或回收失败',
    `expected_reclaim` BIGINT        NULL     DEFAULT 0 COMMENT '应回收的调用次数（发放了多少次）',
    `alipay_trade_no`  VARCHAR(64)   NULL     DEFAULT NULL COMMENT '支付宝交易号',
    `fail_reason`      VARCHAR(500)  NULL     DEFAULT NULL COMMENT '失败原因',
    `operator_id`      BIGINT        NULL     DEFAULT NULL COMMENT '发起退款的管理员 ID',
    `create_time`      DATETIME      NULL     DEFAULT CURRENT_TIMESTAMP COMMENT '发起时间',
    `finish_time`      DATETIME      NULL     DEFAULT NULL COMMENT '结束时间（成功或失败）',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_refund_no` (`refund_no`),
    KEY `idx_refund_order` (`order_id`),
    KEY `idx_refund_user` (`user_id`),
    KEY `idx_refund_status` (`status`),
    KEY `idx_refund_create_time` (`create_time`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT = '订单退款流水（只增不改）';

-- ============ order_info 补退款状态列 ============
-- refund_status: 0 未退款 / 1 已退款
SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_info' AND COLUMN_NAME = 'refund_status'
);
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE order_info ADD COLUMN refund_status TINYINT NOT NULL DEFAULT 0 COMMENT ''退款状态：0 未退款 1 已退款'' AFTER pay_status',
    'SELECT ''skip: refund_status already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_info' AND COLUMN_NAME = 'refund_time'
);
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE order_info ADD COLUMN refund_time DATETIME NULL DEFAULT NULL COMMENT ''退款完成时间'' AFTER refund_status',
    'SELECT ''skip: refund_time already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
