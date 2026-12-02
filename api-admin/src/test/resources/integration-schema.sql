-- 集成测试用的建表脚本。
-- 由 spring.sql.init（spring.sql.init.mode=always）在 Testcontainers MySQL 启动后自动执行。
-- 只建 BlacklistService 集成测试真正用到的表；其它业务表不建——MyBatis-Plus 是懒加载，
-- 启动时空表不会报错，只有真正查询时才需要表存在。
CREATE TABLE IF NOT EXISTS blacklist (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    access_key  VARCHAR(255),
    ip          VARCHAR(64),
    reason      VARCHAR(255),
    status      INT,
    create_time DATETIME
);
