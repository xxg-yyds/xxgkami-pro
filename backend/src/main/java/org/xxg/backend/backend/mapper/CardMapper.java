package org.xxg.backend.backend.mapper;

import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.xxg.backend.backend.entity.Card;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;

/**
 * 卡密数据访问层
 */
@Repository
public class CardMapper {

    private final JdbcTemplate jdbcTemplate;

    public CardMapper(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        ensureColumnsExist();
    }

    private void ensureColumnsExist() {
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN device_id VARCHAR(255)");
        } catch (Exception e) {
            // Ignore if column exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN ip_address VARCHAR(255)");
        } catch (Exception e) {
            // Ignore if column exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN api_key_id BIGINT");
        } catch (Exception e) {
            // Ignore if column exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN machine_code VARCHAR(255)");
        } catch (Exception e) {
            // Ignore if column exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD INDEX idx_machine_code (machine_code)");
        } catch (Exception e) {
            // Ignore if index exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN stack_time_if_same_machine TINYINT(1) NOT NULL DEFAULT 0");
        } catch (Exception e) {
            // exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN merged_into_card_id BIGINT NULL");
        } catch (Exception e) {
            // exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN allow_self_unbind TINYINT(1) NOT NULL DEFAULT 0 COMMENT '允许用户在首页自助解绑机器码'");
        } catch (Exception e) {
            // exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN duration_unit VARCHAR(10) NOT NULL DEFAULT 'days' COMMENT 'time card unit: days or hours'");
        } catch (Exception e) {
            // exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN require_device_unbind TINYINT(1) NOT NULL DEFAULT 0 COMMENT '自助解绑时须验证原设备码'");
        } catch (Exception e) {
            // exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN unbind_cooldown_hours INT NOT NULL DEFAULT 0 COMMENT '自助解绑冷却间隔(小时)，0=不限'");
        } catch (Exception e) {
            // exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN unbind_max_count INT NOT NULL DEFAULT 0 COMMENT '自助解绑次数上限，0=不限'");
        } catch (Exception e) {
            // exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN unbind_count INT NOT NULL DEFAULT 0 COMMENT '已累计自助解绑次数'");
        } catch (Exception e) {
            // exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN last_unbind_time DATETIME NULL COMMENT '最近一次自助解绑时间'");
        } catch (Exception e) {
            // exists
        }
        // 时间+次数混合卡密（time_count）：总时长内按单个时长划分固定窗口，每个窗口限制使用次数
        try {
            jdbcTemplate.execute("ALTER TABLE cards MODIFY COLUMN card_type ENUM('time','count','time_count') NOT NULL DEFAULT 'time'");
        } catch (Exception e) {
            // 已是最新定义或数据库不支持该语法，忽略
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN single_duration INT NOT NULL DEFAULT 0 COMMENT '时间+次数卡：单个时长'");
        } catch (Exception e) {
            // exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN uses_per_cycle INT NOT NULL DEFAULT 0 COMMENT '时间+次数卡：单个时长内允许使用次数'");
        } catch (Exception e) {
            // exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN cycle_start_time DATETIME NULL COMMENT '时间+次数卡：当前窗口起点'");
        } catch (Exception e) {
            // exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD COLUMN cycle_use_count INT NOT NULL DEFAULT 0 COMMENT '时间+次数卡：当前窗口已用次数'");
        } catch (Exception e) {
            // exists
        }
        // 重度使用场景优化：卡密量大时，status/card_type/create_time/api_key_id 上没有索引会导致
        // 统计计数、列表查询全表扫描，卡密越多越慢。索引已存在时 ADD INDEX 会报错，直接忽略即可。
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD INDEX idx_status (status)");
        } catch (Exception e) {
            // exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD INDEX idx_card_type (card_type)");
        } catch (Exception e) {
            // exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD INDEX idx_create_time (create_time)");
        } catch (Exception e) {
            // exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD INDEX idx_api_key_id (api_key_id)");
        } catch (Exception e) {
            // exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE cards ADD INDEX idx_status_create_time (status, create_time)");
        } catch (Exception e) {
            // exists
        }
        System.out.println("Successfully updated cards table columns.");
    }

    /**
     * 更新卡密状态
     * @param ids 卡密ID列表
     * @param status 新状态
     */
    public void updateStatus(List<Long> ids, int status) {
        if (ids == null || ids.isEmpty()) return;
        
        String sql = "UPDATE cards SET status = ? WHERE id IN (" + 
                     String.join(",", java.util.Collections.nCopies(ids.size(), "?")) + ")";
        
        Object[] args = new Object[ids.size() + 1];
        args[0] = status;
        for (int i = 0; i < ids.size(); i++) {
            args[i + 1] = ids.get(i);
        }
        
        jdbcTemplate.update(sql, args);
    }

    /**
     * 统计所有卡密数量
     */
    public int countTotalCards() {
        String sql = "SELECT COUNT(*) FROM cards";
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class);
        return count != null ? count : 0;
    }

    /**
     * 统计已使用卡密数量
     */
    public int countUsedCards() {
        String sql = "SELECT COUNT(*) FROM cards WHERE status IN (1, 4)";
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class);
        return count != null ? count : 0;
    }

    /**
     * 统计有效卡密数量
     */
    public int countActiveCards() {
        String sql = "SELECT COUNT(*) FROM cards WHERE status = 0";
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class);
        return count != null ? count : 0;
    }

    /**
     * 获取最近N天的卡密使用趋势（按 use_time 统计已使用）
     */
    public List<Map<String, Object>> getUsageTrend(int days) {
        String sql = "SELECT DATE(use_time) as date, COUNT(*) as count " +
                     "FROM cards " +
                     "WHERE use_time >= DATE_SUB(CURDATE(), INTERVAL ? DAY) " +
                     "AND status IN (1, 4) " +
                     "GROUP BY DATE(use_time) " +
                     "ORDER BY date ASC";
        
        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            Map<String, Object> map = new HashMap<>();
            map.put("date", rs.getDate("date").toString());
            map.put("count", rs.getInt("count"));
            return map;
        }, days);
    }

    /**
     * 获取最近N天新增未使用卡密趋势（按 create_time 统计 status=0）
     */
    public List<Map<String, Object>> getUnusedCreatedTrend(int days) {
        String sql = "SELECT DATE(create_time) as date, COUNT(*) as count " +
                     "FROM cards " +
                     "WHERE create_time >= DATE_SUB(CURDATE(), INTERVAL ? DAY) " +
                     "AND status = 0 " +
                     "GROUP BY DATE(create_time) " +
                     "ORDER BY date ASC";

        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            Map<String, Object> map = new HashMap<>();
            map.put("date", rs.getDate("date").toString());
            map.put("count", rs.getInt("count"));
            return map;
        }, days);
    }

    /**
     * 获取最近N天过期卡密趋势（按 expire_time 统计已到期）
     */
    public List<Map<String, Object>> getExpiredTrend(int days) {
        String sql = "SELECT DATE(expire_time) as date, COUNT(*) as count " +
                     "FROM cards " +
                     "WHERE expire_time IS NOT NULL " +
                     "AND expire_time >= DATE_SUB(CURDATE(), INTERVAL ? DAY) " +
                     "AND expire_time <= NOW() " +
                     "GROUP BY DATE(expire_time) " +
                     "ORDER BY date ASC";

        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            Map<String, Object> map = new HashMap<>();
            map.put("date", rs.getDate("date").toString());
            map.put("count", rs.getInt("count"));
            return map;
        }, days);
    }

    /**
     * 查找可用卡密
     * @param type 卡密类型 (time/count)
     * @param value 规格值 (duration or total_count)
     * @param limit 数量
     * @return 卡密列表
     */
    public List<Card> findAvailableCards(String type, int value, int limit) {
        String sql;
        if ("time".equals(type)) {
            sql = "SELECT * FROM cards WHERE card_type = ? AND duration = ? AND status = 0 LIMIT ?";
        } else {
            sql = "SELECT * FROM cards WHERE card_type = ? AND total_count = ? AND status = 0 LIMIT ?";
        }
        
        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            Card card = new Card();
            card.setId(rs.getLong("id"));
            card.setCardKey(rs.getString("card_key"));
            // ... other fields if needed
            return card;
        }, type, value, limit);
    }

    /**
     * 更新卡密使用信息
     * @param id 卡密ID
     * @param useTime 使用时间
     * @param deviceId 设备ID
     * @param ipAddress IP地址
     */
    public void updateUsage(Long id, java.time.LocalDateTime useTime, String deviceId, String ipAddress) {
        String sql = "UPDATE cards SET status = 1, use_time = ?, device_id = ?, ip_address = ? WHERE id = ?";
        jdbcTemplate.update(sql, Timestamp.valueOf(useTime), deviceId, ipAddress, id);
    }

    /**
     * 按 encrypted_key 同步主表（高级卡密核销用）。时间卡需写入 expire_time，管理端列表与倒计时依赖该字段。
     */
    public void updateUsageByHash(String cardHash, java.time.LocalDateTime useTime, int status, int remainingCount,
                                  java.time.LocalDateTime expireTime, String machineCode) {
        String sql = "UPDATE cards SET status = ?, use_time = ?, remaining_count = ?, expire_time = ?, machine_code = ? WHERE encrypted_key = ?";
        jdbcTemplate.update(sql, status, Timestamp.valueOf(useTime), remainingCount,
                expireTime != null ? Timestamp.valueOf(expireTime) : null, machineCode, cardHash);
    }

    /** 时间+次数卡（高级）核销后同步主表：额外同步当前窗口起点与窗口已用次数，供列表展示。 */
    public void updateUsageByHash(String cardHash, java.time.LocalDateTime useTime, int status, int remainingCount,
                                  java.time.LocalDateTime expireTime, String machineCode,
                                  java.time.LocalDateTime cycleStartTime, int cycleUseCount) {
        String sql = "UPDATE cards SET status = ?, use_time = ?, remaining_count = ?, expire_time = ?, machine_code = ?, " +
                "cycle_start_time = ?, cycle_use_count = ? WHERE encrypted_key = ?";
        jdbcTemplate.update(sql, status, Timestamp.valueOf(useTime), remainingCount,
                expireTime != null ? Timestamp.valueOf(expireTime) : null, machineCode,
                cycleStartTime != null ? Timestamp.valueOf(cycleStartTime) : null, cycleUseCount, cardHash);
    }

    /**
     * 更新卡密信息
     */
    public void update(Card card) {
        String sql = "UPDATE cards SET status = ?, use_time = ?, expire_time = ?, remaining_count = ?, " +
                     "device_id = ?, ip_address = ?, machine_code = ?, duration = ?, duration_unit = ?, total_count = ?, allow_reverify = ?, " +
                     "stack_time_if_same_machine = ?, allow_self_unbind = ?, require_device_unbind = ?, unbind_cooldown_hours = ?, " +
                     "unbind_max_count = ?, unbind_count = ?, last_unbind_time = ?, merged_into_card_id = ?, " +
                     "single_duration = ?, uses_per_cycle = ?, cycle_start_time = ?, cycle_use_count = ? WHERE id = ?";
        jdbcTemplate.update(sql,
            card.getStatus(),
            card.getUseTime() != null ? Timestamp.valueOf(card.getUseTime()) : null,
            card.getExpireTime() != null ? Timestamp.valueOf(card.getExpireTime()) : null,
            card.getRemainingCount(),
            card.getDeviceId(),
            card.getIpAddress(),
            card.getMachineCode(),
            card.getDuration(),
            normalizeDurationUnitForDb(card.getDurationUnit()),
            card.getTotalCount(),
            card.getAllowReverify(),
            Boolean.TRUE.equals(card.getStackTimeIfSameMachine()) ? 1 : 0,
            Boolean.TRUE.equals(card.getAllowSelfUnbind()) ? 1 : 0,
            Boolean.TRUE.equals(card.getRequireDeviceUnbind()) ? 1 : 0,
            card.getUnbindCooldownHours() != null ? card.getUnbindCooldownHours() : 0,
            card.getUnbindMaxCount() != null ? card.getUnbindMaxCount() : 0,
            card.getUnbindCount() != null ? card.getUnbindCount() : 0,
            card.getLastUnbindTime() != null ? Timestamp.valueOf(card.getLastUnbindTime()) : null,
            card.getMergedIntoCardId(),
            card.getSingleDuration() != null ? card.getSingleDuration() : 0,
            card.getUsesPerCycle() != null ? card.getUsesPerCycle() : 0,
            card.getCycleStartTime() != null ? Timestamp.valueOf(card.getCycleStartTime()) : null,
            card.getCycleUseCount() != null ? card.getCycleUseCount() : 0,
            card.getId()
        );
    }

    /**
     * 根据卡密查找
     * @param cardKey 卡密
     * @return Card对象
     */
    public Card findByCardKey(String cardKey) {
        String sql = "SELECT * FROM cards WHERE card_key = ?";
        try {
            return jdbcTemplate.queryForObject(sql, new CardRowMapper(), cardKey);
        } catch (org.springframework.dao.EmptyResultDataAccessException e) {
            return null;
        }
    }

    /**
     * 查找指定前缀 + 固定总长度下，纯数字后缀的最大值（与 simple_cards 合并查重时使用）。
     */
    public long maxNumericSuffixForPrefix(String prefix, int totalLength) {
        String p = prefix == null ? "" : prefix;
        List<String> keys;
        if (p.isEmpty()) {
            keys = jdbcTemplate.queryForList(
                    "SELECT card_key FROM cards WHERE LENGTH(card_key) = ? AND card_key REGEXP '^[0-9]+$'",
                    String.class,
                    totalLength
            );
        } else {
            keys = jdbcTemplate.queryForList(
                    "SELECT card_key FROM cards WHERE card_key LIKE ? AND LENGTH(card_key) = ?",
                    String.class,
                    p + "%",
                    totalLength
            );
        }
        long max = 0;
        for (String key : keys) {
            if (key == null || !key.startsWith(p)) {
                continue;
            }
            String suffix = key.substring(p.length());
            if (!suffix.matches("\\d+")) {
                continue;
            }
            try {
                max = Math.max(max, Long.parseLong(suffix));
            } catch (NumberFormatException ignored) {
                // skip
            }
        }
        return max;
    }

    /**
     * 根据卡密列表查找
     * @param cardKeys 卡密列表
     * @return Card对象列表
     */
    public List<Card> findByCardKeys(List<String> cardKeys) {
        if (cardKeys == null || cardKeys.isEmpty()) {
            return new ArrayList<>();
        }
        String sql = "SELECT * FROM cards WHERE card_key IN (" + 
                     String.join(",", Collections.nCopies(cardKeys.size(), "?")) + ")";
        return jdbcTemplate.query(sql, new CardRowMapper(), cardKeys.toArray());
    }

    /**
     * 批量插入卡密
     */
    public void batchInsert(List<Card> cards) {
        String sql = "INSERT INTO cards (card_key, encrypted_key, card_type, duration, duration_unit, total_count, remaining_count, status, verify_method, encryption_type, allow_reverify, create_time, creator_type, creator_id, creator_name, api_key_id, stack_time_if_same_machine, allow_self_unbind, require_device_unbind, unbind_cooldown_hours, unbind_max_count, unbind_count, merged_into_card_id, single_duration, uses_per_cycle) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        jdbcTemplate.batchUpdate(sql, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                Card card = cards.get(i);
                ps.setString(1, card.getCardKey());
                ps.setString(2, card.getEncryptedKey());
                ps.setString(3, card.getCardType());
                ps.setInt(4, card.getDuration());
                ps.setString(5, normalizeDurationUnitForDb(card.getDurationUnit()));
                ps.setInt(6, card.getTotalCount());
                ps.setInt(7, card.getRemainingCount());
                ps.setInt(8, card.getStatus());
                ps.setString(9, card.getVerifyMethod());
                ps.setString(10, card.getEncryptionType());
                ps.setInt(11, card.getAllowReverify());
                ps.setTimestamp(12, Timestamp.valueOf(card.getCreateTime()));
                ps.setString(13, card.getCreatorType());
                ps.setLong(14, card.getCreatorId());
                ps.setString(15, card.getCreatorName());
                if (card.getApiKeyId() != null) {
                    ps.setLong(16, card.getApiKeyId());
                } else {
                    ps.setNull(16, java.sql.Types.BIGINT);
                }
                ps.setInt(17, Boolean.TRUE.equals(card.getStackTimeIfSameMachine()) ? 1 : 0);
                ps.setInt(18, Boolean.TRUE.equals(card.getAllowSelfUnbind()) ? 1 : 0);
                ps.setInt(19, Boolean.TRUE.equals(card.getRequireDeviceUnbind()) ? 1 : 0);
                ps.setInt(20, card.getUnbindCooldownHours() != null ? card.getUnbindCooldownHours() : 0);
                ps.setInt(21, card.getUnbindMaxCount() != null ? card.getUnbindMaxCount() : 0);
                ps.setInt(22, card.getUnbindCount() != null ? card.getUnbindCount() : 0);
                if (card.getMergedIntoCardId() != null) {
                    ps.setLong(23, card.getMergedIntoCardId());
                } else {
                    ps.setNull(23, java.sql.Types.BIGINT);
                }
                ps.setInt(24, card.getSingleDuration() != null ? card.getSingleDuration() : 0);
                ps.setInt(25, card.getUsesPerCycle() != null ? card.getUsesPerCycle() : 0);
            }

            @Override
            public int getBatchSize() {
                return cards.size();
            }
        });
    }

    /**
     * 获取所有卡密
     */
    public List<Card> findByApiKeyId(Long apiKeyId) {
        String sql = "SELECT * FROM cards WHERE api_key_id = ? ORDER BY create_time DESC";
        return jdbcTemplate.query(sql, new CardRowMapper(), apiKeyId);
    }

    public int countByApiKeyId(Long apiKeyId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM cards WHERE api_key_id = ?",
                Integer.class,
                apiKeyId
        );
        return count != null ? count : 0;
    }

    public List<Card> findAll() {
        String sql = "SELECT * FROM cards ORDER BY create_time DESC";
        return jdbcTemplate.query(sql, new CardRowMapper());
    }

    /**
     * 查找同机器码上可作为「时长叠加锚点」的候选时间卡（需结合 card_status / 有效期在业务层筛选）。
     */
    public List<Card> listStackAnchorCandidates(String machineCode, Long excludeCardId) {
        if (machineCode == null || machineCode.isEmpty()) {
            return new ArrayList<>();
        }
        Long ex = excludeCardId != null ? excludeCardId : -1L;
        String sql = "SELECT * FROM cards WHERE machine_code = ? AND card_type = 'time' AND status = 1 AND id <> ?";
        return jdbcTemplate.query(sql, new CardRowMapper(), machineCode, ex);
    }

    public void updateExpireTimeById(Long cardId, java.time.LocalDateTime expireTime) {
        jdbcTemplate.update("UPDATE cards SET expire_time = ? WHERE id = ?",
                expireTime != null ? Timestamp.valueOf(expireTime) : null, cardId);
    }

    /** 核销「续期叠加」的卡：标记合并状态并记录续期到哪张主卡 */
    public void markCardMergedInto(Long consumedCardId, Long anchorCardId, java.time.LocalDateTime useTime,
                                   String machineCode, String deviceId, String ipAddress) {
        jdbcTemplate.update(
                "UPDATE cards SET status = 4, merged_into_card_id = ?, use_time = ?, expire_time = NULL, machine_code = ?, device_id = ?, ip_address = ? WHERE id = ?",
                anchorCardId,
                Timestamp.valueOf(useTime),
                machineCode,
                deviceId,
                ipAddress,
                consumedCardId);
    }

    public void delete(Long id) {
        jdbcTemplate.update("DELETE FROM cards WHERE id = ?", id);
    }

    /** 仅更新 status，用于管理员启用/暂停 */
    public void updateStatusOnly(Long id, int status) {
        jdbcTemplate.update("UPDATE cards SET status = ? WHERE id = ?", status, id);
    }

    /** 按 encrypted_key 补写 expire_time（高级时间卡历史数据修复） */
    public void updateExpireTimeByHash(String cardHash, java.time.LocalDateTime expireTime) {
        jdbcTemplate.update(
                "UPDATE cards SET expire_time = ? WHERE encrypted_key = ?",
                expireTime != null ? Timestamp.valueOf(expireTime) : null,
                cardHash);
    }

    public Card findById(Long id) {
        String sql = "SELECT * FROM cards WHERE id = ?";
        try {
            return jdbcTemplate.queryForObject(sql, new CardRowMapper(), id);
        } catch (org.springframework.dao.EmptyResultDataAccessException e) {
            return null;
        }
    }

    /** 服务端分页可搜索字段白名单，防止把用户输入拼进列名导致注入。 */
    private static final java.util.Set<String> FILTERABLE_FIELDS = java.util.Set.of("card_key", "machine_code", "ip_address");

    private static String normalizeFilterField(String field) {
        return FILTERABLE_FIELDS.contains(field) ? field : "card_key";
    }

    /**
     * 服务端分页专用：按字段模糊搜索统计总数。
     */
    public long countByFilter(String field, String keyword) {
        String col = normalizeFilterField(field);
        String kw = keyword == null ? "" : keyword.trim();
        Long count;
        if (kw.isEmpty()) {
            count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM cards", Long.class);
        } else {
            count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM cards WHERE " + col + " LIKE ?",
                    Long.class,
                    "%" + kw + "%"
            );
        }
        return count != null ? count : 0L;
    }

    /**
     * 服务端分页专用：按字段模糊搜索，按创建时间倒序取前 limit 条。
     * 配合业务层对 cards / simple_cards 两表结果做内存归并后再切页，避免跨表 UNION 列不对齐的问题。
     */
    public List<Card> findTopByFilter(String field, String keyword, int limit) {
        String col = normalizeFilterField(field);
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.isEmpty()) {
            return jdbcTemplate.query(
                    "SELECT * FROM cards ORDER BY create_time DESC LIMIT ?",
                    new CardRowMapper(),
                    limit
            );
        }
        return jdbcTemplate.query(
                "SELECT * FROM cards WHERE " + col + " LIKE ? ORDER BY create_time DESC LIMIT ?",
                new CardRowMapper(),
                "%" + kw + "%",
                limit
        );
    }

    /**
     * 跨分页批量勾选专用：只返回命中的 id，不带其余字段，避免像全量列表那样传输过多数据。
     * condition 取值 expired（时间卡且已到期，非永久）或 used（status != 0），其他值不附加条件。
     */
    public List<Long> findIdsByFilter(String field, String keyword, String condition) {
        String col = normalizeFilterField(field);
        String kw = keyword == null ? "" : keyword.trim();
        StringBuilder sql = new StringBuilder("SELECT id FROM cards WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (!kw.isEmpty()) {
            sql.append(" AND ").append(col).append(" LIKE ?");
            args.add("%" + kw + "%");
        }
        if ("expired".equals(condition)) {
            sql.append(" AND card_type IN ('time','time_count') AND duration_unit <> 'permanent' AND expire_time IS NOT NULL AND expire_time <= NOW()");
        } else if ("used".equals(condition)) {
            sql.append(" AND status <> 0");
        }
        return jdbcTemplate.queryForList(sql.toString(), Long.class, args.toArray());
    }

    private static class CardRowMapper implements RowMapper<Card> {
        @Override
        public Card mapRow(ResultSet rs, int rowNum) throws SQLException {
            Card card = new Card();
            card.setId(rs.getLong("id"));
            card.setCardKey(rs.getString("card_key"));
            card.setEncryptedKey(rs.getString("encrypted_key"));
            card.setCardType(rs.getString("card_type"));
            card.setDuration(rs.getInt("duration"));
            try {
                card.setDurationUnit(rs.getString("duration_unit"));
            } catch (SQLException ignored) {
                card.setDurationUnit("days");
            }
            card.setTotalCount(rs.getInt("total_count"));
            card.setRemainingCount(rs.getInt("remaining_count"));
            card.setStatus(rs.getInt("status"));
            card.setVerifyMethod(rs.getString("verify_method"));
            card.setEncryptionType(rs.getString("encryption_type"));
            card.setAllowReverify(rs.getInt("allow_reverify"));
            if (rs.getTimestamp("create_time") != null) {
                card.setCreateTime(rs.getTimestamp("create_time").toLocalDateTime());
            }
            if (rs.getTimestamp("use_time") != null) {
                card.setUseTime(rs.getTimestamp("use_time").toLocalDateTime());
            }
            if (rs.getTimestamp("expire_time") != null) {
                card.setExpireTime(rs.getTimestamp("expire_time").toLocalDateTime());
            }
            card.setCreatorType(rs.getString("creator_type"));
            card.setCreatorId(rs.getLong("creator_id"));
            card.setCreatorName(rs.getString("creator_name"));
            try {
                card.setDeviceId(rs.getString("device_id"));
                card.setIpAddress(rs.getString("ip_address"));
            } catch (SQLException e) {
                // Ignore
            }
            try {
                long apiKeyId = rs.getLong("api_key_id");
                if (!rs.wasNull()) {
                    card.setApiKeyId(apiKeyId);
                }
            } catch (SQLException e) {
                // Ignore
            }
            try {
                card.setMachineCode(rs.getString("machine_code"));
            } catch (SQLException e) {
                // Ignore
            }
            try {
                card.setStackTimeIfSameMachine(rs.getInt("stack_time_if_same_machine") == 1);
            } catch (SQLException ignored) {
            }
            try {
                card.setAllowSelfUnbind(rs.getInt("allow_self_unbind") == 1);
            } catch (SQLException ignored) {
            }
            try {
                card.setRequireDeviceUnbind(rs.getInt("require_device_unbind") == 1);
            } catch (SQLException ignored) {
            }
            try {
                card.setUnbindCooldownHours(rs.getInt("unbind_cooldown_hours"));
            } catch (SQLException ignored) {
            }
            try {
                card.setUnbindMaxCount(rs.getInt("unbind_max_count"));
            } catch (SQLException ignored) {
            }
            try {
                card.setUnbindCount(rs.getInt("unbind_count"));
            } catch (SQLException ignored) {
            }
            try {
                if (rs.getTimestamp("last_unbind_time") != null) {
                    card.setLastUnbindTime(rs.getTimestamp("last_unbind_time").toLocalDateTime());
                }
            } catch (SQLException ignored) {
            }
            try {
                long merged = rs.getLong("merged_into_card_id");
                if (!rs.wasNull()) {
                    card.setMergedIntoCardId(merged);
                }
            } catch (SQLException ignored) {
            }
            try {
                card.setSingleDuration(rs.getInt("single_duration"));
            } catch (SQLException ignored) {
            }
            try {
                card.setUsesPerCycle(rs.getInt("uses_per_cycle"));
            } catch (SQLException ignored) {
            }
            try {
                if (rs.getTimestamp("cycle_start_time") != null) {
                    card.setCycleStartTime(rs.getTimestamp("cycle_start_time").toLocalDateTime());
                }
            } catch (SQLException ignored) {
            }
            try {
                card.setCycleUseCount(rs.getInt("cycle_use_count"));
            } catch (SQLException ignored) {
            }
            card.setStorageType("encrypted");
            return card;
        }
    }

    static String normalizeDurationUnitForDb(String unit) {
        if (unit != null && "hours".equalsIgnoreCase(unit.trim())) {
            return "hours";
        }
        if (unit != null && "permanent".equalsIgnoreCase(unit.trim())) {
            return "permanent";
        }
        return "days";
    }
}
