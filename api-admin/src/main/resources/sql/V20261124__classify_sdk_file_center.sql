-- Keep business visibility separate from the storage backend.
-- Existing file records are private by default; administrators can re-upload SDK
-- bundles through the SDK file center to publish them intentionally.
SET @has_file_category = (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'file_info'
      AND column_name = 'category'
);
SET @add_file_category = IF(
    @has_file_category = 0,
    'ALTER TABLE file_info ADD COLUMN category VARCHAR(32) NOT NULL DEFAULT ''private'' AFTER storage_type',
    'SELECT 1'
);
PREPARE add_file_category_stmt FROM @add_file_category;
EXECUTE add_file_category_stmt;
DEALLOCATE PREPARE add_file_category_stmt;

-- Older builds stored the SDK marker in storage_type even though the objects live in MinIO.
UPDATE file_info
SET storage_type = 'minio'
WHERE storage_type = 'sdk';
