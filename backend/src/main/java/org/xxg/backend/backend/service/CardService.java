package org.xxg.backend.backend.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.xxg.backend.backend.mapper.ApiKeyMapper;
import org.xxg.backend.backend.mapper.ApiKeyMachineSpecRedemptionMapper;
import org.xxg.backend.backend.mapper.CardMapper;
import org.xxg.backend.backend.mapper.SimpleCardMapper;
import org.xxg.backend.backend.mapper.OrderMapper;
import org.xxg.backend.backend.mapper.UserMapper;
import org.xxg.backend.backend.entity.ApiKey;
import org.xxg.backend.backend.entity.Card;
import org.xxg.backend.backend.entity.Order;
import org.xxg.backend.backend.entity.User;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

import org.xxg.backend.backend.util.AdvancedCryptoUtil;
import org.xxg.backend.backend.mapper.CardCipherMapper;
import org.xxg.backend.backend.mapper.CardStatusMapper;
import org.xxg.backend.backend.entity.CardCipher;
import org.xxg.backend.backend.entity.CardStatus;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.api.RLock;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.concurrent.TimeUnit;

/**
 * 卡密服务层
 */
@Service
public class CardService {

    @Autowired
    private CardMapper cardMapper;
    @Autowired
    private SimpleCardMapper simpleCardMapper;
    @Autowired
    private OrderMapper orderMapper;
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private EmailService emailService;
    @Autowired
    private WebhookService webhookService;
    @Autowired
    private ApiKeyMapper apiKeyMapper;
    @Autowired
    private ApiKeyMachineSpecRedemptionMapper apiKeyMachineSpecRedemptionMapper;
    
    @Autowired
    private AdvancedCryptoUtil advancedCryptoUtil;
    @Autowired
    private KeyManagerService keyManagerService;
    @Autowired
    private CardCipherMapper cardCipherMapper;
    @Autowired
    private CardStatusMapper cardStatusMapper;
    
    @Autowired(required = false)
    private RedissonClient redissonClient;

    @Autowired
    private PlatformTransactionManager transactionManager;
    
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 卡密核心载荷
     */
    private static class CardPayload {
        public String cardId;
        public Long expireTime;
        public Integer totalCount;
        public String nonce;
    }

    /**
     * 使用卡密
     * @param cardKey 卡密
     * @param deviceId 设备ID
     * @param ipAddress IP地址
     * @return 更新后的Card对象
     */
    @Transactional
    public Card useCard(String cardKey, String deviceId, String ipAddress, Long apiKeyId, String machineCode) {
        // Advanced Card Check
        if (cardKey != null && cardKey.contains("$")) {
             return useAdvancedCard(cardKey, deviceId, ipAddress, apiKeyId, machineCode);
        }

        Card card = cardMapper.findByCardKey(cardKey);
        if (card == null) {
            card = simpleCardMapper.findByCardKey(cardKey);
            if (card == null) {
                throw new RuntimeException("卡密不存在");
            }
        } else if (card.getStorageType() == null) {
            card.setStorageType("encrypted");
        }

        return redeemCard(card, deviceId, ipAddress, apiKeyId, machineCode);
    }

    /**
     * 核销普通/简单卡密（不含高级 $ 格式）
     */
    private Card redeemCard(Card card, String deviceId, String ipAddress, Long apiKeyId, String machineCode) {
        // Verify API Key binding
        if (card.getApiKeyId() != null) {
            if (apiKeyId == null || !card.getApiKeyId().equals(apiKeyId)) {
                throw new RuntimeException("该卡密为专属卡密，当前API密钥无法使用");
            }
        }

        ApiKey apiKeyEntity = loadApiKeyOrNull(apiKeyId);
        enforceRequireMachineCode(apiKeyEntity, machineCode);

        if (card.getStatus() != null && card.getStatus() == 2) {
            boolean wasActivated = card.getUseTime() != null;
            throw new RuntimeException(wasActivated ? "卡密被停止使用" : "卡密已停用");
        }

        if (Integer.valueOf(4).equals(card.getStatus())) {
            throw new RuntimeException("该卡密已用于续期合并，无法再次使用");
        }

        boolean needsMachinePersist = reconcileUsedCardMissingMachine(card, machineCode);
        verifyMachineCode(card, machineCode);

        assertMachineSpecAllowsRedemption(apiKeyEntity, machineCode, card);

        LocalDateTime now = LocalDateTime.now();
        boolean isUpdated = false;

        if ("time".equals(card.getCardType())) {
            if (card.getStatus() != null && card.getStatus() != 0) {
                if (!isPermanentUnit(durationUnitOf(card))
                        && card.getExpireTime() != null && card.getExpireTime().isBefore(now)) {
                    throw new RuntimeException("卡密已过期");
                }
                if (card.getAllowReverify() != null && card.getAllowReverify() == 0) {
                    throw new RuntimeException("该卡密不允许重复验证，验证次数已达上限(1次)");
                }
                if (needsMachinePersist) {
                    persistCard(card);
                }
            } else {
                Card anchor = null;
                if (Boolean.TRUE.equals(card.getStackTimeIfSameMachine())
                        && machineCode != null && !machineCode.isEmpty()
                        && canStackTimeCard(card)) {
                    anchor = pickBestStackAnchor(machineCode, card.getApiKeyId(), card.getId(), isSimpleStorage(card));
                }

                if (anchor != null) {
                    extendAnchorSubscription(anchor, card.getDuration(), durationUnitOf(card));
                    markCardMergedInto(card.getId(), anchor.getId(), now, machineCode, deviceId, ipAddress, isSimpleStorage(card));
                    recordMachineSpecRedemptionIfNeeded(apiKeyEntity, machineCode, card);
                    notifyCardConsumed(apiKeyEntity, anchor, ipAddress, card.getCardKey(), now);

                    Card reloaded = reloadCardById(anchor.getId(), isSimpleStorage(anchor));
                    enrichAdvancedTimeCardExpireFromStatus(Collections.singletonList(reloaded));
                    return reloaded;
                }

                card.setUseTime(now);
                card.setExpireTime(resolveActivationExpireTime(card, now));
                card.setStatus(1);
                card.setDeviceId(deviceId);
                card.setIpAddress(ipAddress);
                if (normalizeMachineCode(machineCode) != null) {
                    card.setMachineCode(normalizeMachineCode(machineCode));
                }
                isUpdated = true;
            }
        } else if ("time_count".equals(card.getCardType())) {
            if (card.getStatus() != null && card.getStatus() != 0) {
                // 已激活：先校验总时长是否到期，再判断当前固定窗口内的使用次数
                if (!isPermanentUnit(durationUnitOf(card))
                        && card.getExpireTime() != null && card.getExpireTime().isBefore(now)) {
                    throw new RuntimeException("卡密已过期");
                }
                int singleDuration = card.getSingleDuration() != null ? card.getSingleDuration() : 0;
                int usesPerCycle = card.getUsesPerCycle() != null ? card.getUsesPerCycle() : 0;
                CycleWindow window = resolveCycleWindow(card.getUseTime(), durationUnitOf(card), singleDuration,
                        card.getCycleStartTime(), now);
                if (window != null && usesPerCycle > 0) {
                    int currentCycleCount = window.isNewWindow
                            ? 0
                            : (card.getCycleUseCount() != null ? card.getCycleUseCount() : 0);
                    if (currentCycleCount >= usesPerCycle) {
                        throw new RuntimeException("本时段使用次数已用尽，请等待下一时段");
                    }
                    card.setCycleStartTime(window.windowStart);
                    card.setCycleUseCount(currentCycleCount + 1);
                    isUpdated = true;
                }
                card.setDeviceId(deviceId);
                card.setIpAddress(ipAddress);
                if (normalizeMachineCode(card.getMachineCode()) == null && normalizeMachineCode(machineCode) != null) {
                    card.setMachineCode(normalizeMachineCode(machineCode));
                    isUpdated = true;
                }
                if (!isUpdated && needsMachinePersist) {
                    persistCard(card);
                }
            } else {
                // 首次核销：激活总时长，并开启第一个使用窗口（本次调用即计入窗口第 1 次）
                card.setUseTime(now);
                card.setExpireTime(resolveActivationExpireTime(card, now));
                card.setCycleStartTime(now);
                card.setCycleUseCount(1);
                card.setStatus(1);
                card.setDeviceId(deviceId);
                card.setIpAddress(ipAddress);
                if (normalizeMachineCode(machineCode) != null) {
                    card.setMachineCode(normalizeMachineCode(machineCode));
                }
                isUpdated = true;
            }
        } else {
            if (card.getStatus() == 1 || (card.getRemainingCount() != null && card.getRemainingCount() <= 0)) {
                 throw new RuntimeException("卡密次数已用尽");
            }

            int currentRemaining = card.getRemainingCount() != null ? card.getRemainingCount() : card.getTotalCount();
            if (currentRemaining <= 0) {
                 throw new RuntimeException("卡密次数已用尽");
            }

            card.setRemainingCount(currentRemaining - 1);
            card.setUseTime(now);
            card.setDeviceId(deviceId);
            card.setIpAddress(ipAddress);
            if (normalizeMachineCode(card.getMachineCode()) == null && normalizeMachineCode(machineCode) != null) {
                card.setMachineCode(normalizeMachineCode(machineCode));
            }

            if (card.getRemainingCount() <= 0) {
                card.setStatus(1);
            }
            isUpdated = true;
        }

        if (isUpdated) {
            persistCard(card);
            recordMachineSpecRedemptionIfNeeded(apiKeyEntity, machineCode, card);
        }

        notifyCardConsumed(apiKeyEntity, card, ipAddress, card.getCardKey(), now);

        return card;
    }

    private void notifyCardConsumed(ApiKey apiKey, Card webhookCard, String ipAddress, String usedCardKey, LocalDateTime now) {
        if (apiKey != null) {
            webhookService.triggerWebhook(apiKey, webhookCard, ipAddress);
        }

        try {
            Order order = orderMapper.findByCardKey(usedCardKey);
            if (order != null && order.getUserId() != null) {
                User user = userMapper.findById(Long.valueOf(order.getUserId()));
                if (user != null && user.getEmail() != null) {
                    DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
                    emailService.sendCardUsedNotification(user.getEmail(), usedCardKey, now.format(formatter));
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Transactional
    public Card useCard(String cardKey, String deviceId, String ipAddress, Long apiKeyId) {
        return useCard(cardKey, deviceId, ipAddress, apiKeyId, null);
    }

    @Transactional
    public Card useCard(String cardKey, String deviceId, String ipAddress) {
        return useCard(cardKey, deviceId, ipAddress, null, null);
    }

    /**
     * 一机一码校验：卡密已绑定机器码时，传入的机器码必须匹配（忽略首尾空格）
     */
    private String normalizeMachineCode(String machineCode) {
        if (machineCode == null) {
            return null;
        }
        String trimmed = machineCode.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static String normalizeDurationUnit(String unit) {
        if (unit != null && "hours".equalsIgnoreCase(unit.trim())) {
            return "hours";
        }
        if (unit != null && "permanent".equalsIgnoreCase(unit.trim())) {
            return "permanent";
        }
        return "days";
    }

    public static boolean isPermanentUnit(String unit) {
        return "permanent".equals(normalizeDurationUnit(unit));
    }

    private static final LocalDateTime PERMANENT_EXPIRE_TIME = LocalDateTime.of(2099, 12, 31, 23, 59, 59);

    public static LocalDateTime permanentExpireTime() {
        return PERMANENT_EXPIRE_TIME;
    }

    public static void validateDurationForUnit(int duration, String unit) {
        if (isPermanentUnit(unit)) {
            return;
        }
        if ("hours".equals(normalizeDurationUnit(unit))) {
            if (duration < 1 || duration > 8760) {
                throw new RuntimeException("小时数须在 1～8760 之间");
            }
        } else if (duration < 1 || duration > 365) {
            throw new RuntimeException("天数须在 1～365 之间");
        }
    }

    /**
     * 时间+次数混合卡密（time_count）校验：总时长与单个时长须为正整数，且总时长必须是单个时长的整数倍。
     * 例如总时长 9，单个时长只能是 1、3、9；总时长 5、单个时长 3 则不符合（5 不是 3 的整数倍）。
     */
    public static void validateTimeCountRatio(int totalDuration, int singleDuration) {
        if (totalDuration <= 0 || singleDuration <= 0) {
            throw new RuntimeException("总时长与单个时长必须为正整数");
        }
        if (totalDuration % singleDuration != 0) {
            throw new RuntimeException("时长不符合：总时长必须是单个时长的整数倍");
        }
    }

    private String durationUnitOf(Card card) {
        return normalizeDurationUnit(card != null ? card.getDurationUnit() : null);
    }

    private LocalDateTime addDuration(LocalDateTime base, long amount, String unit) {
        if (base == null) {
            return null;
        }
        if (isPermanentUnit(unit)) {
            return permanentExpireTime();
        }
        if ("hours".equals(normalizeDurationUnit(unit))) {
            return base.plusHours(amount);
        }
        return base.plusDays(amount);
    }

    private LocalDateTime resolveActivationExpireTime(Card card, LocalDateTime now) {
        if (isPermanentUnit(durationUnitOf(card))) {
            return permanentExpireTime();
        }
        int dur = card.getDuration() != null ? card.getDuration() : 0;
        return addDuration(now, dur, durationUnitOf(card));
    }

    /** 「时间+次数」卡窗口计算结果：本次调用应归属的窗口起点，以及该窗口是否与已持久化的窗口不同（需要重新计数）。 */
    private static final class CycleWindow {
        final LocalDateTime windowStart;
        final boolean isNewWindow;
        CycleWindow(LocalDateTime windowStart, boolean isNewWindow) {
            this.windowStart = windowStart;
            this.isNewWindow = isNewWindow;
        }
    }

    /**
     * 计算「时间+次数」卡在 {@code now} 时刻所处的固定窗口（锚定自激活时间 {@code activationAnchor}，
     * 按 {@code singleDuration} 切分，不管中间窗口是否被实际使用过）。仅计算，不做任何持久化。
     */
    private CycleWindow resolveCycleWindow(LocalDateTime activationAnchor, String unit, int singleDuration,
                                            LocalDateTime persistedCycleStart, LocalDateTime now) {
        if (activationAnchor == null || singleDuration <= 0) {
            return null;
        }
        long elapsedUnits = "hours".equals(normalizeDurationUnit(unit))
                ? java.time.Duration.between(activationAnchor, now).toHours()
                : java.time.Duration.between(activationAnchor, now).toDays();
        long windowIndex = Math.max(0L, elapsedUnits) / singleDuration;
        LocalDateTime expectedStart = addDuration(activationAnchor, windowIndex * singleDuration, unit);
        boolean isNewWindow = persistedCycleStart == null || !persistedCycleStart.isEqual(expectedStart);
        return new CycleWindow(expectedStart, isNewWindow);
    }

    private boolean canStackTimeCard(Card card) {
        if (card == null || isPermanentUnit(durationUnitOf(card))) {
            return false;
        }
        return card.getDuration() != null && card.getDuration() > 0;
    }

    private void verifyMachineCode(Card card, String machineCode) {
        String bound = normalizeMachineCode(card.getMachineCode());
        if (bound == null) {
            return;
        }
        String incoming = normalizeMachineCode(machineCode);
        if (incoming == null) {
            throw new RuntimeException("该卡密已绑定机器，请提供机器码");
        }
        if (!bound.equals(incoming)) {
            throw new RuntimeException("机器码不匹配，该卡密已绑定其他设备");
        }
    }

    private ApiKey loadApiKeyOrNull(Long apiKeyId) {
        if (apiKeyId == null) {
            return null;
        }
        return apiKeyMapper.findById(apiKeyId);
    }

    private void enforceRequireMachineCode(ApiKey apiKey, String machineCode) {
        if (apiKey == null) {
            return;
        }
        if (Boolean.TRUE.equals(apiKey.getRequireMachineCode()) && (machineCode == null || machineCode.isBlank())) {
            throw new RuntimeException("当前 API 密钥要求核销时必须提供机器码");
        }
    }

    /** 已使用但历史未写入机器码的卡：用本次传入的机器码补齐绑定；若发生补绑返回 true 以便落库 */
    private boolean reconcileUsedCardMissingMachine(Card card, String machineCode) {
        machineCode = normalizeMachineCode(machineCode);
        if (machineCode == null) {
            return false;
        }
        if (!Integer.valueOf(1).equals(card.getStatus())) {
            return false;
        }
        if (normalizeMachineCode(card.getMachineCode()) != null) {
            return false;
        }
        card.setMachineCode(machineCode);
        return true;
    }

    private LocalDateTime getEffectiveTimeCardExpire(Card c) {
        if (c == null) {
            return null;
        }
        if (c.getExpireTime() != null) {
            return c.getExpireTime();
        }
        if (c.getEncryptionType() != null && "advanced".equalsIgnoreCase(c.getEncryptionType())
                && c.getEncryptedKey() != null && !c.getEncryptedKey().isEmpty()) {
            try {
                CardStatus st = cardStatusMapper.findByCardHash(c.getEncryptedKey());
                if (st != null) {
                    return st.getExpireTime();
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private Card pickBestStackAnchor(String machineCode, Long apiKeyId, Long excludeCardId, boolean simpleStorage) {
        Long exId = excludeCardId != null ? excludeCardId : -1L;
        List<Card> candidates = simpleStorage
                ? simpleCardMapper.listStackAnchorCandidates(machineCode, exId)
                : cardMapper.listStackAnchorCandidates(machineCode, exId);
        LocalDateTime now = LocalDateTime.now();
        Card best = null;
        LocalDateTime bestExp = null;
        for (Card c : candidates) {
            if (!Objects.equals(c.getApiKeyId(), apiKeyId)) {
                continue;
            }
            LocalDateTime exp = getEffectiveTimeCardExpire(c);
            if (exp == null || !exp.isAfter(now)) {
                continue;
            }
            if (best == null || bestExp == null || exp.isAfter(bestExp)) {
                best = c;
                bestExp = exp;
            }
        }
        return best;
    }

    private void extendAnchorSubscription(Card anchor, int amount, String unit) {
        if (anchor == null || amount <= 0 || isPermanentUnit(unit) || isPermanentUnit(durationUnitOf(anchor))) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime base = getEffectiveTimeCardExpire(anchor);
        if (base == null || !base.isAfter(now)) {
            base = now;
        }
        LocalDateTime newExp = addDuration(base, amount, unit);
        if (isSimpleStorage(anchor)) {
            simpleCardMapper.updateExpireTimeById(anchor.getId(), newExp);
            anchor.setExpireTime(newExp);
        } else {
            cardMapper.updateExpireTimeById(anchor.getId(), newExp);
        }
        if (anchor.getEncryptedKey() != null && anchor.getEncryptionType() != null
                && "advanced".equalsIgnoreCase(anchor.getEncryptionType())) {
            cardStatusMapper.activateExpireTime(anchor.getEncryptedKey(), newExp);
        }
    }

    private Optional<String> resolveTrackedSpecKey(ApiKey apiKey, Card card) {
        if (apiKey == null || card == null) {
            return Optional.empty();
        }
        String json = apiKey.getMachineSpecOnceConfig();
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            if (!root.path("enabled").asBoolean(false)) {
                return Optional.empty();
            }
            JsonNode rules = root.get("rules");
            if (rules == null || !rules.isArray()) {
                return Optional.empty();
            }
            for (JsonNode rule : rules) {
                String custom = rule.hasNonNull("spec_key") ? rule.get("spec_key").asText() : null;
                if (custom != null && !custom.isBlank()) {
                    if (ruleMatchesSpecRule(rule, card)) {
                        return Optional.of(custom.trim());
                    }
                    continue;
                }
                String ctype = rule.hasNonNull("card_type") ? rule.get("card_type").asText() : "";
                String cardType = card.getCardType() != null ? card.getCardType() : "";
                if (!ctype.equalsIgnoreCase(cardType)) {
                    continue;
                }
                if ("time".equalsIgnoreCase(ctype) && rule.has("duration")) {
                    int rd = rule.get("duration").asInt(Integer.MIN_VALUE);
                    int cd = card.getDuration() != null ? card.getDuration() : 0;
                    if (rd != Integer.MIN_VALUE && rd == cd) {
                        return Optional.of("time:" + rd);
                    }
                }
                if ("count".equalsIgnoreCase(ctype) && rule.has("total_count")) {
                    int rt = rule.get("total_count").asInt(Integer.MIN_VALUE);
                    int ct = card.getTotalCount() != null ? card.getTotalCount() : 0;
                    if (rt != Integer.MIN_VALUE && rt == ct) {
                        return Optional.of("count:" + rt);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return Optional.empty();
    }

    /** 配置了自定义 spec_key 时仍可附加 card_type 等条件以提高可读性 */
    private boolean ruleMatchesSpecRule(JsonNode rule, Card card) {
        if (rule.hasNonNull("card_type")) {
            String want = rule.get("card_type").asText();
            String actual = card.getCardType() != null ? card.getCardType() : "";
            if (!want.equalsIgnoreCase(actual)) {
                return false;
            }
        }
        if (rule.has("duration")) {
            int rd = rule.get("duration").asInt(Integer.MIN_VALUE);
            int cd = card.getDuration() != null ? card.getDuration() : 0;
            if (rd != Integer.MIN_VALUE && rd != cd) {
                return false;
            }
        }
        if (rule.has("total_count")) {
            int rt = rule.get("total_count").asInt(Integer.MIN_VALUE);
            int ct = card.getTotalCount() != null ? card.getTotalCount() : 0;
            if (rt != Integer.MIN_VALUE && rt != ct) {
                return false;
            }
        }
        return true;
    }

    private void assertMachineSpecAllowsRedemption(ApiKey apiKey, String machineCode, Card card) {
        Optional<String> sk = resolveTrackedSpecKey(apiKey, card);
        if (sk.isEmpty()) {
            return;
        }
        if (machineCode == null || machineCode.isBlank()) {
            throw new RuntimeException("已为该 API 密钥配置「同机同规格仅一次」限制，核销时必须提供机器码");
        }
        if (apiKeyMachineSpecRedemptionMapper.exists(apiKey.getId(), machineCode, sk.get())) {
            throw new RuntimeException("在当前 API 密钥下，该机器码已使用过此规格卡密，无法重复核销");
        }
    }

    private void recordMachineSpecRedemptionIfNeeded(ApiKey apiKey, String machineCode, Card card) {
        Optional<String> sk = resolveTrackedSpecKey(apiKey, card);
        if (sk.isEmpty()) {
            return;
        }
        if (machineCode == null || machineCode.isBlank()) {
            return;
        }
        if (!apiKeyMachineSpecRedemptionMapper.tryInsert(apiKey.getId(), machineCode, sk.get())) {
            throw new RuntimeException("规格核销记录冲突，请重试");
        }
    }

    /**
     * 获取用户的卡密
     * @param userId 用户ID
     * @return 卡密列表
     */
    public List<Card> getUserCards(Long userId) {
        // 1. 获取用户的所有订单
        List<Order> orders = orderMapper.findByUserId(userId.intValue());
        
        // 2. 提取所有卡密
        List<String> cardKeys = new ArrayList<>();
        for (Order order : orders) {
            if (order.getCardKeys() != null && !order.getCardKeys().isEmpty()) {
                String[] keys = order.getCardKeys().split(",");
                for (String key : keys) {
                    if (!key.trim().isEmpty()) {
                        cardKeys.add(key.trim());
                    }
                }
            }
        }
        
        // 3. 查询卡密详情
        if (cardKeys.isEmpty()) {
            return new ArrayList<>();
        }

        List<Card> list = cardMapper.findByCardKeys(cardKeys);
        enrichAdvancedTimeCardExpireFromStatus(list);
        return list;
    }

    /**
     * 批量创建卡密
     * @param count 创建数量
     * @param cardType 卡密类型
     * @param duration 持续时间
     * @param totalCount 总次数
     * @param verifyMethod 验证方式
     * @param encryptionType 加密类型
     * @param allowReverify 允许重复验证
     * @param creatorType 创建者类型
     * @param creatorId 创建者ID
     * @param creatorName 创建者名称
     * @return 创建的卡密列表
     */
    public List<Card> createCards(int count, String cardType, int duration, int totalCount, 
                                 String verifyMethod, String encryptionType, int allowReverify,
                                 String creatorType, Long creatorId, String creatorName, Long apiKeyId) {
        return createCards(count, cardType, duration, totalCount, verifyMethod, encryptionType,
                allowReverify, creatorType, creatorId, creatorName, apiKeyId, false, false);
    }

    public List<Card> createCards(int count, String cardType, int duration, int totalCount,
                                 String verifyMethod, String encryptionType, int allowReverify,
                                 String creatorType, Long creatorId, String creatorName, Long apiKeyId,
                                 boolean stackTimeIfSameMachine) {
        return createCards(count, cardType, duration, totalCount, verifyMethod, encryptionType,
                allowReverify, creatorType, creatorId, creatorName, apiKeyId, stackTimeIfSameMachine, false);
    }

    public List<Card> createCards(int count, String cardType, int duration, int totalCount,
                                 String verifyMethod, String encryptionType, int allowReverify,
                                 String creatorType, Long creatorId, String creatorName, Long apiKeyId,
                                 boolean stackTimeIfSameMachine, boolean allowSelfUnbind) {
        return createCards(count, cardType, duration, totalCount, verifyMethod, encryptionType,
                allowReverify, creatorType, creatorId, creatorName, apiKeyId,
                stackTimeIfSameMachine, allowSelfUnbind, "days");
    }

    public List<Card> createCards(int count, String cardType, int duration, int totalCount,
                                 String verifyMethod, String encryptionType, int allowReverify,
                                 String creatorType, Long creatorId, String creatorName, Long apiKeyId,
                                 boolean stackTimeIfSameMachine, boolean allowSelfUnbind, String durationUnit) {
        return createCards(count, cardType, duration, totalCount, verifyMethod, encryptionType,
                allowReverify, creatorType, creatorId, creatorName, apiKeyId,
                stackTimeIfSameMachine, allowSelfUnbind, durationUnit, null, null, null);
    }

    // 注意：本方法不加 @Transactional —— 高级加密卡分支（createAdvancedCards）单张卡的 Argon2id
    // 哈希计算较慢（64MB 内存、3 次迭代），若在此处开启事务会导致整个大批量生成过程中一直占用一个数据库
    // 连接，批量越大占用越久，容易在并发场景下把连接池耗尽拖垮其他接口。真正的三表原子写入改为在
    // createAdvancedCards 内部用编程式事务，只包住最后的批量 INSERT，不包住耗时的加密循环。
    public List<Card> createCards(int count, String cardType, int duration, int totalCount,
                                 String verifyMethod, String encryptionType, int allowReverify,
                                 String creatorType, Long creatorId, String creatorName, Long apiKeyId,
                                 boolean stackTimeIfSameMachine, boolean allowSelfUnbind, String durationUnit,
                                 Boolean requireDeviceUnbind, Integer unbindCooldownHours, Integer unbindMaxCount) {
        return createCards(count, cardType, duration, totalCount, verifyMethod, encryptionType,
                allowReverify, creatorType, creatorId, creatorName, apiKeyId,
                stackTimeIfSameMachine, allowSelfUnbind, durationUnit, requireDeviceUnbind, unbindCooldownHours, unbindMaxCount,
                null, null);
    }

    public List<Card> createCards(int count, String cardType, int duration, int totalCount,
                                 String verifyMethod, String encryptionType, int allowReverify,
                                 String creatorType, Long creatorId, String creatorName, Long apiKeyId,
                                 boolean stackTimeIfSameMachine, boolean allowSelfUnbind, String durationUnit,
                                 Boolean requireDeviceUnbind, Integer unbindCooldownHours, Integer unbindMaxCount,
                                 Integer singleDuration, Integer usesPerCycle) {

        if ("advanced".equalsIgnoreCase(encryptionType)) {
            return createAdvancedCards(count, cardType, totalCount, duration, allowReverify, creatorId, creatorType, creatorName, apiKeyId,
                    stackTimeIfSameMachine, allowSelfUnbind, durationUnit, requireDeviceUnbind, unbindCooldownHours, unbindMaxCount,
                    singleDuration, usesPerCycle);
        }

        String unit = normalizeDurationUnit(durationUnit);
        boolean isTimeCountCard = "time_count".equals(cardType);
        int effectiveSingleDuration = singleDuration != null ? singleDuration : 0;
        int effectiveUsesPerCycle = usesPerCycle != null ? usesPerCycle : 0;
        if (isTimeCountCard) {
            if (isPermanentUnit(unit)) {
                throw new RuntimeException("时间+次数卡不支持永久时长");
            }
            validateDurationForUnit(duration, unit);
            validateTimeCountRatio(duration, effectiveSingleDuration);
            if (effectiveUsesPerCycle <= 0) {
                throw new RuntimeException("单个时长内使用次数须为正整数");
            }
        } else if ("time".equals(cardType) && !isPermanentUnit(unit)) {
            validateDurationForUnit(duration, unit);
        }
                                     
        List<Card> cards = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();

        for (int i = 0; i < count; i++) {
            Card card = new Card();
            String key = generateUniqueRandomCardKey();
            card.setCardKey(key);
            
            // Generate encrypted key (SHA1)
            String encType = (encryptionType == null || encryptionType.isEmpty()) ? "sha1" : encryptionType;
            if ("sha1".equalsIgnoreCase(encType) || "plain".equalsIgnoreCase(encType)) {
                card.setEncryptedKey(sha1(key));
                // Force sha1 as we store hash
                encType = "sha1";
            } else {
                // Default to sha1
                card.setEncryptedKey(sha1(key));
                encType = "sha1";
            }
            
            card.setCardType(cardType);
            card.setDuration(isPermanentUnit(unit) ? 0 : duration);
            card.setDurationUnit(unit);
            card.setTotalCount(isTimeCountCard ? 0 : totalCount);
            card.setRemainingCount(isTimeCountCard ? 0 : totalCount);
            card.setStatus(0); // 未使用
            card.setVerifyMethod(verifyMethod);
            card.setEncryptionType(encType);
            card.setAllowReverify(allowReverify);
            card.setCreateTime(now);
            
            card.setCreatorType(creatorType);
            card.setCreatorId(creatorId);
            card.setCreatorName(creatorName);
            card.setApiKeyId(apiKeyId);
            card.setStackTimeIfSameMachine(stackTimeIfSameMachine && "time".equals(cardType));
            if (isTimeCountCard) {
                card.setSingleDuration(effectiveSingleDuration);
                card.setUsesPerCycle(effectiveUsesPerCycle);
            }
            populateSelfUnbindSettings(card, allowSelfUnbind, requireDeviceUnbind, unbindCooldownHours, unbindMaxCount);

            cards.add(card);
        }

        cardMapper.batchInsert(cards);
        evictAllCardsCache();
        return cards;
    }

    // Overload for backward compatibility
    public List<Card> createCards(int count, String cardType, int duration, int totalCount, 
                                 String verifyMethod, String encryptionType, int allowReverify,
                                 String creatorType, Long creatorId, String creatorName) {
        return createCards(count, cardType, duration, totalCount, verifyMethod, encryptionType, allowReverify, creatorType, creatorId, creatorName, null);
    }

    /**
     * SHA1 encryption
     */
    private String sha1(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] result = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : result) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException("SHA-1 algorithm not found", e);
        }
    }

    /**
     * 生成随机卡密（须全局唯一）
     */
    private String generateUniqueRandomCardKey() {
        for (int attempt = 0; attempt < 100; attempt++) {
            String key = UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
            if (cardMapper.findByCardKey(key) == null && !simpleCardMapper.existsByCardKey(key)) {
                return key;
            }
        }
        throw new RuntimeException("无法生成唯一卡密，请重试");
    }

    /**
     * 获取指定 API Key 下的卡密
     */
    public List<Card> getCardsByApiKey(Long apiKeyId) {
        List<Card> list = new ArrayList<>(cardMapper.findByApiKeyId(apiKeyId));
        list.addAll(simpleCardMapper.findByApiKeyId(apiKeyId));
        list.sort((a, b) -> {
            if (a.getCreateTime() == null && b.getCreateTime() == null) return 0;
            if (a.getCreateTime() == null) return 1;
            if (b.getCreateTime() == null) return -1;
            return b.getCreateTime().compareTo(a.getCreateTime());
        });
        enrichAdvancedTimeCardExpireFromStatus(list);
        return list;
    }

    /** 物理删除单行卡密及 card_status / card_cipher 联动数据 */
    private void deleteCardCascade(Long id, String storageType) {
        if ("simple".equalsIgnoreCase(storageType)) {
            if (simpleCardMapper.findById(id) != null) {
                simpleCardMapper.delete(id);
            }
            return;
        }
        Card card = cardMapper.findById(id);
        if (card != null && card.getEncryptedKey() != null) {
            String cardHash = card.getEncryptedKey();
            cardStatusMapper.deleteByCardHash(cardHash);
            cardCipherMapper.deleteByCardHash(cardHash);
        }
        cardMapper.delete(id);
    }

    @Transactional
    public void deleteCard(Long id) {
        deleteCard(id, "encrypted");
    }

    @Transactional
    public void deleteCard(Long id, String storageType) {
        deleteCardCascade(id, storageType);
        evictAllCardsCache();
    }

    /**
     * 批量删除（一条事务），含已使用、已过期等任意状态。
     *
     * @return 实际删除条数（无效的 id 跳过）
     */
    @Transactional
    public int deleteCards(List<Long> ids) {
        return deleteCards(ids, null);
    }

    @Transactional
    public int deleteCards(List<Long> ids, List<String> storageTypes) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        int n = 0;
        for (int i = 0; i < ids.size(); i++) {
            Long id = ids.get(i);
            if (id == null) {
                continue;
            }
            String st = (storageTypes != null && i < storageTypes.size() && storageTypes.get(i) != null)
                    ? storageTypes.get(i) : "encrypted";
            if ("simple".equalsIgnoreCase(st)) {
                if (simpleCardMapper.findById(id) != null) {
                    deleteCardCascade(id, "simple");
                    n++;
                }
            } else if (cardMapper.findById(id) != null) {
                deleteCardCascade(id, "encrypted");
                n++;
            }
        }
        evictAllCardsCache();
        return n;
    }

    private static final String ALL_CARDS_CACHE_KEY = "xxg:cards:all";
    private static final Duration ALL_CARDS_CACHE_TTL = Duration.ofSeconds(8);

    /**
     * 管理端「卡密管理」全量列表。卡密量大时该查询本身较重（两张表 + 补全 card_status），
     * 用短 TTL 的 Redis 缓存吸收短时间内的重复请求（切换标签页、多次刷新、多管理员同时打开等）。
     * 8 秒的 TTL 足以应对高频重复读取，又能保证新增/编辑几秒内就能在列表看到，无需在每个写接口
     * 都手动清缓存，兼顾正确性与实现复杂度。
     */
    @SuppressWarnings("unchecked")
    public List<Card> getAllCards() {
        if (redissonClient != null) {
            try {
                RBucket<List<Card>> bucket = redissonClient.getBucket(ALL_CARDS_CACHE_KEY);
                List<Card> cached = bucket.get();
                if (cached != null) {
                    return cached;
                }
            } catch (Exception ignored) {
                // 缓存读取异常时直接走数据库，不影响主流程
            }
        }

        List<Card> list = new ArrayList<>(cardMapper.findAll());
        enrichAdvancedTimeCardExpireFromStatus(list);
        list.addAll(simpleCardMapper.findAll());
        list.sort((a, b) -> {
            if (a.getCreateTime() == null && b.getCreateTime() == null) return 0;
            if (a.getCreateTime() == null) return 1;
            if (b.getCreateTime() == null) return -1;
            return b.getCreateTime().compareTo(a.getCreateTime());
        });

        if (redissonClient != null) {
            try {
                redissonClient.getBucket(ALL_CARDS_CACHE_KEY).set(list, ALL_CARDS_CACHE_TTL);
            } catch (Exception ignored) {
            }
        }
        return list;
    }

    /** 管理端增删改（批量生成/导入/编辑/启停/删除）后主动清缓存，让列表立刻可见最新数据。 */
    private void evictAllCardsCache() {
        if (redissonClient == null) {
            return;
        }
        try {
            redissonClient.getBucket(ALL_CARDS_CACHE_KEY).delete();
        } catch (Exception ignored) {
        }
    }

    /**
     * 高级时间卡在核销时曾未把 card_status.expire_time 同步到 cards.expire_time，列表会误显「未激活」。
     * 从 card_status 补全内存中的过期时间（并尽量回写主表一行，修复历史脏数据）。
     *
     * 注意：卡密量大时逐条查询 card_status 是典型 N+1 问题（几千张卡=几千次额外 DB 往返），
     * 这里改为先收集需要补全的 hash，一次批量 IN 查询后再回填，数量再多也只有 1~几次查询。
     */
    private void enrichAdvancedTimeCardExpireFromStatus(List<Card> cards) {
        if (cards == null || cards.isEmpty()) {
            return;
        }
        List<Card> needsExpireBackfill = new ArrayList<>();
        List<Card> timeCountCards = new ArrayList<>();
        List<String> hashes = new ArrayList<>();
        for (Card c : cards) {
            if (c.getEncryptionType() == null || !"advanced".equalsIgnoreCase(c.getEncryptionType())) {
                continue;
            }
            boolean isTimeCard = "time".equals(c.getCardType());
            boolean isTimeCountCard = "time_count".equals(c.getCardType());
            if (!isTimeCard && !isTimeCountCard) {
                continue;
            }
            if (c.getEncryptedKey() == null || c.getEncryptedKey().isEmpty()) {
                continue;
            }
            if (isTimeCountCard) {
                // 时间+次数卡：过期时间需要跟时间卡一样回填，另外每次核销都会变化的窗口状态
                // （cycle_start_time/cycle_use_count）也一并从权威存储 card_status 同步，避免
                // cards 主表同步失败时列表显示的窗口次数与实际不一致。
                timeCountCards.add(c);
                hashes.add(c.getEncryptedKey());
            } else if (c.getExpireTime() == null) {
                needsExpireBackfill.add(c);
                hashes.add(c.getEncryptedKey());
            }
        }
        if (needsExpireBackfill.isEmpty() && timeCountCards.isEmpty()) {
            return;
        }
        try {
            Map<String, CardStatus> statusByHash = cardStatusMapper.findByCardHashes(hashes);
            for (Card c : needsExpireBackfill) {
                CardStatus st = statusByHash.get(c.getEncryptedKey());
                if (st != null && st.getExpireTime() != null) {
                    c.setExpireTime(st.getExpireTime());
                    try {
                        cardMapper.updateExpireTimeByHash(c.getEncryptedKey(), st.getExpireTime());
                    } catch (Exception ignored) {
                        // 列表展示已正确；回写失败不影响
                    }
                }
            }
            for (Card c : timeCountCards) {
                CardStatus st = statusByHash.get(c.getEncryptedKey());
                if (st == null) {
                    continue;
                }
                if (c.getExpireTime() == null && st.getExpireTime() != null) {
                    c.setExpireTime(st.getExpireTime());
                    try {
                        cardMapper.updateExpireTimeByHash(c.getEncryptedKey(), st.getExpireTime());
                    } catch (Exception ignored) {
                    }
                }
                c.setCycleStartTime(st.getCycleStartTime());
                c.setCycleUseCount(st.getCycleUseCount());
            }
        } catch (Exception ignored) {
            // 批量补全失败不影响列表主体展示
        }
    }

    private static final java.util.Set<String> CARD_SEARCH_FIELDS = java.util.Set.of("card_key", "machine_code", "ip_address");
    private static final java.util.Set<String> CARD_ID_FILTER_CONDITIONS = java.util.Set.of("expired", "used");

    /**
     * 卡密管理列表的服务端分页查询：只返回当页所需数据，不再像 {@link #getAllCards()} 那样一次性
     * 把全部卡密传给前端。卡密量大（几千~几万张）时能显著降低网络传输体积与前端渲染压力。
     * <p>
     * cards（加密卡）与 simple_cards（简单卡）是两张独立的表，"all" 范围下无法用一条 SQL 直接
     * LIMIT/OFFSET，这里各自取前 offset+pageSize 条后在内存归并排序再切页——页码越靠前代价越小，
     * 深翻页时两表各自的取数量会变大，但仍远小于"每次都取全部"。
     *
     * @param page         页码，从 1 开始
     * @param pageSize     每页条数
     * @param storageScope all | encrypted | simple
     * @param searchField  card_key | machine_code | ip_address
     * @param keyword      模糊搜索关键字，空则不过滤
     */
    public Map<String, Object> getCardsPage(int page, int pageSize, String storageScope, String searchField, String keyword) {
        int safePage = Math.max(1, page);
        int safePageSize = Math.min(Math.max(1, pageSize), 200);
        String field = CARD_SEARCH_FIELDS.contains(searchField) ? searchField : "card_key";
        String kw = keyword == null ? "" : keyword.trim();

        boolean includeEncrypted = !"simple".equalsIgnoreCase(storageScope);
        boolean includeSimple = !"encrypted".equalsIgnoreCase(storageScope);

        long total = 0L;
        if (includeEncrypted) {
            total += cardMapper.countByFilter(field, kw);
        }
        if (includeSimple) {
            total += simpleCardMapper.countByFilter(field, kw);
        }

        int offset = (safePage - 1) * safePageSize;
        int fetchLimit = offset + safePageSize;

        List<Card> merged = new ArrayList<>();
        if (includeEncrypted) {
            List<Card> top = cardMapper.findTopByFilter(field, kw, fetchLimit);
            enrichAdvancedTimeCardExpireFromStatus(top);
            merged.addAll(top);
        }
        if (includeSimple) {
            merged.addAll(simpleCardMapper.findTopByFilter(field, kw, fetchLimit));
        }
        merged.sort((a, b) -> {
            if (a.getCreateTime() == null && b.getCreateTime() == null) return 0;
            if (a.getCreateTime() == null) return 1;
            if (b.getCreateTime() == null) return -1;
            return b.getCreateTime().compareTo(a.getCreateTime());
        });

        List<Card> pageItems = offset >= merged.size()
                ? new ArrayList<>()
                : new ArrayList<>(merged.subList(offset, Math.min(offset + safePageSize, merged.size())));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("data", pageItems);
        result.put("total", total);
        result.put("page", safePage);
        result.put("pageSize", safePageSize);
        result.put("totalPages", Math.max(1, (int) Math.ceil(total / (double) safePageSize)));
        return result;
    }

    /**
     * 跨分页批量勾选专用："选中已过期的" / "选中已使用的（含暂停/合并）" 这类操作在服务端分页后
     * 前端只有当页数据，需要问后端要「命中当前筛选条件的全部 id」。只返回 id + storage_type，
     * 不带其余字段，避免重蹈"传输过多数据"的覆辙。
     *
     * @param condition expired（时间卡且已到期，非永久）或 used（status != 0）
     */
    public List<Map<String, Object>> findIdsByFilter(String storageScope, String searchField, String keyword, String condition) {
        String field = CARD_SEARCH_FIELDS.contains(searchField) ? searchField : "card_key";
        String cond = CARD_ID_FILTER_CONDITIONS.contains(condition) ? condition : null;
        boolean includeEncrypted = !"simple".equalsIgnoreCase(storageScope);
        boolean includeSimple = !"encrypted".equalsIgnoreCase(storageScope);

        List<Map<String, Object>> results = new ArrayList<>();
        if (includeEncrypted) {
            for (Long id : cardMapper.findIdsByFilter(field, keyword, cond)) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", id);
                m.put("storage_type", "encrypted");
                results.add(m);
            }
        }
        if (includeSimple) {
            for (Long id : simpleCardMapper.findIdsByFilter(field, keyword, cond)) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", id);
                m.put("storage_type", "simple");
                results.add(m);
            }
        }
        return results;
    }

    /**
     * 管理员编辑卡密（含机器码重置、持续时间、次数等）
     * 已激活时间卡：修改 duration 会同步重算 expire_time；高级卡密额外写回 card_status。
     * 已使用次数卡（高级）：修改总次数/剩余次数会同步 card_status，否则核销仍读旧值。
     */
    /**
     * 批量创建简单（未加密）卡密
     */
    @Transactional
    public List<Card> createSimpleCards(int count, String cardType, int duration, int totalCount,
                                       String verifyMethod, int allowReverify,
                                       String creatorType, Long creatorId, String creatorName,
                                       Long apiKeyId, boolean stackTimeIfSameMachine, boolean allowSelfUnbind,
                                       int keyLength, List<String> manualKeys, String keyPrefix) {
        return createSimpleCards(count, cardType, duration, totalCount, verifyMethod, allowReverify,
                creatorType, creatorId, creatorName, apiKeyId, stackTimeIfSameMachine, allowSelfUnbind,
                keyLength, manualKeys, keyPrefix, "days");
    }

    @Transactional
    public List<Card> createSimpleCards(int count, String cardType, int duration, int totalCount,
                                       String verifyMethod, int allowReverify,
                                       String creatorType, Long creatorId, String creatorName,
                                       Long apiKeyId, boolean stackTimeIfSameMachine, boolean allowSelfUnbind,
                                       int keyLength, List<String> manualKeys, String keyPrefix, String durationUnit) {
        return createSimpleCards(count, cardType, duration, totalCount, verifyMethod, allowReverify,
                creatorType, creatorId, creatorName, apiKeyId, stackTimeIfSameMachine, allowSelfUnbind,
                keyLength, manualKeys, keyPrefix, durationUnit, null, null, null, null, null);
    }

    @Transactional
    public List<Card> createSimpleCards(int count, String cardType, int duration, int totalCount,
                                       String verifyMethod, int allowReverify,
                                       String creatorType, Long creatorId, String creatorName,
                                       Long apiKeyId, boolean stackTimeIfSameMachine, boolean allowSelfUnbind,
                                       int keyLength, List<String> manualKeys, String keyPrefix, String durationUnit,
                                       Boolean requireDeviceUnbind, Integer unbindCooldownHours, Integer unbindMaxCount) {
        return createSimpleCards(count, cardType, duration, totalCount, verifyMethod, allowReverify,
                creatorType, creatorId, creatorName, apiKeyId, stackTimeIfSameMachine, allowSelfUnbind,
                keyLength, manualKeys, keyPrefix, durationUnit, requireDeviceUnbind, unbindCooldownHours, unbindMaxCount,
                null, null);
    }

    @Transactional
    public List<Card> createSimpleCards(int count, String cardType, int duration, int totalCount,
                                       String verifyMethod, int allowReverify,
                                       String creatorType, Long creatorId, String creatorName,
                                       Long apiKeyId, boolean stackTimeIfSameMachine, boolean allowSelfUnbind,
                                       int keyLength, List<String> manualKeys, String keyPrefix, String durationUnit,
                                       Boolean requireDeviceUnbind, Integer unbindCooldownHours, Integer unbindMaxCount,
                                       Integer singleDuration, Integer usesPerCycle) {
        if (keyLength < 4 || keyLength > 128) {
            throw new RuntimeException("卡密长度须在 4～128 之间");
        }
        List<String> keysToCreate = new ArrayList<>();
        if (manualKeys != null && !manualKeys.isEmpty()) {
            for (String k : manualKeys) {
                if (k == null || k.isBlank()) {
                    continue;
                }
                keysToCreate.add(k.trim());
            }
            if (keysToCreate.size() != count) {
                throw new RuntimeException("手动卡密条数须与生成数量一致");
            }
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (String k : keysToCreate) {
                if (!seen.add(k)) {
                    throw new RuntimeException("手动卡密列表存在重复: " + k);
                }
            }
        } else {
            keysToCreate.addAll(generateGroupedRandomSimpleKeys(count, keyLength, keyPrefix));
        }

        String unit = normalizeDurationUnit(durationUnit);
        boolean isTimeCountCard = "time_count".equals(cardType);
        if (("time".equals(cardType) || isTimeCountCard) && !isPermanentUnit(unit)) {
            validateDurationForUnit(duration, unit);
        }
        int effectiveSingleDuration = singleDuration != null ? singleDuration : 0;
        int effectiveUsesPerCycle = usesPerCycle != null ? usesPerCycle : 0;
        if (isTimeCountCard) {
            if (isPermanentUnit(unit)) {
                throw new RuntimeException("时间+次数卡不支持永久时长");
            }
            validateTimeCountRatio(duration, effectiveSingleDuration);
            if (effectiveUsesPerCycle <= 0) {
                throw new RuntimeException("单个时长内使用次数须为正整数");
            }
        }

        List<Card> cards = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (String key : keysToCreate) {
            if (key.length() > 128) {
                throw new RuntimeException("卡密过长（最多 128 字符）: " + key);
            }
            assertCardKeyGloballyUnique(key);

            Card card = new Card();
            card.setCardKey(key);
            card.setCardType(cardType);
            card.setDuration(isPermanentUnit(unit) ? 0 : duration);
            card.setDurationUnit(unit);
            card.setTotalCount(isTimeCountCard ? 0 : totalCount);
            card.setRemainingCount(isTimeCountCard ? 0 : totalCount);
            card.setStatus(0);
            card.setVerifyMethod(verifyMethod != null ? verifyMethod : "web");
            card.setEncryptionType("simple");
            card.setStorageType("simple");
            card.setAllowReverify(allowReverify);
            card.setCreateTime(now);
            card.setCreatorType(creatorType);
            card.setCreatorId(creatorId);
            card.setCreatorName(creatorName);
            card.setApiKeyId(apiKeyId);
            card.setStackTimeIfSameMachine(stackTimeIfSameMachine && "time".equals(cardType));
            if (isTimeCountCard) {
                card.setSingleDuration(effectiveSingleDuration);
                card.setUsesPerCycle(effectiveUsesPerCycle);
            }
            populateSelfUnbindSettings(card, allowSelfUnbind, requireDeviceUnbind, unbindCooldownHours, unbindMaxCount);
            cards.add(card);
        }
        simpleCardMapper.batchInsert(cards);
        evictAllCardsCache();
        return cards;
    }

    @Transactional
    public List<Card> importSimpleCards(List<org.xxg.backend.backend.controller.CardController.ImportCardItem> items,
                                        String verifyMethod, int allowReverify,
                                        String creatorType, Long creatorId, String creatorName,
                                        Long apiKeyId, boolean stackTimeIfSameMachine, boolean allowSelfUnbind,
                                        Boolean requireDeviceUnbind, Integer unbindCooldownHours, Integer unbindMaxCount) {
        if (items == null || items.isEmpty()) {
            throw new RuntimeException("没有有效的卡密");
        }
        java.util.Set<String> seen = new java.util.HashSet<>();
        List<Card> cards = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (org.xxg.backend.backend.controller.CardController.ImportCardItem item : items) {
            if (item == null || item.getCardKey() == null || item.getCardKey().isBlank()) {
                continue;
            }
            String key = item.getCardKey().trim();
            if (!seen.add(key)) {
                throw new RuntimeException("导入列表存在重复卡密: " + key);
            }
            if (key.length() > 128) {
                throw new RuntimeException("卡密过长（最多 128 字符）: " + key);
            }
            assertCardKeyGloballyUnique(key);

            String rawType = item.getCardType() != null ? item.getCardType().trim() : "";
            String cardType = "count".equalsIgnoreCase(rawType) ? "count"
                    : "time_count".equalsIgnoreCase(rawType) ? "time_count" : "time";
            String unit = normalizeDurationUnit(item.getDurationUnit());
            int duration = item.getDuration();
            int totalCount = item.getTotalCount();
            int singleDuration = item.getSingleDuration();
            int usesPerCycle = item.getUsesPerCycle();

            if ("time_count".equals(cardType)) {
                if (isPermanentUnit(unit)) {
                    throw new RuntimeException("时间+次数卡不支持永久时长: " + key);
                }
                validateDurationForUnit(duration, unit);
                validateTimeCountRatio(duration, singleDuration);
                if (usesPerCycle <= 0) {
                    throw new RuntimeException("单个时长内使用次数须为正整数: " + key);
                }
                totalCount = 0;
            } else if ("time".equals(cardType)) {
                if (isPermanentUnit(unit)) {
                    duration = 0;
                } else {
                    validateDurationForUnit(duration, unit);
                }
                totalCount = 0;
            } else {
                if (totalCount <= 0) {
                    throw new RuntimeException("次数卡须填写有效次数: " + key);
                }
                duration = 0;
                unit = "days";
            }

            Card card = new Card();
            card.setCardKey(key);
            card.setCardType(cardType);
            card.setDuration(isPermanentUnit(unit) ? 0 : duration);
            card.setDurationUnit(unit);
            card.setTotalCount(totalCount);
            card.setRemainingCount(totalCount);
            card.setStatus(0);
            card.setVerifyMethod(verifyMethod != null ? verifyMethod : "web");
            card.setEncryptionType("simple");
            card.setStorageType("simple");
            card.setAllowReverify(allowReverify);
            card.setCreateTime(now);
            card.setCreatorType(creatorType);
            card.setCreatorId(creatorId);
            card.setCreatorName(creatorName);
            card.setApiKeyId(apiKeyId);
            card.setStackTimeIfSameMachine(stackTimeIfSameMachine && "time".equals(cardType) && !isPermanentUnit(unit));
            if ("time_count".equals(cardType)) {
                card.setSingleDuration(singleDuration);
                card.setUsesPerCycle(usesPerCycle);
            }
            populateSelfUnbindSettings(card, allowSelfUnbind, requireDeviceUnbind, unbindCooldownHours, unbindMaxCount);
            cards.add(card);
        }
        if (cards.isEmpty()) {
            throw new RuntimeException("没有有效的卡密");
        }
        simpleCardMapper.batchInsert(cards);
        evictAllCardsCache();
        return cards;
    }

    @Transactional
    public void adminUpdateCard(Long id, Map<String, Object> body) {
        String storageType = body != null && body.get("storage_type") != null
                ? body.get("storage_type").toString() : "encrypted";
        Card card = "simple".equalsIgnoreCase(storageType)
                ? simpleCardMapper.findById(id)
                : cardMapper.findById(id);
        if (card == null) {
            throw new RuntimeException("卡密不存在");
        }
        if (card.getStorageType() == null) {
            card.setStorageType(storageType);
        }

        boolean advanced = card.getEncryptionType() != null && "advanced".equalsIgnoreCase(card.getEncryptionType());
        String cardHash = card.getEncryptedKey();

        Integer prevDuration = card.getDuration();
        String prevDurationUnit = durationUnitOf(card);
        LocalDateTime prevExpire = card.getExpireTime();
        LocalDateTime prevUseTime = card.getUseTime();

        if (body.containsKey("machine_code")) {
            Object mc = body.get("machine_code");
            if (mc == null || mc.toString().isEmpty()) {
                clearCardMachineBinding(card);
            } else {
                card.setMachineCode(mc.toString());
            }
        }
        if (body.containsKey("adjust_amount")) {
            if ("time_count".equals(card.getCardType())) {
                throw new RuntimeException("时间+次数卡不支持加时/扣时或加次/扣次，请直接调整总时长、单个时长或单周期次数");
            }
            int adjustAmount = Integer.parseInt(body.get("adjust_amount").toString());
            String adjustUnit = body.get("adjust_unit") != null ? body.get("adjust_unit").toString() : "days";
            String adjustDirection = body.get("adjust_direction") != null
                    ? body.get("adjust_direction").toString() : "add";
            validateAdjustParams(adjustDirection, adjustUnit, adjustAmount);
            applyCardAdjust(card, adjustDirection, adjustUnit, adjustAmount);
        }
        if (body.containsKey("duration")) {
            card.setDuration(Integer.parseInt(body.get("duration").toString()));
        }
        if (body.containsKey("duration_unit")) {
            card.setDurationUnit(normalizeDurationUnit(body.get("duration_unit").toString()));
        }
        if (body.containsKey("duration_unit") && "time".equals(card.getCardType()) && isPermanentUnit(durationUnitOf(card))) {
            card.setDuration(0);
            if (prevExpire != null || prevUseTime != null) {
                card.setExpireTime(permanentExpireTime());
                if (advanced && cardHash != null && !cardHash.isEmpty()) {
                    cardStatusMapper.activateExpireTime(cardHash, card.getExpireTime());
                }
            }
        }
        boolean isTimeCountCard = "time_count".equals(card.getCardType());
        if (body.containsKey("duration") && (("time".equals(card.getCardType())) || isTimeCountCard)
                && !isPermanentUnit(durationUnitOf(card))) {
            validateDurationForUnit(card.getDuration() != null ? card.getDuration() : 0, durationUnitOf(card));
        }
        if (body.containsKey("single_duration")) {
            card.setSingleDuration(Integer.parseInt(body.get("single_duration").toString()));
        }
        if (body.containsKey("uses_per_cycle")) {
            card.setUsesPerCycle(Integer.parseInt(body.get("uses_per_cycle").toString()));
        }
        if (isTimeCountCard) {
            int checkDuration = card.getDuration() != null ? card.getDuration() : 0;
            int checkSingleDuration = card.getSingleDuration() != null ? card.getSingleDuration() : 0;
            if (body.containsKey("duration") || body.containsKey("single_duration")) {
                validateTimeCountRatio(checkDuration, checkSingleDuration);
            }
            if (body.containsKey("uses_per_cycle")
                    && (card.getUsesPerCycle() == null || card.getUsesPerCycle() <= 0)) {
                throw new RuntimeException("单个时长内使用次数须为正整数");
            }
        }
        if (body.containsKey("total_count")) {
            card.setTotalCount(Integer.parseInt(body.get("total_count").toString()));
        }
        if (body.containsKey("remaining_count")) {
            card.setRemainingCount(Integer.parseInt(body.get("remaining_count").toString()));
        }
        if (body.containsKey("allow_reverify")) {
            card.setAllowReverify(Integer.parseInt(body.get("allow_reverify").toString()));
        }
        if (body.containsKey("stack_time_if_same_machine")) {
            card.setStackTimeIfSameMachine(Boolean.TRUE.equals(body.get("stack_time_if_same_machine")));
        }
        if (body.containsKey("allow_self_unbind")) {
            card.setAllowSelfUnbind(Boolean.TRUE.equals(body.get("allow_self_unbind")));
        }
        if (body.containsKey("require_device_unbind")) {
            card.setRequireDeviceUnbind(Boolean.TRUE.equals(body.get("require_device_unbind")));
        }
        if (body.containsKey("unbind_cooldown_hours")) {
            card.setUnbindCooldownHours(Math.max(0, Integer.parseInt(body.get("unbind_cooldown_hours").toString())));
        }
        if (body.containsKey("unbind_max_count")) {
            card.setUnbindMaxCount(Math.max(0, Integer.parseInt(body.get("unbind_max_count").toString())));
        }

        // 已激活（或已有到期时间）的时间卡：仅改 duration 时须重算到期时间，否则核销仍按旧 expire_time
        // 注意：duration 与 duration_unit（天/小时）可能被同时修改，必须以“激活锚点时间 + 新单位新时长”重算，
        // 不能直接对新旧 duration 数值做差值叠加——旧值与新值单位不一致时，纯数值相减会得到错误的到期时间
        // （例如原为 1 天 = 24 小时，改为 1 小时时，若按数值差 1-1=0 计算，到期时间完全不会缩短）。
        boolean durationOrUnitChanged = body.containsKey("duration") || body.containsKey("duration_unit");
        if (durationOrUnitChanged && ("time".equals(card.getCardType()) || isTimeCountCard)
                && !isPermanentUnit(durationUnitOf(card))) {
            int newDur = card.getDuration() != null ? card.getDuration() : 0;
            String unit = durationUnitOf(card);
            if (newDur > 0 && (prevExpire != null || prevUseTime != null)) {
                // 优先使用真实激活时间作为锚点：不受单位变化影响，最可靠
                LocalDateTime anchor = prevUseTime;
                if (anchor == null && prevExpire != null) {
                    // 没有激活时间时，用“旧到期时间 - 旧单位旧时长”反推出激活锚点
                    int baseDur = prevDuration != null ? prevDuration : 0;
                    anchor = addDuration(prevExpire, -(long) baseDur, prevDurationUnit);
                }
                if (anchor != null) {
                    card.setExpireTime(addDuration(anchor, newDur, unit));
                }
                if (advanced && cardHash != null && !cardHash.isEmpty() && card.getExpireTime() != null) {
                    cardStatusMapper.activateExpireTime(cardHash, card.getExpireTime());
                }
            }
        }

        // 时间+次数卡：总时长/单个时长发生变化后，旧的窗口起点与窗口已用次数不再有意义，
        // 重置后让下一次核销按新配置重新起算窗口，避免残留旧窗口状态导致次数误判（拒绝或多放）。
        if (isTimeCountCard && prevUseTime != null
                && (body.containsKey("duration") || body.containsKey("duration_unit") || body.containsKey("single_duration"))) {
            card.setCycleStartTime(null);
            card.setCycleUseCount(0);
            if (advanced && cardHash != null && !cardHash.isEmpty()) {
                cardStatusMapper.updateCycle(cardHash, null, 0, LocalDateTime.now());
            }
        }

        if (advanced && cardHash != null && !cardHash.isEmpty() && "count".equals(card.getCardType())) {
            if (body.containsKey("total_count") || body.containsKey("remaining_count")) {
                int remain = card.getRemainingCount() != null ? card.getRemainingCount() : 0;
                int total = card.getTotalCount() != null ? card.getTotalCount() : 0;
                cardStatusMapper.updateQuota(cardHash, remain, total);
            }
        }

        persistCard(card);
    }

    /**
     * 管理员暂停(2)或恢复启用(请求体为 1：恢复为未使用 0 或已使用 1)
     */
    @Transactional
    public String updateAdminCardStatus(Long id, int targetStatus) {
        return updateAdminCardStatus(id, targetStatus, "encrypted");
    }

    @Transactional
    public String updateAdminCardStatus(Long id, int targetStatus, String storageType) {
        Card card = "simple".equalsIgnoreCase(storageType)
                ? simpleCardMapper.findById(id)
                : cardMapper.findById(id);
        if (card == null) {
            throw new RuntimeException("卡密不存在");
        }
        if ("simple".equalsIgnoreCase(storageType)) {
            if (targetStatus == 2) {
                if (Integer.valueOf(2).equals(card.getStatus())) {
                    return "卡密已处于暂停状态";
                }
                boolean pausedAfterUse = Integer.valueOf(1).equals(card.getStatus()) || card.getUseTime() != null;
                simpleCardMapper.updateStatusOnly(id, 2);
                return pausedAfterUse
                        ? "卡密已暂停；该卡密此前已激活，用户校验时将提示「卡密被停止使用」"
                        : "卡密已暂停";
            }
            if (targetStatus == 1) {
                if (!Integer.valueOf(2).equals(card.getStatus())) {
                    throw new RuntimeException("仅暂停状态的卡密可恢复启用");
                }
                int restored = card.getUseTime() != null ? 1 : 0;
                simpleCardMapper.updateStatusOnly(id, restored);
                return "卡密已恢复启用";
            }
            throw new RuntimeException("不支持的状态操作");
        }
        boolean advanced = card.getEncryptionType() != null && "advanced".equalsIgnoreCase(card.getEncryptionType());
        String hash = card.getEncryptedKey();

        if (targetStatus == 2) {
            if (Integer.valueOf(2).equals(card.getStatus())) {
                return "卡密已处于暂停状态";
            }
            boolean pausedAfterUse = Integer.valueOf(1).equals(card.getStatus()) || card.getUseTime() != null;
            cardMapper.updateStatusOnly(id, 2);
            if (advanced && hash != null) {
                try {
                    cardStatusMapper.updateIsValid(hash, 0);
                } catch (Exception e) {
                    // card_status 可能不存在，忽略
                }
            }
            return pausedAfterUse
                    ? "卡密已暂停；该卡密此前已激活，用户校验时将提示「卡密被停止使用」"
                    : "卡密已暂停";
        }

        if (targetStatus == 1) {
            if (!Integer.valueOf(2).equals(card.getStatus())) {
                throw new RuntimeException("仅暂停状态的卡密可恢复启用");
            }
            int restored = card.getUseTime() != null ? 1 : 0;
            cardMapper.updateStatusOnly(id, restored);
            if (advanced && hash != null) {
                try {
                    cardStatusMapper.updateIsValid(hash, 1);
                } catch (Exception e) {
                    // ignore
                }
            }
            return "卡密已恢复启用";
        }

        throw new RuntimeException("不支持的状态操作");
    }

    private List<Card> createAdvancedCards(int count, String cardType, int totalCount, int duration, int allowReverify, Long creatorId, String creatorType, String creatorName, Long apiKeyId, boolean stackTimeIfSameMachine, boolean allowSelfUnbind, String durationUnit) {
        return createAdvancedCards(count, cardType, totalCount, duration, allowReverify, creatorId, creatorType, creatorName, apiKeyId,
                stackTimeIfSameMachine, allowSelfUnbind, durationUnit, null, null, null);
    }

    private List<Card> createAdvancedCards(int count, String cardType, int totalCount, int duration, int allowReverify, Long creatorId, String creatorType, String creatorName, Long apiKeyId, boolean stackTimeIfSameMachine, boolean allowSelfUnbind, String durationUnit, Boolean requireDeviceUnbind, Integer unbindCooldownHours, Integer unbindMaxCount) {
        return createAdvancedCards(count, cardType, totalCount, duration, allowReverify, creatorId, creatorType, creatorName, apiKeyId,
                stackTimeIfSameMachine, allowSelfUnbind, durationUnit, requireDeviceUnbind, unbindCooldownHours, unbindMaxCount, null, null);
    }

    private List<Card> createAdvancedCards(int count, String cardType, int totalCount, int duration, int allowReverify, Long creatorId, String creatorType, String creatorName, Long apiKeyId, boolean stackTimeIfSameMachine, boolean allowSelfUnbind, String durationUnit, Boolean requireDeviceUnbind, Integer unbindCooldownHours, Integer unbindMaxCount, Integer singleDuration, Integer usesPerCycle) {
        String normalizedCardType = "count".equalsIgnoreCase(cardType) ? "count"
                : "time_count".equalsIgnoreCase(cardType) ? "time_count" : "time";
        boolean isTimeCard = "time".equals(normalizedCardType);
        boolean isTimeCountCard = "time_count".equals(normalizedCardType);
        // 时间卡密/时间+次数卡密不按次数计费，统一归零，避免与次数卡密混淆
        int effectiveTotalCount = (isTimeCard || isTimeCountCard) ? 0 : totalCount;
        String unit = normalizeDurationUnit(durationUnit);
        int effectiveSingleDuration = singleDuration != null ? singleDuration : 0;
        int effectiveUsesPerCycle = usesPerCycle != null ? usesPerCycle : 0;
        if (isTimeCountCard) {
            if (isPermanentUnit(unit)) {
                throw new RuntimeException("时间+次数卡不支持永久时长");
            }
            validateDurationForUnit(duration, unit);
            validateTimeCountRatio(duration, effectiveSingleDuration);
            if (effectiveUsesPerCycle <= 0) {
                throw new RuntimeException("单个时长内使用次数须为正整数");
            }
        } else if (duration > 0 && !isPermanentUnit(unit)) {
            validateDurationForUnit(duration, unit);
        }
        int storeDuration = isPermanentUnit(unit) ? 0 : duration;

        List<Card> result = new ArrayList<>();
        // 逐张卡密的 card_cipher / card_status 先收集到内存，循环结束后统一批量写入，
        // 避免大批量生成时每张卡都单独往返 DB 两次（拖慢速度），也避免中途失败时
        // 残留「已写入 card_cipher/card_status 但主表 cards 没有对应记录」的半成品数据
        // ——那正是「后台查不到、核销又提示卡密不存在或伪造」的根源。
        List<CardCipher> ciphersToInsert = new ArrayList<>();
        List<CardStatus> statusesToInsert = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        
        try {
            for (int i = 0; i < count; i++) {
                // 1. Prepare Payload
                CardPayload payload = new CardPayload();
                payload.cardId = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", ""); // 64 chars
                // 时间卡密过期时间由首次核销时动态计算，payload 仅作兜底上限
                // 设置为 duration 的 2 倍以确保首次核销不被 payload 校验拦截
                if (isPermanentUnit(unit)) {
                     payload.expireTime = permanentExpireTime().atZone(java.time.ZoneId.systemDefault()).toEpochSecond();
                } else if (duration > 0) {
                     LocalDateTime payloadExpire = addDuration(now, (long) duration * 2, unit);
                     payload.expireTime = payloadExpire.atZone(java.time.ZoneId.systemDefault()).toEpochSecond();
                } else {
                     payload.expireTime = now.plusYears(100).atZone(java.time.ZoneId.systemDefault()).toEpochSecond();
                }
                payload.totalCount = effectiveTotalCount;
                payload.nonce = advancedCryptoUtil.generateNonce();
                
                String jsonPayload = objectMapper.writeValueAsString(payload);
                
                // 2. Encrypt (AES-GCM)
                AdvancedCryptoUtil.EncryptedResult encResult = advancedCryptoUtil.encrypt(jsonPayload, keyManagerService.getAesKey());
                
                // 3. Sign (ECC) -> Sign(IV + Cipher)
                String dataToSign = encResult.iv + "." + encResult.cipherText;
                String signature = advancedCryptoUtil.sign(dataToSign, keyManagerService.getEccKeyPair().getPrivate());
                
                // 4. Build Final Key String: IV$Cipher$Sig
                String finalKey = encResult.iv + "$" + encResult.cipherText + "$" + signature;
                
                // 5. Hash for Storage (Argon2id)
                String cardHash = advancedCryptoUtil.hashArgon2id(payload.cardId, keyManagerService.getPepper());
                
                // 6. Save to DB
                CardCipher cipher = new CardCipher();
                cipher.setCardHash(cardHash);
                cipher.setCipherData(encResult.cipherText);
                cipher.setIv(encResult.iv);
                cipher.setSignData(signature);
                cipher.setSalt("global"); // Using global pepper
                cipher.setCreateTime(now);
                ciphersToInsert.add(cipher);
                
                CardStatus status = new CardStatus();
                status.setCardHash(cardHash);
                status.setRemainCount(effectiveTotalCount);
                status.setTotalCount(effectiveTotalCount);
                // 时间卡密不在创建时设置过期时间，而是在首次核销时按 duration 计算
                status.setIsValid(1);
                statusesToInsert.add(status);
                
                // 7. Add to result AND insert into main cards table for UI compatibility
                Card card = new Card();
                card.setCardKey(finalKey);
                card.setEncryptedKey(cardHash); // Store hash for reference
                card.setCardType(normalizedCardType);
                card.setDuration(storeDuration);
                card.setDurationUnit(unit);
                card.setTotalCount(effectiveTotalCount);
                card.setRemainingCount(effectiveTotalCount);
                card.setCreateTime(now);
                card.setStatus(0);
                card.setEncryptionType("advanced");
                card.setVerifyMethod("web");
                card.setAllowReverify(allowReverify);
                card.setCreatorId(creatorId);
                card.setCreatorType(creatorType);
                card.setCreatorName(creatorName);
                card.setApiKeyId(apiKeyId);
                card.setStackTimeIfSameMachine(stackTimeIfSameMachine && isTimeCard);
                if (isTimeCountCard) {
                    card.setSingleDuration(effectiveSingleDuration);
                    card.setUsesPerCycle(effectiveUsesPerCycle);
                }
                populateSelfUnbindSettings(card, allowSelfUnbind, requireDeviceUnbind, unbindCooldownHours, unbindMaxCount);
                
                result.add(card);
            }
            
            // 三张表放进同一个「短事务」批量写入：只在这里临时借用一个数据库连接，耗时的加密/哈希
            // 循环已经在上面用普通内存操作跑完，不会一直占着连接。任一步失败都会整体回滚，
            // 不会残留「card_cipher/card_status 有记录但 cards 主表没有」的半成品数据
            // （那正是「后台查不到、核销又提示卡密不存在或伪造」的根源）。
            TransactionTemplate tx = new TransactionTemplate(transactionManager);
            tx.executeWithoutResult(status -> {
                cardCipherMapper.batchInsert(ciphersToInsert);
                cardStatusMapper.batchInsert(statusesToInsert);
                cardMapper.batchInsert(result);
            });
            evictAllCardsCache();
            
        } catch (Exception e) {
            throw new RuntimeException("Failed to create advanced cards: " + e.getMessage(), e);
        }
        
        return result;
    }

    private Card useAdvancedCard(String fullKey, String deviceId, String ipAddress, Long apiKeyId, String machineCode) {
        try {
            // Check for spaces and replace with + if necessary (common URL decoding issue)
            if (fullKey.contains(" ")) {
                fullKey = fullKey.replace(" ", "+");
            }
            
            String[] parts = fullKey.split("\\$");
            if (parts.length != 3) {
                 throw new RuntimeException("Invalid card format");
            }
            
            String ivB64 = parts[0];
            String cipherB64 = parts[1];
            String sigB64 = parts[2];
            
            // Verify Signature
            String dataToVerify = ivB64 + "." + cipherB64;
            boolean validSig = advancedCryptoUtil.verify(dataToVerify, sigB64, keyManagerService.getEccKeyPair().getPublic());
            if (!validSig) {
                throw new RuntimeException("卡密签名验证失败，可能已被篡改");
            }
            
            // Decrypt
            String json = advancedCryptoUtil.decrypt(cipherB64, ivB64, keyManagerService.getAesKey());
            CardPayload payload = objectMapper.readValue(json, CardPayload.class);
            
            // Hash Check
            String cardHash = advancedCryptoUtil.hashArgon2id(payload.cardId, keyManagerService.getPepper());
            ApiKey apiKeyEntity = loadApiKeyOrNull(apiKeyId);

            enforceRequireMachineCode(apiKeyEntity, machineCode);

            // Verify API Key binding for Advanced Card
            Card cardMetadata = cardMapper.findByCardKey(fullKey);
            if (cardMetadata != null && cardMetadata.getApiKeyId() != null) {
                 if (apiKeyId == null || !cardMetadata.getApiKeyId().equals(apiKeyId)) {
                     throw new RuntimeException("该卡密为专属卡密，当前API密钥无法使用");
                 }
            }

            if (cardMetadata != null && Integer.valueOf(4).equals(cardMetadata.getStatus())) {
                throw new RuntimeException("该卡密已用于续期合并，无法再次使用");
            }

            if (cardMetadata != null) {
                boolean persistMc = reconcileUsedCardMissingMachine(cardMetadata, machineCode);
                verifyMachineCode(cardMetadata, machineCode);
                assertMachineSpecAllowsRedemption(apiKeyEntity, machineCode, cardMetadata);
                if (persistMc) {
                    try {
                        cardMapper.update(cardMetadata);
                    } catch (Exception ignored) {
                    }
                }
            }

            CardStatus statusRecord = cardStatusMapper.findByCardHash(cardHash);
            
            if (statusRecord == null) {
                throw new RuntimeException("卡密不存在或伪造");
            }

            if (cardMetadata != null && Integer.valueOf(2).equals(cardMetadata.getStatus())) {
                boolean wasActivated = cardMetadata.getUseTime() != null
                        || (statusRecord.getLastUseTime() != null);
                throw new RuntimeException(wasActivated ? "卡密被停止使用" : "卡密已停用");
            }

            if (statusRecord.getIsValid() != null && statusRecord.getIsValid() == 0) {
                boolean wasActivated = (cardMetadata != null && cardMetadata.getUseTime() != null)
                        || (statusRecord.getLastUseTime() != null);
                throw new RuntimeException(wasActivated ? "卡密被停止使用" : "卡密已停用");
            }
            
            // 未写入 card_status 过期时间前，仍以密文载荷中的上限兜底；激活后以库为准，便于管理端延长时长
            if (statusRecord.getExpireTime() == null && payload.expireTime != null
                    && System.currentTimeMillis() / 1000 > payload.expireTime) {
                throw new RuntimeException("卡密已过期");
            }
            
            if (statusRecord.getExpireTime() != null && LocalDateTime.now().isAfter(statusRecord.getExpireTime())) {
                throw new RuntimeException("卡密已过期");
            }

            /*
             * 卡类型判断：必须与主表 cards.card_type（及载荷）一致，不能仅用 card_status.total_count。
             * 否则 total_count 为 0 / NULL（被 JDBC 映射成 0）时会把「次数卡」误判为「时间卡」，
             * 从而跳过 remain_count 扣减 —— 剩 1 次时会永远显示 1 次且可重复核销。
             */
            boolean isTimeCard;
            boolean isTimeCountCard;
            if (cardMetadata != null && cardMetadata.getCardType() != null && !cardMetadata.getCardType().isBlank()) {
                isTimeCountCard = "time_count".equalsIgnoreCase(cardMetadata.getCardType());
                isTimeCard = !isTimeCountCard && "time".equalsIgnoreCase(cardMetadata.getCardType());
            } else if (payload.totalCount != null && payload.totalCount > 0) {
                isTimeCard = false;
                isTimeCountCard = false;
            } else {
                boolean heuristicTime =
                        statusRecord.getTotalCount() == null || statusRecord.getTotalCount() <= 0;
                /*
                 * 若主表已声明为次数卡（历史脏数据仅有 card_metadata），仍按次数扣减，避免误判为时间卡。
                 */
                heuristicTime &= cardMetadata == null || cardMetadata.getCardType() == null
                        || !"count".equalsIgnoreCase(cardMetadata.getCardType());
                isTimeCard = heuristicTime;
                isTimeCountCard = false;
            }

            // 高级时间卡：不允许重复验证时，已激活则拒绝（时间+次数卡按窗口次数控制，不受此限制）
            if (isTimeCard && cardMetadata != null
                    && cardMetadata.getAllowReverify() != null && cardMetadata.getAllowReverify() == 0
                    && statusRecord.getLastUseTime() != null) {
                throw new RuntimeException("该卡密不允许重复验证，验证次数已达上限(1次)");
            }

            if (statusRecord.getRemainCount() <= 0 && !isTimeCard && !isTimeCountCard) {
                throw new RuntimeException("卡密次数已用尽");
            }
            
            // Deduct with Distributed Lock
            String lockKey = "lock:card:" + cardHash;
            RLock lock = (redissonClient != null) ? redissonClient.getLock(lockKey) : null;
            
            try {
                if (lock != null) {
                    boolean locked = lock.tryLock(5, 10, TimeUnit.SECONDS);
                    if (!locked) {
                        throw new RuntimeException("系统繁忙，请重试");
                    }
                }
                
                // Double Check
                statusRecord = cardStatusMapper.findByCardHash(cardHash);
                cardMetadata = cardMapper.findByCardKey(fullKey);
                if (cardMetadata != null && Integer.valueOf(4).equals(cardMetadata.getStatus())) {
                    throw new RuntimeException("该卡密已用于续期合并，无法再次使用");
                }

                if (statusRecord.getRemainCount() <= 0 && !isTimeCard && !isTimeCountCard) {
                    throw new RuntimeException("卡密次数已用尽");
                }

                if (cardMetadata != null) {
                    assertMachineSpecAllowsRedemption(apiKeyEntity, machineCode, cardMetadata);
                }

                int newCount = statusRecord.getRemainCount();
                LocalDateTime activatedExpire = statusRecord.getExpireTime();
                LocalDateTime resultCycleStart = statusRecord.getCycleStartTime();
                int resultCycleUseCount = statusRecord.getCycleUseCount() != null ? statusRecord.getCycleUseCount() : 0;

                int quotaTotal = 0;
                if (cardMetadata != null && cardMetadata.getTotalCount() != null && cardMetadata.getTotalCount() > 0) {
                    quotaTotal = cardMetadata.getTotalCount();
                } else if (statusRecord.getTotalCount() != null && statusRecord.getTotalCount() > 0) {
                    quotaTotal = statusRecord.getTotalCount();
                }

                LocalDateTime nowInner = LocalDateTime.now();

                if (isTimeCard && activatedExpire == null && cardMetadata != null
                        && Boolean.TRUE.equals(cardMetadata.getStackTimeIfSameMachine())
                        && machineCode != null && !machineCode.isEmpty()
                        && canStackTimeCard(cardMetadata)) {
                    Card anchor = pickBestStackAnchor(machineCode, cardMetadata.getApiKeyId(), cardMetadata.getId(), false);
                    if (anchor != null) {
                        extendAnchorSubscription(anchor, cardMetadata.getDuration(), durationUnitOf(cardMetadata));
                        cardMapper.markCardMergedInto(cardMetadata.getId(), anchor.getId(), nowInner, machineCode,
                                deviceId, ipAddress);
                        recordMachineSpecRedemptionIfNeeded(apiKeyEntity, machineCode, cardMetadata);

                        Card anchorRow = cardMapper.findById(anchor.getId());
                        enrichAdvancedTimeCardExpireFromStatus(Collections.singletonList(anchorRow));
                        CardStatus ast = anchorRow != null && anchorRow.getEncryptedKey() != null
                                ? cardStatusMapper.findByCardHash(anchorRow.getEncryptedKey())
                                : null;

                        Card synth = new Card();
                        synth.setId(ast != null ? ast.getId() : (anchorRow != null ? anchorRow.getId() : null));
                        synth.setCardKey(anchorRow != null ? anchorRow.getCardKey() : fullKey);
                        synth.setRemainingCount(ast != null ? ast.getRemainCount() : newCount);
                        synth.setTotalCount(quotaTotal);
                        synth.setMachineCode(anchorRow != null ? anchorRow.getMachineCode() : machineCode);
                        synth.setExpireTime(anchorRow != null ? getEffectiveTimeCardExpire(anchorRow) : null);
                        synth.setStatus(1);
                        synth.setCardType("time");
                        synth.setUseTime(nowInner);

                        notifyCardConsumed(apiKeyEntity, synth, ipAddress, fullKey, nowInner);
                        return synth;
                    }
                }

                if (!isTimeCard && !isTimeCountCard) {
                    newCount = newCount - 1;
                    cardStatusMapper.updateUsage(cardHash, newCount, nowInner);
                    if (quotaTotal > 0
                            && (statusRecord.getTotalCount() == null || statusRecord.getTotalCount() <= 0)) {
                        cardStatusMapper.updateQuota(cardHash, newCount, quotaTotal);
                    }
                    recordMachineSpecRedemptionIfNeeded(apiKeyEntity, machineCode, cardMetadata);
                } else if (isTimeCountCard) {
                    String tcUnit = cardMetadata != null ? durationUnitOf(cardMetadata) : "days";
                    int singleDuration = cardMetadata != null && cardMetadata.getSingleDuration() != null
                            ? cardMetadata.getSingleDuration() : 0;
                    int usesPerCycle = cardMetadata != null && cardMetadata.getUsesPerCycle() != null
                            ? cardMetadata.getUsesPerCycle() : 0;
                    if (activatedExpire == null && cardMetadata != null) {
                        // 首次激活：开启总时长与第一个使用窗口（本次调用计入窗口第 1 次）
                        if (cardMetadata.getDuration() != null && cardMetadata.getDuration() > 0) {
                            activatedExpire = addDuration(nowInner, cardMetadata.getDuration(), tcUnit);
                            cardStatusMapper.activateExpireTime(cardHash, activatedExpire);
                        }
                        resultCycleStart = nowInner;
                        resultCycleUseCount = 1;
                        cardStatusMapper.updateCycle(cardHash, resultCycleStart, resultCycleUseCount, nowInner);
                    } else {
                        // 后续核销：固定窗口锚点 = 到期时间回退总时长（避免依赖会被覆盖的 cards.use_time）
                        int totalDuration = cardMetadata != null && cardMetadata.getDuration() != null
                                ? cardMetadata.getDuration() : 0;
                        LocalDateTime anchor = activatedExpire != null
                                ? addDuration(activatedExpire, -(long) totalDuration, tcUnit) : null;
                        CycleWindow window = resolveCycleWindow(anchor, tcUnit, singleDuration,
                                statusRecord.getCycleStartTime(), nowInner);
                        if (window != null && usesPerCycle > 0) {
                            int currentCycleCount = window.isNewWindow
                                    ? 0
                                    : (statusRecord.getCycleUseCount() != null ? statusRecord.getCycleUseCount() : 0);
                            if (currentCycleCount >= usesPerCycle) {
                                throw new RuntimeException("本时段使用次数已用尽，请等待下一时段");
                            }
                            resultCycleStart = window.windowStart;
                            resultCycleUseCount = currentCycleCount + 1;
                            cardStatusMapper.updateCycle(cardHash, resultCycleStart, resultCycleUseCount, nowInner);
                        } else {
                            cardStatusMapper.updateUsage(cardHash, newCount, nowInner);
                        }
                    }
                    recordMachineSpecRedemptionIfNeeded(apiKeyEntity, machineCode, cardMetadata);
                } else {
                    if (activatedExpire == null && cardMetadata != null) {
                        if (isPermanentUnit(durationUnitOf(cardMetadata))) {
                            activatedExpire = permanentExpireTime();
                            cardStatusMapper.activateExpireTime(cardHash, activatedExpire);
                        } else if (cardMetadata.getDuration() != null && cardMetadata.getDuration() > 0) {
                            activatedExpire = addDuration(nowInner, cardMetadata.getDuration(), durationUnitOf(cardMetadata));
                            cardStatusMapper.activateExpireTime(cardHash, activatedExpire);
                        }
                    }
                    cardStatusMapper.updateUsage(cardHash, newCount, nowInner);
                    recordMachineSpecRedemptionIfNeeded(apiKeyEntity, machineCode, cardMetadata);
                }

                String boundMachineCode = (cardMetadata != null) ? cardMetadata.getMachineCode() : null;
                if (boundMachineCode == null && machineCode != null && !machineCode.isEmpty()) {
                    boundMachineCode = machineCode;
                }

                Card card = new Card();
                card.setId(statusRecord.getId());
                card.setCardKey(fullKey);
                card.setRemainingCount(newCount);
                int totalForCard = quotaTotal;
                if (totalForCard <= 0 && statusRecord.getTotalCount() != null) {
                    totalForCard = statusRecord.getTotalCount();
                }
                card.setTotalCount(totalForCard);
                card.setMachineCode(boundMachineCode);

                if (isTimeCard || isTimeCountCard) {
                    card.setStatus(1);
                    card.setExpireTime(activatedExpire);
                } else {
                    card.setStatus(newCount <= 0 ? 1 : (quotaTotal > 0 && newCount < quotaTotal ? 1 : 0));
                }

                card.setCardType(isTimeCard ? "time" : (isTimeCountCard ? "time_count" : "count"));
                card.setUseTime(nowInner);
                if (isTimeCountCard) {
                    card.setCycleStartTime(resultCycleStart);
                    card.setCycleUseCount(resultCycleUseCount);
                }

                try {
                    LocalDateTime syncExpire = (isTimeCard || isTimeCountCard) ? activatedExpire : null;
                    if (isTimeCountCard) {
                        cardMapper.updateUsageByHash(cardHash, nowInner, card.getStatus(), newCount, syncExpire, boundMachineCode,
                                resultCycleStart, resultCycleUseCount);
                    } else {
                        cardMapper.updateUsageByHash(cardHash, nowInner, card.getStatus(), newCount, syncExpire, boundMachineCode);
                    }
                } catch (Exception ex) {
                    ex.printStackTrace();
                }

                notifyCardConsumed(apiKeyEntity, card, ipAddress, fullKey, nowInner);

                return card;
                
            } finally {
                if (lock != null && lock.isHeldByCurrentThread()) {
                    lock.unlock();
                }
            }
            
        } catch (Exception e) {
            e.printStackTrace();
            throw new RuntimeException("卡密验证失败: " + e.getMessage());
        }
    }

    /**
     * 获取卡密使用趋势
     * @param days 天数
     * @return 趋势数据
     */
    public Map<String, Object> getUsageTrend(int days) {
        Map<String, Integer> usedMap = mergeCountMaps(
                toCountMap(cardMapper.getUsageTrend(days)),
                toCountMap(simpleCardMapper.getUsageTrend(days))
        );
        Map<String, Integer> unusedMap = mergeCountMaps(
                toCountMap(cardMapper.getUnusedCreatedTrend(days)),
                toCountMap(simpleCardMapper.getUnusedCreatedTrend(days))
        );
        Map<String, Integer> expiredMap = mergeCountMaps(
                toCountMap(cardMapper.getExpiredTrend(days)),
                toCountMap(simpleCardMapper.getExpiredTrend(days))
        );
        
        LocalDate endDate = LocalDate.now();
        LocalDate startDate = endDate.minusDays(days - 1);
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");

        List<String> dates = new ArrayList<>();
        List<Integer> usedCounts = new ArrayList<>();
        List<Integer> unusedCounts = new ArrayList<>();
        List<Integer> expiredCounts = new ArrayList<>();

        for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {
            String dateStr = date.format(formatter);
            dates.add(dateStr);
            usedCounts.add(usedMap.getOrDefault(dateStr, 0));
            unusedCounts.add(unusedMap.getOrDefault(dateStr, 0));
            expiredCounts.add(expiredMap.getOrDefault(dateStr, 0));
        }

        Map<String, Object> result = new HashMap<>();
        result.put("dates", dates);
        result.put("used", usedCounts);
        result.put("unused", unusedCounts);
        result.put("expired", expiredCounts);
        // 兼容旧字段
        result.put("counts", usedCounts);
        return result;
    }

    private Map<String, Integer> mergeCountMaps(Map<String, Integer> a, Map<String, Integer> b) {
        Map<String, Integer> merged = new HashMap<>(a);
        b.forEach((date, count) -> merged.merge(date, count, Integer::sum));
        return merged;
    }

    private Map<String, Integer> toCountMap(List<Map<String, Object>> rawData) {
        return rawData.stream()
            .collect(Collectors.toMap(
                m -> (String) m.get("date"),
                m -> (Integer) m.get("count")
            ));
    }

    /**
     * 公开页：解析普通卡密或高级卡密（整段含 $），高级卡密会校验签名与载荷，防止恶意探测。
     */
    public Card resolveCardForPublicMachineOps(String rawInput) {
        if (rawInput == null || rawInput.isBlank()) {
            throw new RuntimeException("请输入卡密");
        }
        String trimmed = rawInput.trim();
        if (trimmed.contains("$")) {
            return resolveAdvancedCardRowForPublic(trimmed);
        }
        Card plain = cardMapper.findByCardKey(trimmed);
        if (plain != null) {
            if (plain.getStorageType() == null) {
                plain.setStorageType("encrypted");
            }
            return plain;
        }
        return simpleCardMapper.findByCardKey(trimmed);
    }

    private Card resolveAdvancedCardRowForPublic(String fullKey) {
        try {
            if (fullKey.contains(" ")) {
                fullKey = fullKey.replace(" ", "+");
            }
            String[] parts = fullKey.split("\\$");
            if (parts.length != 3) {
                throw new RuntimeException("卡密格式无效");
            }
            String ivB64 = parts[0];
            String cipherB64 = parts[1];
            String sigB64 = parts[2];
            String dataToVerify = ivB64 + "." + cipherB64;
            if (!advancedCryptoUtil.verify(dataToVerify, sigB64, keyManagerService.getEccKeyPair().getPublic())) {
                throw new RuntimeException("卡密签名无效");
            }
            String json = advancedCryptoUtil.decrypt(cipherB64, ivB64, keyManagerService.getAesKey());
            CardPayload payload = objectMapper.readValue(json, CardPayload.class);
            String cardHash = advancedCryptoUtil.hashArgon2id(payload.cardId, keyManagerService.getPepper());
            CardStatus statusRecord = cardStatusMapper.findByCardHash(cardHash);
            if (statusRecord == null) {
                throw new RuntimeException("卡密不存在");
            }
            Card cardMetadata = cardMapper.findByCardKey(fullKey);
            if (cardMetadata == null) {
                throw new RuntimeException("卡密不存在");
            }
            return cardMetadata;
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("卡密解析失败: " + e.getMessage());
        }
    }

    /**
     * 公开页：查询是否已绑定机器码（不修改数据）
     */
    public Map<String, Object> getPublicMachineBindStatus(String rawInput) {
        Card card = resolveCardForPublicMachineOps(rawInput);
        if (card == null) {
            return Map.of("success", false, "message", "未找到该卡密");
        }
        String mc = card.getMachineCode();
        boolean bound = mc != null && !mc.isBlank();
        boolean allowSelf = Boolean.TRUE.equals(card.getAllowSelfUnbind());
        boolean requireDevice = Boolean.TRUE.equals(card.getRequireDeviceUnbind());
        int cooldownHours = card.getUnbindCooldownHours() != null ? card.getUnbindCooldownHours() : 0;
        int maxCount = card.getUnbindMaxCount() != null ? card.getUnbindMaxCount() : 0;
        int usedCount = card.getUnbindCount() != null ? card.getUnbindCount() : 0;

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("bound", bound);
        data.put("allowSelfUnbind", allowSelf);
        data.put("requireDeviceUnbind", requireDevice);
        data.put("unbindCooldownHours", cooldownHours);
        data.put("unbindMaxCount", maxCount);
        data.put("unbindCount", usedCount);
        if (maxCount > 0) {
            data.put("remainingUnbindCount", Math.max(0, maxCount - usedCount));
        }
        appendPublicUnbindAvailability(data, card);
        if (bound) {
            if (!requireDevice) {
                data.put("machineCode", mc);
            }
            if (card.getDeviceId() != null && !card.getDeviceId().isBlank()) {
                data.put("deviceId", card.getDeviceId());
            }
        }
        data.put("cardType", card.getCardType());
        return Map.of("success", true, "data", data);
    }

    /**
     * 管理员批量解绑：清空机器码与设备 ID，并清理 api_key_machine_spec_redemption。
     *
     * @param allScope true 时对全库卡密操作，否则仅 ids 列表
     */
    @Transactional
    public int adminBatchUnbind(List<Long> ids, List<String> storageTypes, boolean allScope) {
        List<Card> cards = resolveBatchCards(ids, storageTypes, allScope);
        int n = 0;
        for (Card card : cards) {
            String mc = card.getMachineCode();
            String did = card.getDeviceId();
            if ((mc == null || mc.isBlank()) && (did == null || did.isBlank())) {
                continue;
            }
            clearCardMachineBinding(card);
            persistCard(card);
            n++;
        }
        return n;
    }

    /**
     * 管理员批量加时/扣时（时间卡：小时/天；次数卡：次）。已合并(status=4)或不匹配类型的卡密自动跳过。
     */
    @Transactional
    public Map<String, Integer> adminBatchAdjust(List<Long> ids, List<String> storageTypes, boolean allScope,
                                                   String direction, String unit, int amount) {
        validateAdjustParams(direction, unit, amount);
        List<Card> cards = resolveBatchCards(ids, storageTypes, allScope);
        int adjusted = 0;
        int skipped = 0;
        for (Card card : cards) {
            if (Integer.valueOf(4).equals(card.getStatus())) {
                skipped++;
                continue;
            }
            if ("time_count".equals(card.getCardType())) {
                // 时间+次数卡的时长/次数由总时长、单个时长、单周期次数三个字段共同决定，
                // 批量加时/扣时会破坏固定窗口锚点，统一跳过，需在编辑弹窗单独调整。
                skipped++;
                continue;
            }
            if ("time".equals(card.getCardType()) && "times".equals(unit)) {
                skipped++;
                continue;
            }
            if ("count".equals(card.getCardType()) && !"times".equals(unit)) {
                skipped++;
                continue;
            }
            applyCardAdjust(card, direction, unit, amount);
            persistCard(card);
            adjusted++;
        }
        return Map.of("adjusted", adjusted, "skipped", skipped);
    }

    private List<Card> resolveBatchCards(List<Long> ids, List<String> storageTypes, boolean allScope) {
        if (allScope) {
            return getAllCards();
        }
        List<Card> result = new ArrayList<>();
        if (ids == null || ids.isEmpty()) {
            return result;
        }
        for (int i = 0; i < ids.size(); i++) {
            Long id = ids.get(i);
            if (id == null) {
                continue;
            }
            String st = (storageTypes != null && i < storageTypes.size() && storageTypes.get(i) != null)
                    ? storageTypes.get(i) : "encrypted";
            Card card = "simple".equalsIgnoreCase(st) ? simpleCardMapper.findById(id) : cardMapper.findById(id);
            if (card != null) {
                if (card.getStorageType() == null) {
                    card.setStorageType(st);
                }
                result.add(card);
            }
        }
        return result;
    }

    private void validateAdjustParams(String direction, String unit, int amount) {
        if (amount <= 0) {
            throw new RuntimeException("调整数量须大于 0");
        }
        if (!"add".equals(direction) && !"subtract".equals(direction)) {
            throw new RuntimeException("adjust_direction 须为 add 或 subtract");
        }
        if (!"hours".equals(unit) && !"days".equals(unit) && !"times".equals(unit)) {
            throw new RuntimeException("adjust_unit 须为 hours、days 或 times");
        }
    }

    private void applyCardAdjust(Card card, String direction, String unit, int amount) {
        int sign = "subtract".equals(direction) ? -1 : 1;
        boolean advanced = card.getEncryptionType() != null && "advanced".equalsIgnoreCase(card.getEncryptionType());
        String cardHash = card.getEncryptedKey();

        if ("time".equals(card.getCardType())) {
            if ("times".equals(unit)) {
                throw new RuntimeException("时间卡请使用小时或天为单位");
            }
            if ("days".equals(unit)) {
                applyTimeDaysDelta(card, amount * sign, advanced, cardHash);
            } else {
                applyTimeHoursDelta(card, amount * (long) sign, advanced, cardHash);
            }
        } else if ("count".equals(card.getCardType())) {
            if (!"times".equals(unit)) {
                throw new RuntimeException("次数卡请使用「次」为单位");
            }
            int remain = card.getRemainingCount() != null ? card.getRemainingCount() : 0;
            int total = card.getTotalCount() != null ? card.getTotalCount() : remain;
            remain = Math.max(0, Math.min(total, remain + amount * sign));
            card.setRemainingCount(remain);
            if (advanced && cardHash != null && !cardHash.isEmpty()) {
                cardStatusMapper.updateQuota(cardHash, remain, total);
            }
        }
    }

    private boolean isTimeCardActivated(Card card) {
        return card.getExpireTime() != null
                || (card.getUseTime() != null
                && (Integer.valueOf(1).equals(card.getStatus()) || Integer.valueOf(2).equals(card.getStatus())));
    }

    private LocalDateTime resolveTimeCardExpireTime(Card card) {
        if (card.getExpireTime() != null) {
            return card.getExpireTime();
        }
        if (card.getUseTime() != null && card.getDuration() != null) {
            LocalDateTime exp = addDuration(card.getUseTime(), card.getDuration(), durationUnitOf(card));
            card.setExpireTime(exp);
            return exp;
        }
        if (card.getEncryptionType() != null && "advanced".equalsIgnoreCase(card.getEncryptionType())
                && card.getEncryptedKey() != null && !card.getEncryptedKey().isEmpty()) {
            CardStatus st = cardStatusMapper.findByCardHash(card.getEncryptedKey());
            if (st != null && st.getExpireTime() != null) {
                card.setExpireTime(st.getExpireTime());
                return st.getExpireTime();
            }
        }
        return null;
    }

    private void applyTimeDaysDelta(Card card, int dayDelta, boolean advanced, String cardHash) {
        if (dayDelta == 0 || isPermanentUnit(durationUnitOf(card))) {
            return;
        }
        if (isTimeCardActivated(card)) {
            LocalDateTime exp = resolveTimeCardExpireTime(card);
            if (exp == null) {
                return;
            }
            card.setExpireTime(exp.plusDays(dayDelta));
            syncAdvancedTimeExpire(advanced, cardHash, card.getExpireTime());
        } else {
            int dur = card.getDuration() != null ? card.getDuration() : 0;
            if ("hours".equals(durationUnitOf(card))) {
                card.setDuration(Math.max(1, dur + dayDelta * 24));
            } else {
                card.setDuration(Math.max(1, dur + dayDelta));
            }
        }
    }

    private void applyTimeHoursDelta(Card card, long hourDelta, boolean advanced, String cardHash) {
        if (hourDelta == 0 || isPermanentUnit(durationUnitOf(card))) {
            return;
        }
        if (isTimeCardActivated(card)) {
            LocalDateTime exp = resolveTimeCardExpireTime(card);
            if (exp == null) {
                return;
            }
            card.setExpireTime(exp.plusHours(hourDelta));
            syncAdvancedTimeExpire(advanced, cardHash, card.getExpireTime());
        } else if ("hours".equals(durationUnitOf(card))) {
            int dur = card.getDuration() != null ? card.getDuration() : 0;
            card.setDuration(Math.max(1, (int) (dur + hourDelta)));
        } else {
            int dayDelta = (int) Math.max(1, Math.round(Math.abs(hourDelta) / 24.0));
            if (hourDelta < 0) {
                dayDelta = -dayDelta;
            }
            int dur = card.getDuration() != null ? card.getDuration() : 0;
            card.setDuration(Math.max(1, dur + dayDelta));
        }
    }

    private void syncAdvancedTimeExpire(boolean advanced, String cardHash, LocalDateTime expireTime) {
        if (advanced && cardHash != null && !cardHash.isEmpty() && expireTime != null) {
            cardStatusMapper.activateExpireTime(cardHash, expireTime);
        }
    }

    private void clearCardMachineBinding(Card card) {
        String mc = card.getMachineCode();
        Long apiKeyId = card.getApiKeyId();
        card.setMachineCode(null);
        card.setDeviceId(null);
        if (apiKeyId != null && mc != null && !mc.isBlank()) {
            apiKeyMachineSpecRedemptionMapper.deleteByApiKeyAndMachine(apiKeyId, mc);
        }
    }

    /**
     * 公开页：解绑当前卡密上的设备码与设备 ID（须已绑定机器码）。同步清理 api_key_machine_spec_redemption。
     */
    @Transactional
    public void publicUnbindMachine(String rawInput, String machineCodeInput) {
        Card card = resolveCardForPublicMachineOps(rawInput);
        if (card == null) {
            throw new RuntimeException("未找到该卡密");
        }
        if (Integer.valueOf(4).equals(card.getStatus())) {
            throw new RuntimeException("该卡密已用于续期合并，无法在此解绑，请联系管理员");
        }
        if (!Boolean.TRUE.equals(card.getAllowSelfUnbind())) {
            throw new RuntimeException("该卡密不支持自主解绑");
        }
        String mc = card.getMachineCode();
        if (mc == null || mc.isBlank()) {
            throw new RuntimeException("该卡密未绑定设备，无法解绑");
        }
        validatePublicUnbindLimits(card, true);
        if (Boolean.TRUE.equals(card.getRequireDeviceUnbind())) {
            String incoming = normalizeMachineCode(machineCodeInput);
            if (incoming == null) {
                throw new RuntimeException("该卡密已开启原设备解绑，请提供原设备码");
            }
            String bound = normalizeMachineCode(mc);
            if (bound == null || !bound.equals(incoming)) {
                throw new RuntimeException("原设备码不匹配，无法解绑");
            }
        }
        clearCardMachineBinding(card);
        int used = card.getUnbindCount() != null ? card.getUnbindCount() : 0;
        card.setUnbindCount(used + 1);
        card.setLastUnbindTime(LocalDateTime.now());
        persistCard(card);
    }

    public void publicUnbindMachine(String rawInput) {
        publicUnbindMachine(rawInput, null);
    }

    /**
     * 开放平台 API：解绑设备码（须 api_key 鉴权；专属卡须匹配 api_key_id）。
     * 不强制 allow_self_unbind，但仍遵守解绑冷却、次数上限与原设备码校验。
     */
    @Transactional
    public void apiUnbindDevice(String rawInput, String machineCodeInput, Long apiKeyId) {
        Card card = resolveCardForPublicMachineOps(rawInput);
        if (card == null) {
            throw new RuntimeException("未找到该卡密");
        }
        if (card.getApiKeyId() != null) {
            if (apiKeyId == null || !card.getApiKeyId().equals(apiKeyId)) {
                throw new RuntimeException("该卡密为专属卡密，当前API密钥无法操作");
            }
        }
        if (Integer.valueOf(4).equals(card.getStatus())) {
            throw new RuntimeException("该卡密已用于续期合并，无法解绑");
        }
        String mc = card.getMachineCode();
        if (mc == null || mc.isBlank()) {
            throw new RuntimeException("该卡密未绑定设备，无法解绑");
        }
        validatePublicUnbindLimits(card, true);
        if (Boolean.TRUE.equals(card.getRequireDeviceUnbind())) {
            String incoming = normalizeMachineCode(machineCodeInput);
            if (incoming == null) {
                throw new RuntimeException("该卡密已开启原设备解绑，请提供原设备码 machine_code");
            }
            String bound = normalizeMachineCode(mc);
            if (bound == null || !bound.equals(incoming)) {
                throw new RuntimeException("原设备码不匹配，无法解绑");
            }
        }
        clearCardMachineBinding(card);
        int used = card.getUnbindCount() != null ? card.getUnbindCount() : 0;
        card.setUnbindCount(used + 1);
        card.setLastUnbindTime(LocalDateTime.now());
        persistCard(card);
    }

    /**
     * 开放平台：开通授权/核销成功后返回给客户端的卡密状态摘要
     */
    public Map<String, Object> buildOpenApiActivationData(Card card) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (card == null) {
            return data;
        }
        enrichAdvancedTimeCardExpireFromStatus(Collections.singletonList(card));
        data.put("card_type", card.getCardType());
        data.put("status", card.getStatus());
        if (card.getMachineCode() != null && !card.getMachineCode().isBlank()) {
            data.put("machine_code", card.getMachineCode());
        }
        if ("time".equals(card.getCardType())) {
            if (isPermanentUnit(durationUnitOf(card))) {
                data.put("remaining_time", "永久");
            } else if (card.getExpireTime() != null) {
                data.put("expire_time", card.getExpireTime());
                long seconds = Duration.between(LocalDateTime.now(), card.getExpireTime()).getSeconds();
                if (seconds <= 0) {
                    data.put("remaining_time", "0秒");
                } else {
                    long days = seconds / (24 * 3600);
                    long hours = (seconds % (24 * 3600)) / 3600;
                    long minutes = (seconds % 3600) / 60;
                    StringBuilder sb = new StringBuilder();
                    if (days > 0) sb.append(days).append("天");
                    if (hours > 0) sb.append(hours).append("小时");
                    if (minutes > 0) sb.append(minutes).append("分钟");
                    if (sb.length() == 0) sb.append("少于1分钟");
                    data.put("remaining_time", sb.toString());
                }
            } else if (card.getDuration() != null && card.getDuration() > 0) {
                String unitLabel = "hours".equals(durationUnitOf(card)) ? "小时" : "天";
                data.put("remaining_time", card.getDuration() + unitLabel + "（未激活）");
            }
        } else if ("count".equals(card.getCardType())) {
            data.put("remaining_count", card.getRemainingCount() != null ? card.getRemainingCount() : 0);
            data.put("total_count", card.getTotalCount() != null ? card.getTotalCount() : 0);
        }
        return data;
    }

    private void populateSelfUnbindSettings(Card card, boolean allowSelfUnbind, Boolean requireDeviceUnbind,
                                            Integer unbindCooldownHours, Integer unbindMaxCount) {
        card.setAllowSelfUnbind(allowSelfUnbind);
        card.setRequireDeviceUnbind(Boolean.TRUE.equals(requireDeviceUnbind));
        card.setUnbindCooldownHours(unbindCooldownHours != null ? Math.max(0, unbindCooldownHours) : 0);
        card.setUnbindMaxCount(unbindMaxCount != null ? Math.max(0, unbindMaxCount) : 0);
        card.setUnbindCount(0);
    }

    private void appendPublicUnbindAvailability(Map<String, Object> data, Card card) {
        String limitReason = null;
        long cooldownSeconds = 0;
        int maxCount = card.getUnbindMaxCount() != null ? card.getUnbindMaxCount() : 0;
        int usedCount = card.getUnbindCount() != null ? card.getUnbindCount() : 0;
        if (maxCount > 0 && usedCount >= maxCount) {
            limitReason = "已达到解绑次数上限（" + maxCount + " 次）";
        }
        int cooldownHours = card.getUnbindCooldownHours() != null ? card.getUnbindCooldownHours() : 0;
        if (limitReason == null && cooldownHours > 0 && card.getLastUnbindTime() != null) {
            LocalDateTime nextAllowed = card.getLastUnbindTime().plusHours(cooldownHours);
            LocalDateTime now = LocalDateTime.now();
            if (now.isBefore(nextAllowed)) {
                cooldownSeconds = Duration.between(now, nextAllowed).getSeconds();
                limitReason = "解绑冷却中，请 " + formatCooldownRemaining(cooldownSeconds) + " 后再试";
            }
        }
        data.put("canUnbindNow", limitReason == null);
        data.put("cooldownRemainingSeconds", cooldownSeconds);
        if (limitReason != null) {
            data.put("unbindLimitReason", limitReason);
        }
    }

    private void validatePublicUnbindLimits(Card card, boolean throwOnLimit) {
        int maxCount = card.getUnbindMaxCount() != null ? card.getUnbindMaxCount() : 0;
        int usedCount = card.getUnbindCount() != null ? card.getUnbindCount() : 0;
        if (maxCount > 0 && usedCount >= maxCount) {
            if (throwOnLimit) {
                throw new RuntimeException("已达到解绑次数上限（" + maxCount + " 次）");
            }
            return;
        }
        int cooldownHours = card.getUnbindCooldownHours() != null ? card.getUnbindCooldownHours() : 0;
        if (cooldownHours > 0 && card.getLastUnbindTime() != null) {
            LocalDateTime nextAllowed = card.getLastUnbindTime().plusHours(cooldownHours);
            LocalDateTime now = LocalDateTime.now();
            if (now.isBefore(nextAllowed)) {
                if (throwOnLimit) {
                    long seconds = Duration.between(now, nextAllowed).getSeconds();
                    throw new RuntimeException("解绑冷却中，请 " + formatCooldownRemaining(seconds) + " 后再试");
                }
            }
        }
    }

    private static String formatCooldownRemaining(long totalSeconds) {
        if (totalSeconds <= 0) {
            return "稍后";
        }
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        if (hours > 0 && minutes > 0) {
            return hours + " 小时 " + minutes + " 分钟";
        }
        if (hours > 0) {
            return hours + " 小时";
        }
        if (minutes > 0) {
            return minutes + " 分钟";
        }
        return totalSeconds + " 秒";
    }

    /** 简单卡密随机字符集：大写字母 + 数字，剔除易混淆字符 I/O/0/1 */
    private static final String SIMPLE_KEY_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int SIMPLE_KEY_GROUP_SIZE = 4;

    /**
     * 生成「4-4-4-4」分组式随机简单卡密（大写字母+数字，形如 XXXX-XXXX-XXXX-XXXX）。
     * 若指定前缀，前缀作为独立的首个分组，其余部分按 4 字符分组随机生成；
     * 本批次内不重复，且不与 cards / simple_cards 已有卡密冲突。
     */
    private List<String> generateGroupedRandomSimpleKeys(int count, int keyLength, String keyPrefix) {
        if (count <= 0) {
            return List.of();
        }
        String prefix = keyPrefix == null ? "" : keyPrefix.trim().toUpperCase();
        if (prefix.length() >= keyLength) {
            throw new RuntimeException("前缀长度不能大于等于卡密总长度");
        }
        int randomLen = keyLength - prefix.length();
        int randomGroups = (randomLen + SIMPLE_KEY_GROUP_SIZE - 1) / SIMPLE_KEY_GROUP_SIZE;
        int dashCount = (prefix.isEmpty() ? 0 : 1) + Math.max(randomGroups - 1, 0);
        if (keyLength + dashCount > 128) {
            throw new RuntimeException("卡密长度过长（加上分组符号后将超过 128 字符上限），请减小卡密长度或前缀长度");
        }
        java.security.SecureRandom random = new java.security.SecureRandom();

        List<String> keys = new ArrayList<>(count);
        java.util.Set<String> batch = new java.util.HashSet<>();
        int guard = 0;
        while (keys.size() < count) {
            if (++guard > count * 2000L) {
                throw new RuntimeException("无法生成足够数量的唯一卡密，请更换前缀或稍后重试");
            }
            StringBuilder randomPart = new StringBuilder(randomLen);
            for (int i = 0; i < randomLen; i++) {
                randomPart.append(SIMPLE_KEY_CHARS.charAt(random.nextInt(SIMPLE_KEY_CHARS.length())));
            }
            String key = prefix.isEmpty()
                    ? groupWithDashes(randomPart.toString(), SIMPLE_KEY_GROUP_SIZE)
                    : prefix + "-" + groupWithDashes(randomPart.toString(), SIMPLE_KEY_GROUP_SIZE);
            if (!batch.add(key)) {
                continue;
            }
            if (cardMapper.findByCardKey(key) != null || simpleCardMapper.existsByCardKey(key)) {
                continue;
            }
            keys.add(key);
        }
        return keys;
    }

    private static String groupWithDashes(String raw, int groupSize) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            if (i > 0 && i % groupSize == 0) {
                sb.append('-');
            }
            sb.append(raw.charAt(i));
        }
        return sb.toString();
    }

    private void assertCardKeyGloballyUnique(String key) {
        if (cardMapper.findByCardKey(key) != null || simpleCardMapper.existsByCardKey(key)) {
            throw new RuntimeException("卡密已存在: " + key);
        }
    }

    private boolean isSimpleStorage(Card card) {
        return card != null && "simple".equalsIgnoreCase(card.getStorageType());
    }

    private void persistCard(Card card) {
        if (isSimpleStorage(card)) {
            simpleCardMapper.update(card);
        } else {
            cardMapper.update(card);
        }
    }

    private Card reloadCardById(Long id, boolean simpleStorage) {
        return simpleStorage ? simpleCardMapper.findById(id) : cardMapper.findById(id);
    }

    private void markCardMergedInto(Long consumedId, Long anchorId, LocalDateTime useTime,
                                    String machineCode, String deviceId, String ipAddress, boolean simpleStorage) {
        if (simpleStorage) {
            simpleCardMapper.markCardMergedInto(consumedId, anchorId, useTime, machineCode, deviceId, ipAddress);
        } else {
            cardMapper.markCardMergedInto(consumedId, anchorId, useTime, machineCode, deviceId, ipAddress);
        }
    }
}
