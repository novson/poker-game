package com.example.poker.dto;

import com.example.poker.domain.AiProfile;
import com.example.poker.domain.Card;
import com.example.poker.domain.GamePhase;
import com.example.poker.domain.HandEvaluator;
import com.example.poker.domain.PlayerState;
import com.example.poker.domain.PokerTable;
import com.example.poker.domain.Tournament;
import com.example.poker.domain.TableForm;
import com.example.poker.domain.SettlementCalculator;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class TableViews {
    private TableViews() {}

    public record TableSummary(UUID id, String name, int playerCount, int maxPlayers, int aiCount,
                               boolean privateTable, int totalChips, int smallBlind, int bigBlind,
                               int minBuyIn, int defaultBuyIn, int maxBuyIn,
                               GamePhase phase, String phaseLabel, Instant createdAt, int sevenTwoBB, PokerTable.BombPot bombPot) {
        public static TableSummary from(PokerTable table) {
            int aiCount = (int) table.players().stream().filter(PlayerState::ai).count();
            int seated = (int) table.players().stream().filter(p -> p.seat() < table.maxPlayers()).count();
            return new TableSummary(table.id(), table.name(), seated, table.maxPlayers(), aiCount,
                    table.privateTable(), table.totalChips(), table.smallBlind(), table.bigBlind(),
                    table.minBuyIn(), table.defaultBuyIn(), table.maxBuyIn(),
                    table.phase(), table.phase().label(), table.createdAt(), table.sevenTwoBB(), table.bombPot());
        }
    }

    /**
     * 座位视图。chips/reserveChips/totalChips 都是「本场比赛筹码」（桌上 / 比赛备用 / 两者之和），
     * buyIn 是累计带入。
     * walletChips/goldChips（钱包 / 账号总金币）只有本人看得到，别人拿到 null；
     * 而且只在两局之间（WAITING / SHOWDOWN）下发 —— 牌局进行中不暴露钱包金额。
     */
    public record PlayerView(UUID id, String nickname, String avatarInitial, int seat, int chips, int reserveChips, int totalChips,
                             int streetBet, int handBet,
                             String status, boolean ai, AiProfile.Style aiStyle, boolean dealer, boolean smallBlind, boolean bigBlind, boolean currentTurn, boolean canRaise,
                             boolean winner, List<String> bestCards, List<String> cards,
                             boolean leaving, boolean timedOut,
                             int squidMarkers, boolean squidId, int squidDebt,
                             int buyIn, Integer walletChips, Integer goldChips, TableForm.Stats form, TableForm.Honors honors,
                             PlayerState.ChipPlan chipPlan, String chipNotice) {}

    /** 鱿鱼游戏状态：桌上还剩多少标记、赔付欠了多少。 */
    public record SquidView(boolean enabled, int markerTotal, int markersRemaining, int penaltyBigBlinds,
                            int penaltyAmount, int round, boolean penaltyPending, String penaltyPrompt,
                            List<SquidPlayer> players, List<SquidSettlement> settlements) {}

    /** 一个玩家在鱿鱼游戏里的状态。 */
    public record SquidPlayer(UUID id, String nickname, int markers, boolean squidId, int debt,
                              int penaltyPaid) {}

    /** 一笔鱿鱼赔付明细：某个鱿鱼赔给某个玩家多少罚金。 */
    public record SquidSettlement(UUID squidId, String squid, UUID recipientId, String recipient,
                                  int amount, int paid, int waived, int outstanding, boolean settled) {}

    /** 本局试算里一个人的账面：累计带入（bankroll，只含带上桌的）、当前比赛筹码、整场盈亏。 */
    public record SettlementPlayer(UUID id, String nickname, boolean ai, boolean owner,
                                   int bankroll, int current, int net) {}

    /** 一笔建议转账：from 付给 to。 */
    public record SettlementTransfer(UUID fromId, String from, UUID toId, String to, int amount) {}

    public record SettlementView(List<SettlementPlayer> players, List<SettlementTransfer> transfers, String note) {
        public static SettlementView from(SettlementCalculator.Plan plan) {
            List<SettlementPlayer> players = plan.rows().stream()
                    .map(row -> new SettlementPlayer(row.playerId(), row.nickname(), row.ai(), row.owner(),
                            row.bankroll(), row.current(), row.net()))
                    .toList();
            List<SettlementTransfer> transfers = plan.transfers().stream()
                    .map(transfer -> new SettlementTransfer(transfer.fromPlayerId(), transfer.fromNickname(),
                            transfer.toPlayerId(), transfer.toNickname(), transfer.amount()))
                    .toList();
            return new SettlementView(players, transfers, plan.note());
        }
    }

    public record TableView(UUID id, String name, int maxPlayers, boolean privateTable,
                            int totalChips, int minBuyIn, int defaultBuyIn, int maxBuyIn,
                            int smallBlind, int bigBlind,
                            GamePhase phase, String phaseLabel, long handNumber, int pot, int currentBet,
                            int minRaise, long actionDeadline, int actionTimeSeconds,
                            List<Integer> pots, String message,
                            List<String> communityCards, List<PlayerView> players, long version,
                            long showdownHoldUntil, boolean canShowCards, boolean isOwner, boolean autoStartCancelled,
                            boolean settlementOpen, boolean canSettle, SettlementView settlement,
                            SquidView squid, PokerTable.AiAction lastAiAction, PokerTable.HandReview lastHand, AiProfile aiProfile,
                            String myHandCategory, boolean enhancedAnimations, Tournament.View tournament,
                            boolean runTwice, int sevenTwoBB, PokerTable.BombPot bombPot, boolean bombHand,
                            PokerTable.VoteView runVote,
                            // 服务端当前时刻（epoch ms）。客户端用它校准自己的时钟，
                            // 否则客户端时钟不准时行动倒计时与结果保留窗口都会算错。
                            long serverTime) {
        private static String viewerCategory(PokerTable table, UUID viewerId) {
            if (table.communityCards().size() < 3) return null;
            return table.players().stream()
                    .filter(p -> p.id().equals(viewerId) && p.holeCards().size() == 2)
                    .map(p -> {
                        var cards = new ArrayList<>(table.communityCards());
                        cards.addAll(p.holeCards());
                        return HandEvaluator.bestOf(cards).category().label();
                    }).findFirst().orElse(null);
        }

        public static TableView from(PokerTable table, UUID viewerId) {
            return from(table, viewerId, id -> null);
        }

        public static TableView from(PokerTable table, UUID viewerId,
                                     java.util.function.Function<UUID, String> avatarInitial) {
            boolean showdown = table.phase() == GamePhase.SHOWDOWN;
            // 钱包金额只在两局之间下发：牌局进行中不暴露钱包，避免被用来推断对手资金
            boolean betweenHands = table.phase() == GamePhase.WAITING || showdown;
            List<PlayerView> playerViews = table.players().stream().map(player -> {
                // 自己永远看得见；主动亮牌的人公开；真摊牌比过牌才自动亮（另含 72 中奖时的规则亮牌）
                boolean visible = player.id().equals(viewerId)
                        || table.revealed(player.id())
                        || table.automaticallyShown(player);
                List<String> cards = visible ? player.holeCards().stream().map(Card::toString).toList()
                        : player.holeCards().stream().map(card -> "??").toList();
                return new PlayerView(player.id(), player.nickname(),
                        player.accountId() == null ? null : avatarInitial.apply(player.accountId()),
                        player.seat(), player.chips(),
                        player.reserveChips(), player.totalChips(),
                        player.streetBet(), player.handBet() + player.ante(), player.status().name(),
                        player.ai(), player.ai() ? table.aiProfile().forSeat(player.seat()).style() : null,
                        table.isButton(player), table.isSmallBlind(player.id()), table.isBigBlind(player.id()), !table.paused() && player.seat() == table.currentTurnSeat(),
                        player.raiseAllowed(), table.showdownWinner(player.id()),
                        table.showdownBestCards(player.id()).stream().map(Card::toString).toList(), cards,
                        player.leaving(), player.timedOut(),
                        player.squidMarkers(), table.squidId(player.id()), table.squidDebt(player.id()),
                        player.totalBuyIn(),
                        betweenHands && !table.isTournament() && player.id().equals(viewerId) ? player.walletChips() : null,
                        betweenHands && !table.isTournament() && player.id().equals(viewerId) ? player.goldChips() : null,
                        player.form().stats(), table.privateTable() ? null : player.form().honors(),
                        player.id().equals(viewerId) ? player.chipPlan() : null,
                        player.id().equals(viewerId) ? player.chipNotice() : null);
            }).toList();
            return new TableView(table.id(), table.name(), table.maxPlayers(), table.privateTable(),
                    table.totalChips(), table.minBuyIn(), table.defaultBuyIn(), table.maxBuyIn(),
                    table.smallBlind(), table.bigBlind(),
                    table.phase(), table.phase().label(), table.handNumber(), table.pot(), table.currentBet(),
                    table.minRaise(), table.actionDeadlineEpochMillis(), table.actionTimeSeconds(),
                    table.pots(), table.message(),
                    table.communityCards().stream().map(Card::toString).toList(), playerViews, table.version(),
                    table.showdownHoldUntilEpochMillis(), table.canShowCards(viewerId),
                    table.isOwner(viewerId), table.autoStartCancelled(),
                    table.settlementOpen(), table.canSettle(viewerId),
                    table.settlementOpen() ? SettlementView.from(table.settlementPlan()) : null,
                    squidView(table), table.lastAiAction(), table.lastHandFor(viewerId),
                    table.privateTable() ? table.aiProfile() : null,
                    viewerCategory(table, viewerId), table.enhancedAnimations(), table.tournamentView(),
                    table.runTwice(), table.sevenTwoBB(), table.bombPot(), table.isBombHand(),
                    table.voteView(viewerId), System.currentTimeMillis());
        }

        private static SquidView squidView(PokerTable table) {
            if (!table.squidGame()) return null;
            List<SquidPlayer> players = table.players().stream()
                    .map(player -> new SquidPlayer(player.id(), player.nickname(), player.squidMarkers(),
                            table.squidId(player.id()), table.squidDebt(player.id()),
                            table.squidPenaltyPaid(player.id())))
                    .toList();
            List<SquidSettlement> settlements = table.squidObligations().stream()
                    .map(obligation -> new SquidSettlement(obligation.squidId(),
                            nicknameOf(table, obligation.squidId()),
                            obligation.recipientId(), nicknameOf(table, obligation.recipientId()),
                            obligation.total(), obligation.paid(), obligation.waived(), obligation.amount(), obligation.settled()))
                    .toList();
            return new SquidView(true, table.squidMarkerTotal(), table.squidMarkersRemaining(),
                    table.squidPenaltyBigBlinds(), table.squidPenaltyAmount(), table.squidRound(),
                    table.squidPenaltyPending(), table.squidPenaltyPrompt(), players, settlements);
        }

        private static String nicknameOf(PokerTable table, UUID playerId) {
            return table.players().stream().filter(player -> player.id().equals(playerId))
                    .map(com.example.poker.domain.PlayerState::nickname).findFirst().orElse("未知玩家");
        }
    }

    public record SessionView(UUID playerId, UUID reconnectToken, TableView table) {}
    public record LeaveView(boolean pending, TableView table) {}
    public record AdminSettings(int totalChips, int minBuyIn, int defaultBuyIn, int maxBuyIn,
                                int smallBlind, int bigBlind) {}
    public record StrategyAdvice(boolean available, double equity, double potOdds, double edge,
                                 String recommendedAction, String actionLabel, Integer raiseTo,
                                 int foldPercent, int checkCallPercent, int raisePercent,
                                 String passiveLabel, String summary, String note) {}
    public record TableEvent(UUID tableId, long version, String type, UUID playerId,
                             String nickname, String emoteId, String text, UUID targetPlayerId) {
        public TableEvent(UUID tableId, long version) {
            this(tableId, version, "TABLE_UPDATED", null, null, null, null, null);
        }
    }
    public record ErrorView(String message, Instant timestamp, String code) {
        public ErrorView(String message, Instant timestamp) { this(message, timestamp, null); }
    }
}
