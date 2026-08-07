/*
 * MySQL 5.6+ 补充 DDL/DML
 * 基准：databaes/kami.sql（Navicat 8.0 导出）与线上一致
 * 相对服务器 kami.sql / databaes/kami.sql，后端新版本还依赖以下内容。
 *
 * 说明：
 * - 若某列/表已存在，对应 ALTER/CREATE 会报 Duplicate，可忽略并继续。
 * - 5.6 不支持 UPDATE 子查询直接引用同一张表，末尾「超级管理员」段已改用用户变量。
 * - 字符集请使用 utf8mb4（5.6 用 utf8mb4_general_ci，勿用 8.0 的 utf8mb4_0900_ai_ci）。
 */
SET NAMES utf8mb4;

-- ---------------------------------------------------------------------------
-- 对比结论（databaes/kami.sql 与 服务器 kami.sql 均缺少，需本脚本补充）：
--   1. admins：status / is_super / permissions / created_by
--   2. open_platform_tokens：整表
--   3. cards、simple_cards：duration_unit 与自助解绑相关 5 列
-- 二者已有且与后端一致的部分（无需再 ALTER）示例：
--   cards.allow_self_unbind、api_keys.require_machine_code、system_maintenance 扩展列等
-- ---------------------------------------------------------------------------

-- 多管理员与权限（AdminMapper）
ALTER TABLE `admins` ADD COLUMN `status` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '1=启用 0=禁用';
ALTER TABLE `admins` ADD COLUMN `is_super` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '超级管理员';
ALTER TABLE `admins` ADD COLUMN `permissions` TEXT NULL COMMENT '逗号分隔权限码';
ALTER TABLE `admins` ADD COLUMN `created_by` BIGINT(20) NULL;

-- 开放平台 Token（OpenPlatformTokenMapper）
CREATE TABLE IF NOT EXISTS `open_platform_tokens` (
  `id` BIGINT(20) NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(100) NOT NULL COMMENT 'Token 名称',
  `description` VARCHAR(255) NULL,
  `token_hash` CHAR(64) NOT NULL COMMENT 'SHA-256 哈希',
  `token_prefix` VARCHAR(32) NOT NULL COMMENT '展示前缀',
  `status` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '1=启用 0=吊销',
  `created_by_admin_id` BIGINT(20) NULL,
  `created_by_admin_name` VARCHAR(64) NULL,
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `last_use_time` DATETIME NULL,
  `expires_at` DATETIME NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_token_hash` (`token_hash`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 卡密 / 简单卡密：时长单位与自助解绑（CardMapper / SimpleCardMapper）
ALTER TABLE `cards` ADD COLUMN `duration_unit` VARCHAR(10) NOT NULL DEFAULT 'days' COMMENT 'time card unit: days or hours';
ALTER TABLE `cards` ADD COLUMN `require_device_unbind` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '自助解绑时须验证原设备码';
ALTER TABLE `cards` ADD COLUMN `unbind_cooldown_hours` INT(11) NOT NULL DEFAULT 0 COMMENT '自助解绑冷却间隔(小时)，0=不限';
ALTER TABLE `cards` ADD COLUMN `unbind_max_count` INT(11) NOT NULL DEFAULT 0 COMMENT '自助解绑次数上限，0=不限';
ALTER TABLE `cards` ADD COLUMN `unbind_count` INT(11) NOT NULL DEFAULT 0 COMMENT '已累计自助解绑次数';
ALTER TABLE `cards` ADD COLUMN `last_unbind_time` DATETIME NULL COMMENT '最近一次自助解绑时间';

ALTER TABLE `simple_cards` ADD COLUMN `duration_unit` VARCHAR(10) NOT NULL DEFAULT 'days' COMMENT 'time card unit: days or hours';
ALTER TABLE `simple_cards` ADD COLUMN `require_device_unbind` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '自助解绑时须验证原设备码';
ALTER TABLE `simple_cards` ADD COLUMN `unbind_cooldown_hours` INT(11) NOT NULL DEFAULT 0 COMMENT '自助解绑冷却间隔(小时)，0=不限';
ALTER TABLE `simple_cards` ADD COLUMN `unbind_max_count` INT(11) NOT NULL DEFAULT 0 COMMENT '自助解绑次数上限，0=不限';
ALTER TABLE `simple_cards` ADD COLUMN `unbind_count` INT(11) NOT NULL DEFAULT 0 COMMENT '已累计自助解绑次数';
ALTER TABLE `simple_cards` ADD COLUMN `last_unbind_time` DATETIME NULL COMMENT '最近一次自助解绑时间';

-- 时间+次数混合卡密（CardMapper / SimpleCardMapper / CardStatusMapper）：
-- 总时长内按单个时长划分固定窗口，每个窗口限制使用次数
ALTER TABLE `cards` MODIFY COLUMN `card_type` ENUM('time','count','time_count') NOT NULL DEFAULT 'time' COMMENT '卡密类型：time-时间卡密，count-次数卡密，time_count-时间+次数卡密';
ALTER TABLE `cards` ADD COLUMN `single_duration` INT(11) NOT NULL DEFAULT 0 COMMENT '时间+次数卡：单个时长';
ALTER TABLE `cards` ADD COLUMN `uses_per_cycle` INT(11) NOT NULL DEFAULT 0 COMMENT '时间+次数卡：单个时长内允许使用次数';
ALTER TABLE `cards` ADD COLUMN `cycle_start_time` DATETIME NULL COMMENT '时间+次数卡：当前窗口起点';
ALTER TABLE `cards` ADD COLUMN `cycle_use_count` INT(11) NOT NULL DEFAULT 0 COMMENT '时间+次数卡：当前窗口已用次数';

ALTER TABLE `simple_cards` MODIFY COLUMN `card_type` ENUM('time','count','time_count') NOT NULL DEFAULT 'time';
ALTER TABLE `simple_cards` ADD COLUMN `single_duration` INT(11) NOT NULL DEFAULT 0 COMMENT '时间+次数卡：单个时长';
ALTER TABLE `simple_cards` ADD COLUMN `uses_per_cycle` INT(11) NOT NULL DEFAULT 0 COMMENT '时间+次数卡：单个时长内允许使用次数';
ALTER TABLE `simple_cards` ADD COLUMN `cycle_start_time` DATETIME NULL COMMENT '时间+次数卡：当前窗口起点';
ALTER TABLE `simple_cards` ADD COLUMN `cycle_use_count` INT(11) NOT NULL DEFAULT 0 COMMENT '时间+次数卡：当前窗口已用次数';

ALTER TABLE `card_status` ADD COLUMN `cycle_start_time` DATETIME NULL COMMENT '时间+次数卡：当前窗口起点';
ALTER TABLE `card_status` ADD COLUMN `cycle_use_count` INT(11) NOT NULL DEFAULT 0 COMMENT '时间+次数卡：当前窗口已用次数';

-- 首个管理员默认超级管理员（与 AdminMapper.ensureSuperAdminExists 一致，MySQL 5.6 兼容写法）
SET @super_cnt := (SELECT COUNT(*) FROM `admins` WHERE `is_super` = 1);
SET @first_admin_id := (SELECT MIN(`id`) FROM `admins`);
UPDATE `admins`
SET `is_super` = 1,
    `permissions` = 'overview,keys,pricing,orders,api,users,notification,settings,maintenance,announcement,speedtest,system_info,admins,logs'
WHERE @super_cnt = 0
  AND @first_admin_id IS NOT NULL
  AND `id` = @first_admin_id;
