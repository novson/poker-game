package com.example.poker.domain;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

public final class PokerTable {
    private static final int ACTION_TIME_SECONDS = 25;
    /** 每手结束后结果画面保留多久，给玩家留出「亮不亮牌」的时间。 */
    private static final long SHOWDOWN_HOLD_MILLIS = 5_000L;

    private final UUID id;
    private final String name;
    private final int maxPlayers;
    private final boolean privateTable;
    private final int totalChips;
    private final int minBuyIn;
    private final int startingChips;
    private final int maxBuyIn;
    private int smallBlind;
    private int bigBlind;
    private Tournament tournament;
    private int previousBigBlindSeat = -1;
    private int antePot;

    public synchronized void configureTournament(Tournament.Format format) {
        if (!privateTable || squidGame || bombPot != null || !players.isEmpty() || startingChips != format.stack)
            throw new IllegalStateException("锦标赛必须在专用私人桌入座前设置");
        tournament = new Tournament(format);
        if (format == Tournament.Format.MAIN_900) {
            if (maxPlayers != TournamentField.SEATS) throw new IllegalArgumentException("900 人主赛使用九人桌");
            tournament.openField();
        }
    }

    static PokerTable backgroundHand(List<TournamentField.Entry> seats, long hand) {
        var format = Tournament.Format.MAIN_900;
        var table = new PokerTable(UUID.randomUUID(), "外桌", seats.size(), format.stack, 1, format.stack,
                format.stack * TournamentField.ENTRIES, format.small(hand), format.big(hand), true);
        table.tournament = new Tournament(format);
        for (int i = 0; i < seats.size(); i++) table.players.add(seats.get(i).sit(i));
        table.handNumber = hand - 1;
        table.start(seats.get(0).id());
        return table;
    }

    private long pausedTurnMillis;
    private long pausedHoldMillis;
    public boolean paused() { return isTournament() && tournament.paused(); }
    public boolean fastForward() { return isTournament() && tournament.fastForward(); }

    public synchronized void pause(UUID playerId, boolean value) {
        if (!isTournament() || !isOwner(playerId) || tournament.finished() || requirePlayer(playerId).leaving())
            throw new IllegalStateException("仅可暂停或恢复自己尚未结束的 AI 锦标赛");
        if (paused() == value) return;
        Instant now = clock.instant();
        if (value) {
            pausedTurnMillis = turnStartedAt == null ? 0 : Math.max(0, now.toEpochMilli() - turnStartedAt.toEpochMilli());
            pausedHoldMillis = Math.max(0, showdownHoldUntil - now.toEpochMilli());
            turnStartedAt = null;
            showdownHoldUntil = 0;
        } else {
            if (currentPlayer() != null) turnStartedAt = now.minusMillis(pausedTurnMillis);
            if (pausedHoldMillis > 0) showdownHoldUntil = now.toEpochMilli() + pausedHoldMillis;
        }
        tournament.pause(value);
    }

    private void requireRunning() {
        if (paused()) throw new IllegalStateException("请先继续比赛");
    }

    public boolean isTournament() { return tournament != null; }
    public Tournament.View tournamentView() {
        return isTournament() ? tournament.view(handNumber, players, phase != GamePhase.WAITING && phase != GamePhase.SHOWDOWN) : null;
    }

    public synchronized void configureTournamentWallet(UUID account, UUID player, int fee) {
        if (!isTournament() || handNumber != 0 || !java.util.Objects.equals(requirePlayer(player).accountId(), account))
            throw new IllegalStateException("仅可在锦标赛开始前设置报名费");
        tournament.configureWallet(account, player, fee, maxPlayers);
    }

    public UUID tournamentWalletAccount() { return isTournament() ? tournament.walletAccount() : null; }
    public int tournamentEntryFee() { return isTournament() ? tournament.entryFee() : 0; }
    public Integer tournamentReward() { return isTournament() ? tournament.reward() : null; }

    private void requireCashTable() {
        if (isTournament()) throw new IllegalStateException("淘汰赛不允许补码、回收或追加带入");
    }
    private final Instant createdAt = Instant.now();
    // 旧快照没有截止时间，保持原有牌桌不自动关闭。
    private Instant autoCloseAt;

    public synchronized void configureAutoClose(boolean enabled) {
        if (!players.isEmpty()) throw new IllegalStateException("只能在入座前设置自动结算");
        autoCloseAt = enabled && !privateTable ? createdAt.plusSeconds(12 * 3600L) : null;
    }

    public boolean autoCloseDue(Instant now) {
        return autoCloseAt != null && !now.isBefore(autoCloseAt);
    }

    public synchronized boolean requestAutoClose(Instant now) {
        if (!autoCloseDue(now) || (phase != GamePhase.WAITING && phase != GamePhase.SHOWDOWN)) return false;
        players.forEach(PlayerState::requestLeave);
        return true;
    }

    private final List<PlayerState> players = new ArrayList<>();
    private final List<Card> communityCards = new ArrayList<>(5);
    private final transient Supplier<Deck> deckFactory;
    private transient Clock clock = Clock.systemUTC();
    private long version;
    // Existing snapshots without this field retain the classic presentation.
    private boolean enhancedAnimations;

    public boolean enhancedAnimations() { return enhancedAnimations; }

    public synchronized void configureAnimations(boolean enhanced) {
        if (!players.isEmpty()) throw new IllegalStateException("只能在入座前设置牌桌动画");
        enhancedAnimations = enhanced;
    }

    private AiProfile aiProfile = AiProfile.DEFAULT;

    public AiProfile aiProfile() { return aiProfile; }

    public synchronized void configureAi(AiProfile profile) {
        if (!privateTable || !players.isEmpty()) throw new IllegalStateException("只能在私人桌入座前设置 AI");
        aiProfile = profile == null ? AiProfile.DEFAULT : profile;
    }

    public record AiAction(UUID playerId, String label) {}
    private AiAction lastAiAction;
    public AiAction lastAiAction() { return lastAiAction; }

    public boolean aiReady(Instant now) {
        if (!privateTable || turnStartedAt == null) return false;
        var actor = currentPlayer();
        return actor != null && actor.ai() && (fastForward() || !now.isBefore(turnStartedAt.plusMillis(isTournament() ? 300 : 750)));
    }

    // Only public events from the most recently completed hand go to seated participants.
    public record HandEvent(String street, String text, int pot) {}
    // Pool 0 is the main pot. A return of unmatched chips is not a contested win.
    public record PotAward(int pool, UUID playerId, String nickname, int amount, boolean refund, int run) {
        public PotAward(int pool, UUID playerId, String nickname, int amount, boolean refund) {
            this(pool, playerId, nickname, amount, refund, 0);
        }
    }

    public record SevenTwo(UUID winnerId, String nickname, int total,
                           Map<UUID, Integer> payments) {}

    public record HandReview(long handNumber, List<HandEvent> events, int pot, String result,
                             Integer runoutFrom, List<UUID> contenders, List<PotAward> awards,
                             List<List<String>> boards, SevenTwo sevenTwo) {
        public HandReview(long hand, List<HandEvent> events, int pot, String result, Integer from,
                          List<UUID> contenders, List<PotAward> awards) {
            this(hand, events, pot, result, from, contenders, awards, List.of(), null);
        }
        public HandReview {
            boards = boards == null ? List.of() : boards.stream().map(List::copyOf).toList();
            events = List.copyOf(events);
            contenders = contenders == null ? List.of() : List.copyOf(contenders);
            awards = awards == null ? List.of() : List.copyOf(awards);
        }
    }
    private final List<HandEvent> handEvents = new ArrayList<>();
    private final Set<UUID> reviewParticipants = new HashSet<>();
    private HandReview lastHand;

    public HandReview lastHandFor(UUID viewerId) {
        return reviewParticipants.contains(viewerId) ? lastHand : null;
    }

    private void recordEvent(String text) {
        handEvents.add(new HandEvent(phase.label(), text, pot));
    }

    private Deck deck;
    private GamePhase phase = GamePhase.WAITING;
    private int dealerSeat = -1;
    private UUID buttonPlayerId, smallBlindPlayerId, bigBlindPlayerId;

    public boolean isButton(PlayerState player) {
        return buttonPlayerId == null ? player.seat() == dealerSeat : buttonPlayerId.equals(player.id());
    }
    public boolean isSmallBlind(UUID id) { return id.equals(smallBlindPlayerId); }
    public boolean isBigBlind(UUID id) { return id.equals(bigBlindPlayerId); }
    private int currentTurnSeat = -1;
    private int pot;
    private int currentBet;
    private UUID streetAggressor;
    private int minRaise;
    private long handNumber;
    private boolean chipSettlementPending;
    private String message = "等待玩家加入";
    private Instant turnStartedAt;
    private final Set<UUID> showdownWinnerIds = new HashSet<>();
    private final Set<UUID> revealedPlayerIds = new HashSet<>();
    private final Map<UUID, List<Card>> showdownBestCards = new HashMap<>();
    private final Map<UUID, String> handResults = new HashMap<>();
    // 本手是不是「比牌摊牌」：只有比过牌才自动亮牌，无人争抢获胜不该替赢家亮牌
    private boolean comparedShowdown;
    private UUID voluntaryAiReveal;
    private long showdownHoldUntil;
    private final Map<UUID, Integer> handStartingBuyIns = new HashMap<>();
    private final Map<UUID, Integer> handStartingTotals = new HashMap<>();
    private UUID ownerPlayerId;
    private boolean autoStartCancelled;

    public boolean autoStartCancelled() { return autoStartCancelled; }

    public synchronized void cancelAutoStart(UUID playerId, long expectedHand) {
        if (privateTable || !isOwner(playerId)) throw new IllegalStateException("只有朋友局房主可以取消倒计时");
        if (expectedHand != handNumber || (phase != GamePhase.WAITING && phase != GamePhase.SHOWDOWN))
            throw new IllegalStateException("牌局已变化，请刷新后重试");
        autoStartCancelled = true;
    }

    private boolean settlementOpen;

    // A vote freezes the current street. The deck cursor never advances before consent.
    private boolean runTwice;
    private int sevenTwoBB;

    public record BombPot(int interval, int blinds) {}
    private BombPot bombPot;

    public BombPot bombPot() { return bombPot; }

    public boolean isBombHand() {
        return bombPot != null && handNumber > 0 && handNumber % bombPot.interval() == 0;
    }

    public synchronized void configureBombPot(BombPot rule) {
        if (!players.isEmpty()) throw new IllegalStateException("只能在入座前设置炸弹底池");
        if (rule != null) {
            if (isTournament()) throw new IllegalArgumentException("锦标赛不支持炸弹底池");
            if (rule.interval() < 1 || rule.interval() > 100 || rule.blinds() < 1 || rule.blinds() > 10)
                throw new IllegalArgumentException("炸弹底池间隔为 1–100 手，每人投入 1–10 BB");
        }
        bombPot = rule;
    }

    public int sevenTwoBB() { return sevenTwoBB; }

    public void configureSevenTwo(int blinds) {
        if (!players.isEmpty()) throw new IllegalStateException("只能在入座前设置 72 游戏");
        if (blinds < 0 || blinds > 10 || (blinds > 0 && privateTable))
            throw new IllegalArgumentException("72 游戏仅限朋友局，每人支付 1 到 10 BB");
        sevenTwoBB = blinds;
    }

    private long voteUntil;
    private final Set<UUID> votes = new HashSet<>();
    public record VoteView(long deadline, int pot, int agreed, int required, boolean canVote) {}

    public void configureRunTwice(boolean enabled) { runTwice = enabled && !privateTable; }
    public boolean runTwice() { return runTwice; }

    private int matchedPot() {
        var bets = players.stream().map(PlayerState::handBet).sorted(Comparator.reverseOrder()).toList();
        return pot - (bets.get(0) - bets.get(1));
    }

    public VoteView voteView(UUID viewer) {
        if (voteUntil == 0) return null;
        var eligible = contenders();
        if (eligible.stream().noneMatch(p -> p.id().equals(viewer))) return null;
        return new VoteView(voteUntil, matchedPot(), votes.size(), eligible.size(), !votes.contains(viewer));
    }

    public synchronized boolean vote(UUID viewer, long hand, boolean agree) {
        if (handNumber != hand) throw new IllegalStateException("牌局已变化");
        if (voteUntil == 0) return false; // concurrent rejection or retry
        if (!isContender(requirePlayer(viewer))) throw new IllegalStateException("本手没有投票资格");
        if (clock.millis() >= voteUntil) {
            runOutBoard(false);
            return true;
        }
        if (!votes.add(viewer)) return false;
        if (!agree || votes.size() == contenders().size()) runOutBoard(agree);
        return true;
    }

    // ===== 鱿鱼游戏 =====
    /** 是否开启鱿鱼游戏。 */
    private final boolean squidGame;
    /** 一轮里桌上总共发多少个鱿鱼标记。 */
    private final int squidMarkerTotal;
    /** 鱿鱼赔付：每赔付给一个玩家多少个 BB。 */
    private final int squidPenaltyBigBlinds;
    /** 本轮还剩多少个标记没发出去。 */
    private int squidMarkersRemaining;
    /** 当前是第几轮（标记发完一次就 +1）。 */
    private int squidRound = 1;
    /** 本轮被判为鱿鱼、但赔付还没结清的人（玩家 id -> 还欠多少筹码）。 */
    private final Map<UUID, Integer> squidDebt = new HashMap<>();
    /** 本轮收赔付的人（有标记的玩家）。 */
    private final Set<UUID> squidRecipients = new HashSet<>();
    /** 本轮被判为鱿鱼的人。 */
    private final Set<UUID> squidIds = new HashSet<>();
    /** 未结清的赔付义务（鱿鱼 -> 收赔付的人）。 */
    private final List<SquidObligation> squidObligations = new ArrayList<>();
    /**
     * 最近一轮罚金结算时，每个人被扣了多少筹码（玩家 id -> 本轮罚金总额）。
     *
     * 赔付明细 squidObligations 会在下一局开始时清空，但前端还需要判断
     * 「桌上筹码低是因为被罚了」—— 否则玩家刚被罚完、下一局一开又会被弹补码菜单。
     * 所以这里单独留一份快照，跨轮次保留。
     */
    private final Map<UUID, Integer> squidPenaltyPaid = new HashMap<>();
    /** 是否还有未结清的鱿鱼赔付（未结清就不能开下一局）。 */
    private boolean squidPenaltyPending;
    /** 本手攒下来的鱿鱼提示，等结果消息定稿后再拼上去。 */
    private String squidNotice = "";
    /** 本轮鱿鱼判定已经完成（标记发完、赔付已判定），等下一局开始才重置。 */
    private boolean squidRoundResolved;

    // Private constructor for the field-only checkpoint codec.
    private PokerTable() { this(null, null, 2, 100, 1, 2); }

    public PokerTable(UUID id, String name, int maxPlayers, int startingChips, int smallBlind, int bigBlind) {
        this(id, name, maxPlayers, startingChips, 1, startingChips, startingChips,
                smallBlind, bigBlind, false, false, 0, 0, Deck::new);
    }

    public PokerTable(UUID id, String name, int maxPlayers, int startingChips, int smallBlind, int bigBlind,
                      boolean privateTable) {
        this(id, name, maxPlayers, startingChips, 1, startingChips, startingChips,
                smallBlind, bigBlind, privateTable, false, 0, 0, Deck::new);
    }

    /** 带鱿鱼游戏配置的牌桌。squidGame 为 false 时后面三个参数被忽略。 */
    public PokerTable(UUID id, String name, int maxPlayers, int totalChips, int minBuyIn,
                      int defaultBuyIn, int maxBuyIn, int smallBlind, int bigBlind,
                      boolean privateTable, boolean squidGame, int squidMarkerCount,
                      int squidPenaltyBigBlinds) {
        this(id, name, maxPlayers, totalChips, minBuyIn, defaultBuyIn, maxBuyIn,
                smallBlind, bigBlind, privateTable, squidGame, squidMarkerCount,
                squidPenaltyBigBlinds, Deck::new);
    }

    public PokerTable(UUID id, String name, int maxPlayers, int totalChips, int minBuyIn,
                      int defaultBuyIn, int maxBuyIn, int smallBlind, int bigBlind,
                      boolean privateTable) {
        this(id, name, maxPlayers, totalChips, minBuyIn, defaultBuyIn, maxBuyIn,
                smallBlind, bigBlind, privateTable, false, 0, 0, Deck::new);
    }

    PokerTable(UUID id, String name, int maxPlayers, int startingChips, int smallBlind, int bigBlind,
               Supplier<Deck> deckFactory) {
        this(id, name, maxPlayers, startingChips, 1, startingChips, startingChips,
                smallBlind, bigBlind, false, false, 0, 0, deckFactory);
    }

    PokerTable(UUID id, String name, int maxPlayers, int startingChips, int smallBlind, int bigBlind,
               Supplier<Deck> deckFactory, Clock clock) {
        this(id, name, maxPlayers, startingChips, smallBlind, bigBlind, deckFactory);
        this.clock = clock;
    }

    /** 测试用：可注入牌堆和时钟的鱿鱼牌桌。 */
    PokerTable(UUID id, String name, int maxPlayers, int totalChips, int minBuyIn,
               int defaultBuyIn, int maxBuyIn, int smallBlind, int bigBlind,
               boolean squidGame, int squidMarkerCount, int squidPenaltyBigBlinds,
               Supplier<Deck> deckFactory, Clock clock) {
        this(id, name, maxPlayers, totalChips, minBuyIn, defaultBuyIn, maxBuyIn, smallBlind, bigBlind,
                false, squidGame, squidMarkerCount, squidPenaltyBigBlinds, deckFactory);
        this.clock = clock;
    }

    // Keep a command, its AI continuation, account settlement and snapshot in one table transaction.
    // The scheduler uses this same monitor; services and controllers must not introduce another lock.
    public synchronized <T> T access(Supplier<T> operation) { return operation.get(); }

    public long version() { return version; }
    public synchronized long advanceVersion() { return ++version; }

    public synchronized void requestLeave(UUID playerId, UUID reconnectToken) {
        var player = authenticate(playerId, reconnectToken);
        if (paused()) pause(playerId, false);
        player.requestLeave();
    }

    // Resolve transfers while both parties are present, before the account snapshot.
    public synchronized void settleDepartingDebts() {
        if (phase == GamePhase.WAITING || phase == GamePhase.SHOWDOWN)
            players.stream().filter(PlayerState::leaving).forEach(this::settleSquidDebtBeforeLeaving);
    }

    // Called only after the service persists the final balances and hand records.
    public synchronized List<PlayerState> removeLeavingPlayers() {
        if (phase != GamePhase.WAITING && phase != GamePhase.SHOWDOWN) return List.of();
        List<PlayerState> departed = players.stream().filter(PlayerState::leaving).toList();
        if (departed.isEmpty()) return List.of();
        for (PlayerState player : departed) {
            settleSquidDebtBeforeLeaving(player);
            if (player.chips() > 0) player.cashOut(player.chips());
        }
        players.removeAll(departed);
        handOverOwner(departed);
        return departed;
    }

    /**
     * 创建人离桌（主动点离开、被管理员删号等）后，把创建人交给 TA 座位顺时针方向的下一位真人，
     * 没有更靠后的座位就绕回最小座位。AI 不接手（TA 开不了局也发起不了试算）；
     * 桌上只剩 AI 时没有真人可当，创建人清空。
     */
    private void handOverOwner(List<PlayerState> departed) {
        PlayerState previous = departed.stream().filter(player -> player.id().equals(ownerPlayerId))
                .findFirst().orElse(null);
        if (previous == null) return;
        List<PlayerState> humans = players.stream().filter(player -> !player.ai()).toList();
        if (humans.isEmpty()) {
            ownerPlayerId = null;
            return;
        }
        PlayerState successor = humans.stream().filter(player -> player.seat() > previous.seat())
                .findFirst()
                .orElse(humans.stream().min(Comparator.comparingInt(PlayerState::seat)).orElseThrow());
        ownerPlayerId = successor.id();
        message = previous.nickname() + " 离开了牌桌，" + successor.nickname() + " 成为新的牌桌创建人";
    }

    /**
     * 欠着鱿鱼罚金的人要离桌：离桌后没人能再替 TA 补码/结算，挂着欠款只会把牌桌锁死
     * 在「不允许开始下一局」。所以离桌前先把钱包里的金币全部调进比赛备用，再用全部筹码
     * 尽量付清，付不清的免除；收款人也不在桌上时义务直接作废。
     */
    private void settleSquidDebtBeforeLeaving(PlayerState player) {
        if (!squidGame || squidObligations.isEmpty()) return;
        boolean owes = squidObligations.stream()
                .anyMatch(obligation -> obligation.squidId().equals(player.id()) && obligation.amount() > 0);
        if (!owes) return;
        if (player.walletChips() > 0) player.rebuy(player.walletChips());
        for (SquidObligation obligation : squidObligations) {
            if (!obligation.squidId().equals(player.id()) || obligation.amount() <= 0) continue;
            PlayerState recipient = players.stream()
                    .filter(p -> p.id().equals(obligation.recipientId())).findFirst().orElse(null);
            paySquidObligation(obligation, player, recipient, true);
        }
        squidDebt.clear();
        for (SquidObligation obligation : squidObligations) {
            squidDebt.merge(obligation.squidId(), obligation.amount(), Integer::sum);
        }
        squidPenaltyPending = squidDebt.values().stream().anyMatch(amount -> amount > 0);
        if (!squidPenaltyPending) squidRoundResolved = true;
        message = message + "；" + player.nickname() + " 已离桌，未结清的鱿鱼赔付已按可用筹码处理";
    }

    /** Give a reconnecting player at least ten seconds, preserving longer remaining turns. */
    public synchronized void resumeAfterRestart() {
        Instant now = clock.instant();
        if (turnStartedAt != null && actionDeadlineEpochMillis() < now.plusSeconds(10).toEpochMilli())
            turnStartedAt = now.minusSeconds(ACTION_TIME_SECONDS - 10);
    }

    public synchronized boolean expireTurn(Instant now) {
        if (voteUntil != 0 && now.toEpochMilli() >= voteUntil) {
            runOutBoard(false);
            return true;
        }
        PlayerState player = currentPlayer();
        if (player == null || player.ai() || player.status() != PlayerStatus.ACTIVE
                || turnStartedAt == null || now.toEpochMilli() < actionDeadlineEpochMillis()) return false;
        ActionType action = callAmount(player.id()) == 0 ? ActionType.CHECK : ActionType.FOLD;
        act(player.id(), action, null, true);
        player.markTimedOut();
        message = player.nickname() + (action == ActionType.CHECK ? " 超时自动过牌 · " : " 超时自动弃牌 · ") + message;
        return true;
    }

    private PokerTable(UUID id, String name, int maxPlayers, int totalChips, int minBuyIn,
                       int defaultBuyIn, int maxBuyIn, int smallBlind, int bigBlind,
                       boolean privateTable, boolean squidGame, int squidMarkerCount,
                       int squidPenaltyBigBlinds, Supplier<Deck> deckFactory) {
        this.id = id;
        this.name = name;
        this.maxPlayers = maxPlayers;
        this.privateTable = privateTable;
        this.totalChips = totalChips;
        this.minBuyIn = minBuyIn;
        this.startingChips = defaultBuyIn;
        this.maxBuyIn = maxBuyIn;
        this.smallBlind = smallBlind;
        this.bigBlind = bigBlind;
        this.squidGame = squidGame;
        this.squidMarkerTotal = squidGame ? Math.max(1, squidMarkerCount) : 0;
        this.squidPenaltyBigBlinds = squidGame ? Math.max(1, squidPenaltyBigBlinds) : 0;
        this.squidMarkersRemaining = this.squidMarkerTotal;
        this.deckFactory = deckFactory;
    }

    public UUID id() { return id; }
    public String name() { return name; }
    public int maxPlayers() { return maxPlayers; }
    public boolean privateTable() { return privateTable; }
    public int totalChips() { return totalChips; }
    public int minBuyIn() { return minBuyIn; }
    public int startingChips() { return startingChips; }
    public int defaultBuyIn() { return startingChips; }
    public int maxBuyIn() { return maxBuyIn; }
    public int smallBlind() { return smallBlind; }
    public int bigBlind() { return bigBlind; }
    public Instant createdAt() { return createdAt; }
    public List<PlayerState> players() { return List.copyOf(players); }
    public List<Card> communityCards() { return List.copyOf(communityCards); }
    public GamePhase phase() { return phase; }
    public int dealerSeat() { return dealerSeat; }
    public int currentTurnSeat() { return currentTurnSeat; }
    public int pot() { return pot; }
    public int currentBet() { return currentBet; }
    public int minRaise() { return minRaise; }
    public long handNumber() { return handNumber; }
    public String message() { return message; }
    public int actionTimeSeconds() { return ACTION_TIME_SECONDS; }
    public long actionDeadlineEpochMillis() {
        return turnStartedAt == null ? 0 : turnStartedAt.plusSeconds(ACTION_TIME_SECONDS).toEpochMilli();
    }
    public boolean showdownWinner(UUID playerId) { return showdownWinnerIds.contains(playerId); }
    public List<Card> showdownBestCards(UUID playerId) {
        return showdownBestCards.getOrDefault(playerId, List.of());
    }
    /** 玩家主动亮牌后才公开底牌；无人争抢获胜时默认谁都不亮。 */
    public boolean revealed(UUID playerId) { return revealedPlayerIds.contains(playerId); }
    /** 本手是否比过牌：比过牌才会自动亮出还在局里的底牌。 */
    public boolean comparedShowdown() { return comparedShowdown; }

    /** 摊牌后结果画面的保留截止时刻（毫秒）：这之前不显示「开始下一局」，0 表示不保留。 */
    public long showdownHoldUntilEpochMillis() { return showdownHoldUntil; }

    public boolean automaticallyShown(PlayerState player) {
        return phase == GamePhase.SHOWDOWN && comparedShowdown && player.status() != PlayerStatus.FOLDED;
    }

    /** 朋友桌允许弃牌者主动亮牌，私人 AI 桌沿用无人争抢赢家规则。 */
    private boolean eligibleToShow(PlayerState player) {
        return !paused() && phase == GamePhase.SHOWDOWN && player.holeCards().size() == 2
                && !automaticallyShown(player)
                && (!privateTable || (!comparedShowdown && showdownWinnerIds.contains(player.id())));
    }

    public boolean canShowCards(UUID playerId) {
        return !revealedPlayerIds.contains(playerId) && players.stream()
                .anyMatch(player -> player.id().equals(playerId) && eligibleToShow(player));
    }

    public synchronized void showCards(UUID playerId, UUID reconnectToken) {
        requireRunning();
        PlayerState player = authenticate(playerId, reconnectToken);
        if (phase != GamePhase.SHOWDOWN) throw new IllegalStateException("当前没有可以展示的牌局");
        if (automaticallyShown(player)) throw new IllegalStateException("本手已经摊牌比过牌，底牌已经公开");
        if (!eligibleToShow(player)) throw new IllegalStateException("当前没有可展示的底牌");
        if (revealedPlayerIds.add(playerId)) {
            message = player.nickname() + " 亮出了底牌";
        }
    }
    public int handStartingTotal(UUID playerId) {
        PlayerState player = requirePlayer(playerId);
        return handStartingTotals.getOrDefault(playerId, player.totalChips());
    }
    public int handNet(PlayerState player) {
        // A rebuy can fund a late squid payment but is never winnings.
        return player.totalChips() - handStartingTotal(player.id())
                - (player.totalBuyIn() - handStartingBuyIns.get(player.id()));
    }

    public boolean participatedInHand(UUID playerId) { return handStartingTotals.containsKey(playerId); }
    public String handResult(UUID playerId) {
        requirePlayer(playerId);
        return handResults.getOrDefault(playerId, "LOSS");
    }

    public synchronized List<Integer> pots() {
        if (pot == 0) return List.of();
        // Only a capped all-in separates pots. Different blind amounts and pending calls do not.
        List<Integer> caps = players.stream().filter(p -> p.status() == PlayerStatus.ALL_IN)
                .map(PlayerState::handBet).filter(value -> value > 0).distinct().sorted().toList();
        List<Integer> result = new ArrayList<>();
        int allocated = 0;
        for (int cap : caps) {
            if (players.stream().filter(p -> p.handBet() > cap).count() < 2) break;
            int throughCap = antePot + players.stream().mapToInt(p -> Math.min(p.handBet(), cap)).sum();
            result.add(throughCap - allocated);
            allocated = throughCap;
        }
        result.add(pot - allocated);
        return List.copyOf(result);
    }

    public synchronized PlayerState join(String nickname) {
        return join(nickname, null);
    }

    /** 游客入座：没有账号钱包，buyIn 是这场比赛的带入，其余额度留在「虚拟钱包」里可追加。 */
    public synchronized PlayerState join(String nickname, Integer buyIn) {
        int sessionBuyIn = buyIn == null ? totalChips : buyIn;
        PlayerState player = addPlayer(null, nickname, false, sessionBuyIn, totalChips);
        message = joinMessage(nickname);
        return player;
    }

    /**
     * 账号入座：buyIn 是「本场比赛带入」，从账号金币（bankroll）里锁定；没填就取
     * min(默认比赛带入, 账号金币)。剩下的金币留在钱包，只有追加带入时才会再上桌。
     */
    public synchronized PlayerState join(UUID accountId, String nickname, Integer buyIn, int bankroll) {
        int sessionBuyIn = buyIn == null ? Math.min(totalChips, bankroll) : buyIn;
        PlayerState player = addPlayer(accountId, nickname, false, sessionBuyIn, bankroll);
        message = joinMessage(nickname);
        return player;
    }

    /** 牌局进行中入座要说明清楚：本手不参与，下一局才开始。 */
    private String joinMessage(String nickname) {
        if (phase == GamePhase.WAITING || phase == GamePhase.SHOWDOWN) return nickname + " 加入了牌桌";
        return nickname + " 已入座，下一局开始参与";
    }

    /** AI 没有钱包：整份额度都算比赛筹码，这样它每局自动补码的逻辑不用动。 */
    public synchronized PlayerState joinAi(String nickname) {
        if (!privateTable) throw new IllegalStateException("只有私人牌桌可以加入 AI");
        PlayerState player = addPlayer(null, nickname, true, totalChips, totalChips);
        message = nickname + " 已就座";
        return player;
    }

    /**
     * 三层筹码：桌上（minBuyIn–maxBuyIn）⊂ 本场比赛筹码（sessionBuyIn）⊂ 账号金币（bankroll）。
     * 入座时桌上先放默认带入（不超过比赛带入），差额留在比赛备用，再往外的留在钱包。
     */
    private PlayerState addPlayer(UUID accountId, String nickname, boolean ai, int sessionBuyIn, int bankroll) {
        // 牌局进行中也可以入座：新玩家状态是 SITTING，不参与当前这手牌，从下一局开始发牌
        if (players.size() >= maxPlayers) throw new IllegalStateException("牌桌已满");
        if (players.stream().anyMatch(player -> player.nickname().equalsIgnoreCase(nickname)))
            throw new IllegalArgumentException("昵称已被使用");
        if (sessionBuyIn < minBuyIn)
            throw new IllegalArgumentException("比赛带入不能低于最低带入 " + minBuyIn);
        if (bankroll < sessionBuyIn) throw new IllegalArgumentException("账号可用筹码不足");
        int onTable = Math.min(startingChips, sessionBuyIn);
        PlayerState player = new PlayerState(UUID.randomUUID(), UUID.randomUUID(), accountId, nickname,
                firstFreeSeat(), onTable, sessionBuyIn - onTable, bankroll - sessionBuyIn, ai);
        // 第一个坐下的人就是创建人，只有 TA 能发起本局试算
        if (players.isEmpty()) ownerPlayerId = player.id();
        players.add(player);
        players.sort(Comparator.comparingInt(PlayerState::seat));
        return player;
    }

    /**
     * 追加带入：局间从钱包再拿一笔进比赛备用。累计带入同步加上，
     * 所以本局试算的基准不会被「输了再买」洗掉。之后再用补码把它拿到桌上。
     */
    public synchronized void rebuy(UUID playerId, int amount) {
        requireCashTable();
        ensureBetweenHands();
        PlayerState player = requirePlayer(playerId);
        if (amount <= 0) throw new IllegalArgumentException("追加带入金额必须大于 0");
        if (amount > player.walletChips()) throw new IllegalArgumentException("钱包金币不足");
        player.rebuy(amount);
        message = player.nickname() + " 从钱包追加带入 " + amount;
    }

    public synchronized PlayerState currentPlayer() {
        if (currentTurnSeat < 0) return null;
        return players.stream().filter(player -> player.seat() == currentTurnSeat).findFirst().orElse(null);
    }

    public synchronized int callAmount(UUID playerId) {
        PlayerState player = requirePlayer(playerId);
        return Math.max(0, currentBet - player.streetBet());
    }

    /** Current contributions eligible for this player's call, excluding unreachable side pots. */
    public synchronized int contestablePot(UUID playerId) {
        PlayerState player = requirePlayer(playerId);
        int cap = player.handBet() + player.chips();
        return antePot + players.stream().mapToInt(other -> Math.min(cap, other.handBet())).sum();
    }

    public synchronized int minimumRaiseTo() { return currentBet + minRaise; }

    public synchronized boolean canRaise(UUID playerId) {
        PlayerState player = requirePlayer(playerId);
        int payment = minimumRaiseTo() - player.streetBet();
        return player.status() == PlayerStatus.ACTIVE && player.raiseAllowed()
                && payment > 0 && payment < player.chips();
    }

    public synchronized PlayerState authenticate(UUID playerId, UUID reconnectToken) {
        PlayerState player = requirePlayer(playerId);
        if (reconnectToken == null || !player.reconnectToken().equals(reconnectToken))
            throw new TableAccessException("INVALID_SESSION", "重连凭证无效，请重新加入牌桌");
        return player;
    }

    public synchronized void topUp(UUID playerId, int amount) {
        requireCashTable();
        ensureBetweenHands();
        PlayerState player = requirePlayer(playerId);
        int resulting = player.chips() + amount;
        if (resulting > maxBuyIn)
            throw new IllegalArgumentException("补码后牌桌筹码不能超过最高带入 " + maxBuyIn);
        if (resulting < minBuyIn)
            throw new IllegalArgumentException("补码后至少需要达到最低带入 " + minBuyIn);
        player.topUp(amount);
        message = player.nickname() + " 补码 " + amount;
    }

    public UUID ownerPlayerId() { return ownerPlayerId; }
    public boolean settlementOpen() { return settlementOpen; }

    // ===== 鱿鱼游戏：对外状态 =====
    public boolean squidGame() { return squidGame; }
    public int squidMarkerTotal() { return squidMarkerTotal; }
    public int squidMarkersRemaining() { return squidMarkersRemaining; }
    public int squidPenaltyBigBlinds() { return squidPenaltyBigBlinds; }
    /** 一次赔付的金额（筹码）：罚金 BB 数 × 大盲。 */
    public int squidPenaltyAmount() { return squidPenaltyBigBlinds * bigBlind; }
    public int squidRound() { return squidRound; }
    /** 是否还有没结清的鱿鱼赔付（没结清就不能开下一局）。 */
    public boolean squidPenaltyPending() { return squidPenaltyPending; }
    /** 某个玩家当前欠下的赔付总额。 */
    public int squidDebt(UUID playerId) { return squidDebt.getOrDefault(playerId, 0); }
    /** 本轮这个人是不是被判成了鱿鱼。 */
    public boolean squidId(UUID playerId) { return squidIds.contains(playerId); }
    /** 最近一轮这个人被罚了多少罚金（筹码）。跨轮次保留，直到下一轮罚金结算。 */
    public int squidPenaltyPaid(UUID playerId) { return squidPenaltyPaid.getOrDefault(playerId, 0); }
    /** 本轮的赔付明细（含已结清的），用于结果画面的结算框。 */
    public List<SquidObligation> squidObligations() { return List.copyOf(squidObligations); }
    /** 是不是牌桌创建人（第一个入座的人）。公开桌的「开始下一局」只给 TA 显示。 */
    public boolean isOwner(UUID playerId) {
        return ownerPlayerId != null && ownerPlayerId.equals(playerId);
    }

    public boolean canSettle(UUID playerId) {
        return !isTournament() && isOwner(playerId);
    }

    /** 本局试算只有创建人能开关，打开后所有人在牌桌视图里都能看到。 */
    public synchronized void setSettlementOpen(UUID playerId, boolean open) {
        PlayerState player = requirePlayer(playerId);
        if (!canSettle(playerId)) throw new IllegalStateException("只有牌桌创建人可以发起本局试算");
        settlementOpen = open;
        message = open ? player.nickname() + " 发起了本局试算" : player.nickname() + " 收起了本局试算";
    }

    public synchronized SettlementCalculator.Plan settlementPlan() {
        // 盈亏 = 本场比赛筹码 - 累计带入（只看带上桌的，钱包不参与）
        List<SettlementCalculator.Entry> entries = players.stream()
                .map(player -> new SettlementCalculator.Entry(player.id(), player.nickname(), player.ai(),
                        player.totalBuyIn(), player.totalChips()))
                .toList();
        return SettlementCalculator.plan(entries, ownerPlayerId);
    }

    public synchronized void cashOut(UUID playerId, int amount) {
        requireCashTable();
        ensureBetweenHands();
        PlayerState player = requirePlayer(playerId);
        if (player.chips() <= maxBuyIn || amount != player.chips() - maxBuyIn)
            throw new IllegalArgumentException("只能将超过最高带入 " + maxBuyIn + " 的部分一次回收");
        player.cashOut(amount);
        message = player.nickname() + " 回收筹码 " + amount;
    }

    public synchronized void planChips(UUID playerId, long hand, PlayerState.PlanAction action, Integer target) {
        requireCashTable();
        PlayerState p = requirePlayer(playerId);
        if (hand != handNumber || phase == GamePhase.WAITING || p.leaving())
            throw new IllegalStateException("只能预约当前进行中的一手");
        // A preset submitted during the river reveal may arrive just after payout.
        // Apply only this seat's request, never rerun the table settlement.
        if (phase == GamePhase.SHOWDOWN) {
            boolean preset = (action == PlayerState.PlanAction.TOP_UP && Integer.valueOf(minBuyIn).equals(target))
                    || (action == PlayerState.PlanAction.ADJUST && Integer.valueOf(maxBuyIn).equals(target));
            if (privateTable || !preset || clock.millis() >= showdownHoldUntil || !participatedInHand(playerId))
                throw new IllegalStateException("本手已结算，请使用局间筹码管理");
            if (squidDebt(playerId) > 0) throw new IllegalStateException("请先结清鱿鱼罚金");
            applyPlan(p, new PlayerState.ChipPlan(action, target));
            return;
        }
        switch (action) {
            case CANCEL -> p.plan(null);
            case CASH_OUT -> p.plan(new PlayerState.ChipPlan(action, maxBuyIn));
            case TOP_UP, ADJUST -> {
                if (target == null || target < minBuyIn || target > maxBuyIn)
                    throw new IllegalArgumentException("目标筹码应在 " + minBuyIn + "–" + maxBuyIn + " 之间");
                p.plan(new PlayerState.ChipPlan(action, target));
            }
        }
    }

    // 派彩、离桌债务处理后，写入账户和牌桌快照前，仅执行一次。
    public synchronized void settleChipPlans() {
        if (!chipSettlementPending || phase != GamePhase.SHOWDOWN) return;
        chipSettlementPending = false;
        for (PlayerState p : players) {
            var plan = p.chipPlan();
            p.plan(null);
            if (p.ai() || p.leaving()) continue;
            if (squidDebt(p.id()) > 0) {
                p.reportChips("鱿鱼罚金还欠 " + squidDebt(p.id()) + "，暂停补码");
                continue;
            }
            if (plan != null) applyPlan(p, plan);
            if (!privateTable && p.chips() == 0 && p.holeCards().size() == 2) {
                if (p.goldChips() < minBuyIn) {
                    p.reportChips("剩余 " + p.goldChips() + "，不足最低带入 " + minBuyIn);
                } else {
                    fundStack(p, minBuyIn);
                }
            }
        }
    }

    private void applyPlan(PlayerState p, PlayerState.ChipPlan plan) {
        int target = plan.target();
        if (p.chips() > target && plan.action() != PlayerState.PlanAction.TOP_UP) {
            int excess = p.chips() - target;
            p.cashOut(excess);
            p.reportChips("已回收 " + excess + " 至备用");
        } else if (p.chips() < target && plan.action() != PlayerState.PlanAction.CASH_OUT) {
            if (!fundStack(p, target)) p.reportChips("余额不足，未补到 " + target);
        } else {
            p.reportChips("无需调整，桌上 " + p.chips());
        }
    }

    private boolean fundStack(PlayerState p, int target) {
        int amount = target - p.chips();
        int extra = Math.max(0, amount - p.reserveChips());
        if (extra > p.walletChips()) return false;
        if (extra > 0) p.rebuy(extra);
        p.drawFromReserve(amount);
        p.reportChips("已补到 " + target + (extra > 0 ? "，钱包追加 " + extra : ""));
        return true;
    }

    public synchronized void start(UUID playerId) {
        requireRunning();
        requirePlayer(playerId);
        if (phase != GamePhase.WAITING && phase != GamePhase.SHOWDOWN)
            throw new IllegalStateException("牌局已经开始");
        // 鱿鱼赔付没结清就不允许开下一局，必须先让鱿鱼补码并赔付
        ensureNoPendingSquidPenalty();
        if (!privateTable && players.stream().anyMatch(p -> !p.leaving() && !p.ai() && p.chips() <= 0))
            throw new IllegalStateException("有玩家桌上筹码为零，请先补码或离桌");
        // 上一轮鱿鱼游戏已经判定完 → 开新一轮：清空标记、恢复标记池、轮次 +1
        if (squidGame && squidRoundResolved) resetSquidRound();
        // 新一局开始：上一轮的鱿鱼名单作废（新一轮重新发标记）
        if (squidGame) squidIds.clear();
        if (isTournament()) {
            if (tournament.finished()) throw new IllegalStateException("锦标赛已经结束");
            tournament.prepare(players);
            smallBlind = tournament.format().small(handNumber + 1);
            bigBlind = tournament.format().big(handNumber + 1);
        } else autoTopUpAi();
        long eligible = players.stream().filter(player -> player.chips() > 0).count();
        if (eligible < 2) throw new IllegalStateException("至少需要两名还有筹码的玩家");

        handNumber++;
        autoStartCancelled = false;
        handEvents.clear();
        lastAiAction = null;
        phase = GamePhase.PRE_FLOP;
        deck = deckFactory.get();
        communityCards.clear();
        pot = 0;
        antePot = 0;
        currentBet = 0;
        streetAggressor = null;
        minRaise = bigBlind;
        showdownWinnerIds.clear();
        revealedPlayerIds.clear();
        voluntaryAiReveal = null;
        showdownBestCards.clear();
        handResults.clear();
        comparedShowdown = false;
        showdownHoldUntil = 0;
        handStartingBuyIns.clear();
        players.forEach(player -> handStartingBuyIns.put(player.id(), player.totalBuyIn()));
        handStartingTotals.clear();
        players.forEach(player -> handStartingTotals.put(player.id(), player.totalChips()));
        players.forEach(PlayerState::startHand);
        // On transition to heads-up, avoid giving the same survivor two big blinds.
        dealerSeat = isTournament() && eligible == 2 && previousBigBlindSeat >= 0
                ? nextActiveSeat(nextActiveSeat(previousBigBlindSeat)) : nextActiveSeat(dealerSeat);
        buttonPlayerId = playerAt(dealerSeat).id();
        smallBlindPlayerId = bigBlindPlayerId = null;

        List<PlayerState> active = activePlayers();
        for (int round = 0; round < 2; round++) {
            for (PlayerState player : active) player.addCard(deck.deal());
        }

        if (isBombHand()) {
            // Use individual hand bets so a short stack cannot win the entire pot.
            int stake = bombPot.blinds() * bigBlind;
            recordEvent("炸弹底池 · 每人 " + bombPot.blinds() + " BB");
            for (var player : active) postForcedBet(player, stake, "炸弹前注");
            players.forEach(PlayerState::resetStreet);
            dealNextStreet();
            message = "炸弹底池 · 每人 " + bombPot.blinds() + " BB · 翻牌";
            // Even when everyone is all-in, a second run shares this flop.
            if (activePlayers().size() < 2) advanceStreet();
            else setCurrentTurnSeat(nextActionSeat(dealerSeat));
            return;
        }

        int smallBlindSeat = active.size() == 2 ? dealerSeat : nextActiveSeat(dealerSeat);
        int bigBlindSeat = nextActiveSeat(smallBlindSeat);
        smallBlindPlayerId = playerAt(smallBlindSeat).id();
        bigBlindPlayerId = playerAt(bigBlindSeat).id();
        postForcedBet(playerAt(smallBlindSeat), smallBlind, "小盲");
        postForcedBet(playerAt(bigBlindSeat), bigBlind, "大盲");
        previousBigBlindSeat = bigBlindSeat;
        currentBet = players.stream().mapToInt(PlayerState::streetBet).max().orElse(0);
        if (isTournament()) {
            PlayerState blind = playerAt(bigBlindSeat);
            antePot = blind.postAnte(bigBlind);
            pot += antePot;
            if (antePot > 0) recordEvent(blind.nickname() + " 大盲前注 " + antePot);
            if (activePlayers().size() >= 2) currentBet = bigBlind;
        }
        activePlayers().forEach(player -> {
            player.setActed(false);
            player.setRaiseAllowed(true);
        });
        message = "第 " + handNumber + " 局开始";

        if (bettingRoundComplete()) advanceStreet();
        else setCurrentTurnSeat(nextActionSeat(bigBlindSeat));
    }

    public synchronized void actAi(UUID playerId, ActionType type, Integer raiseTo, boolean showIfUncalled) {
        if (!privateTable || !requirePlayer(playerId).ai()) throw new IllegalArgumentException("需要私人桌 AI 座位");
        act(playerId, type, raiseTo);
        if (showIfUncalled && type == ActionType.RAISE && phase != GamePhase.SHOWDOWN)
            voluntaryAiReveal = playerId;
    }

    public synchronized void act(UUID playerId, ActionType type, Integer raiseTo) {
        act(playerId, type, raiseTo, false);
    }

    private void act(UUID playerId, ActionType type, Integer raiseTo, boolean timedOut) {
        requireRunning();
        if (phase == GamePhase.WAITING || phase == GamePhase.SHOWDOWN)
            throw new IllegalStateException("当前没有进行中的牌局");
        PlayerState player = requirePlayer(playerId);
        if (player.seat() != currentTurnSeat) throw new IllegalStateException("还没轮到你行动");
        if (player.status() != PlayerStatus.ACTIVE) throw new IllegalStateException("当前玩家不能行动");

        int callAmount = Math.max(0, currentBet - player.streetBet());
        int priorBet = currentBet;
        int stackBefore = player.chips();
        switch (type) {
            case FOLD -> {
                player.fold();
                message = player.nickname() + " 弃牌";
            }
            case CHECK -> {
                if (callAmount != 0) throw new IllegalArgumentException("当前不能过牌，需要跟注或弃牌");
                completeAction(player);
                message = player.nickname() + " 过牌";
            }
            case CALL -> handleCall(player, callAmount);
            case RAISE -> handleRaise(player, raiseTo);
            case ALL_IN -> handleAllIn(player);
        }

        if (isTournament() && !player.ai() && !timedOut && type == ActionType.FOLD) tournament.fold();
        if (currentBet > priorBet) {
            player.form().raise();
            if (!privateTable) streetAggressor = player.id();
        }
        if (!privateTable && player.status() == PlayerStatus.ALL_IN) player.form().markAllIn();
        if (type != ActionType.FOLD) voluntaryAiReveal = null;
        recordEvent((timedOut ? "超时自动 · " : "") + message);
        // Keep the action visible even if advancing the street replaces the table message.
        lastAiAction = null;
        if (player.ai()) {
            int paid = stackBefore - player.chips();
            String label = player.status() == PlayerStatus.ALL_IN ? "全押 " + paid : switch (type) {
                case FOLD -> "弃牌";
                case CHECK -> "过牌";
                case CALL -> "跟注 " + paid;
                case RAISE -> "加注至 " + raiseTo;
                case ALL_IN -> "全押 " + paid;
            };
            lastAiAction = new AiAction(player.id(), label);
        }
        if (contenders().size() == 1) {
            awardUncontested(contenders().get(0));
            return;
        }
        if (bettingRoundComplete()) advanceStreet();
        else setCurrentTurnSeat(nextActionSeat(currentTurnSeat));
    }

    private void handleCall(PlayerState player, int callAmount) {
        if (callAmount <= 0) throw new IllegalArgumentException("当前无需跟注，可以过牌");
        int payment = Math.min(callAmount, player.chips());
        pot += player.pay(payment);
        completeAction(player);
        message = player.nickname() + (payment < callAmount ? " 全押跟注 " : " 跟注 ") + payment;
    }

    private void handleRaise(PlayerState player, Integer raiseTo) {
        if (!player.raiseAllowed()) throw new IllegalArgumentException("本轮下注未重新开放，只能跟注或弃牌");
        if (raiseTo == null) throw new IllegalArgumentException("加注需要提供 raiseTo");
        int raiseSize = raiseTo - currentBet;
        int payment = raiseTo - player.streetBet();
        if (payment <= 0) throw new IllegalArgumentException("加注金额无效");
        // 填得比手里的筹码还多：直接拒绝，别悄悄按全押处理。
        if (payment > player.chips())
            throw new IllegalArgumentException("加注金额超过你的筹码，最多加注至 " + (player.streetBet() + player.chips()));
        // 加注到全部筹码 = 全押：玩家在输入框里填满时不该被拒，
        // 否则会出现「提示要花 9、实际只放 9 却还剩 1 枚」的糊涂账。
        // 这里直接转全押语义：扣光筹码、转 ALL_IN、按标准规则决定要不要重开加注权。
        // 幅度不够最小加注也算合法（短全押），跟点「全押」按钮完全一致。
        if (payment == player.chips()) {
            handleAllIn(player);
            return;
        }
        if (raiseSize < minRaise) throw new IllegalArgumentException("最小加注至 " + (currentBet + minRaise));
        pot += player.pay(payment);
        reopenBettingAfterFullRaise(player, raiseTo, raiseSize);
        completeAction(player);
        message = player.nickname() + " 加注至 " + raiseTo;
    }

    private void handleAllIn(PlayerState player) {
        int target = player.streetBet() + player.chips();
        if (target > currentBet && !player.raiseAllowed())
            throw new IllegalArgumentException("本轮下注未重新开放，只能全押跟注或弃牌");
        int previousBet = currentBet;
        int raiseSize = target - previousBet;
        int payment = player.chips();
        pot += player.pay(payment);

        if (target > previousBet) {
            currentBet = target;
            if (raiseSize >= minRaise) reopenBettingAfterFullRaise(player, target, raiseSize);
        }
        completeAction(player);
        message = player.nickname() + " 全押 " + payment;
    }

    private void reopenBettingAfterFullRaise(PlayerState raiser, int raiseTo, int raiseSize) {
        currentBet = raiseTo;
        minRaise = raiseSize;
        activePlayers().stream().filter(player -> !player.id().equals(raiser.id())).forEach(player -> {
            player.setActed(false);
            player.setRaiseAllowed(true);
        });
    }

    private void completeAction(PlayerState player) {
        player.setActed(true);
        player.setRaiseAllowed(false);
    }

    private boolean bettingRoundComplete() {
        var active = activePlayers();
        if (isTournament() && active.size() == 1) {
            var only = active.get(0);
            int maxOther = contenders().stream().filter(p -> p != only).mapToInt(PlayerState::streetBet).max().orElse(0);
            currentBet = maxOther;
            only.setRaiseAllowed(false);
            return only.streetBet() >= maxOther;
        }
        return active.stream().allMatch(player -> player.acted() && player.streetBet() == currentBet);
    }

    private void advanceStreet() {
        players.forEach(PlayerState::resetStreet);
        currentBet = 0;
        streetAggressor = null;
        minRaise = bigBlind;
        if (phase == GamePhase.RIVER) {
            showdown(null);
            return;
        }
        if (activePlayers().size() < 2) {
            if (runTwice && contenders().size() >= 2 && matchedPot() > 60L * bigBlind) {
                setCurrentTurnSeat(-1);
                voteUntil = clock.millis() + 5_000;
                message = "等待未弃牌玩家决定是否跑两次";
            } else runOutBoard(false);
            return;
        }
        dealNextStreet();
        setCurrentTurnSeat(nextActionSeat(dealerSeat));
    }

    private void dealNextStreet() {
        switch (phase) {
            case PRE_FLOP -> {
                deck.deal();
                communityCards.add(deck.deal());
                communityCards.add(deck.deal());
                communityCards.add(deck.deal());
                phase = GamePhase.FLOP;
                message = "翻牌";
            }
            case FLOP -> {
                deck.deal();
                communityCards.add(deck.deal());
                phase = GamePhase.TURN;
                message = "转牌";
            }
            case TURN -> {
                deck.deal();
                communityCards.add(deck.deal());
                phase = GamePhase.RIVER;
                message = "河牌";
            }
            default -> throw new IllegalStateException("无效牌局阶段");
        }
        recordEvent(String.join(" ", communityCards.stream().map(Card::toString).toList()));
    }

    private void runOutBoard(boolean twice) {
        voteUntil = 0;
        votes.clear();
        int from = communityCards.size();
        GamePhase start = phase;
        if (twice) recordEvent("全员同意跑两次 · 第一次");
        while (phase != GamePhase.RIVER) dealNextStreet();
        if (!twice) {
            showdown(from);
            return;
        }
        var first = List.copyOf(communityCards);
        communityCards.subList(from, 5).clear();
        phase = start;
        recordEvent("第二次");
        while (phase != GamePhase.RIVER) dealNextStreet();
        var second = List.copyOf(communityCards);
        communityCards.clear();
        communityCards.addAll(first);
        showdown(from, List.of(first, second));
    }

    private void showdown(Integer runoutFrom) {
        showdown(runoutFrom, List.of(communityCards));
    }

    private void showdown(Integer runoutFrom, List<List<Card>> boards) {
        comparedShowdown = true;
        var contenders = contenders();
        boolean twice = boards.size() == 2;
        var scores = boards.stream().map(board -> {
            Map<PlayerState, HandValue> values = new HashMap<>();
            for (var player : contenders) {
                var cards = new ArrayList<>(board);
                cards.addAll(player.holeCards());
                values.put(player, HandEvaluator.bestOf(cards));
            }
            return values;
        }).toList();

        // Folded bets contribute to the pool but cannot create extra splits of the same pool.
        List<Integer> levels = players.stream().filter(p -> !twice || isContender(p))
                .map(PlayerState::handBet).filter(value -> value > 0).distinct().sorted().toList();
        List<String> results = new ArrayList<>();
        List<PotAward> awards = new ArrayList<>();
        Map<PlayerState, Integer> mainShares = new HashMap<>();
        int previous = 0;
        int potIndex = 0;
        for (int level : levels) {
            int floor = previous;
            int amount = players.stream().mapToInt(p -> Math.max(0, Math.min(level, p.handBet()) - floor)).sum()
                    + (floor == 0 ? antePot : 0);
            var contributors = players.stream().filter(p -> p.handBet() >= level).toList();
            var eligible = contributors.stream().filter(this::isContender).toList();
            previous = level;
            if (eligible.isEmpty() || (!twice && contributors.size() == 1)) {
                for (var player : contributors) {
                    int refund = level - floor;
                    player.win(refund);
                    awards.add(new PotAward(potIndex, player.id(), player.nickname(), refund, true));
                    if (!isTournament() && !eligible.isEmpty())
                        results.add(player.nickname() + " 退回未跟注筹码（边池 " + potIndex + " " + refund + "）");
                }
                continue;
            }
            if (twice && level == levels.get(levels.size() - 1)) {
                int refund = pot - matchedPot();
                if (refund > 0) {
                    var player = contributors.get(0);
                    player.win(refund);
                    awards.add(new PotAward(potIndex, player.id(), player.nickname(), refund, true));
                    amount -= refund;
                }
            }
            if (amount == 0) continue;
            String label = potIndex == 0 ? "主池" : "边池 " + potIndex;
            for (int i = 0; i < boards.size(); i++) {
                var values = scores.get(i);
                HandValue best = eligible.stream().map(values::get).max(HandValue::compareTo).orElseThrow();
                var winners = eligible.stream().filter(p -> values.get(p).compareTo(best) == 0).toList();
                int paid = twice ? amount / 2 + (i == 0 ? amount % 2 : 0) : amount;
                if (paid == 0) continue;
                int run = twice ? i + 1 : 0;
                awardPot(winners, paid, potIndex, run, awards);
                for (var player : winners) {
                    // LCM(1..9) makes every tie exact, independent of odd-chip assignment.
                    if (potIndex == 0) mainShares.merge(player, 2520 / winners.size(), Integer::sum);
                    showdownWinnerIds.add(player.id());
                    if (!twice) showdownBestCards.computeIfAbsent(player.id(), ignored -> bestFive(player));
                    if (!twice) handResults.merge(player.id(), winners.size() == 1 ? "WIN" : "TIE",
                            (a,b) -> "WIN".equals(a) || "WIN".equals(b) ? "WIN" : "TIE");
                }
                String names = String.join("、", winners.stream().map(PlayerState::nickname).toList());
                results.add((twice ? "第" + run + "次 " : "") + names + " 以" + best.category().label() + "赢得" + label + " " + paid);
            }
            potIndex++;
        }
        // A split hand is one account result. Compare before squid penalties and rebuys.
        if (twice) {
            for (var player : contenders) {
                int net = handNet(player);
                handResults.put(player.id(), net > 0 ? "WIN" : net == 0 ? "TIE" : "LOSS");
            }
        }
        int max = mainShares.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        var leaders = contenders.stream().filter(p -> mainShares.getOrDefault(p, 0) == max).toList();
        PlayerState mainWinner = leaders.size() == 1 ? leaders.get(0) : null;
        message = String.join("；", results);
        finishHand(runoutFrom, contenders.stream().map(PlayerState::id).toList(), awards,
                twice ? boards.stream().map(b -> b.stream().map(Card::toString).toList()).toList() : List.of(), mainWinner);
    }

    private List<Card> bestFive(PlayerState player) {
        var cards = new ArrayList<>(communityCards);
        cards.addAll(player.holeCards());
        return HandEvaluator.bestFive(cards);
    }

    private void awardPot(List<PlayerState> winners, int amount, int pool, int run, List<PotAward> awards) {
        List<PlayerState> ordered = winners.stream().sorted(Comparator.comparingInt(player ->
                Math.floorMod(player.seat() - dealerSeat - 1, maxPlayers))).toList();
        int share = amount / ordered.size();
        int remainder = amount % ordered.size();
        for (int index = 0; index < ordered.size(); index++) {
            PlayerState recipient = ordered.get(index);
            int paid = share + (index < remainder ? 1 : 0);
            recipient.win(paid);
            awards.add(new PotAward(pool, recipient.id(), recipient.nickname(), paid, false, run));
        }
    }

    private void awardUncontested(PlayerState winner) {
        winner.win(pot);
        showdownWinnerIds.add(winner.id());
        handResults.put(winner.id(), "WIN");
        // 别人都弃了就替赢家亮牌是不礼貌的：只记获胜，除 72 互付外由赢家决定要不要亮
        comparedShowdown = false;
        int refund = 0;
        if (isTournament()) {
            int matched = players.stream().filter(p -> p != winner).mapToInt(PlayerState::handBet).max().orElse(0);
            refund = Math.max(0, winner.handBet() - matched);
        }
        int won = pot - refund;
        message = winner.nickname() + " 赢得 " + won + "（其他玩家弃牌）";
        if (winner.ai() && winner.id().equals(voluntaryAiReveal)) {
            revealedPlayerIds.add(winner.id());
            message += " · 主动亮牌";
        }
        var awards = new ArrayList<PotAward>();
        awards.add(new PotAward(0, winner.id(), winner.nickname(), won, false));
        if (refund > 0) awards.add(new PotAward(1, winner.id(), winner.nickname(), refund, true));
        finishHand(null, List.of(), awards, List.of(), winner);
    }

    // Resolve after squid penalties, before chip reservations. Never create debt or charge a wallet.
    private SevenTwo settleSevenTwo(PlayerState winner) {
        if (sevenTwoBB == 0 || winner == null) return null;
        List<Card> cards = winner.holeCards();
        Card first = cards.get(0), second = cards.get(1);
        if (first.suit() == second.suit() || !((first.rank() == Rank.SEVEN && second.rank() == Rank.TWO)
                || (first.rank() == Rank.TWO && second.rank() == Rank.SEVEN))) return null;

        revealedPlayerIds.add(winner.id());
        Map<UUID, Integer> payments = new HashMap<>();
        int total = 0;
        for (PlayerState payer : players) {
            if (payer == winner || payer.holeCards().size() != 2) continue;
            int amount = (int) Math.min((long) sevenTwoBB * bigBlind, payer.totalChips());
            if (amount > payer.chips()) payer.drawFromReserve(amount - payer.chips());
            payer.transferChips(amount);
            payments.put(payer.id(), amount);
            total += amount;
        }
        winner.win(total);
        message += " · 72 互付 " + winner.nickname() + " +" + total;
        return new SevenTwo(winner.id(), winner.nickname(), total, Map.copyOf(payments));
    }

    private HandValue turnValue(PlayerState player) {
        var cards = new ArrayList<>(communityCards.subList(0, 4));
        cards.addAll(player.holeCards());
        return HandEvaluator.bestOf(cards);
    }

    private void recordFriendWins(PlayerState winner, List<UUID> contenders, boolean singleBoard) {
        if (isBombHand()) winner.form().recordBombWin();
        if (contenders.isEmpty()) {
            // A walk in the big blind is not a steal. Never inspect hidden cards.
            if (winner.id().equals(streetAggressor)) winner.form().recordSteal();
        } else if (singleBoard) {
            HandValue turn = turnValue(winner);
            if (players.stream().anyMatch(p -> p != winner && contenders.contains(p.id())
                    && turnValue(p).compareTo(turn) > 0)) winner.form().recordRiverWin();
        }
    }

    private void finishHand(Integer runoutFrom, List<UUID> contenders, List<PotAward> awards,
                            List<List<String>> boards, PlayerState mainWinner) {
        if (!privateTable) {
            // Capture poker winnings before squid payments, 72 transfers and chip plans.
            for (var p : players) {
                if (p.holeCards().size() == 2) p.form().finishFriendHand(handNet(p));
            }
            if (mainWinner != null) recordFriendWins(mainWinner, contenders, boards.isEmpty());
        }
        if (mainWinner != null) grantSquidMarker(mainWinner);
        SevenTwo sevenTwo = settleSevenTwo(mainWinner);
        if (sevenTwo != null) mainWinner.form().recordSevenTwo();
        reviewParticipants.clear();
        // Eliminated tournament spectators still get the public action log.
        players.stream().filter(player -> player.holeCards().size() == 2 || (isTournament() && !player.ai()))
                .forEach(player -> reviewParticipants.add(player.id()));
        // The final pot and tournament highlights exclude uncalled chips. Awards still reconcile every chip.
        int contested = isTournament() || !boards.isEmpty() ? pot - awards.stream().filter(PotAward::refund)
                .mapToInt(PotAward::amount).sum() : pot;
        lastHand = new HandReview(handNumber, handEvents, contested, message, runoutFrom, contenders, awards, boards, sevenTwo);
        for (var p : players) {
            if (p.holeCards().size() != 2) continue;
            int collected = awards.stream().filter(a -> !a.refund() && a.playerId().equals(p.id()))
                    .mapToInt(PotAward::amount).sum();
            if (!boards.isEmpty() && !"WIN".equals(handResults.get(p.id()))) collected = 0;
            p.form().finish(p.status() == PlayerStatus.FOLDED, p.status() == PlayerStatus.ALL_IN,
                    collected, handStartingTotals.get(p.id()), p.chips());
        }
        if (isTournament()) tournament.finish(players, handStartingTotals, lastHand);
        handEvents.clear();
        phase = GamePhase.SHOWDOWN;
        setCurrentTurnSeat(-1);
        currentBet = 0;
        pot = 0;
        // 鱿鱼提示拼到结果消息后面
        flushSquidNotice();
        chipSettlementPending = !isTournament();
        // 两轮动画最长 8 秒，另外留 2 秒看结果。
        showdownHoldUntil = clock.instant().toEpochMilli() + (fastForward() ? 600 : boards.isEmpty() ? SHOWDOWN_HOLD_MILLIS : 10_000);
    }

    // ===== 鱿鱼游戏核心 =====

    /**
     * 唯一赢下主池的玩家拿一个标记。标记可以累计。
     * 标记发完（桌上剩余标记归零）后进入赔付判定。
     */
    private void grantSquidMarker(PlayerState winner) {
        if (!squidGame) return;
        if (squidMarkersRemaining <= 0) return;
        squidMarkersRemaining--;
        winner.addSquidMarker();
        squidRecipients.add(winner.id());
        appendSquidNotice(winner.nickname() + " 获得 1 个鱿鱼标记");
        if (squidMarkersRemaining == 0) resolveSquidRound();
    }

    /** 鱿鱼相关的提示先攒着，等牌局结果消息定稿后再拼上去，避免被覆盖。 */
    private void appendSquidNotice(String notice) {
        squidNotice = squidNotice.isEmpty() ? notice : squidNotice + "；" + notice;
    }

    private void flushSquidNotice() {
        if (squidNotice.isEmpty()) return;
        message = message + "；" + squidNotice;
        squidNotice = "";
    }

    /**
     * 标记发完后：所有没拿到标记的人都是鱿鱼，要给每个有标记的玩家赔 xx BB。
     * 赔付不足时保留未结清义务，并且**不允许开始下一局**，必须先处理赔付。
     */
    private void resolveSquidRound() {
        List<PlayerState> recipients = players.stream()
                .filter(player -> squidRecipients.contains(player.id()))
                .toList();
        List<PlayerState> squids = players.stream()
                .filter(player -> !squidRecipients.contains(player.id()))
                .toList();
        squidIds.clear();
        squidIds.addAll(squids.stream().map(PlayerState::id).toList());
        if (!privateTable) squids.forEach(p -> p.form().recordSquid());
        squidDebt.clear();
        squidObligations.clear();
        // 新一轮赔付判定开始：上一轮的罚金快照作废，
        // 但它要一直留到这一刻为止 —— 下一局里前端还得靠它判断
        // 「筹码低是因为刚被罚」而不是「玩家缺钱」。
        squidPenaltyPaid.clear();

        if (squids.isEmpty() || recipients.isEmpty()) {
            // 没有鱿鱼（或没有人可收赔付）：本轮直接结束，等下一局开始时重置
            squidRoundResolved = true;
            return;
        }

        int penalty = squidPenaltyAmount();
        for (PlayerState squid : squids) {
            // 有多个收款人时一次追加全部缺口，追加带入不计作本手盈利。
            boolean plannedTopUp = squid.chipPlan() != null
                    && (squid.chipPlan().action() == PlayerState.PlanAction.TOP_UP
                        || squid.chipPlan().action() == PlayerState.PlanAction.ADJUST);
            if (!squid.ai() && (!privateTable || plannedTopUp)) {
                long shortage = (long) penalty * recipients.size() - squid.totalChips();
                int extra = (int) Math.min(Math.max(0L, shortage), squid.walletChips());
                if (extra > 0) {
                    squid.rebuy(extra);
                    squid.reportChips("钱包追加 " + extra + " 用于赔付");
                }
            }
            for (PlayerState recipient : recipients) {
                if (squid.id().equals(recipient.id())) continue;
                squidObligations.add(new SquidObligation(squid.id(), recipient.id(), penalty));
            }
        }
        applySquidPayments();
    }

    /**
     * 用桌上的筹码执行赔付：鱿鱼给每个收赔付的玩家转 penalty 筹码。
     * 筹码不够就先转能转的，剩下的记成未结清义务（下一局前必须补齐）。
     */
    private void applySquidPayments() {
        squidDebt.clear();
        int waived = 0;
        for (SquidObligation obligation : squidObligations) {
            if (obligation.amount() <= 0) continue;
            PlayerState squid = players.stream().filter(p -> p.id().equals(obligation.squidId()))
                    .findFirst().orElse(null);
            PlayerState recipient = players.stream().filter(p -> p.id().equals(obligation.recipientId()))
                    .findFirst().orElse(null);
            if (squid == null || recipient == null) {
                obligation.waiveRemaining();
                continue;
            }
            waived += paySquidObligation(obligation, squid, recipient, true);
        }
        if (waived > 0) appendSquidNotice("鱿鱼筹码不足以付清罚金，免除 " + waived + " 筹码");

        for (SquidObligation obligation : squidObligations) {
            squidDebt.merge(obligation.squidId(), obligation.amount(), Integer::sum);
        }
        squidPenaltyPending = squidDebt.values().stream().anyMatch(amount -> amount > 0);
        if (squidPenaltyPending) {
            appendSquidNotice("鱿鱼赔付未结清（" + squidIdNames() + "），必须先补齐才能开始下一局");
        } else {
            // 本轮已判定完，但标记、鱿鱼名单和赔付明细要留到下一局开始才清空，
            // 这样结果画面还能看到「谁拿了几个标记 / 谁被判鱿鱼 / 谁赔了谁多少」。
            squidRoundResolved = true;
            appendSquidNotice("鱿鱼赔付已完成（" + squidIdNames() + "）");
        }
    }

    /**
     * 执行一笔鱿鱼赔付，返回被免除的金额。
     *
     * 朋友局在座者欠款保留到结清或离桌。私人桌沿用耗尽后免除余款的规则。
     * 收款人已离桌时，剩余转账作废。
     */
    private int paySquidObligation(SquidObligation obligation, PlayerState squid,
                                   PlayerState recipient, boolean allowReserve) {
        if (recipient == null) {
            return obligation.waiveRemaining();
        }
        int amount = obligation.amount();
        if (amount <= 0) return 0;
        int payable = Math.min(amount, allowReserve ? squid.totalChips() : squid.chips());
        if (payable > squid.chips()) squid.drawFromReserve(payable - squid.chips());
        if (payable > 0) {
            squid.transferChips(payable);
            recipient.win(payable);
            obligation.settle(payable);
            squidPenaltyPaid.merge(squid.id(), payable, Integer::sum);
        }
        int waived = obligation.amount();
        if (waived > 0 && allowReserve && squid.goldChips() == 0 && (privateTable || squid.leaving())) {
            return obligation.waiveRemaining();
        }
        return 0;
    }

    private String nicknameOf(UUID playerId) {
        return players.stream().filter(player -> player.id().equals(playerId))
                .map(PlayerState::nickname).findFirst().orElse("未知玩家");
    }

    private String squidIdNames() {
        return squidIds.stream().map(this::nicknameOf).reduce((a, b) -> a + "、" + b).orElse("无");
    }

    /**
     * 一轮结束、准备开下一轮时调用：重置玩家标记和桌上标记，轮次 +1。
     * 赔付结清前不会走到这里（没结清就不允许开下一局）。
     * squidIds 会保留到下一局开始，让玩家在本局内仍能看到谁是鱿鱼。
     */
    private void resetSquidRound() {
        players.forEach(PlayerState::resetSquidMarkers);
        squidRecipients.clear();
        squidDebt.clear();
        squidObligations.clear();
        squidPenaltyPending = false;
        squidRoundResolved = false;
        squidMarkersRemaining = squidMarkerTotal;
        squidRound++;
    }

    /**
     * 鱿鱼赔付结算（牌桌上还有未结清义务时由服务层调用）。
     * 玩家补码之后调用一次，把欠款付清。
     */
    public synchronized boolean settleSquidPenalty(UUID playerId) {
        if (!squidGame || squidObligations.isEmpty()) return false;
        PlayerState squid = requirePlayer(playerId);
        boolean touched = false;
        for (SquidObligation obligation : squidObligations) {
            if (!obligation.squidId().equals(squid.id())) continue;
            touched = true;
            PlayerState recipient = players.stream()
                    .filter(p -> p.id().equals(obligation.recipientId())).findFirst().orElse(null);
            paySquidObligation(obligation, squid, recipient, true);
        }
        if (!touched) return false;
        squidDebt.clear();
        for (SquidObligation obligation : squidObligations) {
            squidDebt.merge(obligation.squidId(), obligation.amount(), Integer::sum);
        }
        squidPenaltyPending = squidDebt.values().stream().anyMatch(amount -> amount > 0);
        if (squidPenaltyPending) {
            // 追加而不是覆盖：本手的结果消息和鱿鱼提示都要留住
            message = message + "；鱿鱼赔付仍未结清，请补码后再次结算";
        } else {
            // 赔付结清 → 本轮可以结束，等下一局开始时重置标记、进入新一轮
            squidRoundResolved = true;
            message = message + "；鱿鱼赔付已结清，可以开始下一局";
        }
        return true;
    }

    /** 标记发完但赔付还没结清时，不允许开始下一局。 */
    private void ensureNoPendingSquidPenalty() {
        if (squidPenaltyPending) {
            String names = squidIds.stream().map(this::nicknameOf).reduce((a, b) -> a + "、" + b).orElse("");
            throw new IllegalStateException("鱿鱼赔付尚未结清（" + names + "），必须先补码并完成赔付才能开始下一局");
        }
    }

    /** 标记池空了但赔付还没付清时的提示文案。 */
    public String squidPenaltyPrompt() {
        if (!squidPenaltyPending) return null;
        String debts = players.stream().filter(p -> squidDebt(p.id()) > 0)
                .map(p -> p.nickname() + " 尚欠 " + squidDebt(p.id()))
                .collect(java.util.stream.Collectors.joining("、"));
        return debts + "，鱿鱼赔付未结清，暂停开局";
    }

    private void setCurrentTurnSeat(int seat) {
        currentTurnSeat = seat;
        turnStartedAt = seat < 0 ? null : clock.instant();
    }

    private void postForcedBet(PlayerState player, int amount, String label) {
        int paid = player.pay(Math.min(player.chips(), amount));
        pot += paid;
        recordEvent(player.nickname() + " " + label + " " + paid);
    }

    private void ensureBetweenHands() {
        if (phase != GamePhase.WAITING && phase != GamePhase.SHOWDOWN)
            throw new IllegalStateException("只能在两局之间补码或回收筹码");
    }

    private void autoTopUpAi() {
        for (PlayerState player : players) {
            if (!player.ai() || player.reserveChips() == 0 || player.chips() >= startingChips) continue;
            int target = Math.min(startingChips, player.chips() + player.reserveChips());
            if (target >= minBuyIn) player.topUp(target - player.chips());
        }
    }

    private int firstFreeSeat() {
        for (int index = 0; index < maxPlayers; index++) {
            int seat = index;
            if (players.stream().noneMatch(player -> player.seat() == seat)) return seat;
        }
        throw new IllegalStateException("没有空座位");
    }

    /** 换座：把玩家移到目标空座（只能两局之间，且目标座位必须为空且在范围内）。 */
    public synchronized void changeSeat(UUID playerId, UUID reconnectToken, int targetSeat) {
        if (isTournament()) throw new IllegalStateException("锦标赛座位由系统分配");
        PlayerState player = authenticate(playerId, reconnectToken);
        if (phase != GamePhase.WAITING && phase != GamePhase.SHOWDOWN)
            throw new IllegalStateException("只能在两局之间换座");
        if (targetSeat < 0 || targetSeat >= maxPlayers)
            throw new IllegalArgumentException("座位号无效");
        if (players.stream().anyMatch(seated -> seated.seat() == targetSeat))
            throw new IllegalArgumentException("座位已被占用");
        if (player.seat() == targetSeat) return;
        player.moveToSeat(targetSeat);
        players.sort(Comparator.comparingInt(PlayerState::seat));
        message = player.nickname() + " 换到了座位 " + (targetSeat + 1);
    }

    private PlayerState requirePlayer(UUID playerId) {
        return players.stream().filter(player -> player.id().equals(playerId)).findFirst()
                .orElseThrow(() -> new TableAccessException("SEAT_LEFT", "座位已释放，筹码已结算，可加入其他牌桌"));
    }

    private PlayerState playerAt(int seat) {
        return players.stream().filter(player -> player.seat() == seat).findFirst().orElseThrow();
    }

    private List<PlayerState> activePlayers() {
        return players.stream().filter(player -> player.status() == PlayerStatus.ACTIVE).toList();
    }

    private boolean isContender(PlayerState player) {
        return player.status() == PlayerStatus.ACTIVE || player.status() == PlayerStatus.ALL_IN;
    }

    private List<PlayerState> contenders() {
        return players.stream().filter(this::isContender).toList();
    }

    private int nextActiveSeat(int afterSeat) {
        for (int offset = 1; offset <= maxPlayers; offset++) {
            int candidate = Math.floorMod(afterSeat + offset, maxPlayers);
            if (players.stream().anyMatch(player -> player.seat() == candidate
                    && player.status() == PlayerStatus.ACTIVE)) return candidate;
        }
        throw new IllegalStateException("没有可行动的玩家");
    }

    private int nextActionSeat(int afterSeat) {
        for (int offset = 1; offset <= maxPlayers; offset++) {
            int candidate = Math.floorMod(afterSeat + offset, maxPlayers);
            if (players.stream().anyMatch(player -> player.seat() == candidate
                    && player.status() == PlayerStatus.ACTIVE
                    && (!player.acted() || player.streetBet() != currentBet))) return candidate;
        }
        throw new IllegalStateException("没有等待行动的玩家");
    }
}
