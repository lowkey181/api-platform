-- Fresh-install baseline schema for the API platform.
-- Existing installations: do not run this file as an upgrade; apply only the
-- versioned migrations that match the database's current schema.
-- This baseline represents the current entity model as of 2026-10-16.

CREATE TABLE IF NOT EXISTS `user` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `username` VARCHAR(100) NOT NULL,
  `password` VARCHAR(255) NOT NULL,
  `phone` VARCHAR(32) NULL,
  `email` VARCHAR(255) NULL,
  `phone_verified_at` DATETIME NULL,
  `email_verified_at` DATETIME NULL,
  `last_login_at` DATETIME NULL,
  `last_login_ip` VARCHAR(64) NULL,
  `password_updated_at` DATETIME NULL,
  `status` INT NULL DEFAULT 1,
  `role` VARCHAR(32) NULL DEFAULT 'USER',
  `create_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_user_phone` (`phone`), UNIQUE KEY `uk_user_email` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS `api_interface` (
  `id` INT NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(255) NULL,
  `url` VARCHAR(1024) NULL,
  `method` VARCHAR(16) NULL,
  `description` TEXT NULL,
  `price` DECIMAL(10,2) NULL DEFAULT 0,
  `min_price` DECIMAL(10,2) NULL DEFAULT 0,
  `status` INT NULL DEFAULT 1,
  `review_comment` VARCHAR(500) NULL,
  `request_params` MEDIUMTEXT NULL,
  `response_result` MEDIUMTEXT NULL,
  `category` VARCHAR(50) NULL DEFAULT '其他',
  `tags` VARCHAR(200) NULL DEFAULT '',
  `version` VARCHAR(20) NULL DEFAULT 'v1.0',
  `author_id` BIGINT NULL DEFAULT 0,
  `author_name` VARCHAR(50) NULL DEFAULT '',
  `webhook_url` VARCHAR(500) NULL DEFAULT '',
  `timeout_ms` INT NULL DEFAULT 5000,
  `retry_count` INT NULL DEFAULT 0,
  `pricing_type` TINYINT NULL DEFAULT 1,
  `daily_limit` INT NULL,
  `url_type` TINYINT NULL DEFAULT 1,
  `external_url` VARCHAR(1024) NULL,
  `response_type` VARCHAR(50) NULL DEFAULT 'json',
  `is_official` TINYINT NULL DEFAULT 1,
  `agent_enabled` TINYINT NULL DEFAULT 0,
  `tool_name` VARCHAR(100) NULL,
  `tool_description` VARCHAR(1000) NULL,
  `input_schema` JSON NULL,
  `risk_level` TINYINT NULL DEFAULT 0,
  `need_approval` TINYINT NULL DEFAULT 0,
  `create_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`), KEY `idx_author` (`author_id`), KEY `idx_category` (`category`), KEY `idx_interface_url_status` (`url`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS `api_interface_param` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `interface_id` BIGINT NOT NULL,
  `param_type` VARCHAR(20) NOT NULL,
  `param_name` VARCHAR(100) NOT NULL,
  `data_type` VARCHAR(50) NOT NULL,
  `description` VARCHAR(500) NULL DEFAULT '',
  `required` TINYINT NULL DEFAULT 0,
  `example` VARCHAR(1000) NULL DEFAULT '',
  `default_val` VARCHAR(500) NULL DEFAULT '',
  `sort_order` INT NULL DEFAULT 0,
  `parent_id` BIGINT NULL DEFAULT 0,
  `created_at` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`), KEY `idx_interface` (`interface_id`), KEY `idx_interface_type` (`interface_id`,`param_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS `api_product` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `interface_id` BIGINT NOT NULL,
  `product_name` VARCHAR(255) NOT NULL,
  `call_count` BIGINT NOT NULL,
  `price` DECIMAL(10,2) NOT NULL,
  `days` INT NULL DEFAULT 0,
  `feature` VARCHAR(500) NULL DEFAULT '',
  `status` INT NULL DEFAULT 1,
  `remark` VARCHAR(500) NULL,
  `create_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`), KEY `idx_product_interface` (`interface_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS `app` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT NOT NULL,
  `app_name` VARCHAR(100) NULL,
  `access_key` VARCHAR(64) NOT NULL,
  `secret_key` VARCHAR(128) NOT NULL,
  `status` INT NULL DEFAULT 1,
  `create_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_app_access_key` (`access_key`), KEY `idx_app_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS `user_interface_auth` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT NOT NULL,
  `interface_id` BIGINT NOT NULL,
  `max_call_count` BIGINT NULL DEFAULT 0,
  `used_call_count` BIGINT NULL DEFAULT 0,
  `expire_time` DATETIME NULL,
  `status` INT NULL DEFAULT 1,
  `create_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`), KEY `idx_auth_user_interface` (`user_id`,`interface_id`), KEY `idx_auth_interface` (`interface_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS `blacklist` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `access_key` VARCHAR(64) NULL,
  `ip` VARCHAR(64) NULL,
  `reason` VARCHAR(500) NULL,
  `status` INT NULL DEFAULT 1,
  `create_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`), KEY `idx_blacklist_access_key` (`access_key`), KEY `idx_blacklist_ip` (`ip`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS `order_info` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `order_no` VARCHAR(64) NOT NULL,
  `user_id` BIGINT NOT NULL,
  `interface_id` BIGINT NOT NULL,
  `product_id` BIGINT NOT NULL,
  `total_amount` DECIMAL(10,2) NOT NULL,
  `pay_status` INT NULL DEFAULT 0,
  `refund_status` TINYINT NOT NULL DEFAULT 0,
  `refund_time` DATETIME NULL,
  `pay_time` DATETIME NULL,
  `payment_method` VARCHAR(64) NULL,
  `create_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  `trade_no` VARCHAR(64) NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_order_no` (`order_no`), KEY `idx_order_user` (`user_id`), KEY `idx_order_status` (`pay_status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS `user_recharge` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT NOT NULL,
  `order_id` BIGINT NOT NULL,
  `interface_id` BIGINT NOT NULL,
  `recharge_amount` DECIMAL(10,2) NULL,
  `balance_before` DECIMAL(10,2) NULL,
  `balance_after` DECIMAL(10,2) NULL,
  `pay_type` TINYINT NULL DEFAULT 1,
  `create_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_recharge_order` (`order_id`), KEY `idx_recharge_user` (`user_id`), KEY `idx_recharge_interface` (`interface_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS `pay_record` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT NULL,
  `order_id` BIGINT NULL,
  `order_no` VARCHAR(64) NULL,
  `transaction_id` VARCHAR(64) NULL,
  `pay_amount` DECIMAL(10,2) NULL,
  `pay_type` VARCHAR(32) NULL,
  `pay_status` INT NULL,
  `create_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  `trade_no` VARCHAR(64) NULL,
  PRIMARY KEY (`id`), KEY `idx_pay_record_order` (`order_id`), KEY `idx_pay_record_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS `api_call_log` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT NULL,
  `access_key` VARCHAR(64) NULL,
  `interface_id` BIGINT NULL,
  `request_ip` VARCHAR(64) NULL,
  `request_params` MEDIUMTEXT NULL,
  `response_result` MEDIUMTEXT NULL,
  `use_time` BIGINT NULL,
  `status` INT NULL,
  `http_status_code` INT NULL,
  `error_msg` VARCHAR(1000) NULL,
  `create_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`), KEY `idx_call_log_interface_time` (`interface_id`,`create_time`), KEY `idx_call_log_user_time` (`user_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS `file_info` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `file_name` VARCHAR(255) NULL,
  `file_md5` VARCHAR(64) NULL,
  `file_url` VARCHAR(1024) NULL,
  `file_size` BIGINT NULL,
  `file_type` VARCHAR(100) NULL,
  `storage_type` VARCHAR(32) NULL,
  `object_name` VARCHAR(512) NULL,
  `uploader_id` BIGINT NULL,
  `create_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`), KEY `idx_file_uploader` (`uploader_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS `admin_audit_log` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `operator_id` BIGINT NULL,
  `role` VARCHAR(16) NULL,
  `module` VARCHAR(32) NULL,
  `action` VARCHAR(16) NULL,
  `uri` VARCHAR(255) NULL,
  `http_method` VARCHAR(10) NULL,
  `request_params` VARCHAR(2000) NULL,
  `response_status` INT NULL,
  `result` TINYINT NULL DEFAULT 1,
  `error_msg` VARCHAR(500) NULL,
  `client_ip` VARCHAR(64) NULL,
  `user_agent` VARCHAR(500) NULL,
  `duration_ms` INT NULL,
  `create_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`), KEY `idx_audit_create_time` (`create_time`), KEY `idx_audit_operator` (`operator_id`), KEY `idx_audit_module` (`module`), KEY `idx_audit_result` (`result`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS `order_refund` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `order_id` BIGINT NOT NULL,
  `order_no` VARCHAR(64) NULL,
  `user_id` BIGINT NULL,
  `refund_no` VARCHAR(64) NULL,
  `refund_amount` DECIMAL(10,2) NULL,
  `reason` VARCHAR(255) NULL,
  `status` TINYINT NOT NULL DEFAULT 0,
  `reclaimed_count` BIGINT NULL DEFAULT 0,
  `expected_reclaim` BIGINT NULL DEFAULT 0,
  `alipay_trade_no` VARCHAR(64) NULL,
  `fail_reason` VARCHAR(500) NULL,
  `operator_id` BIGINT NULL,
  `create_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  `finish_time` DATETIME NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_refund_no` (`refund_no`), KEY `idx_refund_order` (`order_id`), KEY `idx_refund_user` (`user_id`), KEY `idx_refund_status` (`status`), KEY `idx_refund_create_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;
