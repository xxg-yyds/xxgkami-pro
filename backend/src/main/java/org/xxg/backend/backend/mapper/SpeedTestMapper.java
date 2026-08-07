package org.xxg.backend.backend.mapper;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.xxg.backend.backend.entity.SpeedTestRecord;
import org.xxg.backend.backend.service.SetupMarkerService;

import java.sql.Timestamp;
import java.util.Collections;
import java.util.List;

/**
 * 测速记录存储：每个目标地址的检测历史。
 * 表在业务库就绪后按需创建（与 system_announcement 等表一致），无需写入 kami.sql。
 */
@Repository
public class SpeedTestMapper {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SetupMarkerService setupMarkerService;

    private static final RowMapper<SpeedTestRecord> ROW_MAPPER = (rs, rowNum) -> {
        SpeedTestRecord r = new SpeedTestRecord();
        r.setId(rs.getLong("id"));
        r.setTargetKey(rs.getString("target_key"));
        r.setTargetName(rs.getString("target_name"));
        r.setTargetUrl(rs.getString("target_url"));
        int latency = rs.getInt("latency_ms");
        r.setLatencyMs(rs.wasNull() ? null : latency);
        r.setStatus(rs.getString("status"));
        Timestamp ts = rs.getTimestamp("check_time");
        r.setCheckTime(ts != null ? ts.toLocalDateTime() : null);
        return r;
    };

    @PostConstruct
    public void initTable() {
        if (!setupMarkerService.isBusinessDatabaseReady()) {
            return;
        }
        jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS speed_test_records (" +
                        "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
                        "target_key VARCHAR(50) NOT NULL, " +
                        "target_name VARCHAR(100) NOT NULL, " +
                        "target_url VARCHAR(255) NOT NULL, " +
                        "latency_ms INT NULL, " +
                        "status VARCHAR(20) NOT NULL, " +
                        "check_time DATETIME NOT NULL, " +
                        "KEY idx_target_time (target_key, check_time)" +
                        ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 ROW_FORMAT=DYNAMIC");
    }

    public void insert(SpeedTestRecord r) {
        jdbcTemplate.update(
                "INSERT INTO speed_test_records (target_key, target_name, target_url, latency_ms, status, check_time) " +
                        "VALUES (?, ?, ?, ?, ?, ?)",
                r.getTargetKey(),
                r.getTargetName(),
                r.getTargetUrl(),
                r.getLatencyMs(),
                r.getStatus(),
                Timestamp.valueOf(r.getCheckTime()));
    }

    /** 某个目标最近一次检测结果，从未检测过时返回 null */
    public SpeedTestRecord findLatest(String targetKey) {
        List<SpeedTestRecord> list = jdbcTemplate.query(
                "SELECT * FROM speed_test_records WHERE target_key = ? ORDER BY check_time DESC LIMIT 1",
                ROW_MAPPER, targetKey);
        return list.isEmpty() ? null : list.get(0);
    }

    /** 某个目标最近 limit 条历史记录，按时间正序返回（便于前端从左到右绘制时间轴） */
    public List<SpeedTestRecord> findHistory(String targetKey, int limit) {
        List<SpeedTestRecord> list = jdbcTemplate.query(
                "SELECT * FROM speed_test_records WHERE target_key = ? ORDER BY check_time DESC LIMIT ?",
                ROW_MAPPER, targetKey, limit);
        Collections.reverse(list);
        return list;
    }

    /**
     * 只保留某个目标最近 maxCount 条记录，超出的自动删除（按插入顺序即时间顺序，最旧的先删），
     * 避免每 10 分钟一条、常年累积把表撑大。
     * 内层用派生表（derived table）包一层 SELECT，是 MySQL（含 5.6）绕开
     * “You can't specify target table for update in FROM clause” 限制的标准写法。
     */
    public void pruneExceeding(String targetKey, int maxCount) {
        jdbcTemplate.update(
                "DELETE FROM speed_test_records WHERE target_key = ? AND id NOT IN (" +
                        "SELECT id FROM (" +
                        "SELECT id FROM speed_test_records WHERE target_key = ? ORDER BY id DESC LIMIT ?" +
                        ") AS keep_ids)",
                targetKey, targetKey, maxCount);
    }
}
