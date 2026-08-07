package org.xxg.backend.backend.service;

import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.xxg.backend.backend.mapper.CardMapper;
import org.xxg.backend.backend.mapper.SimpleCardMapper;
import org.xxg.backend.backend.mapper.UserMapper;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

@Service
public class StatsService {

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private CardMapper cardMapper;

    @Autowired
    private SimpleCardMapper simpleCardMapper;

    @Autowired(required = false)
    private RedissonClient redissonClient;

    private static final String STATS_CACHE_KEY = "xxg:stats:dashboard";
    private static final Duration STATS_CACHE_TTL = Duration.ofSeconds(15);

    /**
     * 获取仪表盘统计数据（cards + simple_cards）。
     * 卡密量大时 6 次 COUNT(*) 汇总有一定开销，短 TTL 缓存吸收仪表盘的高频重复请求。
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> getDashboardStats() {
        if (redissonClient != null) {
            try {
                RBucket<HashMap<String, Object>> bucket = redissonClient.getBucket(STATS_CACHE_KEY);
                HashMap<String, Object> cached = bucket.get();
                if (cached != null) {
                    return cached;
                }
            } catch (Exception ignored) {
            }
        }

        HashMap<String, Object> stats = new HashMap<>();
        
        stats.put("totalKeys", cardMapper.countTotalCards() + simpleCardMapper.countTotalCards());
        stats.put("encryptedKeys", cardMapper.countTotalCards());
        stats.put("simpleKeys", simpleCardMapper.countTotalCards());
        stats.put("usedKeys", cardMapper.countUsedCards() + simpleCardMapper.countUsedCards());
        stats.put("activeKeys", cardMapper.countActiveCards() + simpleCardMapper.countActiveCards());
        stats.put("totalUsers", userMapper.countTotalUsers());

        if (redissonClient != null) {
            try {
                redissonClient.getBucket(STATS_CACHE_KEY).set(stats, STATS_CACHE_TTL);
            } catch (Exception ignored) {
            }
        }
        
        return stats;
    }

    /**
     * 获取用户活跃度统计
     * @param days 天数
     * @return 活跃和非活跃用户数量
     */
    public Map<String, Integer> getUserActivityStats(int days) {
        int active = userMapper.countActiveUsers(days);
        int inactive = userMapper.countInactiveUsers(days);
        
        Map<String, Integer> stats = new HashMap<>();
        stats.put("active", active);
        stats.put("inactive", inactive);
        return stats;
    }
}
