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

CREATE TABLE IF NOT EXISTS community_comment (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    parent_id BIGINT NULL COMMENT '空表示主题评论，非空表示回复该评论',
    thread_id BIGINT NULL COMMENT '主题评论编号；主题评论插入后回填为自身 id',
    content VARCHAR(500) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_community_thread_created (thread_id, created_at, id),
    KEY idx_community_parent (parent_id),
    KEY idx_community_created (created_at, id),
    CONSTRAINT fk_community_user FOREIGN KEY (user_id) REFERENCES store_user (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_community_parent FOREIGN KEY (parent_id) REFERENCES community_comment (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_community_thread FOREIGN KEY (thread_id) REFERENCES community_comment (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_community_content CHECK (CHAR_LENGTH(TRIM(content)) BETWEEN 1 AND 500)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='社区评论与回复';
