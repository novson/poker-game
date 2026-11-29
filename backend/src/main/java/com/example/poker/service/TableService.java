package com.example.poker.service;

import com.example.poker.domain.ActionType;
import com.example.poker.domain.GamePhase;
import com.example.poker.domain.PlayerState;
import com.example.poker.domain.PlayerStatus;
import com.example.poker.domain.PokerTable;
import com.example.poker.domain.TableAccessException;
import com.example.poker.dto.AccountViews;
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
    private static final List<String> AI_NAMES = List.of("AI·小河", "AI·阿福", "AI·梅花", "AI·红桃", "AI·黑桃");
    private static final Map<String, String> EMOTES = Map.of(
            "nice-hand", "打得不错",
            "good-luck", "祝你好运",
            "thinking", "让我想想",
            "call-you", "跟你到底",
            "wow", "好牌",
            "cheers", "干得漂亮"
    );
    private static final long EMOTE_COOLDOWN_NANOS = 1_200_000_000L;

    private final ConcurrentMap<UUID, PokerTable> tables = new ConcurrentHashMap<>();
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
        int seats = maxPlayers == null ? 6 : maxPlayers;
        boolean isPrivate = Boolean.TRUE.equals(privateTable);
        int aiCount = aiPlayers == null ? 0 : aiPlayers;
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
        PokerTable table = new PokerTable(UUID.randomUUID(), tableName.trim(), seats,
                values.totalChips(), values.minBuyIn(), values.defaultBuyIn(), values.maxBuyIn(),
                values.smallBlind(), values.bigBlind(), isPrivate, squid, markerCount, penaltyBlinds);
        PlayerState player;
        if (accountId == null || accountToken == null) {
            player = table.join(nickname.trim(), buyIn);
        } else {
            AccountService.StoredIdentity identity = accounts.identity(accountId, accountToken);
            ensureAccountAvailable(identity.id());
            player = table.join(identity.id(), identity.nickname(), buyIn, identity.chips());
        }
        for (int index = 0; index < aiCount; index++) table.joinAi(AI_NAMES.get(index));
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
        AccountService.StoredIdentity identity = accountId == null || accountToken == null
                ? null : accounts.identity(accountId, accountToken);
        if (identity != null) ensureAccountAvailable(identity.id());
        return withTable(tableId, table -> {
            if (table.privateTable()) throw new IllegalArgumentException("私人牌桌不能从大厅加入");
            PlayerState player;
            if (accountId == null || accountToken == null) {
                player = table.join(nickname.trim(), buyIn);
            } else {
                player = table.join(identity.id(), identity.nickname(), buyIn, identity.chips());
            }
            publish(tableId);
            return session(table, player);
        });
    }

    /** 换座：玩家在牌桌内点击空座位坐到那里（只能两局之间）。 */
    public TableViews.TableView changeSeat(UUID tableId, UUID playerId, UUID reconnectToken, int seat) {
        return withTable(tableId, table -> {
            table.changeSeat(playerId, reconnectToken, seat);
            publish(tableId);
            return TableViews.TableView.from(table, playerId);
        });
    }

    public TableViews.SessionView reconnect(UUID tableId, UUID playerId, UUID reconnectToken) {
        return withTable(tableId, table -> {
            return session(table, table.authenticate(playerId, reconnectToken));
        });
    }

    /** 账号当前占用的牌桌（管理员用，不需要 accountToken）。用于删除账号前的安全校验。 */
    public Optional<UUID> accountTableId(UUID accountId) {
        if (accountId == null) return Optional.empty();
        return sortedTables().stream()
                .filter(table -> table.access(() -> table.players().stream()
                        .anyMatch(player -> accountId.equals(player.accountId()))))
                .map(PokerTable::id)
                .findFirst();
    }

    public Optional<TableViews.SessionView> accountSeat(UUID accountId, UUID accountToken) {
        AccountService.StoredIdentity identity = accounts.identity(accountId, accountToken);
        return sortedTables().stream()
                .flatMap(table -> table.access(() -> table.players().stream()
                        .filter(player -> identity.id().equals(player.accountId()))
                        .map(player -> session(table, player)).toList()).stream())
                .findFirst();
    }

    public TableViews.TableView get(UUID tableId, UUID playerId, UUID reconnectToken) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            return TableViews.TableView.from(table, playerId);
        });
    }

    public TableViews.StrategyAdvice advice(UUID tableId, UUID playerId, UUID reconnectToken) {
        return withTable(tableId, table -> {
            PlayerState player = table.authenticate(playerId, reconnectToken);
            if (!table.privateTable()) throw new IllegalArgumentException("策略指引仅支持私人 AI 牌桌");
            if (player.ai()) throw new IllegalArgumentException("AI 玩家不需要策略指引");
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
            int callAmount = table.callAmount(player.id());
            PokerAdvisor.Result result = advisor.advise(new PokerAdvisor.Context(
                    player.holeCards(), table.communityCards(), opponents, table.pot(), callAmount,
                    table.currentBet(), table.minRaise(), table.bigBlind(), player.chips(),
                    player.streetBet(), table.canRaise(player.id()), seed));
            return new TableViews.StrategyAdvice(true, result.equity(), result.potOdds(), result.edge(),
                    result.action().name(), actionLabel(result.action(), result.raiseTo()), result.raiseTo(),
                    result.foldPercent(), result.checkCallPercent(), result.raisePercent(),
                    callAmount > 0 ? "跟注" : "过牌", result.summary(),
                    "基于随机范围模拟和底池赔率的近似 GTO 参考，不是完整求解器结果。");
        });
    }

    public TableViews.TableView start(UUID tableId, UUID playerId, UUID reconnectToken) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            table.start(playerId);
            finishUpdate(table);
            return TableViews.TableView.from(table, playerId);
        });
    }

    /** 本手获胜者主动亮出底牌，亮出后所有人都能看到。 */
    public TableViews.TableView showCards(UUID tableId, UUID playerId, UUID reconnectToken) {
        return withTable(tableId, table -> {
            table.showCards(playerId, reconnectToken);
            publish(tableId);
            return TableViews.TableView.from(table, playerId);
        });
    }

    /** 本局试算：创建人开关，打开后牌桌视图里所有人都能看到盈亏与转账方案。 */
    public TableViews.TableView setSettlement(UUID tableId, UUID playerId, UUID reconnectToken, boolean open) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            table.setSettlementOpen(playerId, open);
            publish(tableId);
            return TableViews.TableView.from(table, playerId);
        });
    }

    public TableViews.TableView act(UUID tableId, UUID playerId, UUID reconnectToken,
                                    ActionType type, Integer raiseTo) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            table.act(playerId, type, raiseTo);
            finishUpdate(table);
            return TableViews.TableView.from(table, playerId);
        });
    }

    public TableViews.AdminSettings settings() {
        return settingsView(settings.values());
    }

    public TableViews.AdminSettings updateSettings(PokerSettings.Values values) {
        return settingsView(settings.update(values));
    }

    /**
     * 把全部账号筹码改成同一个值。已入座的账号先在牌桌锁内改桌上/备用筹码，
     * 否则下一次结算会用旧的座位总额把账号余额写回去。
     */
    public List<AccountViews.AdminAccount> resetAllAccountChips(int chips) {
        if (chips < 0 || chips > 10_000_000)
            throw new IllegalArgumentException("账号筹码必须在 0 到 10,000,000 之间");
        for (PokerTable table : tables.values()) {
            table.access(() -> {
                if (tables.get(table.id()) != table) return null;
                boolean changed = false;
                for (PlayerState player : table.players()) {
                    if (player.ai() || player.accountId() == null) continue;
                    changed |= table.resetAccountBankroll(player.accountId(), chips);
                }
                if (changed) publish(table.id());
                return null;
            });
        }
        accounts.adminSetAllChips(chips);
        return accounts.adminList();
    }

    /** 追加带入：局间从钱包再拿一笔进比赛筹码，试算基准同步累加。 */
    public TableViews.TableView rebuy(UUID tableId, UUID playerId, UUID reconnectToken, int amount) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            table.rebuy(playerId, amount);
            finishUpdate(table);
            return TableViews.TableView.from(table, playerId);
        });
    }

    public TableViews.TableView topUp(UUID tableId, UUID playerId, UUID reconnectToken, int amount) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            table.topUp(playerId, amount);
            finishUpdate(table);
            return TableViews.TableView.from(table, playerId);
        });
    }

    /** 鱿鱼赔付结算：鱿鱼补码后调用，把欠款付给有标记的玩家。 */
    public TableViews.TableView settleSquidPenalty(UUID tableId, UUID playerId, UUID reconnectToken) {
        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            boolean settled = table.settleSquidPenalty(playerId);
            if (!settled) throw new IllegalStateException("当前没有需要结算的鱿鱼赔付");
            finishUpdate(table);
            return TableViews.TableView.from(table, playerId);
        });
    }

    public TableViews.TableView cashOut(UUID tableId, UUID playerId, UUID reconnectToken, int amount) {        return withTable(tableId, table -> {
            table.authenticate(playerId, reconnectToken);
            table.cashOut(playerId, amount);
            finishUpdate(table);
            return TableViews.TableView.from(table, playerId);
        });
    }

    public TableViews.TableEvent emote(UUID tableId, UUID playerId, UUID reconnectToken, String emoteId) {
        return withTable(tableId, table -> {
            PlayerState player = table.authenticate(playerId, reconnectToken);
            String text = EMOTES.get(emoteId);
            if (text == null) throw new IllegalArgumentException("不支持的语音表情");

            long now = System.nanoTime();
            Long previous = lastEmotes.put(playerId, now);
            if (previous != null && now - previous < EMOTE_COOLDOWN_NANOS) {
                lastEmotes.put(playerId, previous);
                throw new IllegalArgumentException("语音表情发送太快，请稍后再试");
            }

            long version = table.version();
            TableViews.TableEvent event = new TableViews.TableEvent(
                    tableId, version, "EMOTE", player.id(), player.nickname(), emoteId, text);
            messaging.convertAndSend("/topic/tables/" + tableId, event);
            return event;
        });
    }

    public void delete(UUID tableId) {
        withTable(tableId, table -> {
            synchronizeAccounts(table);
            table.players().forEach(player -> lastEmotes.remove(player.id()));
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
            return new TableViews.LeaveView(pending, pending ? TableViews.TableView.from(table, playerId) : null);
        });
    }

    @Scheduled(fixedDelay = 500)
    public void expireTurns() { expireTurns(Instant.now()); }

    void expireTurns(Instant now) {
        for (PokerTable table : tables.values()) {
            try {
                table.access(() -> {
                    if (tables.get(table.id()) == table && table.expireTurn(now)) finishUpdate(table);
                    return null;
                });
            } catch (RuntimeException exception) {
                log.error("Failed to expire turn for table {}", table.id(), exception);
            }
        }
    }

    private void finishUpdate(PokerTable table) {
        runAiTurns(table);
        synchronizeAccounts(table);
        table.removeLeavingPlayers().forEach(player -> {
            lastEmotes.remove(player.id());
            // 离桌那一刻可能刚用桌上/备用/钱包筹码结过鱿鱼罚金（removeLeavingPlayers 内），
            // 账号金币要以离桌后的最终值为准补写一次，别停在旧值。
            if (player.accountId() != null) accounts.updateBalance(player.accountId(), player.goldChips());
        });
        if (table.players().stream().noneMatch(player -> !player.ai())) {
            tables.remove(table.id(), table);
            table.players().forEach(player -> lastEmotes.remove(player.id()));
            messaging.convertAndSend("/topic/tables/" + table.id(), new TableViews.TableEvent(table.id(), -1));
        } else {
            publish(table.id());
        }
    }

    private <T> T withTable(UUID tableId, Function<PokerTable, T> operation) {
        PokerTable table = requireTable(tableId);
        return table.access(() -> {
            if (tables.get(tableId) != table)
                throw new TableAccessException("TABLE_CLOSED", "牌桌已关闭，请选择其他牌桌");
            return operation.apply(table);
        });
    }

    private void runAiTurns(PokerTable table) {
        for (int actions = 0; actions < 500; actions++) {
            if (table.phase() == GamePhase.WAITING || table.phase() == GamePhase.SHOWDOWN) return;
            PlayerState ai = table.currentPlayer();
            if (ai == null || !ai.ai()) return;

            int opponents = (int) table.players().stream()
                    .filter(player -> !player.id().equals(ai.id()))
                    .filter(player -> player.status() == PlayerStatus.ACTIVE
                            || player.status() == PlayerStatus.ALL_IN)
                    .count();
            int distanceToDealer = Math.floorMod(table.dealerSeat() - ai.seat(), table.maxPlayers());
            PokerAiStrategy.Context context = new PokerAiStrategy.Context(
                    ai.nickname(), ai.holeCards(), table.communityCards(), opponents,
                    table.pot(), table.callAmount(ai.id()), table.currentBet(), table.minRaise(),
                    table.bigBlind(), ai.chips(), ai.streetBet(), table.canRaise(ai.id()),
                    distanceToDealer <= 1);
            PokerAiStrategy.Decision decision = aiStrategy.decide(context);
            table.act(ai.id(), decision.action(), decision.raiseTo());
        }
        throw new IllegalStateException("AI 行动次数异常，请重新开始牌局");
    }

    private void synchronizeAccounts(PokerTable table) {
        for (PlayerState player : table.players()) {
            if (player.ai() || player.accountId() == null) continue;
            // 手牌进行中 totalChips 不含已投入底池的筹码：此刻把余额落盘，服务一旦重启
            // （牌局在内存里，重启即丢）账号就会停在手牌中途的数值，投进底池的钱既不在
            // 账号也不在牌局，凭空消失。所以只在两局之间同步余额，崩溃时最多回退到
            // 上一手结束时的快照。战绩记录同样只在 SHOWDOWN 时产生。
            if (table.phase() == GamePhase.SHOWDOWN || table.phase() == GamePhase.WAITING) {
                // 账号金币 = 钱包 + 本场比赛筹码（入座期间钱包和比赛筹码是分开记的）
                accounts.updateBalance(player.accountId(), player.goldChips());
            }
            if (table.phase() == GamePhase.SHOWDOWN && table.participatedInHand(player.id())) {
                int netChips = player.totalChips() - table.handStartingTotal(player.id());
                accounts.recordHand(player.accountId(), new AccountService.HandResult(
                        table.id(), table.name(), table.handNumber(),
                        table.privateTable() ? "AI" : "HUMAN", table.handResult(player.id()),
                        netChips, player.goldChips()));
            }
        }
    }

    private void ensureAccountAvailable(UUID accountId) {
        boolean seated = tables.values().stream().flatMap(table -> table.access(table::players).stream())
                .anyMatch(player -> accountId.equals(player.accountId()));
        if (seated) throw new IllegalStateException("账号已有保留座位，请先继续原牌局");
    }

    private TableViews.SessionView session(PokerTable table, PlayerState player) {
        return new TableViews.SessionView(player.id(), player.reconnectToken(),
                TableViews.TableView.from(table, player.id()));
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
        long version = table.advanceVersion();
        messaging.convertAndSend("/topic/tables/" + tableId, new TableViews.TableEvent(tableId, version));
    }
}
