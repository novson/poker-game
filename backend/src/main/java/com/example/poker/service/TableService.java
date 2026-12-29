package com.example.poker.service;

import com.example.poker.domain.ActionType;
import com.example.poker.domain.AiProfile;
import com.example.poker.domain.GamePhase;
import com.example.poker.domain.PlayerState;
import com.example.poker.domain.PlayerStatus;
import com.example.poker.domain.PokerTable;
import com.example.poker.domain.Tournament;
import com.example.poker.domain.TableForm;
import com.example.poker.domain.TableAccessException;
import com.example.poker.dto.TableViews;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;

@Service
public class TableService {
    private static final Logger log = LoggerFactory.getLogger(TableService.class);
    private static final List<String> AI_NAMES = List.of("AI·小河", "AI·阿福", "AI·梅花", "AI·红桃", "AI·黑桃",
            "AI·闪电", "AI·阿岚", "AI·星尘");
    private static final Map<String, String> EMOTES = Map.ofEntries(
            Map.entry("nice-hand", "打得不错"),
            Map.entry("good-luck", "祝你好运"),
            Map.entry("thinking", "让我想想"),
            Map.entry("call-you", "跟你到底"),
            Map.entry("wow", "好牌"),
            Map.entry("cheers", "干得漂亮"),
            Map.entry("steal", "你小子又偷鸡！"),
            Map.entry("doubt", "我不信你有！"),
            Map.entry("dare", "有本事你就跟！"),
            Map.entry("respect", "这把算你狠！"),
            Map.entry("river", "河牌救我！"),
            Map.entry("script", "导演，这剧本不对！"),
            Map.entry("thanks", "感谢老板送的筹码！"),
            Map.entry("hurry", "别想了，赶紧出牌！"),
            Map.entry("watch", "我就看看，不说话。"),
            Map.entry("stay", "今天谁也别想走！"),
            Map.entry("face-laugh", "笑到捶桌"),
            Map.entry("face-cry", "输到流泪"),
            Map.entry("face-cool", "墨镜一戴"),
            Map.entry("face-shock", "震惊"),
            Map.entry("face-angry", "气冒烟"),
            Map.entry("face-cold", "瑟瑟发抖"),
            Map.entry("face-clown", "小丑竟是我"),
            Map.entry("face-pray", "求神牌"),
            Map.entry("face-melon", "吃瓜"),
            Map.entry("face-salute", "甘拜下风"),
            Map.entry("gift-tomato", "番茄"),
            Map.entry("gift-egg", "鸡蛋"),
            Map.entry("gift-slipper", "拖鞋"),
            Map.entry("gift-bomb", "炸弹"),
            Map.entry("gift-rose", "鲜花"),
            Map.entry("gift-beer", "碰杯"),
            Map.entry("gift-coffee", "咖啡"),
            Map.entry("gift-fish", "咸鱼"),
            Map.entry("gift-crown", "皇冠"),
            Map.entry("gift-cash", "撒钞票"),
            Map.entry("gift-freeze", "冰冻"), Map.entry("gift-rod", "钓鱼竿"),
            Map.entry("gift-cloud", "乌云"), Map.entry("gift-fireworks", "烟花"),
            Map.entry("gift-tissue", "纸巾"), Map.entry("gift-lens", "放大镜"),
            Map.entry("gift-shield", "护盾"), Map.entry("gift-mirror", "反弹镜")
    );
    private static final long EMOTE_COOLDOWN_NANOS = 1_200_000_000L;

    private final ConcurrentMap<UUID, PokerTable> tables = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, UUID> accountTables = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, Long> lastEmotes = new ConcurrentHashMap<>();
    private final SimpMessagingTemplate messaging;
    private final PokerSettings settings;
    private final AccountService accounts;
    private final PokerAiStrategy aiStrategy = new PokerAiStrategy(new SecureRandom(), 260);
    private final PokerAdvisor advisor = new PokerAdvisor();

    @Autowired
    public TableService(SimpMessagingTemplate messaging, PokerSettings settings, AccountService accounts) {
        this.messaging = messaging;
        this.settings = settings;
        this.accounts = accounts;
        for (var table : accounts.restoredTables()) {
            table.resumeAfterRestart();
            tables.put(table.id(), table);
            for (var player : table.players()) {
                if (player.accountId() == null) continue;
                if (accountTables.putIfAbsent(player.accountId(), table.id()) != null)
                    throw new IllegalStateException("恢复时发现同一账号占用多个座位");
            }
        }
    }

    TableService(SimpMessagingTemplate messaging) {
        this(messaging, testSettings());
    }

    private TableService(SimpMessagingTemplate messaging, PokerSettings settings) {
        this(messaging, settings, new AccountService(
                new ObjectMapper().findAndRegisterModules(), settings, (java.nio.file.Path) null));
    }

    private static PokerSettings testSettings() {
        return new PokerSettings((java.nio.file.Path) null);
    }

    public List<TableViews.TableSummary> list() {
        return sortedTables().stream().filter(table -> !table.privateTable())
                .map(table -> table.access(() -> TableViews.TableSummary.from(table))).toList();
    }

    public List<TableViews.TableSummary> adminList() {
        return sortedTables().stream().map(table -> table.access(() -> TableViews.TableSummary.from(table))).toList();
    }

    private List<PokerTable> sortedTables() {
        return tables.values().stream().sorted(Comparator.comparing(PokerTable::createdAt).reversed()).toList();
    }

    public TableViews.SessionView create(String tableName, String nickname, Integer maxPlayers,
                                         Boolean privateTable, Integer aiPlayers) {
        return create(tableName, nickname, maxPlayers, privateTable, aiPlayers, null);
    }

    public TableViews.SessionView create(String tableName, String nickname, Integer maxPlayers,
                                         Boolean privateTable, Integer aiPlayers, Integer buyIn) {
        return create(tableName, nickname, null, null, maxPlayers, privateTable, aiPlayers, buyIn);
    }

    public TableViews.SessionView create(String tableName, String nickname, UUID accountId, UUID accountToken,
                                         Integer maxPlayers, Boolean privateTable, Integer aiPlayers, Integer buyIn) {
        return create(tableName, nickname, accountId, accountToken, maxPlayers, privateTable, aiPlayers, buyIn,
                false, null, null);
    }

    public TableViews.SessionView create(String tableName, String nickname, UUID accountId, UUID accountToken,
                                         Integer maxPlayers, Boolean privateTable, Integer aiPlayers, Integer buyIn,
                                         Boolean squidGame, Integer squidMarkerCount, Integer squidPenaltyBigBlinds) {
        return create(tableName, nickname, accountId, accountToken, maxPlayers, privateTable, aiPlayers, buyIn,
                squidGame, squidMarkerCount, squidPenaltyBigBlinds, null);
    }

    public TableViews.SessionView create(String tableName, String nickname, UUID accountId, UUID accountToken,
                                         Integer maxPlayers, Boolean privateTable, Integer aiPlayers, Integer buyIn,
                                         Boolean squidGame, Integer squidMarkerCount, Integer squidPenaltyBigBlinds,
                                         AiProfile profile) {
        return create(tableName, nickname, accountId, accountToken, maxPlayers, privateTable, aiPlayers, buyIn,
                squidGame, squidMarkerCount, squidPenaltyBigBlinds, profile, true);
    }

    public TableViews.SessionView create(String tableName, String nickname, UUID accountId, UUID accountToken,
                                         Integer maxPlayers, Boolean privateTable, Integer aiPlayers, Integer buyIn,
                                         Boolean squidGame, Integer squidMarkerCount, Integer squidPenaltyBigBlinds,
                                         AiProfile profile, boolean enhancedAnimations) {
        return create(tableName, nickname, accountId, accountToken, maxPlayers, privateTable, aiPlayers, buyIn,
                squidGame, squidMarkerCount, squidPenaltyBigBlinds, profile, enhancedAnimations, null);
    }

    public TableViews.SessionView create(String tableName, String nickname, UUID accountId, UUID accountToken,
                                         Integer maxPlayers, Boolean privateTable, Integer aiPlayers, Integer buyIn,
                                         Boolean squidGame, Integer squidMarkerCount, Integer squidPenaltyBigBlinds,
                                         AiProfile profile, boolean enhancedAnimations, Tournament.Format format) {
        return create(tableName, nickname, accountId, accountToken, maxPlayers, privateTable, aiPlayers, buyIn,
                squidGame, squidMarkerCount, squidPenaltyBigBlinds, profile, enhancedAnimations, format, true);
    }

    public TableViews.SessionView create(String tableName, String nickname, UUID accountId, UUID accountToken,
                                         Integer maxPlayers, Boolean privateTable, Integer aiPlayers, Integer buyIn,
                                         Boolean squidGame, Integer squidMarkerCount, Integer squidPenaltyBigBlinds,
                                         AiProfile profile, boolean enhancedAnimations, Tournament.Format format,
                                         boolean autoClose) {
        return create(tableName, nickname, accountId, accountToken, maxPlayers, privateTable, aiPlayers, buyIn,
                squidGame, squidMarkerCount, squidPenaltyBigBlinds, profile, enhancedAnimations, format, autoClose, true);
    }

    public TableViews.SessionView create(String tableName, String nickname, UUID accountId, UUID accountToken,
                                         Integer maxPlayers, Boolean privateTable, Integer aiPlayers, Integer buyIn,
                                         Boolean squidGame, Integer squidMarkerCount, Integer squidPenaltyBigBlinds,
                                         AiProfile profile, boolean enhancedAnimations, Tournament.Format format,
                                         boolean autoClose, boolean runTwice) {
        return create(tableName, nickname, accountId, accountToken, maxPlayers, privateTable, aiPlayers, buyIn,
                squidGame, squidMarkerCount, squidPenaltyBigBlinds, profile, enhancedAnimations, format,
                autoClose, runTwice, null);
    }

    public TableViews.SessionView create(String tableName, String nickname, UUID accountId, UUID accountToken,
                                         Integer maxPlayers, Boolean privateTable, Integer aiPlayers, Integer buyIn,
                                         Boolean squidGame, Integer squidMarkerCount, Integer squidPenaltyBigBlinds,
                                         AiProfile profile, boolean enhancedAnimations, Tournament.Format format,
                                         boolean autoClose, boolean runTwice, Integer expectedEntryFee) {
        return create(tableName, nickname, accountId, accountToken, maxPlayers, privateTable, aiPlayers,
                buyIn, squidGame, squidMarkerCount, squidPenaltyBigBlinds, profile, enhancedAnimations,
                format, autoClose, runTwice, expectedEntryFee, 0, null);
    }

    public TableViews.SessionView create(String tableName, String nickname, UUID accountId, UUID accountToken,
                                         Integer maxPlayers, Boolean privateTable, Integer aiPlayers, Integer buyIn,
                                         Boolean squidGame, Integer squidMarkerCount, Integer squidPenaltyBigBlinds,
                                         AiProfile profile, boolean enhancedAnimations, Tournament.Format format,
                                         boolean autoClose, boolean runTwice, Integer expectedEntryFee, Integer sevenTwoBB,
                                         PokerTable.BombPot bombPot) {
        int seats = maxPlayers == null ? (format == null ? 6 : 9) : maxPlayers;
        if (format == Tournament.Format.MAIN_900 && seats != 9)
            throw new IllegalArgumentException("900 人主赛使用九人桌");
        if (seats < 2 || seats > 9) throw new IllegalArgumentException("支持 2 到 9 人桌");
        if (format != null && (!Boolean.TRUE.equals(privateTable) || Boolean.TRUE.equals(squidGame)))
            throw new IllegalArgumentException("AI 锦标赛仅限私人桌，不支持鱿鱼游戏");
        boolean isPrivate = Boolean.TRUE.equals(privateTable);
        int aiCount = format != null ? seats - 1 : aiPlayers == null ? 0 : aiPlayers;
        if (aiCount < 0) throw new IllegalArgumentException("AI 数量不能为负");
        if (aiCount > 0 && !isPrivate) throw new IllegalArgumentException("AI 选手仅支持私人牌桌");
        if (aiCount >= seats) throw new IllegalArgumentException("至少需要为真人保留一个座位");

        boolean squid = Boolean.TRUE.equals(squidGame);
        int markerCount = squidMarkerCount == null ? 10 : squidMarkerCount;
        int penaltyBlinds = squidPenaltyBigBlinds == null ? 2 : squidPenaltyBigBlinds;
        if (squid) {
            if (markerCount < 2 || markerCount > 60)
                throw new IllegalArgumentException("鱿鱼标记数量必须在 2 到 60 之间");
            if (penaltyBlinds < 1 || penaltyBlinds > 100)
                throw new IllegalArgumentException("鱿鱼罚金必须在 1 到 100 个 BB 之间");
        }

        PokerSettings.Values values = settings.values();
        if (format != null && expectedEntryFee != null && expectedEntryFee != values.defaultBuyIn())
            throw new IllegalArgumentException("锦标赛报名费已变更，请刷新后重新确认");
        PokerTable table = format == null ? new PokerTable(UUID.randomUUID(), tableName.trim(), seats,
                values.totalChips(), values.minBuyIn(), values.defaultBuyIn(), values.maxBuyIn(),
                values.smallBlind(), values.bigBlind(), isPrivate, squid, markerCount, penaltyBlinds)
                : new PokerTable(UUID.randomUUID(), tableName.trim(), seats, format.stack, 1, format.stack,
                        format.stack * (format == Tournament.Format.MAIN_900 ? 900 : seats), format.small(1), format.big(1), true, false, 0, 0);
        if (format != null) table.configureTournament(format);
        table.configureAnimations(enhancedAnimations);
        table.configureAutoClose(autoClose);
        table.configureRunTwice(runTwice);
        table.configureBombPot(bombPot);
        table.configureSevenTwo(sevenTwoBB == null ? 0 : sevenTwoBB);
        if (isPrivate) table.configureAi(profile);
        PlayerState player = seat(table, nickname, accountId, accountToken, format == null ? buyIn : Integer.valueOf(format.stack), values.defaultBuyIn());
        try {
            for (int index = 0; index < aiCount; index++) table.joinAi(AI_NAMES.get(index));
        } catch (RuntimeException error) {
            releaseSeat(table, player);
            throw error;
        }
        return table.access(() -> {
            tables.put(table.id(), table);
            publish(table.id());
            return session(table, player);
        });
    }

    public TableViews.SessionView join(UUID tableId, String nickname) {
        return join(tableId, nickname, null);
    }

    public TableViews.SessionView join(UUID tableId, String nickname, Integer buyIn) {
        return join(tableId, nickname, null, null, buyIn);
    }

    public TableViews.SessionView join(UUID tableId, String nickname, UUID accountId, UUID accountToken,
                                       Integer buyIn) {
        return withTable(tableId, table -> {
            if (table.privateTable()) throw new IllegalArgumentException("私人牌桌不能从大厅加入");
            if (table.autoCloseDue(Instant.now())) throw new IllegalStateException("牌桌已到期，正在等待本手结束");
            PlayerState player = seat(table, nickname, accountId, accountToken, buyIn, 0);
            publish(tableId);
            return session(table, player);
        });
    }

    /** 换座：玩家在牌桌内点击空座位坐到那里（只能两局之间）。 */
    public TableViews.TableView changeSeat(UUID tableId, UUID playerId, UUID reconnectToken, int seat) {
        return withTable(tableId, table -> {
            table.changeSeat(playerId, reconnectToken, seat);
            publish(tableId);
            return tableView(table, playerId);
        });
    }

    public TableViews.SessionView reconnect(UUID tableId, UUID playerId, UUID reconnectToken) {
        return withTable(tableId, table -> {
            return session(table, table.authenticate(playerId, reconnectToken));
        });
    }

    /** 账号当前占用的牌桌（管理员用，不需要 accountToken）。用于删除账号前的安全校验。 */
    public Optional<UUID> accountTableId(UUID accountId) {
        return accountId == null ? Optional.empty() : Optional.ofNullable(accountTables.get(accountId));
    }

    public Optional<TableViews.SessionView> accountSeat(UUID accountId, UUID accountToken) {
        AccountService.StoredIdentity identity = accounts.identity(accountId, accountToken);
        return accountTableId(identity.id()).map(tables::get).flatMap(table -> table.access(() ->
                table.players().stream().filter(player -> tables.get(table.id()) == table)
                        .filter(player -> identity.id().equals(player.accountId()))
                        .map(player -> session(table, player)).findFirst()));
    }

    public TableViews.TableView get(UUID tableId, UUID playerId, UUID reconnectToken) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            return tableView(table, playerId);
        });
    }

    public TableViews.StrategyAdvice advice(UUID tableId, UUID playerId, UUID reconnectToken) {
        return withTable(tableId, table -> {
            PlayerState player = table.authenticate(playerId, reconnectToken);
            if (!table.privateTable()) throw new IllegalArgumentException("策略指引仅支持私人 AI 牌桌");
            if (player.ai()) throw new IllegalArgumentException("AI 玩家不需要策略指引");
            if (table.isTournament()) return unavailableAdvice();
            if (table.phase() == GamePhase.WAITING || table.phase() == GamePhase.SHOWDOWN
                    || player.holeCards().size() != 2) {
                return unavailableAdvice();
            }

            int opponents = (int) table.players().stream()
                    .filter(other -> !other.id().equals(player.id()))
                    .filter(other -> other.status() == PlayerStatus.ACTIVE
                            || other.status() == PlayerStatus.ALL_IN)
                    .count();
            if (opponents == 0) return unavailableAdvice();
            long seed = Objects.hash(table.id(), table.handNumber(), player.holeCards(), table.communityCards(),
                    table.pot(), table.currentBet(), player.streetBet(), opponents);
            int callAmount = Math.min(player.chips(), table.callAmount(player.id()));
            PokerAdvisor.Result result = advisor.advise(new PokerAdvisor.Context(
                    player.holeCards(), table.communityCards(), opponents, table.contestablePot(player.id()), callAmount,
                    table.currentBet(), table.minRaise(), table.bigBlind(), player.chips(),
                    player.streetBet(), table.canRaise(player.id()), seed));
            return new TableViews.StrategyAdvice(true, result.equity(), result.potOdds(), result.edge(),
                    result.action().name(), actionLabel(result.action(), result.raiseTo()), result.raiseTo(),
                    result.foldPercent(), result.checkCallPercent(), result.raisePercent(),
                    callAmount > 0 ? "跟注" : "过牌", result.summary(),
                    "基于随机范围模拟和底池赔率的近似 GTO 参考，不是完整求解器结果。");
        });
    }

    public TableViews.TableView pause(UUID tableId, UUID playerId, UUID token, boolean paused) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, token);
            table.pause(playerId, paused);
            publish(tableId);
            return tableView(table, playerId);
        });
    }

    public TableViews.TableView cancelAutoStart(UUID tableId, UUID playerId, UUID reconnectToken, long handNumber) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            table.cancelAutoStart(playerId, handNumber);
            publish(tableId);
            return tableView(table, playerId);
        });
    }

    public TableViews.TableView start(UUID tableId, UUID playerId, UUID reconnectToken) {
        return start(tableId, playerId, reconnectToken, null, false);
    }

    public TableViews.TableView start(UUID tableId, UUID playerId, UUID reconnectToken,
                                      Long handNumber, boolean manual) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            if (!table.privateTable()) {
                if (!table.isOwner(playerId)) throw new IllegalStateException("只有房主可以开局");
                if (handNumber != null && handNumber != table.handNumber())
                    throw new IllegalStateException("牌局已变化，请刷新后重试");
                // 旧页面和其他设备的倒计时请求均不能覆盖房主已确认的取消。
                if (table.autoStartCancelled() && (!manual || handNumber == null))
                    return tableView(table, playerId);
            }
            table.start(playerId);
            finishUpdate(table);
            return tableView(table, playerId);
        });
    }

    public TableViews.TableView vote(UUID tableId, UUID playerId, UUID token, long hand, boolean agree) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, token);
            if (table.vote(playerId, hand, agree)) finishUpdate(table);
            return tableView(table, playerId);
        });
    }

    /** 本手获胜者主动亮出底牌，亮出后所有人都能看到。 */
    public TableViews.TableView showCards(UUID tableId, UUID playerId, UUID reconnectToken) {
        return withTable(tableId, table -> {
            table.showCards(playerId, reconnectToken);
            publish(tableId);
            return tableView(table, playerId);
        });
    }

    /** 本局试算：创建人开关，打开后牌桌视图里所有人都能看到盈亏与转账方案。 */
    public TableViews.TableView setSettlement(UUID tableId, UUID playerId, UUID reconnectToken, boolean open) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            table.setSettlementOpen(playerId, open);
            publish(tableId);
            return tableView(table, playerId);
        });
    }

    public TableViews.TableView act(UUID tableId, UUID playerId, UUID reconnectToken,
                                    ActionType type, Integer raiseTo) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            table.act(playerId, type, raiseTo);
            finishUpdate(table);
            return tableView(table, playerId);
        });
    }

    public TableViews.AdminSettings settings() {
        return settingsView(settings.values());
    }

    public TableViews.AdminSettings updateSettings(PokerSettings.Values values) {
        return settingsView(settings.update(values));
    }

    /** 追加带入：局间从钱包再拿一笔进比赛筹码，试算基准同步累加。 */
    public TableViews.TableView rebuy(UUID tableId, UUID playerId, UUID reconnectToken, int amount) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            table.rebuy(playerId, amount);
            finishUpdate(table);
            return tableView(table, playerId);
        });
    }

    public TableViews.TableView planChips(UUID tableId, UUID playerId, UUID token, long hand,
                                          PlayerState.PlanAction action, Integer target) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, token);
            table.planChips(playerId, hand, action, target);
            if (table.phase() == GamePhase.SHOWDOWN) finishUpdate(table);
            else publish(tableId);
            return tableView(table, playerId);
        });
    }

    public TableViews.TableView topUp(UUID tableId, UUID playerId, UUID reconnectToken, int amount) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            table.topUp(playerId, amount);
            finishUpdate(table);
            return tableView(table, playerId);
        });
    }

    /** 鱿鱼赔付结算：鱿鱼补码后调用，把欠款付给有标记的玩家。 */
    public TableViews.TableView settleSquidPenalty(UUID tableId, UUID playerId, UUID reconnectToken) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            boolean settled = table.settleSquidPenalty(playerId);
            if (!settled) throw new IllegalStateException("当前没有需要结算的鱿鱼赔付");
            finishUpdate(table);
            return tableView(table, playerId);
        });
    }

    public TableViews.TableView cashOut(UUID tableId, UUID playerId, UUID reconnectToken, int amount) {        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            table.cashOut(playerId, amount);
            finishUpdate(table);
            return tableView(table, playerId);
        });
    }

    public TableViews.TableEvent emote(UUID tableId, UUID playerId, UUID reconnectToken, String emoteId) {
        return emote(tableId, playerId, reconnectToken, emoteId, null);
    }

    public TableViews.TableEvent emote(UUID tableId, UUID playerId, UUID reconnectToken,
                                       String emoteId, UUID targetPlayerId) {
        return withTable(tableId, table -> {
            PlayerState player = table.authenticate(playerId, reconnectToken);
            String text = EMOTES.get(emoteId);
            if (text == null) throw new IllegalArgumentException("不支持的语音表情");

            if (emoteId.startsWith("gift-")) {
                if (targetPlayerId == null || playerId.equals(targetPlayerId)
                        || table.players().stream().noneMatch(p -> p.id().equals(targetPlayerId)))
                    throw new IllegalArgumentException("请选择同桌的其他玩家");
            } else if (targetPlayerId != null) {
                throw new IllegalArgumentException("只有道具可以指定玩家");
            }

            long now = System.nanoTime();
            Long previous = lastEmotes.put(playerId, now);
            if (previous != null && now - previous < EMOTE_COOLDOWN_NANOS) {
                lastEmotes.put(playerId, previous);
                throw new IllegalArgumentException("语音表情发送太快，请稍后再试");
            }

            long version = table.version();
            TableViews.TableEvent event = new TableViews.TableEvent(
                    tableId, version, "EMOTE", player.id(), player.nickname(), emoteId, text, targetPlayerId);
            messaging.convertAndSend("/topic/tables/" + tableId, event);
            return event;
        });
    }

    public void delete(UUID tableId) {
        withTable(tableId, table -> {
            checkpoint(table, seatUpdates(table), true);
            table.players().forEach(player -> releaseSeat(table, player));
            tables.remove(tableId);
            messaging.convertAndSend("/topic/tables/" + tableId, new TableViews.TableEvent(tableId, -1));
            return null;
        });
    }

    public TableViews.LeaveView leave(UUID tableId, UUID playerId, UUID reconnectToken) {
        return withTable(tableId, table -> {
            table.requestLeave(playerId, reconnectToken);
            finishUpdate(table);
            boolean pending = table.players().stream().anyMatch(player -> player.id().equals(playerId));
            return new TableViews.LeaveView(pending, pending ? tableView(table, playerId) : null);
        });
    }

    @Scheduled(fixedDelay = 500)
    public void expireTurns() { expireTurns(Instant.now()); }

    void expireTurns(Instant now) {
        for (PokerTable table : tables.values()) {
            try {
                AiTurn turn = table.access(() -> {
                    if (tables.get(table.id()) != table) return null;
                    if (table.aiReady(now)) return captureAiTurn(table);
                    boolean acted = table.expireTurn(now);
                    if (table.requestAutoClose(now) || acted) finishUpdate(table);
                    return null;
                });
                // Bound bursts so one large hand cannot monopolize the scheduler.
                long deadline = System.nanoTime() + 200_000_000L;
                while (turn != null) {
                    playAiTurn(table, turn);
                    if (System.nanoTime() >= deadline) break;
                    turn = table.access(() -> tables.get(table.id()) == table && table.fastForward()
                            && table.aiReady(Instant.now()) ? captureAiTurn(table) : null);
                }
            } catch (RuntimeException exception) {
                log.error("Failed to advance turn for table {}", table.id(), exception);
            }
        }
    }

    private void finishUpdate(PokerTable table) {
        table.settleDepartingDebts();
        table.settleChipPlans();
        var updates = seatUpdates(table);
        // Legacy JSON has no table checkpoint. Keep the seats intact if writing it fails.
        if (!accounts.durableTables(table)) accounts.saveSeats(updates, table, false);
        var departed = table.removeLeavingPlayers();
        boolean closed = table.players().stream().noneMatch(player -> !player.ai());
        if (!closed) table.advanceVersion();
        if (accounts.durableTables(table)) checkpoint(table, updates, closed);
        departed.forEach(player -> releaseSeat(table, player));
        if (closed) {
            tables.remove(table.id(), table);
            table.players().forEach(player -> lastEmotes.remove(player.id()));
            messaging.convertAndSend("/topic/tables/" + table.id(), new TableViews.TableEvent(table.id(), -1));
        } else if (!table.fastForward() || table.currentPlayer() == null || table.paused()) {
            broadcast(table);
        }
    }

    private <T> T withTable(UUID tableId, Function<PokerTable, T> operation) {
        PokerTable table = requireTable(tableId);
        return table.access(() -> {
            if (tables.get(tableId) != table)
                throw new TableAccessException("TABLE_CLOSED", "牌桌已关闭，请选择其他牌桌");
            // 在两次调度之间也不能抢先开始下一手。
            if (table.requestAutoClose(Instant.now())) {
                finishUpdate(table);
                throw new TableAccessException("TABLE_CLOSED", "牌桌已满 12 小时，已自动结算并关闭");
            }
            return operation.apply(table);
        });
    }

    private record AiTurn(long version, UUID playerId, AiProfile profile, PokerAiStrategy.Context context,
                          TableForm.Stats memory, boolean tournament) {}

    private AiTurn captureAiTurn(PokerTable table) {
        PlayerState ai = table.currentPlayer();
        int opponents = (int) table.players().stream()
                .filter(player -> !player.id().equals(ai.id()))
                .filter(player -> player.status() == PlayerStatus.ACTIVE
                        || player.status() == PlayerStatus.ALL_IN)
                .count();
        int distanceToDealer = Math.floorMod(table.dealerSeat() - ai.seat(), table.maxPlayers());
        PokerAiStrategy.Context context = new PokerAiStrategy.Context(
                ai.nickname(), ai.holeCards(), table.communityCards(), opponents,
                table.contestablePot(ai.id()), Math.min(ai.chips(), table.callAmount(ai.id())), table.currentBet(), table.minRaise(),
                table.bigBlind(), ai.chips(), ai.streetBet(), table.canRaise(ai.id()),
                distanceToDealer <= 1);
        var memory = table.players().stream().filter(p -> !p.ai() && p.status() == PlayerStatus.ACTIVE)
                .findFirst().map(p -> p.form().stats()).orElse(null);
        return new AiTurn(table.version(), ai.id(), table.aiProfile().forSeat(ai.seat()), context, memory, table.isTournament());
    }

    private void playAiTurn(PokerTable table, AiTurn turn) {
        // Only immutable copies leave the table lock. A concurrent leave or delete invalidates the result.
        var decision = aiStrategy.decide(turn.context(), turn.profile(), turn.memory(), turn.tournament());
        table.access(() -> {
            var actor = table.currentPlayer();
            if (tables.get(table.id()) != table || table.version() != turn.version()
                    || actor == null || !actor.ai() || !actor.id().equals(turn.playerId())) return null;
            table.actAi(actor.id(), decision.action(), decision.raiseTo(), decision.showIfUncalled());
            finishUpdate(table);
            return null;
        });
    }

    private List<AccountService.SeatUpdate> seatUpdates(PokerTable table) {
        if (table.isTournament()) return List.of(); // No simulated chips or results in wallet/history.
        // Mid-hand balances exclude the pot. Only commit completed hands or waiting seats.
        if (table.phase() != GamePhase.SHOWDOWN && table.phase() != GamePhase.WAITING) return List.of();
        var updates = new java.util.ArrayList<AccountService.SeatUpdate>();
        for (PlayerState player : table.players()) {
            if (player.ai() || player.accountId() == null) continue;
            AccountService.HandResult hand = null;
            if (table.phase() == GamePhase.SHOWDOWN && table.participatedInHand(player.id())) {
                hand = new AccountService.HandResult(table.id(), table.name(), table.handNumber(),
                        table.privateTable() ? "AI" : "HUMAN", table.handResult(player.id()),
                        table.handNet(player), player.goldChips());
            }
            updates.add(new AccountService.SeatUpdate(player.accountId(), player.goldChips(), hand, table.privateTable()));
        }
        return updates;
    }

    private void checkpoint(PokerTable table, List<AccountService.SeatUpdate> updates, boolean closed) {
        try {
            accounts.saveSeats(updates, table, closed);
        } catch (RuntimeException failure) {
            if (accounts.durableTables(table)) {
                // Revert the unacknowledged command, including joins and seat reservations.
                var previous = accounts.checkpoint(table.id());
                accountTables.entrySet().removeIf(entry -> entry.getValue().equals(table.id())
                        && (previous == null || previous.players().stream()
                        .noneMatch(p -> entry.getKey().equals(p.accountId()))));
                if (previous == null) tables.remove(table.id(), table);
                else tables.replace(table.id(), table, previous);
            }
            throw failure;
        }
    }

    private PlayerState seat(PokerTable table, String nickname, UUID accountId, UUID token, Integer buyIn, int tournamentFee) {
        if (accountId == null || token == null) return table.join(nickname.trim(), buyIn);
        if (accountTables.putIfAbsent(accountId, table.id()) != null)
            throw new IllegalStateException("账号已有保留座位，请先继续原牌局");
        try {
            // Read the balance after claiming the seat, never reuse a pre-departure balance.
            var identity = accounts.identity(accountId, token);
            if (table.isTournament()) {
                int fee = tournamentFee;
                if (identity.aiChips() < fee) throw new IllegalArgumentException("AI 金币不足，无法支付锦标赛报名费");
                var player = table.join(accountId, identity.nickname(), buyIn, table.totalChips());
                table.configureTournamentWallet(accountId, player.id(), fee);
                return player;
            }
            return table.join(accountId, identity.nickname(), buyIn, table.privateTable() ? identity.aiChips() : identity.chips());
        } catch (RuntimeException error) {
            accountTables.remove(accountId, table.id());
            throw error;
        }
    }

    private void releaseSeat(PokerTable table, PlayerState player) {
        lastEmotes.remove(player.id());
        if (player.accountId() != null) accountTables.remove(player.accountId(), table.id());
    }

    private TableViews.TableView tableView(PokerTable table, UUID viewerId) {
        return TableViews.TableView.from(table, viewerId, accounts::avatarInitial);
    }

    private TableViews.SessionView session(PokerTable table, PlayerState player) {
        return new TableViews.SessionView(player.id(), player.reconnectToken(),
                tableView(table, player.id()));
    }

    private TableViews.AdminSettings settingsView(PokerSettings.Values values) {
        return new TableViews.AdminSettings(values.totalChips(), values.minBuyIn(), values.defaultBuyIn(),
                values.maxBuyIn(), values.smallBlind(), values.bigBlind());
    }

    private TableViews.StrategyAdvice unavailableAdvice() {
        return new TableViews.StrategyAdvice(false, 0, 0, 0,
                null, "等待下一局", null, 0, 0, 0,
                "过牌/跟注", "开局后将根据你的手牌实时计算。",
                "仅私人 AI 牌桌提供策略参考。");
    }

    private String actionLabel(ActionType action, Integer raiseTo) {
        return switch (action) {
            case FOLD -> "弃牌";
            case CHECK -> "过牌";
            case CALL -> "跟注";
            case RAISE -> "加注至 " + raiseTo;
            case ALL_IN -> "全押";
        };
    }

    private PokerTable requireTable(UUID tableId) {
        PokerTable table = tables.get(tableId);
        if (table == null) throw new TableAccessException("TABLE_CLOSED", "牌桌已关闭，请选择其他牌桌");
        return table;
    }

    private void publish(UUID tableId) {
        PokerTable table = tables.get(tableId);
        if (table == null) return;
        table.advanceVersion();
        checkpoint(table, List.of(), false);
        broadcast(table);
    }

    private void broadcast(PokerTable table) {
        messaging.convertAndSend("/topic/tables/" + table.id(),
                new TableViews.TableEvent(table.id(), table.version()));
    }
}
