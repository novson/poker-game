package com.example.poker.dto;

import com.example.poker.domain.ActionType;
import com.example.poker.domain.AiProfile;
import com.example.poker.domain.PokerTable;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public final class Requests {
    private Requests() {}

    public record CreateAccount(@NotBlank @Size(max = 16) String nickname) {}
    public record LoginAccount(@NotBlank @Size(max = 16) String nickname,
                               @NotBlank String loginCode) {}

    /** 自定义跨设备登录码；loginCode 为空或省略时服务端随机生成。 */
    public record SetLoginCode(@Size(max = 16) String loginCode) {}

    /** 管理员改账号：字段均为可选，省略即保持不变。 */
    public record AdminUpdateAccount(@Size(max = 16) String nickname,
                                     @Size(max = 16) String loginCode,
                                     @Size(max = 16) String mappedName) {
        @com.fasterxml.jackson.annotation.JsonAnySetter
        public void rejectUnknownField(String field, Object value) {
            throw new IllegalArgumentException("账号只允许修改昵称、映射名和登录码");
        }
    }

    public record CreateTable(
            @NotBlank @Size(max = 30) String tableName,
            @NotBlank @Size(max = 16) String nickname,
            UUID accountId,
            UUID accountToken,
            @Min(2) @Max(9) Integer maxPlayers,
            Boolean privateTable,
            @Min(0) @Max(8) Integer aiPlayers,
            /** 房主的本场比赛带入（语义同 JoinTable.buyIn），不是上桌金额。 */
            @Min(1) @Max(10_000_000) Integer buyIn,
            /** 是否开启鱿鱼游戏。 */
            Boolean squidGame,
            /** 一轮里桌上总共发多少个鱿鱼标记（2–60）。 */
            @Min(2) @Max(60) Integer squidMarkerCount,
            /** 鱿鱼赔付：给每个有标记的玩家赔多少个 BB（1–100）。 */
            @Min(1) @Max(100) Integer squidPenaltyBigBlinds, AiProfile aiProfile, Boolean enhancedAnimations,
            com.example.poker.domain.Tournament.Format tournament, Boolean autoClose, Boolean runTwice,
            @Min(1) @Max(10_000_000) Integer tournamentEntryFee, @Min(0) @Max(10) Integer sevenTwoBB,
            PokerTable.BombPot bombPot) {}

    public record RunVote(@NotNull UUID playerId, @NotNull UUID reconnectToken,
                          @NotNull Long handNumber, @NotNull Boolean agree) {}

    /** buyIn 是「本场比赛带入」（不低于该桌最低带入、不超过账号金币），不是上桌金额；省略则取默认比赛带入。 */
    public record JoinTable(@NotBlank @Size(max = 16) String nickname,
                            UUID accountId,
                            UUID accountToken,
                            @Min(1) @Max(10_000_000) Integer buyIn) {}
    public record PauseCommand(@NotNull UUID playerId, @NotNull UUID reconnectToken, @NotNull Boolean paused) {}
    public record StartCommand(@NotNull UUID playerId, @NotNull UUID reconnectToken,
                               Long handNumber, Boolean manual) {}
    public record CancelStartCommand(@NotNull UUID playerId, @NotNull UUID reconnectToken,
                                     @NotNull Long handNumber) {}

    public record PlayerCommand(@NotNull UUID playerId, @NotNull UUID reconnectToken) {}
    /** 换座：seat 是 0 起的座位号，目标座位必须为空。 */
    public record SeatCommand(@NotNull UUID playerId, @NotNull UUID reconnectToken,
                              @Min(0) @Max(8) int seat) {}
    public record ChipPlanCommand(@NotNull UUID playerId, @NotNull UUID reconnectToken,
                                  @NotNull Long handNumber,
                                  @NotNull com.example.poker.domain.PlayerState.PlanAction action, Integer target) {}
    public record ChipCommand(@NotNull UUID playerId, @NotNull UUID reconnectToken,
                              @Min(1) @Max(10_000_000) int amount) {}
    public record EmoteCommand(@NotNull UUID playerId, @NotNull UUID reconnectToken,
                               @NotBlank @Size(max = 24) String emoteId, UUID targetPlayerId) {}
    public record PlayerAction(@NotNull UUID playerId, @NotNull UUID reconnectToken,
                               @NotNull ActionType type, Integer raiseTo) {}

    /** 开关本局试算；open 省略视为 false（收起）。 */
    public record SettlementCommand(@NotNull UUID playerId, @NotNull UUID reconnectToken, Boolean open) {}
    public record UpdateSettings(
            @Min(100) @Max(10_000_000) int totalChips,
            @Min(1) @Max(10_000_000) int minBuyIn,
            @Min(1) @Max(10_000_000) int defaultBuyIn,
            @Min(1) @Max(10_000_000) int maxBuyIn,
            @Min(1) @Max(100_000) int smallBlind,
            @Min(2) @Max(100_000) int bigBlind) {}
}

