package org.xxg.backend.backend.mapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.xxg.backend.backend.entity.AnnouncementSettings;
import org.xxg.backend.backend.service.SetupMarkerService;

import jakarta.annotation.PostConstruct;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

@Repository
public class AnnouncementMapper {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SetupMarkerService setupMarkerService;

    @PostConstruct
    public void initTable() {
        if (!setupMarkerService.isBusinessDatabaseReady()) {
            return;
        }
        String sql = "CREATE TABLE IF NOT EXISTS system_announcement (" +
                "id INT PRIMARY KEY, " +
                "title VARCHAR(255), " +
                "content LONGTEXT, " +
                "response_format VARCHAR(10) DEFAULT 'json', " +
                "enabled BOOLEAN DEFAULT FALSE, " +
                "update_time VARCHAR(255)" +
                ")";
        jdbcTemplate.execute(sql);

        String checkSql = "SELECT count(*) FROM system_announcement WHERE id = 1";
        Integer count = jdbcTemplate.queryForObject(checkSql, Integer.class);
        if (count == null || count == 0) {
            String insertSql = "INSERT INTO system_announcement (id, title, content, response_format, enabled, update_time) " +
                    "VALUES (1, '系统公告', '欢迎使用 XXG卡密系统，这里是公告内容，支持 **Markdown** 格式。', 'json', false, NULL)";
            jdbcTemplate.update(insertSql);
        }
    }

    public AnnouncementSettings getSettings() {
        String sql = "SELECT * FROM system_announcement WHERE id = 1";
        List<AnnouncementSettings> results = jdbcTemplate.query(sql, new AnnouncementRowMapper());
        return results.isEmpty() ? null : results.get(0);
    }

    public void updateSettings(AnnouncementSettings settings) {
        String sql = "UPDATE system_announcement SET title = ?, content = ?, response_format = ?, enabled = ?, update_time = ? WHERE id = 1";
        jdbcTemplate.update(sql,
                settings.getTitle(),
                settings.getContent(),
                settings.getResponseFormat(),
                settings.getEnabled(),
                settings.getUpdateTime());
    }

    private static class AnnouncementRowMapper implements RowMapper<AnnouncementSettings> {
        @Override
        public AnnouncementSettings mapRow(ResultSet rs, int rowNum) throws SQLException {
            AnnouncementSettings settings = new AnnouncementSettings();
            settings.setId(rs.getInt("id"));
            settings.setTitle(rs.getString("title"));
            settings.setContent(rs.getString("content"));
            settings.setResponseFormat(rs.getString("response_format"));
            settings.setEnabled(rs.getBoolean("enabled"));
            settings.setUpdateTime(rs.getString("update_time"));
            return settings;
        }
    }
}
