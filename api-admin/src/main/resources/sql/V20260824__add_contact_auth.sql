-- Run once against MySQL before deploying the new authentication endpoints.
ALTER TABLE `user`
    ADD COLUMN `phone_verified_at` DATETIME NULL,
    ADD COLUMN `email_verified_at` DATETIME NULL,
    ADD COLUMN `last_login_at` DATETIME NULL,
    ADD COLUMN `last_login_ip` VARCHAR(64) NULL,
    ADD COLUMN `password_updated_at` DATETIME NULL;

CREATE UNIQUE INDEX `uk_user_phone` ON `user` (`phone`);
CREATE UNIQUE INDEX `uk_user_email` ON `user` (`email`);
