package com.example.poker.controller;

import com.example.poker.dto.Requests;
import com.example.poker.dto.TableViews;
import com.example.poker.service.TableService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/tables")
public class TableController {
    private final TableService service;
    public TableController(TableService service) { this.service = service; }

    @GetMapping
    public List<TableViews.TableSummary> list() { return service.list(); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TableViews.SessionView create(@Valid @RequestBody Requests.CreateTable request) {
        // Older clients have no fee disclosure. Never silently start a charged tournament.
        if (request.tournament() != null && request.accountId() != null && request.tournamentEntryFee() == null)
            throw new IllegalArgumentException("请刷新页面并确认锦标赛报名费后入座");
        return service.create(request.tableName(), request.nickname(), request.accountId(), request.accountToken(),
                request.maxPlayers(), request.privateTable(), request.aiPlayers(), request.buyIn(),
                request.squidGame(), request.squidMarkerCount(), request.squidPenaltyBigBlinds(), request.aiProfile(), !Boolean.FALSE.equals(request.enhancedAnimations()), request.tournament(),
                !Boolean.FALSE.equals(request.autoClose()), !Boolean.FALSE.equals(request.runTwice()), request.tournamentEntryFee(),
                request.sevenTwoBB(), request.bombPot());
    }

    @PostMapping("/{tableId}/join")
    public TableViews.SessionView join(@PathVariable UUID tableId, @Valid @RequestBody Requests.JoinTable request) {
        return service.join(tableId, request.nickname(), request.accountId(), request.accountToken(),
                request.buyIn());
    }

    @PostMapping("/{tableId}/seat")
    public TableViews.TableView changeSeat(@PathVariable UUID tableId,
                                           @Valid @RequestBody Requests.SeatCommand request) {
        return service.changeSeat(tableId, request.playerId(), request.reconnectToken(), request.seat());
    }

    @GetMapping("/{tableId}")
    public TableViews.TableView get(@PathVariable UUID tableId, @RequestParam UUID playerId,
                                    @RequestParam UUID reconnectToken) {
        return service.get(tableId, playerId, reconnectToken);
    }

    @GetMapping("/{tableId}/advice")
    public TableViews.StrategyAdvice advice(@PathVariable UUID tableId, @RequestParam UUID playerId,
                                            @RequestParam UUID reconnectToken) {
        return service.advice(tableId, playerId, reconnectToken);
    }

    @PostMapping("/{tableId}/reconnect")
    public TableViews.SessionView reconnect(@PathVariable UUID tableId,
                                             @Valid @RequestBody Requests.PlayerCommand request) {
        return service.reconnect(tableId, request.playerId(), request.reconnectToken());
    }

    @PostMapping("/{tableId}/pause")
    public TableViews.TableView pause(@PathVariable UUID tableId, @Valid @RequestBody Requests.PauseCommand request) {
        return service.pause(tableId, request.playerId(), request.reconnectToken(), request.paused());
    }

    @PostMapping("/{tableId}/start")
    public TableViews.TableView start(@PathVariable UUID tableId, @Valid @RequestBody Requests.StartCommand request) {
        return service.start(tableId, request.playerId(), request.reconnectToken(), request.handNumber(),
                Boolean.TRUE.equals(request.manual()));
    }

    @PostMapping("/{tableId}/cancel-auto-start")
    public TableViews.TableView cancelAutoStart(@PathVariable UUID tableId,
                                                @Valid @RequestBody Requests.CancelStartCommand request) {
        return service.cancelAutoStart(tableId, request.playerId(), request.reconnectToken(), request.handNumber());
    }

    @PostMapping("/{tableId}/leave")
    public TableViews.LeaveView leave(@PathVariable UUID tableId,
                                      @Valid @RequestBody Requests.PlayerCommand request) {
        return service.leave(tableId, request.playerId(), request.reconnectToken());
    }

    @PostMapping("/{tableId}/actions")
    public TableViews.TableView act(@PathVariable UUID tableId, @Valid @RequestBody Requests.PlayerAction request) {
        return service.act(tableId, request.playerId(), request.reconnectToken(),
                request.type(), request.raiseTo());
    }

    @PostMapping("/{tableId}/run-vote")
    public TableViews.TableView vote(@PathVariable UUID tableId, @Valid @RequestBody Requests.RunVote request) {
        return service.vote(tableId, request.playerId(), request.reconnectToken(), request.handNumber(), request.agree());
    }

    @PostMapping("/{tableId}/show-cards")
    public TableViews.TableView showCards(@PathVariable UUID tableId,
                                          @Valid @RequestBody Requests.PlayerCommand request) {
        return service.showCards(tableId, request.playerId(), request.reconnectToken());
    }

    @PostMapping("/{tableId}/settlement")
    public TableViews.TableView settlement(@PathVariable UUID tableId,
                                           @Valid @RequestBody Requests.SettlementCommand request) {
        return service.setSettlement(tableId, request.playerId(), request.reconnectToken(),
                Boolean.TRUE.equals(request.open()));
    }

    @PostMapping("/{tableId}/chips/rebuy")
    public TableViews.TableView rebuy(@PathVariable UUID tableId,
                                     @Valid @RequestBody Requests.ChipCommand request) {
        return service.rebuy(tableId, request.playerId(), request.reconnectToken(), request.amount());
    }

    @PostMapping("/{tableId}/chips/plan")
    public TableViews.TableView planChips(@PathVariable UUID tableId,
                                         @Valid @RequestBody Requests.ChipPlanCommand request) {
        return service.planChips(tableId, request.playerId(), request.reconnectToken(), request.handNumber(),
                request.action(), request.target());
    }

    @PostMapping("/{tableId}/chips/top-up")
    public TableViews.TableView topUp(@PathVariable UUID tableId,
                                      @Valid @RequestBody Requests.ChipCommand request) {
        return service.topUp(tableId, request.playerId(), request.reconnectToken(), request.amount());
    }

    @PostMapping("/{tableId}/chips/cash-out")
    public TableViews.TableView cashOut(@PathVariable UUID tableId,
                                        @Valid @RequestBody Requests.ChipCommand request) {
        return service.cashOut(tableId, request.playerId(), request.reconnectToken(), request.amount());
    }

    /** 鱿鱼赔付结算：鱿鱼补码后调用，把欠款付给有标记的玩家。 */
    @PostMapping("/{tableId}/squid/settle")
    public TableViews.TableView settleSquid(@PathVariable UUID tableId,
                                            @Valid @RequestBody Requests.PlayerCommand request) {
        return service.settleSquidPenalty(tableId, request.playerId(), request.reconnectToken());
    }

    @PostMapping("/{tableId}/emotes")
    public TableViews.TableEvent emote(@PathVariable UUID tableId,
                                       @Valid @RequestBody Requests.EmoteCommand request) {
        return service.emote(tableId, request.playerId(), request.reconnectToken(), request.emoteId(), request.targetPlayerId());
    }
}

