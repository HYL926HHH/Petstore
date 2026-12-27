-- 已有 MyPetStore 库的共享字段补齐脚本。
-- 仅在客户端与管理端共用的现有库上执行；不 DROP、不清空、不覆盖已有数据。
-- 01/02 用于空库首次初始化，不要对已有库重复执行 01 或 02。

SET NAMES utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE MyPetStore;

SET @exist := (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'product' AND column_name = 'age_text'
);
SET @sql := IF(@exist = 0,
    'ALTER TABLE product ADD COLUMN age_text VARCHAR(20) NULL COMMENT ''管理端宠物年龄，可空'' AFTER updated_at',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'product' AND column_name = 'temperament'
);
SET @sql := IF(@exist = 0,
    'ALTER TABLE product ADD COLUMN temperament VARCHAR(50) NULL COMMENT ''管理端宠物性格，可空'' AFTER age_text',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'product' AND column_name = 'vaccinated'
);
SET @sql := IF(@exist = 0,
    'ALTER TABLE product ADD COLUMN vaccinated TINYINT(1) NULL COMMENT ''管理端疫苗情况，可空'' AFTER temperament',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'product' AND column_name = 'weight_kg'
);
SET @sql := IF(@exist = 0,
    'ALTER TABLE product ADD COLUMN weight_kg DECIMAL(6,2) NULL COMMENT ''管理端宠物体重千克，可空'' AFTER vaccinated',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
