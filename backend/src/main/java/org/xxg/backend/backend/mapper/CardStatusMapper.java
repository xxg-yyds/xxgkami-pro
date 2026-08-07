package org.xxg.backend.backend.mapper;

import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.xxg.backend.backend.entity.CardStatus;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Repository
public class CardStatusMapper {

    private final JdbcTemplate jdbcTemplate;

    /** 卡密核销高频读取 card_status，量大/并发高时用 Redis 做短 TTL 读缓存，减少打到 MySQL 的次数。 */
    @Autowired(required = false)
    private RedissonClient redissonClient;

    private static final String CACHE_PREFIX = "xxg:card_status:";
    private static final Duration CACHE_TTL = Duration.ofSeconds(30);

    public CardStatusMapper(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        ensureColumnsExist();
    }

    /** 时间+次数混合卡密（time_count）：高级卡的窗口运行时状态权威存储在 card_status。 */
    private void ensureColumnsExist() {
        try {
            jdbcTemplate.execute("ALTER TABLE card_status ADD COLUMN cycle_start_time DATETIME NULL COMMENT '时间+次数卡：当前窗口起点'");
        } catch (Exception e) {
            // exists
        }
        try {
            jdbcTemplate.execute("ALTER TABLE card_status ADD COLUMN cycle_use_count INT NOT NULL DEFAULT 0 COMMENT '时间+次数卡：当前窗口已用次数'");
        } catch (Exception e) {
            // exists
        }
    }

    public void insert(CardStatus cardStatus) {
        String sql = "INSERT INTO card_status (card_hash, remain_count, total_count, expire_time, is_valid) VALUES (?, ?, ?, ?, ?)";
        jdbcTemplate.update(sql, 
            cardStatus.getCardHash(),
            cardStatus.getRemainCount(),
            cardStatus.getTotalCount(),
            cardStatus.getExpireTime() != null ? Timestamp.valueOf(cardStatus.getExpireTime()) : null,
            cardStatus.getIsValid()
        );
    }

    /** 批量插入（配合外层事务，避免大批量生成时逐条插入拖慢速度、且中途失败导致数据不一致）。 */
    public void batchInsert(List<CardStatus> cardStatuses) {
        if (cardStatuses == null || cardStatuses.isEmpty()) {
            return;
        }
        String sql = "INSERT INTO card_status (card_hash, remain_count, total_count, expire_time, is_valid) VALUES (?, ?, ?, ?, ?)";
        jdbcTemplate.batchUpdate(sql, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                CardStatus s = cardStatuses.get(i);
                ps.setString(1, s.getCardHash());
                ps.setInt(2, s.getRemainCount());
                ps.setInt(3, s.getTotalCount());
                if (s.getExpireTime() != null) {
                    ps.setTimestamp(4, Timestamp.valueOf(s.getExpireTime()));
                } else {
                    ps.setNull(4, Types.TIMESTAMP);
                }
                ps.setInt(5, s.getIsValid());
            }

            @Override
            public int getBatchSize() {
                return cardStatuses.size();
            }
        });
    }

    private static final RowMapper<CardStatus> ROW_MAPPER = (rs, rowNum) -> {
        CardStatus c = new CardStatus();
        c.setId(rs.getLong("id"));
        c.setCardHash(rs.getString("card_hash"));
        c.setRemainCount(rs.getInt("remain_count"));
        c.setTotalCount(rs.getInt("total_count"));
        if (rs.getTimestamp("expire_time") != null) {
            c.setExpireTime(rs.getTimestamp("expire_time").toLocalDateTime());
        }
        if (rs.getTimestamp("last_use_time") != null) {
            c.setLastUseTime(rs.getTimestamp("last_use_time").toLocalDateTime());
        }
        c.setIsValid(rs.getInt("is_valid"));
        try {
            if (rs.getTimestamp("cycle_start_time") != null) {
                c.setCycleStartTime(rs.getTimestamp("cycle_start_time").toLocalDateTime());
            }
        } catch (SQLException ignored) {
        }
        try {
            c.setCycleUseCount(rs.getInt("cycle_use_count"));
        } catch (SQLException ignored) {
        }
        return c;
    };

    public CardStatus findByCardHash(String cardHash) {
        CardStatus cached = readCache(cardHash);
        if (cached != null) {
            return cached;
        }
        String sql = "SELECT * FROM card_status WHERE card_hash = ?";
        CardStatus result;
        try {
            result = jdbcTemplate.queryForObject(sql, ROW_MAPPER, cardHash);
        } catch (org.springframework.dao.EmptyResultDataAccessException e) {
            result = null;
        }
        writeCache(cardHash, result);
        return result;
    }

    /** 批量按 card_hash 查询，避免管理端列表在大批量卡密上逐条查询（N+1）。 */
    public Map<String, CardStatus> findByCardHashes(List<String> cardHashes) {
        Map<String, CardStatus> map = new HashMap<>();
        if (cardHashes == null || cardHashes.isEmpty()) {
            return map;
        }
        List<String> distinct = cardHashes.stream().distinct().filter(h -> h != null && !h.isEmpty()).toList();
        if (distinct.isEmpty()) {
            return map;
        }
        // 分批查询，避免单条 SQL 的 IN 列表在超大批量下过长
        int batchSize = 1000;
        for (int start = 0; start < distinct.size(); start += batchSize) {
            List<String> chunk = distinct.subList(start, Math.min(start + batchSize, distinct.size()));
            String placeholders = String.join(",", Collections.nCopies(chunk.size(), "?"));
            String sql = "SELECT * FROM card_status WHERE card_hash IN (" + placeholders + ")";
            List<CardStatus> rows = jdbcTemplate.query(sql, ROW_MAPPER, chunk.toArray());
            for (CardStatus row : rows) {
                map.put(row.getCardHash(), row);
            }
        }
        return map;
    }

    public void updateUsage(String cardHash, int newCount, java.time.LocalDateTime useTime) {
        String sql = "UPDATE card_status SET remain_count = ?, last_use_time = ? WHERE card_hash = ?";
        jdbcTemplate.update(sql, newCount, Timestamp.valueOf(useTime), cardHash);
        evictCache(cardHash);
    }

    /** 时间+次数卡（高级）核销：写入当前窗口起点与窗口已用次数，同时刷新最近使用时间。 */
    public void updateCycle(String cardHash, java.time.LocalDateTime cycleStartTime, int cycleUseCount, java.time.LocalDateTime useTime) {
        String sql = "UPDATE card_status SET cycle_start_time = ?, cycle_use_count = ?, last_use_time = ? WHERE card_hash = ?";
        jdbcTemplate.update(sql,
                cycleStartTime != null ? Timestamp.valueOf(cycleStartTime) : null,
                cycleUseCount,
                Timestamp.valueOf(useTime),
                cardHash);
        evictCache(cardHash);
    }

    public void deleteByCardHash(String cardHash) {
        String sql = "DELETE FROM card_status WHERE card_hash = ?";
        jdbcTemplate.update(sql, cardHash);
        evictCache(cardHash);
    }

    public void updateIsValid(String cardHash, int isValid) {
        String sql = "UPDATE card_status SET is_valid = ? WHERE card_hash = ?";
        jdbcTemplate.update(sql, isValid, cardHash);
        evictCache(cardHash);
    }

    /** 首次激活时间卡时写入 expire_time */
    public void activateExpireTime(String cardHash, java.time.LocalDateTime expireTime) {
        String sql = "UPDATE card_status SET expire_time = ? WHERE card_hash = ?";
        jdbcTemplate.update(sql, Timestamp.valueOf(expireTime), cardHash);
        evictCache(cardHash);
    }

    /** 管理端同步高级次数卡在 card_status 中的剩余/总次数（核销逻辑读此表） */
    public void updateQuota(String cardHash, int remainCount, int totalCount) {
        String sql = "UPDATE card_status SET remain_count = ?, total_count = ? WHERE card_hash = ?";
        jdbcTemplate.update(sql, remainCount, totalCount, cardHash);
        evictCache(cardHash);
    }

    // ---- Redis 读缓存（可选：无 Redis 时静默跳过，不影响功能） ----

    private CardStatus readCache(String cardHash) {
        if (redissonClient == null || cardHash == null) {
            return null;
        }
        try {
            RBucket<String> bucket = redissonClient.getBucket(CACHE_PREFIX + cardHash);
            String raw = bucket.get();
            return raw != null ? deserialize(raw) : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private void writeCache(String cardHash, CardStatus status) {
        if (redissonClient == null || cardHash == null || status == null) {
            return;
        }
        try {
            redissonClient.getBucket(CACHE_PREFIX + cardHash).set(serialize(status), CACHE_TTL);
        } catch (Exception ignored) {
            // 缓存失败不影响主流程
        }
    }

    private void evictCache(String cardHash) {
        if (redissonClient == null || cardHash == null) {
            return;
        }
        try {
            redissonClient.getBucket(CACHE_PREFIX + cardHash).delete();
        } catch (Exception ignored) {
        }
    }

    /** 用简单的分隔符格式手动序列化，避免引入额外的 JSON/日期时间编解码依赖。 */
    private static String serialize(CardStatus s) {
        return String.join("\u0001",
                String.valueOf(s.getId()),
                nullToEmpty(s.getCardHash()),
                String.valueOf(s.getRemainCount()),
                String.valueOf(s.getTotalCount()),
                epochOrEmpty(s.getExpireTime()),
                epochOrEmpty(s.getLastUseTime()),
                String.valueOf(s.getIsValid()),
                epochOrEmpty(s.getCycleStartTime()),
                String.valueOf(s.getCycleUseCount() != null ? s.getCycleUseCount() : 0)
        );
    }

    private static CardStatus deserialize(String raw) {
        String[] parts = raw.split("\u0001", -1);
        // 旧版缓存只有 7 段（无窗口字段），长度不匹配时直接判定缓存未命中，回源查库，不会崩。
        if (parts.length != 9) {
            return null;
        }
        CardStatus s = new CardStatus();
        s.setId(parseLongOrNull(parts[0]));
        s.setCardHash(parts[1].isEmpty() ? null : parts[1]);
        s.setRemainCount(Integer.parseInt(parts[2]));
        s.setTotalCount(Integer.parseInt(parts[3]));
        s.setExpireTime(epochToTime(parts[4]));
        s.setLastUseTime(epochToTime(parts[5]));
        s.setIsValid(Integer.parseInt(parts[6]));
        s.setCycleStartTime(epochToTime(parts[7]));
        s.setCycleUseCount(Integer.parseInt(parts[8]));
        return s;
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }

    // 仅作为缓存内部的编解码桥接（序列化/反序列化用同一固定偏移，不代表真实时区语义），
    // 编码解码互相抵消，还原出的 LocalDateTime 与写入前完全一致。
    private static String epochOrEmpty(LocalDateTime t) {
        return t == null ? "" : String.valueOf(t.toInstant(ZoneOffset.UTC).toEpochMilli());
    }

    private static LocalDateTime epochToTime(String v) {
        if (v == null || v.isEmpty()) {
            return null;
        }
        long millis = Long.parseLong(v);
        return LocalDateTime.ofEpochSecond(Math.floorDiv(millis, 1000L), (int) (Math.floorMod(millis, 1000L) * 1_000_000), ZoneOffset.UTC);
    }

    private static Long parseLongOrNull(String v) {
        try {
            return v == null || v.isEmpty() ? null : Long.parseLong(v);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
