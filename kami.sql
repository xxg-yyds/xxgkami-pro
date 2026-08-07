-- phpMyAdmin SQL Dump
-- version 5.2.3
-- https://www.phpmyadmin.net/
--
-- 主机： localhost
-- 生成日期： 2026-07-28 15:15:02
-- 服务器版本： 5.7.44-log
-- PHP 版本： 8.2.28

SET SQL_MODE = "NO_AUTO_VALUE_ON_ZERO";
START TRANSACTION;
SET time_zone = "+00:00";


/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!40101 SET NAMES utf8mb4 */;

--
-- 数据库： `kami`
--

-- --------------------------------------------------------

--
-- 表的结构 `admins`
--

CREATE TABLE `admins` (
  `id` int(11) NOT NULL,
  `username` varchar(50) NOT NULL,
  `password` varchar(255) NOT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `last_login` datetime DEFAULT NULL,
  `access_token` varchar(512) DEFAULT NULL,
  `refresh_token` varchar(512) DEFAULT NULL,
  `totp_secret` varchar(255) DEFAULT NULL,
  `totp_enabled` tinyint(1) DEFAULT '0',
  `email` varchar(100) DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

--
-- 转存表中的数据 `admins`
--

INSERT INTO `admins` (`id`, `username`, `password`, `create_time`, `last_login`, `access_token`, `refresh_token`, `totp_secret`, `totp_enabled`, `email`) VALUES
(2, 'admin', '$2a$10$Z9RAmlKbGpvbKMtKblOjFe.KrsHYE2pG/IaSJLAjiUvKZnGMYTr.K', '2025-05-20 08:18:44', '2026-07-28 15:13:44', 'eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoiYWRtaW4iLCJpc1N1cGVyIjpmYWxzZSwicGVybWlzc2lvbnMiOiIiLCJhZG1pbklkIjoyLCJ0eXBlIjoiYWNjZXNzIiwic3ViIjoiYWRtaW4iLCJpYXQiOjE3ODUyMjI4MjQsImV4cCI6MTc4NTIyNjQyNH0.VkNNaNCwJVbR052W-D0SIKLGvpPNI0fRad4KTrlqImk', 'eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoiYWRtaW4iLCJpc1N1cGVyIjpmYWxzZSwicGVybWlzc2lvbnMiOiIiLCJhZG1pbklkIjoyLCJ0eXBlIjoicmVmcmVzaCIsInN1YiI6ImFkbWluIiwiaWF0IjoxNzg1MjIyODI0LCJleHAiOjE3ODU4Mjc2MjR9.gkSQuNe31WL1u1Pd8zSoCao8l1RhnB2cT7v-aE863VQ', NULL, 0, NULL);

-- --------------------------------------------------------

--
-- 表的结构 `api_keys`
--

CREATE TABLE `api_keys` (
  `id` int(11) NOT NULL,
  `key_name` varchar(50) NOT NULL COMMENT 'API密钥名称',
  `api_key` varchar(32) NOT NULL COMMENT 'API密钥',
  `status` tinyint(1) NOT NULL DEFAULT '1' COMMENT '状态:0禁用,1启用',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `last_use_time` datetime DEFAULT NULL COMMENT '最后使用时间',
  `use_count` int(11) NOT NULL DEFAULT '0' COMMENT '使用次数',
  `description` varchar(255) DEFAULT NULL COMMENT '备注说明',
  `key_value` varchar(255) NOT NULL,
  `name` varchar(100) NOT NULL DEFAULT 'API Key',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `webhook_config` text,
  `enable_card_encryption` tinyint(1) DEFAULT '0' COMMENT '???????????????',
  `require_machine_code` tinyint(1) NOT NULL DEFAULT '0' COMMENT '核销时强制传入机器码',
  `machine_spec_once_config` text COMMENT '同机规格一次限制JSON'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

--
-- 转存表中的数据 `api_keys`
--

INSERT INTO `api_keys` (`id`, `key_name`, `api_key`, `status`, `create_time`, `last_use_time`, `use_count`, `description`, `key_value`, `name`, `update_time`, `webhook_config`, `enable_card_encryption`, `require_machine_code`, `machine_spec_once_config`) VALUES
(9, '测试', '4c448252bf7a42e5a35e0739d1819bf3', 1, '2026-06-03 16:39:40', '2026-06-03 17:00:13', 1, '', 'ef3207e2-13ce-46d8-b38e-72d35fd6271d', 'API Key', '2026-06-03 17:00:52', '{\"url\":\"http://localhost:5173/api/custom/4c448252bf7a42e5a35e0739d1819bf3/use\",\"method\":\"GET\",\"isCustomUrl\":true,\"params\":[{\"key\":\"key\",\"type\":\"variable\",\"value\":\"card_key\"},{\"key\":\"kye1\",\"type\":\"variable\",\"value\":\"api_key\"}],\"response\":[{\"key\":\"code\",\"type\":\"variable\",\"value\":\"status_code\"},{\"key\":\"msg\",\"type\":\"variable\",\"value\":\"message\"},{\"key\":\"data\",\"type\":\"variable\",\"value\":\"remaining_count\"}],\"statusCodes\":[{\"key\":\"success\",\"label\":\"验证成功\",\"value\":\"200\"},{\"key\":\"not_found\",\"label\":\"卡密不存在\",\"value\":\"404\"},{\"key\":\"expired\",\"label\":\"卡密已过期\",\"value\":\"401\"},{\"key\":\"used\",\"label\":\"卡密已使用/停用\",\"value\":\"402\"},{\"key\":\"no_count\",\"label\":\"次数已用尽\",\"value\":\"403\"},{\"key\":\"error\",\"label\":\"其他错误\",\"value\":\"500\"}]}', 0, 0, NULL),
(10, '测试1', 'fc2f36a70be4499cae351b788622a335', 1, '2026-06-03 17:19:47', NULL, 0, '', '54d4b107-302f-4d02-be07-f4a7656cce97', 'API Key', '2026-06-03 17:19:46', NULL, 0, 0, NULL);

-- --------------------------------------------------------

--
-- 表的结构 `api_key_machine_spec_redemption`
--

CREATE TABLE `api_key_machine_spec_redemption` (
  `id` bigint(20) NOT NULL,
  `api_key_id` bigint(20) NOT NULL,
  `machine_code` varchar(255) NOT NULL,
  `spec_key` varchar(128) NOT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

-- --------------------------------------------------------

--
-- 表的结构 `cards`
--

CREATE TABLE `cards` (
  `id` int(11) NOT NULL,
  `card_key` varchar(512) DEFAULT NULL,
  `encrypted_key` varchar(255) DEFAULT NULL,
  `status` tinyint(1) NOT NULL DEFAULT '0' COMMENT '0:未使用 1:已使用 2:已停用',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `use_time` datetime DEFAULT NULL,
  `expire_time` datetime DEFAULT NULL,
  `duration` int(11) NOT NULL DEFAULT '0',
  `verify_method` enum('web','post','get') DEFAULT NULL,
  `allow_reverify` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否允许同设备重复验证(1:允许, 0:不允许)',
  `device_id` varchar(64) DEFAULT NULL,
  `encryption_type` varchar(50) DEFAULT NULL,
  `card_type` enum('time','count','time_count') NOT NULL DEFAULT 'time' COMMENT '卡密类型：time-时间卡密，count-次数卡密，time_count-时间+次数卡密',
  `total_count` int(11) NOT NULL DEFAULT '0' COMMENT '总次数（次数卡密专用）',
  `remaining_count` int(11) NOT NULL DEFAULT '0' COMMENT '剩余次数（次数卡密专用）',
  `creator_type` enum('admin','user') NOT NULL DEFAULT 'admin' COMMENT '创建者类型：admin-管理员，user-普通用户',
  `creator_id` int(11) NOT NULL COMMENT '创建者ID（对应admins表或users表的id）',
  `creator_name` varchar(50) NOT NULL COMMENT '创建者用户名',
  `ip_address` varchar(255) DEFAULT NULL,
  `api_key_id` bigint(20) DEFAULT NULL,
  `machine_code` varchar(255) DEFAULT NULL,
  `stack_time_if_same_machine` tinyint(1) NOT NULL DEFAULT '0',
  `merged_into_card_id` bigint(20) DEFAULT NULL,
  `allow_self_unbind` tinyint(1) NOT NULL DEFAULT '0' COMMENT '允许用户在首页自助解绑机器码',
  `single_duration` int(11) NOT NULL DEFAULT '0' COMMENT '时间+次数卡：单个时长',
  `uses_per_cycle` int(11) NOT NULL DEFAULT '0' COMMENT '时间+次数卡：单个时长内允许使用次数',
  `cycle_start_time` datetime DEFAULT NULL COMMENT '时间+次数卡：当前窗口起点',
  `cycle_use_count` int(11) NOT NULL DEFAULT '0' COMMENT '时间+次数卡：当前窗口已用次数'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

--
-- 转存表中的数据 `cards`
--

INSERT INTO `cards` (`id`, `card_key`, `encrypted_key`, `status`, `create_time`, `use_time`, `expire_time`, `duration`, `verify_method`, `allow_reverify`, `device_id`, `encryption_type`, `card_type`, `total_count`, `remaining_count`, `creator_type`, `creator_id`, `creator_name`, `ip_address`, `api_key_id`, `machine_code`, `stack_time_if_same_machine`, `merged_into_card_id`, `allow_self_unbind`) VALUES
(73, '+LPvEOy4gTgt4NHV$m6y1H3qzfpB7kzTmGaiQbV9Y8gJNi3vGdBGPKRE7oT3F4sv278azbn45vGnQ3K36EwP1QZDWN2L6SXbayEyvMB8u2NOaqU27pSc+nXmopSlPiGGUOfAsf5JDeJDJBymtx+KGIOLhCz8/FMsMxcm+LnVDgoECGsxVpZvCQ+JM6LTxcFpdnk+C9jctJQbFrLv7LyEPyNIEYchqs8Bhxkq5vlhGogSMAN4=$MGUCMQDAaUb+cHYFdnC3yKUMLedXLTNQZOsqPLsSfHrUHcLKKvzN9trHjmIjZ09POzxkfw0CMHNRoK+2ekbQ1raTG/ft9yddOTAf8bSbVXi3k1RWltNm9AzzvzYRbQBu9RiwFmwbyQ==', 'wrcRrQQHTqdkaqhdQmWu3+RpVpGIi4V95sJRqrRmA1Y=', 1, '2026-02-08 19:57:38', '2026-02-08 20:08:50', NULL, 30, 'web', 1, NULL, 'advanced', 'count', 100, 100, 'admin', 2, 'admin', NULL, NULL, NULL, 0, NULL, 0),
(74, 'JBNsnh2/GT1jO27l$pPARlplITSsNvjXZUaKnLZepOwrqCJBGQjObkgLpsNV7KlhtLroaYA7ba1/XqT11DSQTlITSoPMV/y0PnodKq5E7BMpXRc1AHzIaySYKXGvkPLKQwr+RvgiIqwNXwRIbtmKD1BG3z+uaIqGGqqLrQiFIaAdUaRrJX3UZaihjy3KTNYrR7x3n/+X/FMmYKJ3Qejl3i9eS6yXxWCiGah55G2xf++M6$MGUCMQDUNCGbcQ8BhHg7zFGzEB8KvWo3Eu+LN+2XmUAivtcP7mA2KlZ5sTv/aqpbyTpCqEQCMCskwXyEvliUfj1IdQ93Hbt6b71P4WYFJypTpUf+DyyQCwT0S3iU/j3WHlU4BTHb2w==', 'YcQPxy3vuUMPhyHHf3/JIX5sGgR96FhOGWGlqRM5kV0=', 1, '2026-02-08 20:02:53', '2026-02-08 20:03:19', NULL, 30, 'web', 1, NULL, 'advanced', 'time', 0, 0, 'admin', 2, 'admin', NULL, 7, NULL, 0, NULL, 0),
(75, 'XNgOS4saxILUrKss$Xb2bajK2WF8/JKnRvQyWKSQUyr4+lcqKph1gzeK0D5NFnu24YexLAPCekgqBGoP6K+icORymAvZoIg9zsCrvYXhyIY4iDeue+ppO0QiJApZezfl29+7ExCR8skbcyNawMYuk4g1LRL8xGxhtkbVpW5mtGcsvE4lMDUTAPWUSda6mQDE+9o7qJTEvW2h3ygafeIo6SGmcYDPMBImbn8NWFhzxR2YY$MGYCMQDfu9/lDaKDAyhIUlWdQhuf9GOUC00S3hea4Zd8BuHC+18ew9LbGVaOnxMz2KmK6/wCMQD2/Ysdd+G7j8H5+AlcK7NXmZaazx66+uGHCeAiiOl7GPG/x3QAaIn0uHM5cZCDhuM=', 'fMNZd1nV434dIpDG47Hx2cscQF1Yejvb60/koR7tagQ=', 1, '2026-02-08 20:09:11', '2026-02-08 20:09:41', NULL, 30, 'web', 1, NULL, 'advanced', 'time', 0, 0, 'admin', 2, 'admin', NULL, 8, NULL, 0, NULL, 0),
(76, '6ykiDDUbvO3JQKvu$IhNueM/FXOUzel8zEBZCHSM9zCn/MfBtnM/07SJhs3qZQJVixTKQtB9eKY3Fh1+KL4AMaLcX9trlLSQGbbjorAr0VVfUbs6ISLPXxLTy0oKcwY9mWg/ohgzgRSgNTGtd7LK/GgYCbY02gT+qbPt4Ch8e9sOaxe+bM0NyDi6qZtp35WKaw4a9+27tiz6X/+AsGSS6eu1qt82mPxFigAfjj6xHPmGa$MGQCMGrzjT9XkryiWSqCZr9dTgvQ7gb31+h5NepBHS+b9hXNWqMI3onxbGG36/nbz8oqewIwNAX5pkHdPhH4PfL/UI0Nvo38eLg+iz/zo9l8J3njpCcKFtLXPUpksFY/RbmNvYmc', 'xdXCKkyH541M5cGMkcXXsubLUIzZnp+TZIJXESv26Mg=', 1, '2026-02-08 20:12:03', '2026-02-08 20:56:58', NULL, 30, 'web', 1, NULL, 'advanced', 'time', 0, 0, 'admin', 2, 'admin', NULL, 8, NULL, 0, NULL, 0),
(77, 'ZlKYiB+uVnLmumFH$WfCV1/lyqqEj/m0RDxKWEbbuIolUipSsPHClsBGnew6biBzvG5KCyIEzkAOoKJ9quwSRQo2wOwgXu7fYqE9/B4Yk9jIo45/MAvn13LG72ZYzGI3+royXIBE9j1LsCHdkRfFCAczH05bCWC2czrYRRmYCWGx7AhKXWSjFewtZMLsBr/MDOgKun8v6BeTPpTsFU9T3L9nyhNtctpy3ooBhpOHcDbHw$MGUCMQDrdU769E7wCuu4mUctdoB7e8swY4gZ6eXjdlq8458cmKI2y55ZSYvm8kxAbi+4Y+MCMDJU0ui0rZe65xllQquQmuc+vYmERs2o0ZZ4eX0ByocfYG5Mjrq3MK2HLHXbhb321g==', 'viGTCJeZzvUl1oSM/x0t2JuB2o4tbkBfEBudbaYzVzk=', 1, '2026-02-08 20:26:02', '2026-02-08 20:57:50', NULL, 30, 'web', 1, NULL, 'advanced', 'time', 0, 0, 'admin', 2, 'admin', NULL, 8, NULL, 0, NULL, 0),
(78, 'Rz6DMLxZ28tSnMfX$v4TaFp4/SNCIu2kyon+1z5Mojc4fbAmhAoUyowmJrNNypyZ7/ojkWT/pPX2UlXDb80AvseXyQPXShoAVQi2a+IzzfYeIfjllolOqYW4Ixze+JqxSiSuGjtzq0ByFBVBfKKDrEsT9PZC6SW7Qgc0SzciPlkjeNO9INDHpuRuyQuQaGq0Mk7tfYOQpPnacLUGT2GWQ2Nw5Ls1AZG1Q3WeR9iPJ+acD$MGUCMQDeVTQpdfQQts9gkJGYO0LJPhWSb+Usu4XGueA+MxgTx1S1jkHsBG6D35aNGPpnBtkCMCmVWY608EvBTTAjSF/VsusHX32J6StVSwVD+M7qB2Fi1TeDe64mdytXnXci/MVWSw==', 'sVgu8gjEP9lNtD/atjh6e6v59+icP12dCzgYoTOtksE=', 0, '2026-02-08 20:57:19', NULL, NULL, 30, 'web', 1, NULL, 'advanced', 'time', 0, 0, 'admin', 2, 'admin', NULL, 7, NULL, 0, NULL, 0);

-- --------------------------------------------------------

--
-- 表的结构 `card_cipher`
--

CREATE TABLE `card_cipher` (
  `id` bigint(20) NOT NULL,
  `card_hash` varchar(191) NOT NULL COMMENT 'Argon2id hash of cardId + salt',
  `cipher_data` text NOT NULL COMMENT 'Base64 of Encrypted Payload',
  `sign_data` text NOT NULL COMMENT 'Base64 of ECC Signature',
  `salt` varchar(64) NOT NULL COMMENT 'Salt for Argon2id',
  `iv` varchar(64) NOT NULL COMMENT 'Base64 of AES-GCM IV',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

-- --------------------------------------------------------

--
-- 表的结构 `card_pricing`
--

CREATE TABLE `card_pricing` (
  `id` int(11) NOT NULL,
  `type` varchar(20) NOT NULL COMMENT 'time or count',
  `value` int(11) NOT NULL COMMENT 'duration or count',
  `price` decimal(10,2) NOT NULL,
  `description` varchar(100) NOT NULL,
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

--
-- 转存表中的数据 `card_pricing`
--

INSERT INTO `card_pricing` (`id`, `type`, `value`, `price`, `description`, `create_time`, `update_time`) VALUES
(1, 'time', 7, 0.01, '7天时间卡', '2026-01-14 20:01:56', '2026-01-16 11:47:56'),
(2, 'time', 15, 0.02, '15天时间卡', '2026-01-14 20:01:56', '2026-01-16 11:52:46'),
(3, 'time', 30, 35.00, '30天时间卡', '2026-01-14 20:01:56', '2026-01-14 20:01:56'),
(4, 'time', 60, 65.00, '60天时间卡', '2026-01-14 20:01:56', '2026-01-14 20:01:56'),
(5, 'time', 90, 90.00, '90天时间卡', '2026-01-14 20:01:56', '2026-01-14 20:01:56'),
(6, 'time', 180, 168.00, '180天时间卡', '2026-01-14 20:01:56', '2026-01-14 20:01:56'),
(7, 'count', 50, 12.00, '50次使用卡', '2026-01-14 20:01:56', '2026-01-14 20:01:56'),
(8, 'count', 100, 22.00, '100次使用卡', '2026-01-14 20:01:56', '2026-01-14 20:01:56'),
(9, 'count', 200, 40.00, '200次使用卡', '2026-01-14 20:01:56', '2026-01-14 20:01:56'),
(10, 'count', 500, 95.00, '500次使用卡', '2026-01-14 20:01:56', '2026-01-14 20:01:56'),
(11, 'count', 1000, 180.00, '1000次使用卡', '2026-01-14 20:01:56', '2026-01-14 20:01:56');

-- --------------------------------------------------------

--
-- 表的结构 `card_status`
--

CREATE TABLE `card_status` (
  `id` bigint(20) NOT NULL,
  `card_hash` varchar(191) NOT NULL,
  `remain_count` int(11) NOT NULL DEFAULT '0',
  `total_count` int(11) NOT NULL DEFAULT '0',
  `expire_time` datetime DEFAULT NULL,
  `last_use_time` datetime DEFAULT NULL,
  `is_valid` tinyint(1) DEFAULT '1',
  `cycle_start_time` datetime DEFAULT NULL COMMENT '时间+次数卡：当前窗口起点',
  `cycle_use_count` int(11) NOT NULL DEFAULT '0' COMMENT '时间+次数卡：当前窗口已用次数'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

-- --------------------------------------------------------

--
-- 表的结构 `features`
--

CREATE TABLE `features` (
  `id` int(11) NOT NULL,
  `icon` varchar(50) NOT NULL,
  `title` varchar(100) NOT NULL,
  `description` text NOT NULL,
  `sort_order` int(11) NOT NULL DEFAULT '0',
  `status` tinyint(1) NOT NULL DEFAULT '1'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

--
-- 转存表中的数据 `features`
--

INSERT INTO `features` (`id`, `icon`, `title`, `description`, `sort_order`, `status`) VALUES
(1, 'fas fa-shield-alt', '安全可靠', '采用先进的加密技术，确保卡密数据安全\n数据加密存储\n防暴力破解\n安全性验证', 1, 1),
(2, 'fas fa-code', 'API接口', '提供完整的API接口，支持多种验证方式\nRESTful API\n多种验证方式\n详细接口文档', 2, 1),
(3, 'fas fa-tachometer-alt', '高效稳定', '系统运行稳定，响应迅速\n快速响应\n稳定运行\n性能优化', 3, 1),
(4, 'fas fa-chart-line', '数据统计', '详细的数据统计和分析功能\n实时统计\n数据分析\n图表展示', 4, 1);

-- --------------------------------------------------------

--
-- 表的结构 `operation_logs`
--

CREATE TABLE `operation_logs` (
  `id` int(11) NOT NULL,
  `admin_id` int(11) NOT NULL,
  `admin_username` varchar(50) NOT NULL,
  `operation_type` varchar(30) NOT NULL COMMENT '操作类型',
  `operation_content` text NOT NULL COMMENT '操作内容',
  `ip_address` varchar(50) DEFAULT NULL COMMENT 'IP地址',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

--
-- 转存表中的数据 `operation_logs`
--

INSERT INTO `operation_logs` (`id`, `admin_id`, `admin_username`, `operation_type`, `operation_content`, `ip_address`, `create_time`) VALUES
(1, 2, 'admin', 'login', '管理员登录', '218.6.251.63', '2026-07-28 15:13:18'),
(2, 2, 'admin', 'login', '管理员登录', '218.6.251.63', '2026-07-28 15:13:44');

-- --------------------------------------------------------

--
-- 表的结构 `orders`
--

CREATE TABLE `orders` (
  `id` int(11) NOT NULL,
  `order_no` varchar(32) NOT NULL COMMENT 'Order No',
  `user_id` int(11) NOT NULL COMMENT 'User ID',
  `username` varchar(50) DEFAULT NULL COMMENT 'Username',
  `card_type` varchar(20) NOT NULL COMMENT 'Card Type',
  `card_spec` varchar(50) NOT NULL COMMENT 'Specification',
  `quantity` int(11) NOT NULL DEFAULT '1' COMMENT 'Quantity',
  `unit_price` decimal(10,2) DEFAULT '0.00' COMMENT 'Unit Price',
  `total_price` decimal(10,2) NOT NULL COMMENT 'Total Price',
  `status` varchar(20) NOT NULL DEFAULT 'pending' COMMENT 'Status: pending, completed, failed',
  `payment_method` varchar(20) DEFAULT 'wechat' COMMENT 'Payment Method',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  `pay_time` datetime DEFAULT NULL COMMENT 'Payment Time',
  `card_keys` text COMMENT 'Allocated Card Keys'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

-- --------------------------------------------------------

--
-- 表的结构 `settings`
--

CREATE TABLE `settings` (
  `id` int(11) NOT NULL,
  `name` varchar(50) NOT NULL,
  `value` text NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

--
-- 转存表中的数据 `settings`
--

INSERT INTO `settings` (`id`, `name`, `value`) VALUES
(1, 'site_title', '小小怪卡密验证系统'),
(2, 'site_subtitle', '专业的卡密验证解决方案'),
(3, 'copyright_text', '小小怪卡密系统 - All Rights Reserved'),
(4, 'contact_qq_group', '123456789'),
(5, 'contact_wechat_qr', 'assets/images/wechat-qr.jpg'),
(6, 'contact_email', 'support@example.com'),
(7, 'api_enabled', '1'),
(8, 'api_key', ''),
(9, 'smtp_server', 'smtp.qq.com'),
(10, 'smtp_port', '587'),
(11, 'smtp_email', 'admin@example.com'),
(12, 'smtp_password', '123'),
(13, 'smtp_ssl', 'true'),
(14, 'sender_name', 'XXG卡密系统'),
(15, 'notify_user_reg', 'true'),
(16, 'notify_order_create', 'true'),
(17, 'notify_key_used', 'false'),
(18, 'notify_sys_maint', 'true'),
(19, 'notify_sec_alert', 'true'),
(20, 'tpl_user_reg', 'ces '),
(21, 'tpl_order_notify', '您的订单已创建成功，订单号：{orderNumber}，请及时查看。123'),
(22, 'tpl_sys_maint', '系统将于{time}进行维护，预计维护时间{duration}，请提前做好准备。'),
(65, 'systemName', 'XXG卡密系统'),
(66, 'systemDescription', '专业的卡密管理系统'),
(67, 'defaultLanguage', 'zh-CN'),
(68, 'timezone', 'Asia/Shanghai'),
(69, 'autoBackup', 'true'),
(70, 'backupFrequency', 'daily'),
(71, 'backupRetention', '8'),
(72, 'dataCompression', 'true'),
(73, 'payment_enabled', 'true'),
(74, 'epay_api_url', 'https://www.ezfpy.cn/'),
(75, 'epay_pid', 'F2338'),
(76, 'epay_key', 'wzz908.'),
(77, 'epay_notify_url', ''),
(78, 'epay_return_url', ''),
(79, 'site_url', 'http://localhost:5173'),
(80, 'oauth_url', 'https://baoxian18.com'),
(81, 'oauth_appid', ''),
(82, 'oauth_appkey', ''),
(83, 'oauth_login_types', 'qq,wx,alipay'),
(84, 'oauth_callback_domain', ''),
(260, 'qqLogin', 'false'),
(261, 'authenticatorLogin', 'false'),
(262, 'aggregatedLogin', 'false');

-- --------------------------------------------------------

--
-- 表的结构 `simple_cards`
--

CREATE TABLE `simple_cards` (
  `id` int(11) NOT NULL,
  `card_key` varchar(128) NOT NULL,
  `status` tinyint(1) NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `use_time` datetime DEFAULT NULL,
  `expire_time` datetime DEFAULT NULL,
  `duration` int(11) NOT NULL DEFAULT '0',
  `verify_method` enum('web','post','get') DEFAULT 'web',
  `allow_reverify` tinyint(1) NOT NULL DEFAULT '1',
  `device_id` varchar(64) DEFAULT NULL,
  `card_type` enum('time','count','time_count') NOT NULL DEFAULT 'time',
  `total_count` int(11) NOT NULL DEFAULT '0',
  `remaining_count` int(11) NOT NULL DEFAULT '0',
  `creator_type` enum('admin','user') NOT NULL DEFAULT 'admin',
  `creator_id` int(11) NOT NULL,
  `creator_name` varchar(50) NOT NULL,
  `ip_address` varchar(255) DEFAULT NULL,
  `api_key_id` bigint(20) DEFAULT NULL,
  `machine_code` varchar(255) DEFAULT NULL,
  `stack_time_if_same_machine` tinyint(1) NOT NULL DEFAULT '0',
  `allow_self_unbind` tinyint(1) NOT NULL DEFAULT '0',
  `merged_into_card_id` bigint(20) DEFAULT NULL,
  `single_duration` int(11) NOT NULL DEFAULT '0' COMMENT '时间+次数卡：单个时长',
  `uses_per_cycle` int(11) NOT NULL DEFAULT '0' COMMENT '时间+次数卡：单个时长内允许使用次数',
  `cycle_start_time` datetime DEFAULT NULL COMMENT '时间+次数卡：当前窗口起点',
  `cycle_use_count` int(11) NOT NULL DEFAULT '0' COMMENT '时间+次数卡：当前窗口已用次数'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

--
-- 转存表中的数据 `simple_cards`
--

INSERT INTO `simple_cards` (`id`, `card_key`, `status`, `create_time`, `use_time`, `expire_time`, `duration`, `verify_method`, `allow_reverify`, `device_id`, `card_type`, `total_count`, `remaining_count`, `creator_type`, `creator_id`, `creator_name`, `ip_address`, `api_key_id`, `machine_code`, `stack_time_if_same_machine`, `allow_self_unbind`, `merged_into_card_id`) VALUES
(2, '123456789', 1, '2026-06-03 16:59:07', '2026-06-03 17:00:13', '2026-07-03 17:00:13', 30, 'web', 1, NULL, 'time', 0, 0, 'admin', 2, 'admin', '0:0:0:0:0:0:0:1', NULL, NULL, 0, 0, NULL),
(3, 'ces123456789', 0, '2026-06-03 17:01:18', '2026-06-03 17:01:24', NULL, 30, 'web', 1, 'custom_api', 'count', 100, 95, 'admin', 2, 'admin', '0:0:0:0:0:0:0:1', NULL, NULL, 0, 0, NULL),
(4, '123456', 0, '2026-06-03 17:21:23', NULL, NULL, 30, 'web', 1, NULL, 'time', 0, 0, 'admin', 2, 'admin', NULL, 10, NULL, 0, 0, NULL);

-- --------------------------------------------------------

--
-- 表的结构 `slides`
--

CREATE TABLE `slides` (
  `id` int(11) NOT NULL,
  `title` varchar(100) NOT NULL,
  `description` varchar(255) NOT NULL,
  `image_url` varchar(255) NOT NULL,
  `sort_order` int(11) NOT NULL DEFAULT '0',
  `status` tinyint(1) NOT NULL DEFAULT '1',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

--
-- 转存表中的数据 `slides`
--

INSERT INTO `slides` (`id`, `title`, `description`, `image_url`, `sort_order`, `status`, `create_time`) VALUES
(1, '安全可靠的验证系统', '采用先进的加密技术，确保您的数据安全', 'assets/images/slide1.jpg', 1, 1, '2025-05-06 09:13:25'),
(2, '便捷高效的验证流程', '支持多种验证方式，快速响应', 'assets/images/slide2.jpg', 2, 1, '2025-05-06 09:13:25'),
(3, '完整的API接口', '提供丰富的接口，便于集成', 'assets/images/slide3.jpg', 3, 1, '2025-05-06 09:13:25');

-- --------------------------------------------------------

--
-- 表的结构 `social_users`
--

CREATE TABLE `social_users` (
  `id` int(11) NOT NULL,
  `user_id` int(11) NOT NULL,
  `social_uid` varchar(100) NOT NULL,
  `social_type` varchar(20) NOT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

-- --------------------------------------------------------

--
-- 表的结构 `spring_session`
--

CREATE TABLE `spring_session` (
  `PRIMARY_ID` char(36) NOT NULL,
  `SESSION_ID` char(36) NOT NULL,
  `CREATION_TIME` bigint(20) NOT NULL,
  `LAST_ACCESS_TIME` bigint(20) NOT NULL,
  `MAX_INACTIVE_INTERVAL` int(11) NOT NULL,
  `EXPIRY_TIME` bigint(20) NOT NULL,
  `PRINCIPAL_NAME` varchar(100) DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

-- --------------------------------------------------------

--
-- 表的结构 `spring_session_attributes`
--

CREATE TABLE `spring_session_attributes` (
  `SESSION_PRIMARY_ID` char(36) NOT NULL,
  `ATTRIBUTE_NAME` varchar(200) NOT NULL,
  `ATTRIBUTE_BYTES` blob NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

-- --------------------------------------------------------

--
-- 表的结构 `system_maintenance`
--

CREATE TABLE `system_maintenance` (
  `id` int(11) NOT NULL,
  `enabled` tinyint(1) DEFAULT '0',
  `content` text,
  `maintenance_time` varchar(255) DEFAULT NULL,
  `start_time` varchar(255) DEFAULT NULL,
  `email_subject` varchar(255) DEFAULT NULL,
  `email_template` text
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

--
-- 转存表中的数据 `system_maintenance`
--

INSERT INTO `system_maintenance` (`id`, `enabled`, `content`, `maintenance_time`, `start_time`, `email_subject`, `email_template`) VALUES
(1, 0, '系统正在维护中，请稍后访问。', '8小时', '', '小小怪卡密系统维护通知', '');

-- --------------------------------------------------------

--
-- 表的结构 `users`
--

CREATE TABLE `users` (
  `id` int(11) NOT NULL,
  `username` varchar(50) NOT NULL COMMENT '用户名',
  `email` varchar(100) NOT NULL COMMENT '邮箱',
  `password` varchar(255) NOT NULL COMMENT '密码（加密存储）',
  `nickname` varchar(50) DEFAULT NULL COMMENT '昵称',
  `avatar` varchar(255) DEFAULT NULL COMMENT '头像URL',
  `phone` varchar(20) DEFAULT NULL COMMENT '手机号',
  `status` tinyint(1) NOT NULL DEFAULT '1' COMMENT '状态：0-禁用，1-启用',
  `email_verified` tinyint(1) NOT NULL DEFAULT '0' COMMENT '邮箱是否验证：0-未验证，1-已验证',
  `last_login_time` datetime DEFAULT NULL COMMENT '最后登录时间',
  `last_login_ip` varchar(50) DEFAULT NULL COMMENT '最后登录IP',
  `login_count` int(11) NOT NULL DEFAULT '0' COMMENT '登录次数',
  `register_ip` varchar(50) DEFAULT NULL COMMENT '注册IP',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `access_token` varchar(512) DEFAULT NULL,
  `refresh_token` varchar(512) DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='普通用户表' ROW_FORMAT=DYNAMIC;

--
-- 转存表中的数据 `users`
--

INSERT INTO `users` (`id`, `username`, `email`, `password`, `nickname`, `avatar`, `phone`, `status`, `email_verified`, `last_login_time`, `last_login_ip`, `login_count`, `register_ip`, `create_time`, `update_time`, `access_token`, `refresh_token`) VALUES
(1, 'testuser', 'test@example.com', '$2y$10$gxgRAiv63rkmLDQcg1WcdumpGSKoia1pt5hVYsK2cJSpcwzVRFnjq', '测试用户', NULL, NULL, 1, 0, '2026-01-29 20:52:25', '127.0.0.1', 4, '127.0.0.1', '2025-09-22 03:35:00', '2026-01-29 20:58:32', NULL, NULL);

-- --------------------------------------------------------

--
-- 表的结构 `user_api_keys`
--

CREATE TABLE `user_api_keys` (
  `id` bigint(20) NOT NULL,
  `user_id` bigint(20) NOT NULL,
  `api_key_id` bigint(20) NOT NULL,
  `assign_time` timestamp NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

-- --------------------------------------------------------

--
-- 表的结构 `user_sessions`
--

CREATE TABLE `user_sessions` (
  `id` int(11) NOT NULL,
  `user_id` int(11) NOT NULL COMMENT '用户ID',
  `session_token` varchar(64) NOT NULL COMMENT '会话令牌',
  `device_info` varchar(255) DEFAULT NULL COMMENT '设备信息',
  `ip_address` varchar(50) DEFAULT NULL COMMENT 'IP地址',
  `user_agent` text COMMENT '用户代理',
  `expires_at` datetime NOT NULL COMMENT '过期时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `last_activity` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后活动时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户会话表' ROW_FORMAT=DYNAMIC;

-- --------------------------------------------------------

--
-- 表的结构 `verification_codes`
--

CREATE TABLE `verification_codes` (
  `id` int(11) NOT NULL,
  `email` varchar(100) NOT NULL,
  `code` varchar(10) NOT NULL,
  `type` varchar(20) NOT NULL DEFAULT 'register' COMMENT 'register, reset_password',
  `expire_time` datetime NOT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC;

--
-- 转储表的索引
--

--
-- 表的索引 `admins`
--
ALTER TABLE `admins`
  ADD PRIMARY KEY (`id`) USING BTREE,
  ADD UNIQUE KEY `username` (`username`) USING BTREE;

--
-- 表的索引 `api_keys`
--
ALTER TABLE `api_keys`
  ADD PRIMARY KEY (`id`) USING BTREE,
  ADD UNIQUE KEY `api_key` (`api_key`) USING BTREE,
  ADD UNIQUE KEY `idx_api_key_value` (`key_value`(191)) USING BTREE;

--
-- 表的索引 `api_key_machine_spec_redemption`
--
ALTER TABLE `api_key_machine_spec_redemption`
  ADD PRIMARY KEY (`id`) USING BTREE,
  ADD UNIQUE KEY `uk_api_mc_spec` (`api_key_id`,`machine_code`(96),`spec_key`(64)) USING BTREE;

--
-- 表的索引 `cards`
--
ALTER TABLE `cards`
  ADD PRIMARY KEY (`id`) USING BTREE,
  ADD UNIQUE KEY `card_key` (`card_key`(191)) USING BTREE,
  ADD UNIQUE KEY `encrypted_key` (`encrypted_key`(191)) USING BTREE,
  ADD KEY `device_id` (`device_id`) USING BTREE,
  ADD KEY `creator_type` (`creator_type`) USING BTREE,
  ADD KEY `creator_id` (`creator_id`) USING BTREE,
  ADD KEY `creator_name` (`creator_name`) USING BTREE,
  ADD KEY `idx_machine_code` (`machine_code`) USING BTREE;

--
-- 表的索引 `card_cipher`
--
ALTER TABLE `card_cipher`
  ADD PRIMARY KEY (`id`) USING BTREE,
  ADD UNIQUE KEY `card_hash` (`card_hash`) USING BTREE;

--
-- 表的索引 `card_pricing`
--
ALTER TABLE `card_pricing`
  ADD PRIMARY KEY (`id`) USING BTREE;

--
-- 表的索引 `card_status`
--
ALTER TABLE `card_status`
  ADD PRIMARY KEY (`id`) USING BTREE,
  ADD UNIQUE KEY `card_hash` (`card_hash`) USING BTREE,
  ADD KEY `idx_card_hash` (`card_hash`) USING BTREE;

--
-- 表的索引 `features`
--
ALTER TABLE `features`
  ADD PRIMARY KEY (`id`) USING BTREE;

--
-- 表的索引 `operation_logs`
--
ALTER TABLE `operation_logs`
  ADD PRIMARY KEY (`id`) USING BTREE,
  ADD KEY `admin_id` (`admin_id`) USING BTREE,
  ADD KEY `operation_type` (`operation_type`) USING BTREE,
  ADD KEY `create_time` (`create_time`) USING BTREE;

--
-- 表的索引 `orders`
--
ALTER TABLE `orders`
  ADD PRIMARY KEY (`id`) USING BTREE,
  ADD UNIQUE KEY `order_no` (`order_no`) USING BTREE,
  ADD KEY `user_id` (`user_id`) USING BTREE;

--
-- 表的索引 `settings`
--
ALTER TABLE `settings`
  ADD PRIMARY KEY (`id`) USING BTREE,
  ADD UNIQUE KEY `name` (`name`) USING BTREE;

--
-- 表的索引 `simple_cards`
--
ALTER TABLE `simple_cards`
  ADD PRIMARY KEY (`id`) USING BTREE,
  ADD UNIQUE KEY `uk_simple_card_key` (`card_key`) USING BTREE,
  ADD KEY `idx_simple_machine_code` (`machine_code`) USING BTREE;

--
-- 表的索引 `slides`
--
ALTER TABLE `slides`
  ADD PRIMARY KEY (`id`) USING BTREE;

--
-- 表的索引 `social_users`
--
ALTER TABLE `social_users`
  ADD PRIMARY KEY (`id`) USING BTREE,
  ADD UNIQUE KEY `social_uid` (`social_uid`,`social_type`) USING BTREE,
  ADD KEY `user_id` (`user_id`) USING BTREE;

--
-- 表的索引 `spring_session`
--
ALTER TABLE `spring_session`
  ADD PRIMARY KEY (`PRIMARY_ID`) USING BTREE,
  ADD UNIQUE KEY `SPRING_SESSION_IX1` (`SESSION_ID`) USING BTREE,
  ADD KEY `SPRING_SESSION_IX2` (`EXPIRY_TIME`) USING BTREE,
  ADD KEY `SPRING_SESSION_IX3` (`PRINCIPAL_NAME`) USING BTREE;

--
-- 表的索引 `spring_session_attributes`
--
ALTER TABLE `spring_session_attributes`
  ADD PRIMARY KEY (`SESSION_PRIMARY_ID`,`ATTRIBUTE_NAME`) USING BTREE;

--
-- 表的索引 `system_maintenance`
--
ALTER TABLE `system_maintenance`
  ADD PRIMARY KEY (`id`) USING BTREE;

--
-- 表的索引 `users`
--
ALTER TABLE `users`
  ADD PRIMARY KEY (`id`) USING BTREE,
  ADD UNIQUE KEY `username` (`username`) USING BTREE,
  ADD UNIQUE KEY `email` (`email`) USING BTREE,
  ADD KEY `status` (`status`) USING BTREE,
  ADD KEY `create_time` (`create_time`) USING BTREE;

--
-- 表的索引 `user_api_keys`
--
ALTER TABLE `user_api_keys`
  ADD PRIMARY KEY (`id`) USING BTREE,
  ADD UNIQUE KEY `user_id` (`user_id`,`api_key_id`) USING BTREE;

--
-- 表的索引 `user_sessions`
--
ALTER TABLE `user_sessions`
  ADD PRIMARY KEY (`id`) USING BTREE,
  ADD UNIQUE KEY `session_token` (`session_token`) USING BTREE,
  ADD KEY `user_id` (`user_id`) USING BTREE,
  ADD KEY `expires_at` (`expires_at`) USING BTREE;

--
-- 表的索引 `verification_codes`
--
ALTER TABLE `verification_codes`
  ADD PRIMARY KEY (`id`) USING BTREE,
  ADD KEY `email` (`email`) USING BTREE,
  ADD KEY `code` (`code`) USING BTREE;

--
-- 在导出的表使用AUTO_INCREMENT
--

--
-- 使用表AUTO_INCREMENT `admins`
--
ALTER TABLE `admins`
  MODIFY `id` int(11) NOT NULL AUTO_INCREMENT, AUTO_INCREMENT=4;

--
-- 使用表AUTO_INCREMENT `api_keys`
--
ALTER TABLE `api_keys`
  MODIFY `id` int(11) NOT NULL AUTO_INCREMENT, AUTO_INCREMENT=11;

--
-- 使用表AUTO_INCREMENT `api_key_machine_spec_redemption`
--
ALTER TABLE `api_key_machine_spec_redemption`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- 使用表AUTO_INCREMENT `cards`
--
ALTER TABLE `cards`
  MODIFY `id` int(11) NOT NULL AUTO_INCREMENT, AUTO_INCREMENT=89;

--
-- 使用表AUTO_INCREMENT `card_cipher`
--
ALTER TABLE `card_cipher`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT, AUTO_INCREMENT=28;

--
-- 使用表AUTO_INCREMENT `card_pricing`
--
ALTER TABLE `card_pricing`
  MODIFY `id` int(11) NOT NULL AUTO_INCREMENT, AUTO_INCREMENT=12;

--
-- 使用表AUTO_INCREMENT `card_status`
--
ALTER TABLE `card_status`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT, AUTO_INCREMENT=28;

--
-- 使用表AUTO_INCREMENT `features`
--
ALTER TABLE `features`
  MODIFY `id` int(11) NOT NULL AUTO_INCREMENT, AUTO_INCREMENT=5;

--
-- 使用表AUTO_INCREMENT `operation_logs`
--
ALTER TABLE `operation_logs`
  MODIFY `id` int(11) NOT NULL AUTO_INCREMENT, AUTO_INCREMENT=3;

--
-- 使用表AUTO_INCREMENT `orders`
--
ALTER TABLE `orders`
  MODIFY `id` int(11) NOT NULL AUTO_INCREMENT, AUTO_INCREMENT=32;

--
-- 使用表AUTO_INCREMENT `settings`
--
ALTER TABLE `settings`
  MODIFY `id` int(11) NOT NULL AUTO_INCREMENT, AUTO_INCREMENT=554;

--
-- 使用表AUTO_INCREMENT `simple_cards`
--
ALTER TABLE `simple_cards`
  MODIFY `id` int(11) NOT NULL AUTO_INCREMENT, AUTO_INCREMENT=5;

--
-- 使用表AUTO_INCREMENT `slides`
--
ALTER TABLE `slides`
  MODIFY `id` int(11) NOT NULL AUTO_INCREMENT, AUTO_INCREMENT=4;

--
-- 使用表AUTO_INCREMENT `social_users`
--
ALTER TABLE `social_users`
  MODIFY `id` int(11) NOT NULL AUTO_INCREMENT;

--
-- 使用表AUTO_INCREMENT `users`
--
ALTER TABLE `users`
  MODIFY `id` int(11) NOT NULL AUTO_INCREMENT, AUTO_INCREMENT=6;

--
-- 使用表AUTO_INCREMENT `user_api_keys`
--
ALTER TABLE `user_api_keys`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- 使用表AUTO_INCREMENT `user_sessions`
--
ALTER TABLE `user_sessions`
  MODIFY `id` int(11) NOT NULL AUTO_INCREMENT;

--
-- 使用表AUTO_INCREMENT `verification_codes`
--
ALTER TABLE `verification_codes`
  MODIFY `id` int(11) NOT NULL AUTO_INCREMENT, AUTO_INCREMENT=5;

--
-- 限制导出的表
--

--
-- 限制表 `card_status`
--
ALTER TABLE `card_status`
  ADD CONSTRAINT `fk_card_status_hash` FOREIGN KEY (`card_hash`) REFERENCES `card_cipher` (`card_hash`) ON DELETE CASCADE;

--
-- 限制表 `spring_session_attributes`
--
ALTER TABLE `spring_session_attributes`
  ADD CONSTRAINT `SPRING_SESSION_ATTRIBUTES_FK` FOREIGN KEY (`SESSION_PRIMARY_ID`) REFERENCES `spring_session` (`PRIMARY_ID`) ON DELETE CASCADE;

--
-- 限制表 `user_sessions`
--
ALTER TABLE `user_sessions`
  ADD CONSTRAINT `user_sessions_ibfk_1` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE;
COMMIT;

/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
