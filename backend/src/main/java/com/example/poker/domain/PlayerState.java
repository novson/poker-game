package com.example.poker.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class PlayerState {
    private final UUID id;
    private final UUID reconnectToken;
    private final UUID accountId;
    private final String nickname;
    private int seat;
    private final boolean ai;
    private int chips;
    private int reserveChips;
    private int streetBet;
    private int handBet;
    private int ante;
    private final TableForm form = new TableForm();

    public TableForm form() { return form; }
    public int ante() { return ante; }
    // Dead money paid by the big blind, never a live bet or side-pot cap.
    int postAnte(int amount) {
        ante = Math.min(chips, amount);
        chips -= ante;
        if (chips == 0) status = PlayerStatus.ALL_IN;
        return ante;
    }
    private boolean acted;
    private boolean raiseAllowed;
    private boolean leaving;
    private boolean timedOut;
    /** 累计带入：入座时的比赛带入 + 之后每次追加带入。整场盈亏 = 比赛筹码 - 这个数。 */
    private int totalBuyIn;
    /** 钱包里没带上桌的金币（只有自己看得到）。AI 恒为 0。 */
    private int walletChips;
    public enum PlanAction { TOP_UP, CASH_OUT, ADJUST, CANCEL }
    public record ChipPlan(PlanAction action, int target) {}
    private ChipPlan chipPlan;
    private String chipNotice;

    public ChipPlan chipPlan() { return chipPlan; }
    public String chipNotice() { return chipNotice; }
    void plan(ChipPlan next) { chipPlan = next; }
    void reportChips(String notice) {
        chipNotice = chipNotice == null ? notice : chipNotice + "；" + notice;
    }

    /** 鱿鱼游戏：本轮已拿到的鱿鱼标记数量（可以累计）。 */
    private int squidMarkers;
    private PlayerStatus status = PlayerStatus.SITTING;
    private final List<Card> holeCards = new ArrayList<>(2);

    // Private constructor for the field-only checkpoint codec.
    private PlayerState() { this(null, null, "", 0, 0, false); }

    public PlayerState(UUID id, UUID reconnectToken, String nickname, int seat, int chips, boolean ai) {
        this(id, reconnectToken, null, nickname, seat, chips, 0, ai);
    }

    public PlayerState(UUID id, UUID reconnectToken, String nickname, int seat, int chips,
                       int reserveChips, boolean ai) {
        this(id, reconnectToken, null, nickname, seat, chips, reserveChips, ai);
    }

    public PlayerState(UUID id, UUID reconnectToken, UUID accountId, String nickname, int seat, int chips,
                       int reserveChips, boolean ai) {
        this(id, reconnectToken, accountId, nickname, seat, chips, reserveChips, 0, ai);
    }

    /**
     * 三层筹码：桌上（chips）+ 比赛备用（reserveChips）= 本场比赛筹码；walletChips 是账号钱包里
     * 没带上桌的部分。累计带入 = 桌上 + 比赛备用（入座那一刻），之后每次追加带入再往上加。
     */
    public PlayerState(UUID id, UUID reconnectToken, UUID accountId, String nickname, int seat, int chips,
                       int reserveChips, int walletChips, boolean ai) {
        this.id = id;
        this.reconnectToken = reconnectToken;
        this.accountId = accountId;
        this.nickname = nickname;
        this.seat = seat;
        this.chips = chips;
        this.reserveChips = reserveChips;
        this.walletChips = walletChips;
        this.ai = ai;
        this.totalBuyIn = chips + reserveChips;
    }

    public UUID id() { return id; }
    public UUID reconnectToken() { return reconnectToken; }
    public UUID accountId() { return accountId; }
    public String nickname() { return nickname; }
    public int seat() { return seat; }
    /** 换座：把玩家移到另一个座位（范围/占用校验由 PokerTable 负责）。 */
    public void moveToSeat(int seat) { this.seat = seat; }
    public boolean ai() { return ai; }
    public int chips() { return chips; }
    public int reserveChips() { return reserveChips; }
    /** 本场比赛筹码 = 桌上 + 比赛备用（不含钱包）。 */
    public int totalChips() { return chips + reserveChips; }
    /** 累计带入（试算基准）。 */
    public int totalBuyIn() { return totalBuyIn; }
    /** 钱包里没带上桌的金币。 */
    public int walletChips() { return walletChips; }
    /** 账号总金币 = 钱包 + 本场比赛筹码。入座期间账号余额就是这个数。 */
    public int goldChips() { return walletChips + totalChips(); }
    public int streetBet() { return streetBet; }
    public int handBet() { return handBet; }
    public boolean acted() { return acted; }
    public boolean raiseAllowed() { return raiseAllowed; }
    public boolean leaving() { return leaving; }
    public boolean timedOut() { return timedOut; }
    public int squidMarkers() { return squidMarkers; }
    public void addSquidMarker() { squidMarkers++; }
    public void resetSquidMarkers() { squidMarkers = 0; }
    /** 局间互付：从桌上筹码里转给别人，不计入下注额。 */
    public void transferChips(int amount) {
        if (amount < 0 || amount > chips) throw new IllegalArgumentException("筹码不足");
        chips -= amount;
    }

    /**
     * 局间互付专用：把备用筹码调到桌上用于赔付。与普通补码不同，这里不改玩家状态
     * （普通补码的 sit() 会把 FOLDED/ALL_IN 翻成 SITTING，破坏牌局结果画面）。
     */
    public void drawFromReserve(int amount) {
        if (amount <= 0) return;
        if (amount > reserveChips) throw new IllegalArgumentException("可用备用筹码不足");
        reserveChips -= amount;
        chips += amount;
    }
    public void markTimedOut() { timedOut = true; }
    public void requestLeave() { leaving = true; }
    public PlayerStatus status() { return status; }
    public List<Card> holeCards() { return List.copyOf(holeCards); }

    public void startHand() {
        chipNotice = null;
        timedOut = false;
        streetBet = 0;
        handBet = 0;
        ante = 0;
        acted = false;
        raiseAllowed = true;
        holeCards.clear();
        status = chips > 0 ? PlayerStatus.ACTIVE : PlayerStatus.OUT;
    }

    public void addCard(Card card) { holeCards.add(card); }
    public void setActed(boolean acted) { this.acted = acted; }
    public void setRaiseAllowed(boolean raiseAllowed) { this.raiseAllowed = raiseAllowed; }
    public void fold() { status = PlayerStatus.FOLDED; acted = true; }
    public void resetStreet() {
        streetBet = 0;
        acted = status != PlayerStatus.ACTIVE;
        raiseAllowed = status == PlayerStatus.ACTIVE;
    }
    public void sit() { status = chips > 0 ? PlayerStatus.SITTING : PlayerStatus.OUT; }
    public void win(int amount) { chips += amount; }

    public void topUp(int amount) {
        if (amount <= 0) throw new IllegalArgumentException("补码金额必须大于 0");
        if (amount > reserveChips) throw new IllegalArgumentException("可用备用筹码不足");
        reserveChips -= amount;
        chips += amount;
        if (holeCards.isEmpty()) sit();
    }

    public void cashOut(int amount) {
        if (amount <= 0) throw new IllegalArgumentException("回收金额必须大于 0");
        if (amount > chips) throw new IllegalArgumentException("牌桌筹码不足");
        chips -= amount;
        reserveChips += amount;
        if (holeCards.isEmpty()) sit();
    }

    /**
     * 追加带入：从钱包再拿一笔进比赛备用，累计带入同步加上（试算基准跟着涨）。
     * 钱包金额校验由 PokerTable 负责。
     */
    public void rebuy(int amount) {
        if (amount <= 0) throw new IllegalArgumentException("追加带入金额必须大于 0");
        if (amount > walletChips) throw new IllegalArgumentException("钱包金币不足");
        walletChips -= amount;
        reserveChips += amount;
        totalBuyIn += amount;
    }

    public int pay(int amount) {
        if (amount < 0 || amount > chips) throw new IllegalArgumentException("筹码不足");
        chips -= amount;
        streetBet += amount;
        handBet += amount;
        if (chips == 0 && status == PlayerStatus.ACTIVE) status = PlayerStatus.ALL_IN;
        return amount;
    }
}
