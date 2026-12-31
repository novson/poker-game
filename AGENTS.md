# River Room 德州扑克 · AI Agent 开发手册

> 所有开发者和 AI 助手开始前先读相关章节，提交前执行 §10 的文档同步检查。代码、测试和发布脚本发生变化时，同一改动中维护本手册。
> 示例只展示部分字段。接口以 Controller、Requests 和各 Views 为准。历史环境记录不代表当前生产配置。

## 1. 项目一句话

实时 2–9 人无限注德州扑克（NLH）Web 应用。Spring Boot 3 后端 + Vue 3 前端，STOMP WebSocket 推送状态版本，Docker Compose 一键部署到 `http://<host>:8088`。默认使用内存牌桌和 JSON 账号；可选 SQLite 恢复模式见 §6。

## 2. 代码地图

```
backend/                                 Spring Boot 3.5.3，JDK 17，Maven
  src/main/java/com/example/poker/
    PokerApplication.java                启动入口（@SpringBootApplication）
    config/
      WebSocketConfig.java               STOMP 端点 /ws，broker /topic，app prefix /app
      WebConfig.java                     /api/** CORS（poker.allowed-origins 注入）
    controller/
      TableController.java               /api/tables/** 公开牌桌接口
      AccountController.java             /api/accounts/** 账号与跨设备登录
      AdminController.java               /api/admin/** 管理员后台（X-Admin-Token）
      SettingsController.java            /api/settings 公开金额规则（GET）
      ApiExceptionHandler.java           业务/校验异常 → 400 + {message, timestamp}
    domain/                              纯领域，无 Spring 依赖
      Card.java                          record(Rank, Suit)，toString → "Ts"
      Rank.java / Suit.java              枚举，含 symbol/value
      Deck.java                          单局一副牌，洗牌后 cursor 单调发牌
      HandValue.java + HandCategory.java 牌型等级 + 踢脚牌比较
      HandEvaluator.java                 C(7,5)=21 路枚举 5 张最优组合
      GamePhase.java                     WAITING/PRE_FLOP/FLOP/TURN/RIVER/SHOWDOWN
      ActionType.java                    FOLD/CHECK/CALL/RAISE/ALL_IN
      PlayerStatus.java                  SITTING/ACTIVE/ALL_IN/FOLDED/OUT
      PlayerState.java                   玩家身份 + 可变筹码/状态；pay() 自动转 ALL_IN、requestLeave()
      PokerTable.java                    状态机（★ 核心）；access() 是唯一事务入口
      TableAccessException.java          带 code 的牌桌访问错误（TABLE_CLOSED/SEAT_LEFT/INVALID_SESSION）
      SettlementCalculator.java          本局试算：整场净额 → 零和小组 → 最少转账笔数（见 §3.3.1）
      Tournament.java / TournamentField.java  升盲、名次、奖金及多桌模拟
      AiProfile.java / TableForm.java     AI 配置及桌内统计
      SquidObligation.java               罚金、实付、免除与欠款
    service/
      PokerSettings.java                 金额规则全局配置 + 文件持久化（Properties）
      TableService.java                  编排层（★ 核心）：withTable() 事务、finishUpdate() 收尾、超时调度
      PokerAiStrategy.java               AI 出牌策略（蒙特卡洛 + 加注/弃牌阈值）
      PokerAdvisor.java                  给真人玩家的策略建议（蒙特卡洛 + 底池赔率）
      AccountService.java                无密码账号 + 跨设备登录码（SHA-256 存盘）
      GameStore.java                     SQLite 迁移、快照、流水及事件恢复
    dto/
      Requests.java                      入参 record + Bean Validation 约束
      TableViews.java                    出参 record（TableSummary/TableView/PlayerView/LeaveView/...）
      AccountViews.java                  账号出参
  src/main/resources/application.yml     Spring 配置（端口、CORS 列表、文件路径；管理员口令见 §13.8.1）
  src/test/java/...                      （领域 + 服务）
  Dockerfile                             多阶段构建，最终 alpine JRE + non-root

frontend/                                Vue 3.5 + Vite 7
  src/
    main.js                              createApp + 挂载 #app
    App.vue                              ：大厅 + 账号 + 管理后台三合一
    components/
      PokerRoom.vue                      ：牌桌、行动条、计时圆环、筹码飞行、AI/语音
      ChipStack.vue                      面值筹码堆与紧凑下注筹码
      HandPeek.vue / tableFeel.css       搓牌、皮革桌沿、行动和弃牌表现
      PlayingCard.vue / cardDepth.css     牌面、牌背、光影与河牌翻转
      duelScene.css                      全押单挑特写、聚光和分池高亮
      EquityPanel.vue / RunBoards.vue    主池胜率、胜张与两次发牌的分轮展示
      TableMoment.vue / tableMoment.css  底池分档光效、结算庆祝与牌桌提示
      tableMotion.css / tableFinish.css  筹码轨迹、座位与结算布局
      turnControls.css                   行动座位、计时、跟注与横竖屏加注栏
      ../assets/river-back.svg            升级版共用的本地牌背
    services/                            纯逻辑，以纯逻辑为主（★ 必须保证可单测）
      api.js                             fetch 封装：15s 超时、错误带 status + code
      socket.js                          @stomp/stompjs 封装 watchTable(id, onChange, onStatus, onEvent, onClosed)
      tableSync.js                       shouldApplyTable 版本守卫 / tableExitMessage / createTableRefresh 单飞刷新
      rules.js                           callAmount/canStart/minimumRaiseTo/validRaise/canAllIn/quickRaiseTo/
                                        playersNeedingTopUp/topUpWaitPrompt/showdownHoldRemaining/
                                        canAutoStartNextHand（★ 所有牌桌判定都在这里，便于单测）
      chips.js                           topUpBounds/suggestedTopUp
      duelScene.js                       从当轮公开牌面生成对决站位、牌型和最佳五张
      handFeel.js                        牌角弯曲、动作判定、筹码分堆与落点
      cardMotion.js / riverSurface.js    整叠翻牌、河牌曲面、投影与 WebGL 回退
      chipPile.js / tableMotion.js       面值拆分、逐街归池与派彩动效
      tableView.js                       seatsFromViewer（以自己座位为 12 点钟方向）
      wallet.js / aiProfile.js           钱包选择、奖金预览、AI 配置
      equity.js / showdown.js            争池者校验、公开牌胜率、胜张与牌力比较
      clock.js / river.js / payout.js    校时、河牌展示及派奖
      friendTitles.js                    朋友局称号门槛、并列榜与座位优先级
      roomLayout.js                      牌桌与座位的布局尺寸、可用空间缩放
      tableEffects.js                    boardMotion/turnClock/collectBetFlights/winningCardState
      cards.js                           displayRank（T → 10）
      audio.js / tableFoley.js           声音偏好、语音表情、背景音乐与牌桌拟音
      feltLight.js                       根据当前公开画面定位桌布与桌沿高光
      account.js / session.js            localStorage 读写
    *.test.js                            Vitest 单测：services 同名 + 组件级
                                        （PokerRoom.test.js / .settlement.test.js / .reveal.test.js 等，
                                        组件测试用 createApp + h() 直接挂载真实组件，无 @vue/test-utils）
  vite.config.js                         代理 /api /actuator /ws 到后端（★ 端口必须与 SERVER_PORT 一致）
  nginx.conf                             容器内静态服务 + 反代

compose.yml                              后端 healthcheck 通过后启动前端，端口 8088
Jenkinsfile                              jdk17 / maven3 / node22，mvn verify → npm ci → vitest → vite build → 归档产物
```

## 3. 关键设计原则（修改前必读）

### 3.1 WebSocket 只推版本号，不推状态
`TableService.publish()` 广播 `TableEvent{tableId, version}`。客户端 `socket.js` 收到非 EMOTE 事件后调用 `onChange()`，由组件自己拉一次 REST 全量。
**理由**：避免把底牌推送到公共频道泄露给其他玩家。
**约束**：牌桌操作通过 `finishUpdate` 完成结算、保存和版本广播。**禁止**把底牌字段加入广播事件。

### 3.2 牌桌状态机的边界
- 牌桌修改使用 `PokerTable` 的 `synchronized` 方法。`PokerTable.access()` 将一次指令、AI 动作提交、账号结算、离桌清理和快照合并在同一个牌桌锁内；定时超时检查使用同一入口，**不允许**在 Controller / Service 重新加锁。
- 普通手依次经过 WAITING、PRE_FLOP、FLOP、TURN、RIVER、SHOWDOWN。炸弹手从 FLOP 开始行动，见 §3.8。
- `SHOWDOWN` 期间仍允许补码/回收/重连/下一局；不允许 `act`。
- **局中入座**：只要有空位，任何阶段都可以 `join`。新玩家 `PlayerState.status = SITTING`，不进 `activePlayers()/contenders()`，所以本手不发牌、不行动、不进底池与边池结算，下一局 `start()` 才转为 `ACTIVE` 参与。牌桌 `message` 会提示“已入座，下一局开始参与”。已满座仍然拒绝。
- **房间内换座**：入座仍是自动落第一个空位（`firstFreeSeat()`），玩家进桌后在两局之间（`WAITING/SHOWDOWN`）点击空座位换过去。`PokerTable.changeSeat()` 校验范围（`[0, maxPlayers)`，否则“座位号无效”）与占用（“座位已被占用”），换座后按 `seat` 重排 `players`。前端空座位渲染为 `.empty-seat` 按钮，牌局进行中禁用。
- 动作合法性入口：`PokerTable.act()` 一处统一校验，包括 `acted`/`streetBet`/`raiseAllowed`。
- 新增动作类型（ActionType 枚举）必须同步更新：前端 `rules.js` 中 `validRaise/canAllIn/quickRaiseTo`、UI `PokerRoom.vue` 行动条、`PokerAiStrategy.decide`、`PokerAdvisor.advise`。
- **加注上限 = 全部筹码（2026-12-20 改）**：加注可以填满到「本轮已投 + 手里剩余」，
  服务端按**全押语义**处理（扣光 → `ALL_IN`；幅度 ≥ `minRaise` 才重开加注权，短全押不重开）。
  以前上限被写死成「全部筹码 − 1」，玩家在输入框里最多只能填到剩 1 枚，
  于是出现「提示要花 9、实际只放 9 却还剩 1 枚」的糊涂账。
  - 后端 `PokerTable.handleRaise`：`payment > chips` 抛「加注金额超过你的筹码，最多加注至 N」；
    `payment == chips` 直接转 `handleAllIn`（**不**再要求 `raiseSize ≥ minRaise`，短全押合法）。
  - 前端 `rules.js`：`validRaise` 允许 `payment == chips`（要求 `raiseTo ≥ currentBet`）；
    `quickRaiseTo` 上限改成 `maxRaiseTo(table, player)`（新增导出）；
    `PokerRoom.vue` 输入框 `:max` = `me.chips + me.streetBet`（没有 −1）。
  - AI/Advisor：`raiseTarget` 上限同样是 `streetBet + stack`（不是 −1），且**目标超过筹码时吸附到全押那一档**
    （不是停在「剩 1 枚」）；连全押都够不到最小加注时才返回 null。
  - 文案：自定义加注填满时按钮显示「全押预览」，再打开确认框；快捷加注被截断到全押档时标签改成「全押」。

- 操作栏的跟注提示取欠注与可用桌上筹码的较小值。欠注仍由 callAmount 计算，不改合法性或底池比例。默认快捷按钮沿用本机 poker.quickConfirm 偏好。展开自定义加注后快捷档只填入本轮总额，确认前核对再投和剩余筹码。点「返回」可回到弃牌与跟注。触屏刚打开编辑器的 320 ms 内禁用确认，避免布局切换时连点误投。满额仍须通过全押确认框。断线、倒计时结束或揭牌时锁定提交。
- 计时显示沿用服务端时钟和 turnClock，其他真人行动时显示昵称和剩余秒数。AI 继续使用思考提示。回归覆盖 PokerRoom.test.js、PokerRoom.clock.test.js 和 roomLayout.test.js。

### 3.3 金额模型（三层：钱包 ⊃ 比赛筹码 ⊃ 桌上）
- **金币三层**（2026-11-29 起）：账号金币（钱包）⊃ 本场比赛筹码 ⊃ 桌上筹码。`PlayerState` 对应四组数：
  `chips`（桌上）/ `reserveChips`（比赛备用）/ `walletChips`（钱包里没带上桌的，只有本人可见，AI 恒 0）/
  `totalBuyIn`（累计带入）。`totalChips() = chips + reserveChips` 是**本场比赛筹码**；
  `goldChips() = walletChips + totalChips()` 是**当前模式总金币**，入座期间账号余额写的就是它。
- **入座**：`join(..., buyIn, bankroll)` 的 `buyIn` 是「本场比赛带入」，不是上桌金额。校验
  `buyIn ≥ minBuyIn`（「比赛带入不能低于最低带入」）且 `bankroll ≥ buyIn`（「账号可用筹码不足」）；
  上桌 = `min(defaultBuyIn, buyIn)`，差额留比赛备用，再往外的留钱包。`buyIn == null` 取
  `min(totalChips, bankroll)`。游客的「钱包」是设置项 `totalChips` 的虚拟额度；AI 整份额度都算比赛筹码
  （`joinAi` 传 `totalChips` 作带入），这样 `autoTopUpAi()` 不用动。
- `pay()` 扣桌上、累 streetBet 与 handBet，扣到 0 自动转 ALL_IN。
- `win()` 直接加桌上（不算钱包；`seatUpdates` 和 `saveSeats` 在两局之间把 `goldChips()` 写回账号）。
- `topUp/cashOut` 只在两局之间（`ensureBetweenHands`）可调、只在桌上 ↔ 比赛备用之间转，且桌上不能跌破 `minBuyIn`；
  手动补码只能使用备用，回收金额必须等于桌上超过 maxBuyIn 的部分。
- 局中可预约本手结算后调整筹码，手数必须一致，后一次预约替换前一次。牌桌「预约筹码」面板只给两个预设按钮：
  「预约到 minBuyIn」（`TOP_UP`，只补不回收）和「预约到 maxBuyIn」（`ADJUST`，低于目标补、高于目标回收差额到目标）。
  再点一次已预约的按钮 = 取消预约（`CANCEL`）。朋友局本手结果保留期间才到达的两档预设按结算后筹码立即处理，禁止跨手。
  结算时先处理离桌赔付，再执行一次预约。朋友局实际参赛者桌上归零时自动补至 minBuyIn。
  预约补码与归零补码优先用备用，不足部分从钱包追加并计入累计带入。余额不足时不做部分划转。
- **追加带入** `PokerTable.rebuy(playerId, amount)`：局间从钱包再拿一笔进比赛备用，`totalBuyIn += amount`。
  `POST /api/tables/{id}/chips/rebuy`，错误：「钱包金币不足」「必须大于 0」。
- **钱包只在真缺钱时才露面**（2026-11-29 UX 收敛）：
  - 后端：`TableViews.TableView.from()` 只在 `WAITING / SHOWDOWN` 给本人下发 `walletChips/goldChips`，
    牌局进行中一律 null —— 对局中不暴露钱包金额。
  - 前端：`chips.js` 的 `needsRebuy(table, player)` 是唯一判据 —— 桌上筹码 < `minBuyIn`
    **且** 桌上 + 比赛备用也补不到 `minBuyIn` 才算真缺钱；备用还够就只需要「补码」。
  - 筹码面板里**平时不显示钱包金额**；「追加带入」菜单只在 `needsRebuy` 为真且钱包有钱时才渲染。
    `suggestedRebuy()` 同样先过 `needsRebuy`，不缺钱就返回 0。
- 管理后台只读展示账号筹码，保存昵称或登录码时保留当前余额。
- 边池按 handBet 分层，每层由达到该层且未弃牌的玩家争夺。锦标赛大盲前注计入主池。双牌面拆分见 §3.8。

### 3.3.1 本局试算（整场清算）
- **基准**：`PlayerState.totalBuyIn`（累计带入 = 入座带入 + 之后每次追加带入），
  整场盈亏 = `totalChips - totalBuyIn`（只看带上桌的，钱包不参与）。追加带入不算输赢；补码/回收只在桌上与备用之间转，也不影响基准。
- **只有创建人能开关**：`PokerTable.ownerPlayerId` 在第一个 `addPlayer` 时记下；
  `setSettlementOpen()` 非创建人调用抛 `IllegalStateException`。打开后 `TableView.settlement` 非 null，
  `canSettle` 只对创建人为 true，前端据此决定「按钮给谁看、面板给谁看」。
- **算法** `domain/SettlementCalculator`：AI 收不了转账，把 AI 的净盈亏并入房主后再算；
  然后把净额切成尽量多的**零和小组**（人数 ≤ 6，枚举所有划分取最优），
  一个 k 人小组只需 k-1 笔转账，所以小组越多笔数越少；组内用「最大债主配最大债户」摊平。
- 约定 `net > 0` 应收钱、`net < 0` 应付钱，转账执行完每人 本金 + 盈亏 已兑现、彼此不再相欠。

### 3.3.2 摊牌与朋友桌 72 亮牌规则
- **两种结束方式必须区分**：`showdown()`（真摊牌，比过牌）设 `comparedShowdown = true`；
  `awardUncontested()`（其他人都弃了）设 `comparedShowdown = false`。
- **底牌可见性**（`TableViews.TableView.from()`）：自己永远看得见；`revealed()` 为 true 的人公开；
  只有 `phase == SHOWDOWN && comparedShowdown && status != FOLDED` 才自动亮。
  无人争抢时，只有已开启 72 游戏且满足互付条件的朋友桌会按规则亮出赢家的异花 72。其余情况由赢家决定。
- **主动亮牌**：朋友桌每手结束后，仍持有两张未公开底牌的人均可自愿亮牌，包括弃牌者。私人桌仅限无人争抢的赢家。
  `showCards(playerId, token)` 校验 token，无权亮牌时抛 `IllegalStateException`。亮牌后写进
  `revealedPlayerIds`，所有人立即可见，`canShowCards` 随之变 false。`start()` 时清空。
- 结果窗口由服务端 showdownHoldUntil 决定。普通结果保留 5 秒，跑两次保留 10 秒，锦标赛快进时保留 600 毫秒。客户端用 serverTime 校时，具体开局条件见 §5.2。

- 无人争抢时 `showdownBestCards` 为空 → 不做赢牌高亮（公共牌都未必发全，不要事后补算 bestFive）。
- 摊牌消息由 PokerTable.showdown 按池和轮次拼接，使用 best.category().label()。双牌面回放读 lastHand.boards 与 awards，不能用第一组公共牌推算两次赢家。

### 3.4 认证三件套
- **牌桌内**：REST 用 playerId + reconnectToken，查询传参数，命令传请求体。STOMP 按桌订阅，不把座位凭证放进广播。
- **账号**：`accountId + accountToken`（请求头 `X-Account-Token`），用于跨牌桌的现金/战绩；落盘时用 `token()` 校验，`loginCode` 用 SHA-256 散列存盘，明文只在生成/重置时返回一次。
- **管理员**：`X-Admin-Token` 请求头；后端用 `MessageDigest.isEqual` 防时序攻击；口令来自 `poker.admin-token`（由 `POKER_ADMIN_TOKEN` 环境变量提供，未配置时管理端返回 401）。

### 3.5 实时推送协议
- 客户端订阅 `/topic/tables/{tableId}`。
- 服务端只会发两类消息：
  1. `TableEvent{tableId, version, type="TABLE_UPDATED"}` → 客户端拉全量
  2. `TableEvent{..., type="EMOTE", playerId, nickname, emoteId, text, targetPlayerId}` → 客户端按座位展示气泡、朗读或播放道具动画
- 表情冷却 1.2s/玩家（`EMOTE_COOLDOWN_NANOS`）。
- 牌桌被管理员删除时广播 `version = -1`，前端应停止轮询并退出房间。

### 3.6 一回合内的状态机时序

下面是一手牌的完整生命周期，含真人 + AI 混合场景。

```
   [客户端]                   [TableService]                 [PokerTable]                  [STOMP /topic]
       │                            │                              │                              │
       │ POST /tables/{id}/start    │                              │                              │
       ├───────────────────────────▶│ table.start(playerId)        │                              │
       │                            ├─────────────────────────────▶│ handNumber++                 │
       │                            │                              │ phase = PRE_FLOP             │
       │                            │                              │ 发底牌 → 收盲注             │
       │                            │                              │ setCurrentTurnSeat(...)      │
       │                            │ finishUpdate()               │                              │
       │                            │ publish(tableId)             │                              │
       │                            ├──────────────────────────────┴─────────────────────────────▶│ TABLE_UPDATED v=1
       │ ◀───────── TableView ─────────┤                                                       │
       │                            │                              │                              │
       │ POST /tables/{id}/actions  │                              │                              │
       │ {type:"RAISE", raiseTo:60}  │                              │                              │
       ├───────────────────────────▶│ table.act(playerId, ...)     │                              │
       │                            ├─────────────────────────────▶│ 校验合法性                   │
       │                            │                              │ 若全部跟注 → advanceStreet() │
       │                            │                              │ 若只剩 1 人 → awardUncontested│
       │                            │ finishUpdate()               │                              │
       │                            │ publish(tableId)             │                              │
       │ ◀──── TableView ──────────┤ ├──────────────────────────────┴─────────────────────────────▶│ TABLE_UPDATED v=2
       │                            │                              │                              │
       │     ... (多轮 ...          │                              │                              │
       │  advanceStreet 推进到 RIVER)                              │                              │
       │                            │ showdown() / awardPot()      │                              │
       │                            │ phase = SHOWDOWN             │                              │
       │                            │ finishHand()                 │                              │
       │                            │ seatUpdates() + saveSeats()        │                              │
       │                            │ publish(tableId)             │                              │
       │ ◀──── TableView ──────────┤ ├──────────────────────────────┴─────────────────────────────▶│ TABLE_UPDATED v=N
       │                            │                              │                              │
       │ POST /tables/{id}/start    │  (下一局开始，handNumber++)   │                              │
```

关键点：

- **AI 行动节奏**：expireTurns 固定延迟 500 ms。普通 AI 至少等待 750 ms，锦标赛通常等待 300 ms。快进跳过等待，每桌连续决策约 200 ms 后停止追加动作。
- **每次行动单独广播版本**：在牌桌锁内复制决策上下文，锁外调用 `aiStrategy.decide`。重新进入锁后核对牌桌实例、版本和行动人，丢弃过期结果。前端从个人视图的 `lastAiAction` 读取动作和金额。
- **`seatUpdates` 和 `saveSeats` 在指令收尾时执行**：只有 SHOWDOWN / WAITING 才把余额写回账号（手牌进行中 `totalChips` 不含底池投入，写盘会在重启时丢掉底池里的钱）；只有 SHOWDOWN 才为参加了本手的玩家记录战绩。预约离桌的玩家先结算，之后释放座位，最后广播；战绩按牌桌和手数去重。 锦标赛走独立报名和奖金事件，不写普通逐手战绩。

### 3.7 错误响应统一格式

`ApiExceptionHandler` 把三类异常都转成 HTTP 400：

| 异常 | 来源 | 响应 |
|---|---|---|
| `TableAccessException` | `authenticate()` / `requirePlayer()` / `withTable()` | `{ message, timestamp, code }` |
| `IllegalArgumentException` / `IllegalStateException` | 领域校验（下注、筹码、阶段） | `{ message, timestamp, code: null }` |
| `MethodArgumentNotValidException` | Bean Validation | `{ message: "字段: 原因", timestamp, code: null }` |

```json
// 普通校验错误
{ "message": "还没轮到你行动", "timestamp": "2026-09-12T09:53:21.123Z", "code": null }

// 牌桌身份错误（前端据此退出房间）
{ "message": "牌桌已关闭，请选择其他牌桌", "timestamp": "2026-09-13T02:41:03.221Z", "code": "TABLE_CLOSED" }
```

`code` 只有三个取值，**只在这些情况下前端才主动退出牌桌**：

| code | 触发点 | 前端行为 |
|---|---|---|
| `TABLE_CLOSED` | 牌桌已被删除，或操作时发现 `tables.get(id) != table` | 回大厅，提示"牌桌已关闭" |
| `SEAT_LEFT` | `requirePlayer()` 找不到该座位（已结算离桌） | 回大厅，提示"筹码与战绩已保存" |
| `INVALID_SESSION` | `authenticate()` 的 `reconnectToken` 不匹配 | 回大厅，引导从账号恢复座位 |

`AdminController.authorize()` 单独抛 `ResponseStatusException(401)`，**不带 body**。

### 3.8 朋友局与普通 AI 桌的可选玩法

- 建桌时 autoClose 和 runTwice 在前端默认勾选，HTTP 省略字段也默认开启。私人桌禁用两项。自动关桌从 createdAt 算起满 12 小时，等 WAITING 或 SHOWDOWN 时统一申请离桌，走正常结算和清理流程。不能直接删除进行中的牌桌。
- PokerTable.advanceStreet 在河牌前、可继续行动者不足两人且仍有至少两人争池时检查投票。有效底池为 pot 减去本手最高投入与次高投入之差，必须严格大于 60 × bigBlind。恰好 60 BB、河牌已发完或仅剩一人均不投票。
- 只有争池者能看到 runVote（deadline、pot、agreed、required、canVote）。5 秒内全员同意才跑两次，任一拒绝或超时跑一次。请求绑定 handNumber，重复投票不重复计数。重连按服务端截止时间恢复。
- 两次共用已发公共牌，从同一副牌连续补齐。主池、边池分别对半分，奇数多出的 1 枚给第一次。lastHand.awards[].run 为 0（普通）、1 或 2。两轮只记一手，按罚金和补码前的净额判胜平负。鱿鱼标记按两轮主池获胜份额合计，唯一领先才发，平分按比例计，忽略奇数筹码影响。

#### 朋友局趣味称号

- 仅朋友局的 `TableView.players[].honors` 提供本桌公开计数。AI 桌和锦标赛为 null。请求与账号数据不变。计数跟随 PlayerState 的 TableForm，换座、重连及 SQLite 恢复保留，结算离桌后不继承。旧快照缺字段时从零累计，不回放旧牌。回退旧服务前需处理新版活动桌快照，旧版严格反序列化无法识别新增字段。
- `PokerTable.finishHand` 只在结算时记一次。rivers 为单牌面摊牌时，转牌严格落后于至少一位最终争池者、河牌独赢主池。steals 为本街最后主动提高下注且其余人全弃，不检查暗牌。allIns 只含主动操作导致的全押，包括跟注，不含强制盲注和前注。bestGain 为鱿鱼、72 及预约调整前的最高单手净赢。
- bombs 取炸弹手主池份额唯一领先者，跑两次合并计算。sevenTwos 取实际触发 72 互付的赢家。squids 在 resolveSquidRound 时为每名鱿鱼计一次，不重复计补赔。称号无额外奖励，不参与任何结算。
- `friendTitles.js` 根据在桌玩家的累计值评选，达到门槛的最高者并列。偷鸡至少 2 手，全押至少 3 手，鱿鱼至少 2 轮，单手净赢至少 10 BB，其他至少 1 手。皇冠中展示全部，座位按规则顺序显示一个，原 form.title 兜底，行动和胜者优先。回归见 FriendTitlesTest、BombPotTest、SqliteRecoveryTest、friendTitles.test.js 与 PokerRoom.test.js。

#### 炸弹底池

- 建桌请求、TableSummary 和 TableView 的 `bombPot` 为可选对象。未传、null 和旧快照均关闭。仅朋友局和普通 AI 桌可用，禁止入座后修改。字段 `interval` 为 1–100 手，界面提供每手、每 3、5、10、20 手。`blinds` 为每人 1–10 BB，界面初选每 10 手投入 5 BB。入座前展示条款。
- `isBombHand()` 按本桌手号判断，第 N、2N、3N 手触发。按常规轮庄并发两张底牌，用 `postForcedBet` 从每个本手玩家桌上收取前注，不另收大小盲。筹码不足即全押。计入 handBet、清零 streetBet，不纳入锦标赛 antePot，保证短筹码的边池上限正确。
- 烧一张牌后发出同一组翻牌，庄家左侧首位可行动者先行动，起注 1 BB。若不足两人可行动，沿用 advanceStreet 的全押流程。投票跑两次时共用翻牌。结算、鱿鱼、72 互付、补码沿用现有流程。恢复快照时不重复收取前注。
- 回归用例见 BombPotTest、SqliteRecoveryTest、lobby.test.js、Lobby.test.js 和 PokerRoom.test.js。

#### 72 游戏和视觉提示

- 建桌请求、TableSummary 和 TableView 使用 `sevenTwoBB`。省略或 0 表示关闭，仅朋友桌可选每人 1–10 BB，界面初选 2 BB。入座前显示金额和自动亮牌条件。已有座位时不得修改。
- `finishHand` 在发放鱿鱼标记和结算罚金后调用一次 `settleSevenTwo`，之后再处理预约和归零补码。主池份额唯一最高者持不同花色的 7 和 2 时自动公开两张牌。无人跟注也适用，跑两次合并份额，平分、只赢边池和退回筹码均不触发。
- 其他拿到两张底牌的玩家包括弃牌者，用桌上和备用筹码支付，上限为各自现有的本场筹码。中途入座者免付。72 不动钱包、不计欠款、不增发筹码。赢家实收必须等于所有付款之和。`lastHand.sevenTwo` 含 winnerId、nickname、total 和按玩家 ID 索引的 payments，独立于 awards，复盘不保存底牌。净额包含互付，补码不计盈亏。
- 升级版的 `TableMoment.vue` 和 `spectacle.js` 只读取可见的牌面和服务器结果，按 50、100、200 BB 分档突出底池。结算提示仅在同一手进入 SHOWDOWN 时播放，不能延迟操作、改变派彩或在重连时重播。三连胜和五连败分别使用 form.streak 和 form.losses。

#### 升级版的立体发牌

- `PokerRoom` 的升级版手牌、公共牌和跑两次的现场牌面使用 `PlayingCard` 的 spatial 模式。外层保留原牌位，内层将正反面分开。暗牌只创建牌背和投影，不能把点数、花色或未公开牌面放入 DOM。简洁版、复盘和行动栏仍用原牌面。
- `tableMotion.js` 使用实际发牌位置和牌桌缩放比例，`cardMotion.js` 分别生成平移、转动和桌面投影。翻牌同时收到三张时，沿第二个牌位整体翻面再摊开，普通翻牌共 730 ms，全押发牌 440 ms，在胜率更新前结束。跑两次只处理当前行。换手、断线和卸载沿用 reset 清理。遵循减少动态效果，重连、快进和暂停时不补播。
- 河牌时序仍由 `river.js` 控制，底池不足 40 BB 时跳过增强河牌动画。CSS 的 cover 阶段 1300 ms，face 落桌 480 ms，双牌面逐次揭晓。保留跳过按钮与原倒计时，不能提前显示牌面和赢家。检查 cardMotion.test.js、river.test.js 和 PokerRoom.test.js。
- `riverSurface.js` 在空闲时准备一个 WebGL 画布，只覆盖正在翻转的河牌。曲面跟随 CSS 动画的 currentTime，cover 只上传本地牌背，face 才从已公开的牌面生成纹理。切换阶段、跳过或卸载时移除画布。设备资源不足、WebGL 不可用、丢失上下文或连续 4 帧间隔超过 50 ms 时沿用 CSS 动画，不重新计时。减少动态效果时不初始化。AA 被破与河牌逆转同时触发时共用提示。

#### 升级版的手动搓牌和行动反馈

- 本机偏好 `poker.peek` 默认为 direct，只有升级版启用 hold 时才盖住本人的两处手牌。每手第一次看清两张前隐藏牌型、AI 胜率、策略和建议按钮。换桌、换人、换手或切换模式时重置。全押对决公开牌面和 SHOWDOWN 以当前可见快照为准。简洁版不受此偏好影响。
- `HandPeek.vue` 只在本人有两张已知底牌且可操作手牌时挂载。按住约 630 ms 或上滑 70 px 可依次掀开两张牌。键盘支持空格或回车。离开页面、失焦、断线、换手和中断手势时收起。切勿持久化牌面或暂停行动计时。减少动态效果或画布不可用时，按住直接查看。搓牌声和短震动分别沿用牌桌音效和行动提示。
- `tableFeel.css` 与本地 table-grain.svg 仅用于升级版。过牌双击提示避让牌位和底池，弃牌先合拢再以牌背离桌。动作只根据同一手前后状态判定，缺少上个行动人或存在跟注差额时不推断过牌。回归见 handFeel.test.js 和 PokerRoom.test.js。

#### 升级版的桌面光影与拟音

- `feltLight.js` 读取当前展示的牌桌。以椭圆桌布为坐标系，实测行动位、当前河牌或已公布的独赢座位。跑两次只照亮当前行，平分时光线回到桌心。位置仅在目标或布局变化时更新，使用 CSS 过渡。反光和阴影不接收点击。检查 feltLight.test.js。
- `tableFoley.js` 使用本地 `assets/table-foley.mp3`。这是由原创拟音剪辑混合的单声道文件，9 段切点以秒计，改素材需同步 cuts。首次在升级版桌面交互后复用 AudioContext，按需加载并解码一次。加载期间或失败时不排队、不阻塞。使用独立增益节点，关闭背景音乐不影响拟音。
- `poker.audio.table` 缺省沿用原 `poker.audio.effects` 偏好，未设置时默认开启。之后「牌桌音效」控制拟音和 200 BB 提示，「行动提示」单独控制倒计时和震动。音量为零、关闭音效、离桌或切后台需取消待播拟音。
- `tableMotion.js` 只在公开状态发生变化时触发拟音。发底牌每轮至多 3 声，8 BB 起使用重筹码声，同一批弃牌、归池或同一时刻派彩各合并成一声。翻牌时省略同帧弃牌声。切换牌面、跳过、换手或断线时清理未播片段。简洁版、减少动态效果、暂停和快进不播放这些拟音。回归见 audio.test.js、tableFoley.test.js 和 PokerRoom.test.js。

#### 全押对决与电影特写

- 原河牌动画和全押对决各有 40 BB 门槛。普通进入河牌街看本手实时 pot，仍有下注时不展示对决胜率。朋友局全押对决要求同手进入 SHOWDOWN、至少一名争池者为 ALL_IN、没有行动人、行动截止时间或待决投票。只有服务端 runOutBoard 能写入 lastHand.runoutFrom（0、3、4），标明下注结束的街次。至少两名 contenders 均须在座、未弃牌且底牌完整公开。仅有大额下注、全押未跟或河牌圈正常摊牌均不满足。
- 用 awards 中所有非 refund 的金额相加计算有效总底池，含边池。单牌面朋友局的 lastHand.pot 可能含返还，双牌面已扣返还，不能再减一次。仅显示主池理论份额，平分按人数分摊，奇数筹码、边池和实际派彩由服务端决定。筹码和上手复盘保持原始数据。
- 从锁定街次开始，仅使用已亮出的争池者底牌和本轮可见公共牌，翻牌前固定 4000 次模拟，翻牌、转牌枚举剩余组合。转牌实际牌力落后者仅统计能独赢主池的胜张，单挑最多列三张候选，河牌翻开后才显示逆转。第二轮只额外排除第一轮已经亮出的非共用牌。不得以未来牌、烧牌或弃牌者底牌修正概率。牌面冲突或公开信息不全时取消对决。
- 升级版朋友桌和 AI 桌复用 `river.js` 的对决窗口。`duelScene.js` 只接收当前展示的玩家、公共牌和 duel，不能从真实终局、下一轮或 winner 推断结果。单挑以本人为近端，旁观按原顺序。双方共用双色主池胜率条，按原顺序将首位百分比保留一位小数，另一方取补数，实际计算和派彩不变。三人及以上保留原座位。换街时保留上一条已公开的进度，不显示新胜率、牌型和胜张。
- `duelScene.css` 在原座位上放大手牌。河牌正面开始翻入后的 160 ms 内仍使用转牌牌型，待 duel.complete 才显示结果。独赢高亮最佳五张，平分点亮所有分池者。跑两次只突出当前行。进入和退出时 `tableMotion.js` 清理未完成的动画。盖住河牌后 530 ms 播放一次合成的双心跳，复用 `tableFoley.js` 增益和取消逻辑，无额外音频请求。检查 duelScene.test.js、tableFoley.test.js、PokerRoom.test.js。
- 不延长原 5 秒或 10 秒结果窗口。预计播完后不足 500 ms 则直接给结果。跳过、断线、切后台、换手、简洁版或减少动态效果均不补播。回归检查 equity.test.js、river.test.js、PokerRoom.test.js，覆盖 39.9 / 40 BB、未跟注返还、平分、多人、双牌面、翻面前隐藏胜率和下一手切换。

#### 升级版的筹码堆

- `chipPile.js` 用 1000、500、100、25、5、1 拆分整数金额。旧 `chipStacks` 的 BB 估算只控制底池换零密度，面值乘数量之和必须等于金额。底池至多 3 堆各 6 层。座位前的静态下注和跟注推筹用 1 堆。加注尽量拆成 2–3 堆，间隔 38 ms。全押按层散开，至多 18 层，相邻层间隔 8 ms。常规归池、派彩等移动筹码不足 8 BB 用 1 堆，达到 8 BB 按底池规则拆分。超出部分在同面值层的 count 中合并。主池和各边池聚焦时，筹码堆与数字共用 potAmount。
- 升级版 2–9 人桌使用 `streetMovement`。handBet 增量和 streetBet 区分本街新下注与归池，最后一次跟注与换街同帧时合并归集。切街前读取原下注位置，SHOWDOWN 清除残留的本街标识，按 awards 各笔金额播放派彩或退回。每笔只显示一次金额，落点优先选在座位旁，按牌面、姓名、底池和显示时间重叠的金额避让。跑两次时，同一人第二轮主池和第一轮边池相隔 170 ms，需在 400 ms 的标签显示期内分开落位。重连、刷新、减少动态效果和快进不重播。旧版继续走 collectBetFlights。全部为前端展示，不能反写牌局或改变派彩。回归见 chipPile.test.js 和 PokerRoom.test.js。

### 3.9 双钱包与 AI 锦标赛

- AccountViews.Profile 和 AdminAccount 的 chips 是朋友局余额，aiChips 是私人 AI 普通桌及锦标赛共用余额。前端用 walletBalance 选余额。普通桌的 goldChips 只对应当前模式。一个账号跨模式也只能保留一个座位，先占座再读取余额，释放后重新读取。
- 旧账号保留原 chips。缺 aiChips 时，恢复中有活跃 AI 座位的账号沿用原余额，其余取当时设置的 totalChips。缺 tournamentEvents 按空列表处理。旧无收费信息的比赛不追扣、不补奖。
- 建桌传 privateTable=true 和 tournament，禁用鱿鱼、策略建议及普通补码。AI 自动填满剩余座位。淘汰赛只在手与手之间升盲，大盲另付最高 1 BB 前注。暂停用 pause，恢复时保留剩余时间。

| tournament | 人数 | 初始筹码 | 初始盲注 | 每级手数 |
|---|---|---|---|---|
| MAIN | 单桌 2–9 | 60,000 | 100/200 | 8 |
| TURBO | 单桌 2–9 | 3,000 | 15/30 | 4 |
| MAIN_900 | 900 人，maxPlayers 必须为 9 | 60,000 | 100/200 | 8 |

- MAIN_900 通过 TournamentField 模拟其他桌。tournament.field 提供排名、剩余桌数、均码、决赛桌及领先者。还有其他桌选手时真人弃牌可进入 fastForward，下一手重置。普通桌与锦标赛的筹码不可互换。
- 账号参赛需提交 accountId、accountToken 和 tournamentEntryFee，费用等于当前 defaultBuyIn。价格变化需重新确认，AI 余额不足拒绝。游客无账号扣奖。Tournament.View 的 entryFee 单独扣除，reward 为毛奖金，null 表示尚未定奖，0 表示无奖金。按桌 ID 加 `:ENTRY`、`:PRIZE` 去重，重试和恢复不能重复记账。
- Tournament.prizes 与 frontend/src/services/wallet.js 的 prizeBands 必须同步。单挑冠军全拿，3–5 人前二按 65% 和余款，6–9 人前三按 50%、30% 和余款。900 人第 1、2、3、4–9、10–45、46–135 名依次发报名费的 50、30、20、10、4、1.5 倍，整数向下取整。

## 4. REST 接口清单与示例

> 路径前缀 `/api`。错误统一格式：`{ message, timestamp, code? }`，HTTP 400。
> 所有"需要 playerId"的接口在 URL 或 body 中带 `playerId + reconnectToken`。
> 任何带 `accountId` 的接口通过请求头 `X-Account-Token` 校验。
> 示例统一用 `B=http://localhost:8080`（`application.yml` 的默认端口）。
> **本机若用 `SERVER_PORT` 覆盖端口，每个示例的 host 都要相应替换**（见 §8.2 / §13.1）。

```bash
B=http://localhost:8080          # 以下所有示例的基点
```

### 4.1 接口索引

| 方法 | 路径 | 鉴权 | 用途 |
|---|---|---|---|
| GET | `/api/settings` | 公开 | 全局金额规则 |
| GET | `/api/tables` | 公开 | 公开牌桌列表（不含私人桌） |
| POST | `/api/tables` | 可选账号 | 创建牌桌（创建者自动入座） |
| POST | `/api/tables/{id}/join` | 可选账号 | 加入公开牌桌（牌局进行中有空位也可，下一局参与） |
| GET | `/api/tables/{id}` | `playerId+reconnectToken` | 本玩家可见全量状态 |
| GET | `/api/tables/{id}/advice` | `playerId+reconnectToken` | 策略建议（仅普通私人 AI 桌） |
| POST | `/api/tables/{id}/reconnect` | `playerId+reconnectToken` | 重连，沿用原座位的 `reconnectToken` |
| POST | `/api/tables/{id}/start` | 座位凭证 | 朋友局限房主，传 handNumber、manual，见 §5.2 |
| POST | `/api/tables/{id}/cancel-auto-start` | 座位凭证 + handNumber | 房主取消本手自动开局 |
| POST | `/api/tables/{id}/run-vote` | 座位凭证 + handNumber + agree | 本手跑两次投票 |
| POST | `/api/tables/{id}/pause` | 座位凭证 + paused | 暂停或恢复锦标赛 |
| POST | `/api/tables/{id}/squid/settle` | 座位凭证 | 结清鱿鱼赔付 |
| POST | `/api/tables/{id}/actions` | `playerId+reconnectToken` | 提交下注动作 |
| POST | `/api/tables/{id}/leave` | `playerId+reconnectToken` | 结算离桌；局中预约本手结束后释放座位 |
| POST | `/api/tables/{id}/seat` | `playerId+reconnectToken` | 换座到空座位（只能两局之间） |
| POST | `/api/tables/{id}/chips/top-up` | `playerId+reconnectToken+amount` | 桌上补码（比赛备用 → 桌上），只能两局之间 |
| POST | `/api/tables/{id}/chips/rebuy` | `playerId+reconnectToken+amount` | 追加带入（钱包 → 比赛备用），累计带入同步加，只能两局之间 |
| POST | `/api/tables/{id}/chips/cash-out` | `playerId+reconnectToken` | 回收超出最高带入的部分至备用 |
| POST | `/api/tables/{id}/chips/plan` | `playerId+reconnectToken` | 本手预约，传 handNumber 和 action（TOP_UP/ADJUST 另传 target、CASH_OUT 或 CANCEL） |
| POST | `/api/tables/{id}/emotes` | `playerId+reconnectToken` | 发送快捷语音、表情或定向道具 |
| POST | `/api/tables/{id}/show-cards` | 座位凭证 | 以 canShowCards 为准，朋友局包括仍持有未公开底牌的弃牌者 |
| POST | `/api/tables/{id}/settlement` | `playerId+reconnectToken` | 本局试算开关（**仅创建人**），打开后所有人可见 |
| POST | `/api/accounts` | 公开 | 创建账号（首登拿到明文登录码） |
| POST | `/api/accounts/login` | 公开 | 用昵称 + 跨设备登录码换 session |
| GET | `/api/accounts/{id}` | `X-Account-Token` | 个人主页（筹码 + 三段战绩） |
| POST | `/api/accounts/{id}/login-code` | `X-Account-Token` | 重置/指定登录码（旧码失效） |
| GET | `/api/accounts/{id}/active-seat` | `X-Account-Token` | 查账号是否有保留座位（无则 204） |
| GET | `/api/admin/settings` | `X-Admin-Token` | 管理员读金额规则 |
| PUT | `/api/admin/settings` | `X-Admin-Token` | 管理员写金额规则 |
| GET | `/api/admin/tables` | `X-Admin-Token` | 管理员列出全部牌桌（含私人） |
| DELETE | `/api/admin/tables/{id}` | `X-Admin-Token` | 管理员强制删除牌桌 |
| GET | `/api/admin/accounts` | `X-Admin-Token` | 管理员列出账号（不含凭证） |
| PATCH | `/api/admin/accounts/{id}` | `X-Admin-Token` | 改昵称/登录码/映射名（均可省略） |
| DELETE | `/api/admin/accounts/{id}` | `X-Admin-Token` | 删除账号（在座时拒绝） |
| GET | `/actuator/health` | 公开 | Docker 健康检查 |

### 4.2 创建账号 & 登录

```bash
# 创建账号（首次用；明文 loginCode 只在这里返回一次）
curl -X POST $B/api/accounts \
  -H 'Content-Type: application/json' \
  -d '{"nickname":"TEST_A1B2C3D4_01"}'
```

```json
{
  "accountId": "aa787c68-3bfc-4ea5-a3e7-b7c8b41837d2",
  "accountToken": "0138e731-d5a7-4647-919e-9a170885a835",
  "loginCode": "JZXK-DEJX-PRWG",
  "profile": {
    "id": "aa787c68-3bfc-4ea5-a3e7-b7c8b41837d2",
    "nickname": "TEST_A1B2C3D4_01",
    "chips": 10000, "aiChips": 10000,
    "createdAt": "2026-09-12T10:12:51.731854600Z",
    "overall": { "hands": 0, "wins": 0, "ties": 0, "losses": 0, "netChips": 0, "winRate": 0.0 },
    "ai":      { "hands": 0, "wins": 0, "ties": 0, "losses": 0, "netChips": 0, "winRate": 0.0 },
    "human":   { "hands": 0, "wins": 0, "ties": 0, "losses": 0, "netChips": 0, "winRate": 0.0 },
    "recentHands": []
  }
}
```

```bash
# 跨设备登录（昵称 + 登录码，横杠/大小写都容忍）
curl -X POST $B/api/accounts/login \
  -H 'Content-Type: application/json' \
  -d '{"nickname":"TEST_A1B2C3D4_01","loginCode":"abcdefghijkl"}'
# → AccountSession（结构同创建账号的响应）
# 失败 → 400 {"message":"账号或跨设备登录码不正确","timestamp":"...","code":null}

# 个人主页（含最近 100 手）
curl $B/api/accounts/$ID -H "X-Account-Token: $TOKEN"
```

```json
{
  "id": "aa787c68-3bfc-4ea5-a3e7-b7c8b41837d2",
  "nickname": "TEST_A1B2C3D4_01",
  "chips": 10480,
  "createdAt": "2026-09-12T10:12:51.731854600Z",
  "overall": { "hands": 3, "wins": 2, "ties": 0, "losses": 1, "netChips": 480, "winRate": 0.6666666666666666 },
  "ai":      { "hands": 3, "wins": 2, "ties": 0, "losses": 1, "netChips": 480, "winRate": 0.6666666666666666 },
  "human":   { "hands": 0, "wins": 0, "ties": 0, "losses": 0, "netChips": 0,   "winRate": 0.0 },
  "recentHands": [
    {
      "id": "5f0c1e2a-...",
      "playedAt": "2026-09-12T10:40:02.114Z",
      "tableId": "f9966666-c9c8-4fef-a349-9bc6283aface",
      "tableName": "周末牌局",
      "handNumber": 3,
      "mode": "AI",
      "result": "WIN",
      "netChips": 320,
      "endingChips": 10480
    }
  ]
}
```

> `mode` ∈ `AI`（私人桌）/ `HUMAN`（公开桌）；`result` ∈ `WIN` / `TIE` / `LOSS`。平局不计入胜场，`winRate = wins / hands`。

```bash
# 重置登录码（旧码立即失效）—— 不带 body 或 loginCode 为空 → 随机生成
curl -X POST $B/api/accounts/$ID/login-code -H "X-Account-Token: $TOKEN"
# → {"loginCode":"NEWC-ODE1-2345"}

# 指定自定义登录码：4 位纯数字，或 12 位字母数字组合；大小写与横杠都容忍，被他人占用则拒绝
curl -X POST $B/api/accounts/$ID/login-code \
  -H 'Content-Type: application/json' -H "X-Account-Token: $TOKEN" \
  -d '{"loginCode":"MYCODE123456"}'
# → {"loginCode":"MYCO-DE12-3456"}   12 位展示形态与随机码一致，登录时横杠可有可无

curl -X POST $B/api/accounts/$ID/login-code \
  -H 'Content-Type: application/json' -H "X-Account-Token: $TOKEN" \
  -d '{"loginCode":"1234"}'
# → {"loginCode":"1234"}   4 位数字码原样展示

# 非法 → 400 {"message":"跨设备登录码需要 4 位数字或 12 位字母数字组合",...}
# 12 位含符号 → 400 {"message":"跨设备登录码只能包含字母和数字",...}
# 冲突 → 400 {"message":"该跨设备登录码已被其他账号使用",...}

# 查账号是否还有保留座位 —— 有则 200，无则 204（无 body）
curl -i $B/api/accounts/$ID/active-seat -H "X-Account-Token: $TOKEN"
# 200 → SessionView（同 §4.3 建桌响应）；204 → 空 body
```

### 4.3 牌桌生命周期

```bash
# 1. 创建牌桌（可选附 accountId/Token 自动入座；私人桌可带 aiPlayers）
curl -X POST $B/api/tables \
  -H 'Content-Type: application/json' \
  -d '{
    "tableName":"周末牌局",
    "nickname":"TEST_A1B2C3D4_02",
    "accountId":"aa787c68-...","accountToken":"0138e731-...",
    "maxPlayers":2,"privateTable":false,"aiPlayers":0,
    "buyIn":2000
  }'
```

```json
{
  "playerId": "a60cf871-1eca-46bc-b193-5c19c883880c",
  "reconnectToken": "575afc13-15ff-4895-a622-e9e26ddefd9f",
  "table": {
    "id": "f9966666-c9c8-4fef-a349-9bc6283aface",
    "name": "周末牌局",
    "maxPlayers": 2,
    "privateTable": false,
    "totalChips": 10000,
    "minBuyIn": 1000, "defaultBuyIn": 2000, "maxBuyIn": 4000,
    "smallBlind": 10, "bigBlind": 20,
    "phase": "WAITING", "phaseLabel": "等待开局",
    "handNumber": 0, "pot": 0, "currentBet": 0, "minRaise": 0,
    "actionDeadline": 0, "actionTimeSeconds": 25,
    "pots": [],
    "message": "TEST_A1B2C3D4_02 加入了牌桌",
    "communityCards": [],
    "players": [
      {
        "id": "a60cf871-1eca-46bc-b193-5c19c883880c",
        "nickname": "TEST_A1B2C3D4_02",
        "seat": 0,
        "chips": 2000, "reserveChips": 8000, "totalChips": 10000,
        "streetBet": 0, "handBet": 0,
        "status": "SITTING",
        "ai": false, "dealer": false, "smallBlind": false, "bigBlind": false, "currentTurn": false, "canRaise": false,
        "honors": { "rivers": 0, "sevenTwos": 0, "bombs": 0, "steals": 0, "allIns": 0, "squids": 0, "bestGain": 0 },
        "winner": false, "bestCards": [], "cards": [], "leaving": false
      }
    ],
    "version": 1
  }
}
```

> **`chips` 是桌上筹码，`reserveChips` 是比赛备用，`totalChips` 是两者之和（本场比赛筹码）。** `buyIn` 是累计带入；`walletChips`/`goldChips`（钱包 / 当前模式总金币）只有本人拿到值，别人是 null；**且只在两局之间（WAITING / SHOWDOWN）下发，牌局进行中为 null**。

```bash
# 2. 公开桌：其他人加入
curl -X POST $B/api/tables/$TABLE_ID/join \
  -H 'Content-Type: application/json' \
  -d '{"nickname":"TEST_A1B2C3D4_03","buyIn":2000,"accountId":"...","accountToken":"..."}'
# → SessionView（结构同上，playerId/reconnectToken 换成 TEST_A1B2C3D4_03 的）
# 牌局进行中（PRE_FLOP…RIVER）也能入座，只要还有空位；返回的座位 status 是 SITTING，
# 本手不发牌不行动，下一局 start() 才开始参与。满桌 → 400 {"message":"牌桌已满",...}

# 3. 拉全量（每次 STOMP 推送后必调）——下面是开局打到翻牌后的部分字段
curl "$B/api/tables/$TABLE_ID?playerId=$PID&reconnectToken=$RT"
```

```json
{
  "id": "f9966666-c9c8-4fef-a349-9bc6283aface",
  "name": "周末牌局",
  "maxPlayers": 2, "privateTable": false,
  "totalChips": 10000, "minBuyIn": 1000, "defaultBuyIn": 2000, "maxBuyIn": 4000,
  "smallBlind": 10, "bigBlind": 20,
  "phase": "FLOP", "phaseLabel": "翻牌",
  "handNumber": 1,
  "pot": 60, "currentBet": 20, "minRaise": 20,
  "actionDeadline": 1789251913114, "actionTimeSeconds": 25,
  "pots": [60],
  "message": "翻牌",
  "communityCards": ["♠A", "♥9", "♦4"],
  "players": [
    { "id": "a60cf871-...", "nickname": "TEST_A1B2C3D4_02", "seat": 0,
      "chips": 1980, "reserveChips": 8000, "totalChips": 9980,
      "streetBet": 0, "handBet": 20,
      "status": "ACTIVE",
      "ai": false, "dealer": true, "smallBlind": true, "bigBlind": false, "currentTurn": true, "canRaise": true,
      "winner": false, "bestCards": [], "cards": ["♠K", "♠Q"], "leaving": false },
    { "id": "b71d982f-...", "nickname": "TEST_A1B2C3D4_03", "seat": 1,
      "chips": 1980, "reserveChips": 8000, "totalChips": 9980,
      "streetBet": 0, "handBet": 20,
      "status": "ACTIVE",
      "ai": false, "dealer": false, "smallBlind": false, "bigBlind": true, "currentTurn": false, "canRaise": false,
      "winner": false, "bestCards": [], "cards": ["??", "??"], "leaving": false }
  ],
  "version": 7
}
```

> - **`cards` 对他人永远是 `"??"`**（除非本人主动亮牌、触发 72 互付，或真摊牌比过牌且未弃牌）。这是防作弊的核心，前端必须按 `'??'` 渲染背面。
> - **`pots[0]` 是主池**；长度 > 1 才存在边池，UI 才显示"边池 1…"。
> - **`version` 单调递增**，客户端用它丢弃过期响应（见 §5）。

```bash
# 4. 断线后重连 —— 校验并返回现有 token
curl -X POST $B/api/tables/$TABLE_ID/reconnect \
  -H 'Content-Type: application/json' \
  -d "{\"playerId\":\"$PID\",\"reconnectToken\":\"$RT\"}"
# → SessionView（沿用原 reconnectToken）

# 5. 开始下一局（需满足 §5.2 的房主、筹码和取消状态检查）
curl -X POST $B/api/tables/$TABLE_ID/start \
  -H 'Content-Type: application/json' \
  -d "{\"playerId\":\"$PID\",\"reconnectToken\":\"$RT\"}"
# → TableView（同上）

# 6. 提交动作
curl -X POST $B/api/tables/$TABLE_ID/actions \
  -H 'Content-Type: application/json' \
  -d "{\"playerId\":\"$PID\",\"reconnectToken\":\"$RT\",\"type\":\"RAISE\",\"raiseTo\":60}"
# type ∈ {FOLD, CHECK, CALL, RAISE, ALL_IN}
#   CHECK/CALL 不带 raiseTo；RAISE 必须带 raiseTo；ALL_IN 忽略 raiseTo
# → TableView；非法动作 → 400 {"message":"最小加注至 40",...}

# 7. 预约离桌 —— 局中申请时 pending=true，本手结算后自动释放座位
curl -X POST $B/api/tables/$TABLE_ID/leave \
  -H 'Content-Type: application/json' \
  -d "{\"playerId\":\"$PID\",\"reconnectToken\":\"$RT\"}"
```

```json
// 局中申请 → 座位保留到本手结束；players[] 里该玩家 leaving=true
{ "pending": true, "table": { "...": "当前 TableView，leaving 标记为 true" } }

// 等待开局 / 摊牌后申请 → 立即结算，座位已释放
{ "pending": false, "table": null }
```

```bash
# 8. 局间补码 / 回收。回收只允许一次回到 maxBuyIn。
curl -X POST $B/api/tables/$TABLE_ID/chips/top-up \
  -H 'Content-Type: application/json' \
  -d "{\"playerId\":\"$PID\",\"reconnectToken\":\"$RT\",\"amount\":500}"
# → TableView；chips 500↑ / reserveChips 500↓，totalChips 不变

curl -X POST $B/api/tables/$TABLE_ID/chips/cash-out \
  -H 'Content-Type: application/json' \
  -d "{\"playerId\":\"$PID\",\"reconnectToken\":\"$RT\",\"amount\":1500}"
# → TableView；反向搬运。仅可回收 chips - maxBuyIn 的正差额

# 9. 发语音表情 —— 只广播事件，不改变牌桌状态
curl -X POST $B/api/tables/$TABLE_ID/emotes \
  -H 'Content-Type: application/json' \
  -d "{\"playerId\":\"$PID\",\"reconnectToken\":\"$RT\",\"emoteId\":\"nice-hand\"}"
```

```json
{
  "tableId": "f9966666-c9c8-4fef-a349-9bc6283aface",
  "version": 7,
  "type": "EMOTE",
  "playerId": "a60cf871-...",
  "nickname": "TEST_A1B2C3D4_02",
  "emoteId": "nice-hand",
  "text": "打得不错"
}
```

> `emoteId` 由 TableService.EMOTES 校验（16 条语音、10 个 face-* 表情、10 个 gift-* 道具）。仅道具需传 `targetPlayerId`，目标必须是同桌其他玩家。同一玩家 1.2s 内重复发送返回 400。

### 4.4 管理员接口

> 管理员登录密钥由环境变量 `POKER_ADMIN_TOKEN` 提供（`application.yml` 中默认值为空）；口令不对或缺失时所有管理端点返回 401（**不是** 403）。

```bash
# 读取金额规则
curl $B/api/admin/settings -H "X-Admin-Token: $ADMIN"
# → {"totalChips":10000,"minBuyIn":1000,"defaultBuyIn":2000,"maxBuyIn":4000,"smallBlind":10,"bigBlind":20}

# 更新（只影响之后新建的牌桌，现有牌桌保持原规则）
curl -X PUT $B/api/admin/settings \
  -H 'Content-Type: application/json' -H "X-Admin-Token: $ADMIN" \
  -d '{"totalChips":10000,"minBuyIn":1000,"defaultBuyIn":2000,"maxBuyIn":4000,"smallBlind":10,"bigBlind":20}'
# → 同结构；非法组合 → 400 {"message":"最低带入不能少于 20 个大盲",...}
# 落盘到 POKER_SETTINGS_FILE（properties，原子写）

# 列出全部牌桌（含私人桌）
curl $B/api/admin/tables -H "X-Admin-Token: $ADMIN"
# → [ {"id":"...","name":"周末牌局","playerCount":2,"maxPlayers":2,"aiCount":0,
#       "privateTable":false,"totalChips":10000,"smallBlind":10,"bigBlind":20,
#       "minBuyIn":1000,"defaultBuyIn":2000,"maxBuyIn":4000,
#       "phase":"FLOP","phaseLabel":"翻牌","createdAt":"2026-09-13T02:41:03.221Z"} ]

# 删除牌桌（在线玩家收到 version=-1 事件后自动退出房间）
curl -X DELETE $B/api/admin/tables/$TABLE_ID -H "X-Admin-Token: $ADMIN"
# → 204 No Content

# 列出账号（不含任何凭证：无 token、无登录码散列）
curl $B/api/admin/accounts -H "X-Admin-Token: $ADMIN"
# → [ {"id":"...","nickname":"TEST_A1B2C3D4_01","chips":9500,"aiChips":10000,
#       "createdAt":"2026-09-13T02:41:03.221Z","lastSeenAt":"...","hands":42} ]

# 改账号：nickname / loginCode / mappedName 均可省略，省略即保持不变
# mappedName 允许多个账号共用，空字符串清除。牌桌只返回 avatarInitial 首字。
curl -X PATCH $B/api/admin/accounts/$ID \
  -H 'Content-Type: application/json' -H "X-Admin-Token: $ADMIN" \
  -d '{"nickname":"TEST_A1B2C3D4_04","mappedName":"小明","loginCode":"ADMINSET1234"}'
# → {"account":{...同上...},"loginCode":"ADMI-NSET-1234"}
#   仅当本次设置了 loginCode 才回文明文（服务端只存散列），否则 loginCode 为 null
# 昵称重复 → 400

# 删除账号：账号仍在牌局中会被拒绝，需先让其离桌或删除牌桌
curl -X DELETE $B/api/admin/accounts/$ID -H "X-Admin-Token: $ADMIN"
# → 204 No Content
# 在座 → 400 {"message":"该账号仍在牌桌 <tableId> 的牌局中，请先离桌再删除",...}
```

### 4.5 TableView 关键字段含义

`GET /api/tables/{id}` 返回 `TableViews.TableView`，组件大部分计算依赖它：

| 字段 | 含义 |
|---|---|
| `phase` / `phaseLabel` | 当前阶段（WAITING/PRE_FLOP/FLOP/TURN/RIVER/SHOWDOWN）+ 中文标签 |
| `handNumber` | 本牌桌第几局；变化时前端重置筹码飞行基线 |
| `pot` | 当前桌上累计（不区分主/边池，详见 `pots`） |
| `pots` | 边池分层金额数组；`pots[0]` 始终是主池，长度 > 1 才存在边池 |
| `currentBet` | 本轮当前最高注码（决定跟注额） |
| `minRaise` | 最小加注增量（基于上一个加注尺寸） |
| `actionDeadline` | 当前行动截止毫秒时间戳（前端轮询计算倒计时） |
| `actionTimeSeconds` | 单回合总时长（固定 25） |
| `communityCards` | 公共牌；不足 5 张时按出现顺序铺 |
| `players[].cards` | 底牌明文或 `"??"`（规则见 §5） |
| `players[].streetBet` / `handBet` | 本轮已下注 / 本局已下注 |
| `players[].status` | SITTING/ACTIVE/ALL_IN/FOLDED/OUT |
| `players[].winner` / `bestCards` | SHOWDOWN 时赢家标记 + 5 张最优组合（无人争抢或双牌面时 `bestCards` 为空） |
| `showdownHoldUntil` | 每手结束后保留牌局的截止毫秒时间戳（真摊牌和无人争抢都有；无窗口时为 0） |
| `bombPot` / `bombHand` | 触发间隔与每人投入的 BB 数、本手是否为炸弹底池 |
| `sevenTwoBB` / `lastHand.sevenTwo` | 朋友桌每人支付的大盲数和上一手互付明细，未触发时明细为空 |
| `canShowCards` | 当前 viewer 是否有权主动亮牌，决定要不要渲染亮牌按钮 |
| `isOwner` | 当前 viewer 是不是牌桌创建人；公开桌的「开始下一局」只给 TA（见 §5.2） |
| `players[].leaving` | 已预约本手结束后离桌；不能自动开下一局 |
| `players[].timedOut` | 本手曾超时，AI 桌暂停自动下一局，手动开局后重置 |
| `version` | 全量状态版本，与 STOMP 版本一致；前端忽略旧版本和已离开牌桌的迟到响应 |

`POST /api/tables/{id}/leave` 复用 `PlayerCommand`（`playerId + reconnectToken`），返回 `{pending, table}`。等待开局或摊牌后立即结算离桌，`pending=false`、`table=null`；局中返回 `pending=true` 及当前状态，直到本手结算后释放座位。离桌不会中途删除玩家的下注或全押资格。最后一名真人离开时清理牌桌并发 `version=-1`。

牌桌访问错误的 `code` 语义见 §3.7。前端只对牌桌身份错误退出房间，普通下注校验错误仅提示；断线期间每 4 秒尝试拉取状态，恢复订阅或切回前台时丢弃旧轮询结果并立即同步。好友桌和等待 AI 行动的私人桌连续两次检查版本不变时也补拉快照。

### 4.6 关键校验

`Requests.CreateTable`：`tableName 1–30`、`nickname 1–16`、`maxPlayers 2–9`、`aiPlayers 0–8` 且 < `maxPlayers`、`buyIn 1..10_000_000`，**公开桌不允许 AI**。
`Requests.UpdateSettings`：`totalChips 100..10M`、`smallBlind 1..100k` 且 `bigBlind > smallBlind`、`minBuyIn ≥ 20*bigBlind`、`min ≤ default ≤ max ≤ totalChips`（`PokerSettings.validate()`）。
`AccountService.normalizeNickname`：1–16 字符；`normalizeLoginCode`：12 位去横杠/空格大写后等价。
自定义登录码额外要求 `requireCustomLoginCode`：去横杠大写后匹配 `\d{4}`（4 位纯数字）或 `[A-Z0-9]{12}`，且不能与其他账号的散列冲突；12 位存储/返回形态统一为 `XXXX-XXXX-XXXX`，4 位原样返回。随机生成仍是 12 位。服务端口径：明文只在「创建 / 重置 / 管理员改码」的响应里出现一次，`accounts.json` 只存 SHA-256（无盐）。

## 5. 前端模块分层

| 层 | 位置 | 约束 |
|---|---|---|
| API 客户端 | `services/api.js` | 所有请求走这里；15s `AbortSignal.timeout`；错误对象带 `status` + `code` |
| 纯逻辑 | `services/{rules,chips,tableView,tableEffects,cards,roomLayout}.js` | **零 Vue 依赖**、纯函数，便于 Vitest 单测 |
| 同步策略 | `services/tableSync.js` | `shouldApplyTable`（版本守卫）、`tableExitMessage`（code→文案）、`createTableRefresh`（单飞刷新） |
| 实时 | `services/socket.js` | `watchTable` 返回退订函数，组件 `onBeforeUnmount` 必须调 |
| 持久化 | `services/{session,account}.js` | localStorage；JSON 解析失败返回 null，**不要抛** |
| 视图 | `App.vue` + `components/*.vue` | `defineProps/defineEmits`，不直接 fetch、不直接读 storage |
| 状态机入口 | `App.vue` 的 `initialize` / `connectTable` / `applyTable` / `settleLeave` | 加载账户 → 设置 → 牌桌 → 自动重连 → 订阅 STOMP → 单飞刷新 |

### 前端重要约定

- **手牌胜率**在 AI 私人桌与 AI 锦标赛默认勾选。建桌和局内设置共享本机偏好 `poker.showEquity`，不写入牌桌快照。仅显示本人的估算值。弃牌、局间、断线、暂停、快进及发牌揭晓期间隐藏，全押对决继续使用独立的 EquityPanel。
- 发牌时按玩家 ID 标记 PlayerView.dealer、smallBlind、bigBlind。双人局庄位兼小盲，炸弹手只显示庄位。旧快照沿用 dealerSeat，下一手补齐盲位。
- `services/river.js` 仅在底池达到 40 BB 时播放增强河牌动画。进入河牌街用实时 pot，直接摊牌按同手非返还派彩合计，缺少派彩时跳过全押对决，普通河牌旧复盘回退到同手 lastHand.pot。沿用本手 bigBlind，朋友局全押对决还须满足上文的摊牌条件。
- `services/handEquity.js` 仅根据本人两张底牌、可见公共牌及 ACTIVE / ALL_IN 对手数量计算。单挑河牌枚举 990 种组合，其余情况在本机做 4000 次随机范围模拟，平局按份额计算。对手真实底牌、烧牌与未发公共牌不得参与。普通 AI 桌轮到本人后优先使用当前版本的策略胜率。
- **响应式策略面板**仅在普通 AI 私人桌的对局中显示。只在真人行动时请求 `/advice`，锦标赛只在本地估算胜率，不提供行动建议。朋友桌调用 `/advice` 会 400。
- **`currentTurn` 与服务端 `currentTurnSeat` 同步**：组件 watch `myTurn` 触发震动/声音；`handNumber` 变化时清空上局 `previousBets` 重新计筹码飞行。
- **底牌可见性**：`TableViews.TableView.from()` 在 `viewerId == player.id`、该玩家已 `revealed()`、或「真摊牌比过牌且 `status != FOLDED`」时才返回明牌，否则返回 `"??"`。前端 UI 必须按 `seat.player.cards[i] === '??'` 渲染背面。
### 5.2 谁掌握「开始下一局」

| | 公开桌 | 私人桌 |
|---|---|---|
| 按钮给谁看 | **只有创建人** | 所有未离桌玩家 |
| 自动开始 | 房主客户端在结果保留结束 5 秒后发起 | 勾选自动下一局后通常等 3 秒，快进等 1 秒 |

- 创建人 = 第一个入座的人（`PokerTable.ownerPlayerId`），下发为 `TableView.isOwner`。
  `canSettle()`（本局试算权限）复用的就是同一个归属，别再另写一份判定。
- **创建人离桌自动移交**：`removeLeavingPlayers()` 移除玩家后调 `handOverOwner()`。创建人走了（主动离开、
  管理员删号都走 `requestLeave` → 这里），交给 TA 座位顺时针的下一位真人（绕回最小座位），AI 不接手；
  桌上只剩 AI 时 `ownerPlayerId` 置 null（随后 `finishUpdate` 会关掉这张桌）。牌桌 `message` 会提示
  「X 离开了牌桌，Y 成为新的牌桌创建人」，新创建人的 `isOwner/canSettle` 随下一次状态拉取生效。
- 公开桌其他玩家可看到倒计时，不能代房主开局。截止时间为 showdownHoldUntil + 5000 毫秒，普通手约 10 秒，双牌面约 15 秒。仅旧状态缺少截止时间时使用相对计时。亮牌、刷新和短暂 busy 都不能重置倒计时。
- 结果保留期间隐藏开局按钮。房主取消后，以服务端 autoStartCancelled 和本地桌号、手号共同防止重连或其他设备自动开局。取消后必须 manual=true 且 handNumber 匹配才可手动开局。下一手清除取消状态。
- 主动亮牌由 canShowCards 单独控制。前端使用 rules.showdownHoldRemaining、clock.js 和 actionNow，私人桌另检查 canAutoStartNextHand。

- **`actionClock`** 服务端 25s 倒计时；前端 200ms 轮询 `actionNow`；≤5s 进入 `urgent` 触发滴答音与震动。超时后服务端自动 CHECK/FOLD，客户端会收到新版本。
- **跨设备登录**：登录码可为 4 位数字或 12 位字母数字，12 位展示为 `XXXX-XXXX-XXXX`（仅展示用），存储时去横杠大写。复制按钮使用 `navigator.clipboard.writeText`，失败需 toast 提示。
- 朋友局只要有未离桌的真人桌上筹码为零，前端 `canStart` 与服务端 `PokerTable.start` 都阻止手动和自动开局，等待补码或离桌。私人桌沿用补码确认规则。
- **STOMP 重连**：`socket.js` 内部 `reconnectDelay=2000`，`onStompError`/`onWebSocketClose` 会把 `connected` 置 false，UI 显示"正在重连"。

### 5.1 一次状态变更的完整链路

新增任何"会改变牌桌状态"的前端操作，必须走完这条链，否则会出现**旧状态覆盖新状态**的竞态：

```
用户点击 → App.vue 调 api.xxx() → 拿到最新 TableView
        → applyTable(latest)
             ├─ shouldApplyTable(table.value, latest)   // 版本守卫：latest.version >= current.version 且 id 相同
             ├─ 检查 players 里还有没有自己              // 没有 → finishLeaving(SEAT_LEFT 文案)
             └─ table.value = latest; tableSynced = true
        → loadAdvice() / phase===SHOWDOWN 时 loadAccountProfile()

同时 STOMP 推来 TABLE_UPDATED → refresh()
        → tableRefresh.request()   // 单飞：正在进行时只置 again=true，结束后补跑一次
        → 同样经 applyTable() 的版本守卫
```

三条铁律：

1. **任何来源的 TableView 都要过 `applyTable`**，不要直接 `table.value = x`。
2. **`connected` 要同时满足 WebSocket 已连 且 至少同步过一次**（模板里绑的是 `connected && tableSynced`），否则 UI 会显示"实时在线"但数据是旧的。
3. **收到 `version == -1` 事件**：`socket.js` 会自行停订阅并回调 `onClosed`，`App.vue` 据此提示"牌桌已关闭"或"已结算离桌"（区分依据是 `leavingTableId` / `player.leaving`）。

## 6. 数据持久化与配置

设置 `POKER_DATABASE_FILE` 启用单实例 SQLite，部署与回退要求见 README。未设置时沿用下表默认配置。
`GameStore` 的 accounts 按账号保存含战绩的 JSON，active_tables 按牌桌保存内部快照，chip_ledger 记录账号余额增减。
普通牌局指令在牌桌锁内生成快照，余额、战绩、流水和牌桌写入同一事务后才广播。失败恢复上次已提交快照。
牌堆与玩家状态采用专用字段编解码器，clock 和 deckFactory 是运行时依赖。切勿把内部快照直接返回客户端。
GameStore 的 SCHEMA 为 2，v1 升级为 chip_ledger 增加 wallet，历史流水标 LEGACY，新流水区分 HUMAN 和 AI。核对待处理钱包事件恢复及快照兼容性，运行 SqliteRecoveryTest 与 WalletIsolationTest。重启恢复时行动者至少保留 10 秒，不能缩短原本更长的剩余时间。

| 文件 | 内容 | 写入位置 | 备注 |
|---|---|---|---|
| `accounts.json` | 全部账号 + 历史 100 手战绩 | `STATE_DIRECTORY/accounts.json` 或 `data/accounts.json` | JSON 原子写（先 .tmp 再 ATOMIC_MOVE） |
| `settings.properties` | totalChips/min/default/max/smallBlind/bigBlind | `POKER_SETTINGS_FILE` 路径 | Properties 格式，原子写 |
| 牌桌状态 | 无 | 进程内 `ConcurrentHashMap<UUID,PokerTable>` | 重启清空 |
| 玩家聊天/表情 | 无 | 无 | 仅实时广播 |

环境变量（`compose.yml` 已默认）：`SERVER_PORT=8080`、`POKER_ALLOWED_ORIGINS=http://localhost:8088`、`POKER_SETTINGS_FILE=/var/lib/poker/settings.properties`、`POKER_ACCOUNTS_FILE=/var/lib/poker/accounts.json`、`POKER_DATABASE_FILE` 默认空。管理员口令需另行注入 POKER_ADMIN_TOKEN。Docker 镜像以 `poker` 非 root 用户运行，宿主挂载 `poker-data` 卷即可持久化。

## 7. 代码变更的测试策略与命名

- 后端 JUnit 5 + AssertJ，文件以 `Test.java` 结尾，镜像放置在同包测试目录（`backend/src/test/java/com/example/poker/...`）。
- 领域测试用 `PokerTable` 包内构造函数（`Supplier<Deck>` 注入）做确定性测试。`service` 测试用 `TableService` 的测试构造器，绕开 Spring。
- 前端 Vitest + jsdom，测试文件 `*.test.js` 与被测代码同目录。`npm test -- --passWithNoTests`、`npm run build` 必须通过才能合入。
- 代码提交前需 `cd backend && mvn clean verify` 与 `cd frontend && npm ci && npm test -- --passWithNoTests && npm run build` 全绿。
- 回归重点见 RunTwiceTest、TournamentTest、WalletIsolationTest、SqliteRecoveryTest、PokerTableWalletTest 和前端 wallet.test.js、rules.test.js。对照基线检查用例，禁止为加速删减测试。

### 7.1 测试账号命名与即时清理（强制）

- 手工、自动化、联调和冒烟测试创建的账号，昵称统一用大写 `TEST_` 前缀。格式为 `TEST_<8位随机十六进制批次号>_<两位序号>`，例如 `TEST_A1B2C3D4_01`，共 16 个字符。每次运行生成新批次号，改名测试也保留前缀。示例昵称仅供说明，不可跨次复用。
- 创建前确认隔离环境可清理，见 §13.12。创建成功立即登记本次返回的 accountId 和昵称。禁止仅按前缀批删，禁止删除非本次创建的账号或关闭他人牌桌。
- **用完立即删除，不能留到下次运行。** 手工测试当场清理，脚本使用 finally 或 teardown，命令行脚本设置退出和中断清理。成功、失败、超时、取消都要执行。先离桌，若 pending=true 则等本手结算、座位释放，再按 ID 调用 DELETE /api/admin/accounts/{id}，确认 204 并从管理员列表复核该 ID 已消失。完全隔离的临时实例可在结束时立即销毁并确认专属数据目录已移除。
- 清理失败立即重试。强制终止导致未执行清理时，恢复后先按本次记录补清。仍有残留时标记测试收尾失败，报告未清理 ID 和原因，不输出凭证。交付时说明创建、已清理和剩余数量。

## 8. 本地开发与排错

```bash
# 后端（需要 JDK 17 + Maven 3.9+）
cd backend && mvn spring-boot:run    # 默认 8080
# 前端（另开终端，需要 Node.js 22+）
cd frontend && npm install && npm run dev   # 5173，代理 /api /ws
# 一键（需要 Docker 24+ 与 Compose v2）
docker compose up -d --build          # 8088
```

**CORS**：本地 `vite.config.js` 代理无需配 CORS；自托管需把访问域名加入 `POKER_ALLOWED_ORIGINS`。
**健康检查**：`/actuator/health`（仅暴露 health、info）。
**管理员口令**：默认空 → 管理端点全部 401。要启用就设 `POKER_ADMIN_TOKEN` 并在 UI 顶栏"管理"中输入。

### 8.1 本机已验证的工具链（参考）

本项目可在以下组合下冷启动通过（冒烟测试通过：`/actuator/health` UP + `POST /api/accounts` + `POST /api/tables` 全成功）：

- Windows 11（NT 10.0.26200），非管理员
- JDK: Adoptium Temurin 17.0.20.1 → `C:\Users\User\.tools\jdk\jdk-17.0.20.1+1`
- Maven: Apache Maven 3.9.9 → `C:\Users\User\.tools\maven\apache-maven-3.9.9`
- Node: 22.22.2（managed runtime）→ `C:\Users\User\.workbuddy\binaries\node\versions\22.22.2-3\`
- winget 可用但 JDK/Maven 用 winget 装失败（权限），改手动下载 zip 解压
- PowerShell `Out-File` 默认 GBK，中文响应会显示成 `?`；读取用 `Read` 工具拿到 UTF-8 原文

### 8.2 端口冲突的 workaround

在某些机器上即使 `8080` 没人监听，`mvn spring-boot:run` 启动也会随机选端口并踩到其他进程。已知占用：

- `23561`：WorkBuddy.exe（IDE 用，无法释放）
- 任何 IDE / Chromium 调试端口

绕过办法：**显式指定** `SERVER_PORT`（避开 8080 备用逻辑），并避免与本机其他进程冲突：

```bash
# PowerShell
$env:SERVER_PORT = "8090"
$env:POKER_ALLOWED_ORIGINS = "http://localhost:5173,http://127.0.0.1:5173,http://localhost:8088,http://127.0.0.1:8088"
cd backend
mvn -B spring-boot:run
```

前端 vite 默认端口 `5173` 通常可用；如被占用改 `vite.config.js` 的 `server.port` 后重启。

## 9. 已知待办与边界

- 两种存储模式均为单实例，**不支持水平扩容**。
- 普通桌使用建桌时的盲注，锦标赛按手数升盲。AI 决策见 PokerAiStrategy，真人建议见 PokerAdvisor。

- 私人桌创建参数 `aiProfile` 支持 `level`（EASY、STANDARD、ADVANCED）和 `style`（BALANCED、TIGHT、AGGRESSIVE、MIXED）。省略时使用标准均衡。
- 个人视图的 `myHandCategory` 只根据请求者自己的底牌和公共牌计算，禁止写入广播。
- 复盘只向参与该手的座位下发。只记录公开行动、公共牌、底池和结果，不写入底牌。
- 行动倒计时到 0 由服务端每 500ms 检查：无跟注金额则自动 CHECK，否则 FOLD；暂离与断线仍会计时。
- 发现 README 或手册与实现冲突时核对实际分支、调用路径和测试，按 §10 同步纠正。

## 10. 开发与提交规范（所有开发者及 AI 助手必读）

**测试账号按 §7.1 命名，用完立即删除并核验。每次提交前都必须检查 AGENTS.md。** 开工先核对当前分支与远端基线，保留其他人的未提交改动。提交前同时检查工作区、暂存区和相对基线的完整 diff。多人或多模型并行时，合并后再次核对。

- 新功能、业务规则、权限、默认值、时序、架构、API、数据结构、配置、构建或发布流程变化，必须在同一提交中更新对应章节。影响用户操作时同步 README。重要故障修复记录触发条件、正确行为和回归用例。
- 就地修正旧规则，交叉检查代码地图、接口表、示例、边界和排错说明。涉及余额、迁移或重启时检查旧数据兼容、幂等和回滚。禁止只追加一段新说明而保留冲突内容。
- 纯样式、内部重构或测试变更若不影响手册，可保持原文，在交付说明中写明判断依据。提交或 PR 说明列出文档章节、实际执行的检查、未验证项及部署影响。不可把待运行的 CI 写成已经通过。
- 纯文档变更核对源码、测试、路径、示例和章节引用，执行 git diff --check，按 §14 检查发布范围。代码变更执行 §7，另按影响范围补充以下验证。

1. 明确改动落在哪一层（领域 / 服务 / Controller / 前端 service / 视图）。
2. 若改领域规则，先写领域单测（`PokerTableTest` 系列）再改实现。
3. 若改前端交互，先在 `services/*.test.js` 加纯逻辑用例，再改组件。
4. 若改 API 形状，同步更新 `Requests/TableViews/AccountViews` 三个 record + 前端 `api.js`。
5. 若引入新环境变量，更新 `compose.yml` 的 `backend.environment` 与 `application.yml` 默认值。
6. CI 实际命令见 §14，改动发布脚本时运行 bash .github/scripts/test-release.sh。

> 具体某类改动要碰哪些文件、有哪些坑，见 **§12 改动 cookbook**；踩过的坑集中在 **§13 已知陷阱与排查**。

## 11. 调试与诊断

### 11.1 常见报错

| 状态码 | 触发条件 | 处理建议 |
|---|---|---|
| 400 `还没轮到你行动` | 当前 playerId 与 `currentTurnSeat` 不匹配 | 等 STOMP 推送新版本后用最新 `currentTurnSeat` |
| 400 `牌桌已满` | `players.size() >= maxPlayers` | 客户端把"入座"按钮 disable |
| 400 `座位已被占用` | 换座目标 `seat` 已被他人占用 | 前端空座位才可点，点击前已过滤已占座位 |
| 400 `座位号无效` | 换座目标 `seat` 超出 `[0, maxPlayers)` | 前端只渲染 `maxPlayers` 个座位 |
| 400 `只能在两局之间换座` | 手牌进行中调用换座 | 前端牌局进行中禁用空座位按钮 |
| 400 `比赛带入不能低于最低带入 X` | 入座 `buyIn < minBuyIn` | 大厅输入框 `min` 已是该桌最低带入 |
| 400 `账号可用筹码不足` | 入座带入 > 账号金币 | 大厅输入框 `max` 已是账号金币 |
| 400 `钱包金币不足` | 追加带入超过钱包 | 「追加带入」按钮按钱包上限禁用 |
| 400 `带入筹码必须在 X 到 Y 之间` | 违反 `PokerSettings.validate()` | UI 提示并 clamp 到范围 |
| 400 `账号已有保留座位` | 同一账号在别桌 | 先 `restoreAccountSeat()` 回到原桌 |
| 400 `私人牌桌不能从大厅加入` | 从大厅加入私人桌 | 原玩家恢复座位，其他玩家选择公开桌 |
| 401 `管理员口令错误` | `AdminController.authorize` 失败 | 设置 `POKER_ADMIN_TOKEN` 后重启 |
| 400 TABLE_CLOSED | 牌桌已关闭 | 退出牌桌并回大厅 |
| 400 INVALID_SESSION | 座位凭证不匹配 | 通过账号恢复座位，见 §3.7 |

### 11.2 日志与监控

- **健康检查**：`GET /actuator/health` → `{ "status":"UP" }`。Docker Compose 据此决定前端何时启动。
- **后端日志**：默认 `INFO`，Spring Web 与 STOMP 框架日志可在 `application.yml` 加 `logging.level.org.springframework.web.socket=DEBUG` 调试连接。
- **看牌桌内存状态**：临时方案：在 `PokerTable` 加 `toString()` 调试，或在 `TableService` 加 `/api/debug/tables/{id}`（**生产慎用，会泄露底牌**）。
- **前端调试**：`localStorage` 里 `poker.session` / `poker.account` / `poker.nickname` 是状态根；浏览器 console 的 `connect → onChange → fetch` 链路可直接断点。

### 11.3 典型排查流程

1. 客户端没刷新 → 看 STOMP `connected` 是否 true；用 `wscat -c ws://host/ws` 测裸连接。
2. 客户端显示 `version` 在涨但 UI 没变 → 检查 `App.vue:refresh()` 是否有未捕获异常。
3. AI 不动 → 检查定时任务 `expireTurns`、`aiReady`、服务端决策异常日志和浏览器收到的牌桌版本。
4. 边池对不上 → 加日志到 `PokerTable.showdown()`，打印 `levels / contributors / eligible / best / winners`。
5. 重连后状态错位 → 核对牌桌、座位和本地保存的 reconnectToken 是否对应。

## 12. 改动 cookbook（按场景查表）

每个场景列出「触碰文件 → 关键注意点 → 必改测试 → 风险」。
风险等级：🟢 局部纯新增，合入即用 ｜ 🟡 跨层，需回归相关测试 ｜ 🔴 触及领域规则或实时协议，必须全量 `mvn clean verify` + `npm test` + `npm run build`。

### 12.1 新增一种下注动作（如 `BET` / `POST`）— 🔴

| 层 | 文件 |
|---|---|
| 领域 | `domain/ActionType.java`（加枚举）、`domain/PokerTable.java` → `act()`（**唯一校验入口**，改状态转移） |
| 编排 | `service/TableService.java`（通常无需改，`act` 转发） |
| AI/建议 | `service/PokerAiStrategy.java`、`service/PokerAdvisor.java`（决策分支） |
| 入参 | `dto/Requests.java`（若需新字段，如 `betTo`） |
| 前端逻辑 | `services/rules.js` → `callAmount / canAllIn / quickRaiseTo / validRaise` |
| 前端视图 | `components/PokerRoom.vue` 行动条按钮；可选 `services/audio.js` 音效 |

注意点：`act()` 里的 `acted` / `streetBet` / `raiseAllowed` 三个状态位必须同步更新，否则会卡住回合；**不要**在 `publish()` 里塞动作细节（§3.1）；校验失败直接抛 `IllegalArgumentException` 即可自动转 400。
必改测试：`PokerTableTest`（新动作合法性 + 非法场景）、`rules.test.js`。
风险点：动作枚举被 JSON 反序列化，枚举名改动即破坏协议，禁止重命名既有值。

### 12.2 给 `TableView` 加一个字段 — 🟡

`dto/TableViews.java` 是 Java `record`：加字段会让**所有** `new TableView(...)` / `new PlayerView(...)` 调用点在编译期报错——这是刻意保留的防漏改护栏，逐一补参数即可，别用 `@JsonIgnore` 绕过。若字段需要派生，优先放 `services/tableView.js`（纯函数）而不是后端。
注意点：**底牌类字段绝不能进公共 view**（§3.1）；随版本变化的字段无需改 STOMP，前端拉全量即可拿到。
必改测试：`tableView.test.js`；若字段影响布局，附桌面/移动截图。

### 12.3 新增一条 REST 端点 — 🟡

| 层 | 文件 |
|---|---|
| Controller | `controller/TableController.java` / `AccountController.java` / `AdminController.java` |
| 服务 | `service/TableService.java`：**必须**用 `withTable(...)` / `table.access()` 包住，切勿在 Controller 加锁（§3.2） |
| 入参 | `dto/Requests.java`：record + `@Valid` 约束（缺注解则 400 文案为空） |
| 前端 | `services/api.js` 封装；若改状态，调用方走 `App.vue` 的 `applyTable()`（§5.1） |

注意点：状态变更后**没有 `publish()` 就不会广播**，前端不会自动刷新——明确是否需要广播；管理端点须走 `authorize()` + `X-Admin-Token`。
必改测试：`TableService` 测试构造器（绕开 Spring）加用例；必要时补 `@WebMvcTest` 校验鉴权/校验注解。

### 12.4 改边池 / 摊牌结算 — 🔴

`domain/PokerTable.java` 的 `showdown()` / `awardPot()` / 边池分层逻辑。这是全项目最易出错处，**先写确定性测试再改实现**：用包内构造器注入 `Supplier<Deck>` 固定发牌。必测边界：多档 all-in 分层、有人弃牌后仍进池、只剩一人（`awardUncontested`）、余数分配（按 `seat` 偏移）。调试时在 `showdown()` 打印 `levels / contributors / eligible / best / winners`（§11.3）。

### 12.5 新增一个前端纯逻辑 helper — 🟢

放 `services/*.js`（**零 Vue 依赖**，§5），同目录加 `*.test.js`，再由 `App.vue` / `PokerRoom.vue` 消费。禁止在 `.vue` 里写可单测的算法——组件只做绑定与响应式。

### 12.6 新增配置 / 环境变量 — 🟢

三处同步：`resources/application.yml` 默认值 → `PokerSettings`（`@Value` 注入）或对应 service → `compose.yml` 的 `backend.environment`。本地运行时用 `$env:XXX`（见 §8.2）。漏改 `application.yml` 默认值会导致裸跑启动失败。

### 12.6.1 改线上管理员口令 — 🟢（不用改代码）

口令是运行时注入的，`application.yml` 现在是 `${POKER_ADMIN_TOKEN:}`，**jar 里不含任何口令**：

```bash
cp -a /etc/poker-game.env /etc/poker-game.env.bak-$(date +%Y%m%d-%H%M%S)
sed -i 's|^POKER_ADMIN_TOKEN=.*|POKER_ADMIN_TOKEN=<新值>|' /etc/poker-game.env
chmod 600 /etc/poker-game.env          # sed -i 后确认权限没变
systemctl restart poker-game           # 必须重启才生效
curl -s -o /dev/null -w '%{http_code}\n' http://127.0.0.1:18080/api/admin/settings -H "X-Admin-Token: <新值>"
```

不需要改代码、不需要 `mvn package`、不需要换新 jar、前端 dist 更不用动。
两点：**默认 JSON 模式重启会清空内存里的牌局**，改之前先 `curl /api/tables` 看一眼；
**env 文件一旦丢失或该行被删，管理后台就是彻底 401**，不会再回退到任何默认口令。

### 12.7 改行动倒计时 / 超时行为 — 🟡

- 服务端：`service/TableService.java`（`@Scheduled` 每 500ms 扫描）、`domain/PokerTable.java`（超时后无跟注额 → CHECK，否则 FOLD）。
- 前端：`services/tableEffects.js`（`turnClock`）、`PokerRoom.vue`（200ms 轮询、≤5s `urgent`）。
- 协议：`dto/TableViews.java` 的 `actionDeadline` / `actionTimeSeconds`。
注意点：超时**照样计时**，暂离/断线也计入；测试里若要“静止观察”，记得关掉或缩短调度周期。

### 12.8 新增账号统计字段 — 🟡

`service/AccountService.java`（统计写入）+ `dto/AccountViews.java`（出参）+ `frontend/src/services/account.js` / `App.vue`。**必须兼容旧 `accounts.json`**：反序列化时为缺失字段给默认值（`0` / 空数组），否则老存档会读出 null。战绩按「牌桌 + 手数」去重（§3.6）。

### 12.9 鱿鱼游戏（2026-11-04 上线）

**规则**（用户 2026-11-03 定稿）：

- 单牌面唯一赢下**主池**的玩家拿 1 个鱿鱼标记；**主池平分不发**，**只赢边池不发**。
- 标记可以**累计**（同一玩家多手连赢就多个）。
- 标记发完后，**所有没有标记的人都是鱿鱼**，要给**每个有标记的玩家各 squidPenaltyBigBlinds BB**（AI 座位同样参与）。
- 赔付筹码不足时**不允许开始下一局**，必须先结清赔付。
- **罚金优先于预约和归零补码**。paySquidObligation() 对真人和 AI 使用
  `allowReserve=true`，按 桌上 → 比赛备用 的顺序自动扣（备用本来就是这场比赛的钱，不必让真人多点一次结算）。
  朋友局在所有底池派完后计算罚金，比赛筹码不足时从钱包追加差额。未付清的余额阻止开局，结算离桌后免除余款。
  全桌赔付处理完再执行预约和归零补码。私人桌仅在已预约补码时自动追加，耗尽后仍免除余款。
- **欠款人离桌**：`settleSquidDebtBeforeLeaving()` 先把钱包全部调进备用（`rebuy(wallet)`），再用全部筹码付清，
  付不清的免除。
- 一轮结束后保留标记和明细，下一手开局才重置。

**代码位置**：

| 层 | 文件 | 要点 |
|---|---|---|
| 领域 | `domain/PokerTable.java` | `squidGame/squidMarkerTotal/squidPenaltyBigBlinds` 配置；`grantSquidMarker()` 发标记；`resolveSquidRound()` 判鱿鱼；`applySquidPayments()` 执行赔付；`settleSquidPenalty()` 补码后结清；`ensureNoPendingSquidPenalty()` 卡开局；`paySquidObligation()` 统一赔付（AI/离桌者动用备用、赔光免除） |
| 领域 | `domain/SquidObligation.java` | 一笔「鱿鱼 → 收赔付的人」赔付明细：`total` 应赔、`paid` 已赔、`amount()` 欠款、`settled()` 是否结清 |
| 领域 | `domain/PlayerState.java` | `squidMarkers`（累计）、`transferChips()`（赔付转移，不计入下注）、`drawFromReserve()`（AI/离桌者赔付动用备用，不改状态） |
| DTO | `dto/Requests.java` | `squidGame` / `squidMarkerCount`(2–90) / `squidPenaltyBigBlinds`(1–100) |
| DTO | `dto/TableViews.java` | `TableView.squid`（`SquidView`）、`PlayerView.squidMarkers/squidId/squidDebt`、`SquidView.settlements`（`SquidSettlement` 列表） |
| 接口 | `POST /api/tables/{id}/squid/settle` | 鱿鱼补码后调用结清赔付 |
| 前端 | `services/rules.js` | `squidPenaltyPending()`、`squidPenaltyPrompt()`、`isSquidPayer()`；**`canStart()` 在赔付挂账时返回 false** |
| 前端 | `components/PokerRoom.vue` | `.squid-panel` 面板、座位上的标记/鱿鱼徽标、`.squid-settlement-box` 结算框、`settle-squid` 事件 |
| 前端 | `App.vue` | 建桌表单「支持鱿鱼游戏」复选框 + 标记数 + 罚金 BB |

**赔付结算框**（2026-11-06 上线）：

- 一轮结束后，鱿鱼面板下方显示结算框，逐条列出「谁赔给谁多少罚金」：
  `TEST_A1B2C3D4_02 → TEST_A1B2C3D4_03  60 筹码  已赔付`；未结清时显示 `已赔 20，还欠 40`（整行标红）。
- 明细来自 `SquidView.settlements`，每条含 `squid/recipient/amount/paid/outstanding/settled`。
- **易错**：已结清的 `SquidObligation` **不能删**。早前 `applySquidPayments()` / `settleSquidPenalty()`
  里的 `removeIf(amount <= 0)` 会让结算框在赔付完成瞬间消失。现在改为保留条目、
  用应赔减实付和免除算欠款，squidPenaltyPending 由 squidDebt 是否有正值决定。

**易错点**：

- 主池在 potIndex == 0 时累计份额，全部牌面结算后仅给唯一领先者发一个标记，见 §3.8。
- **无人争抢获胜**（`awardUncontested`）也是唯一赢家赢主池，**要发标记**。
- **标记和鱿鱼名单要留到下一局开始才清空**（`squidRoundResolved` 标志），否则结果画面看不到「谁拿了几个标记 / 谁被判鱿鱼」。清空动作在 `start()` 里做。
- **赔付在每手结束时立刻执行**（能付多少付多少），付不完的部分记成 `squidObligations` 挂账。
- 赔付会**改变桌上筹码**，但不影响下注额（`transferChips()` 不动 `streetBet/handBet`）。
- **AI 与离桌者必须能自动结清**：AI 不可能去点「结算赔付」按钮；欠款中离桌的人离桌后也没人能替它结。
  两者都要么动用备用筹码付清、要么赔光后免除，否则 `squidPenaltyPending` 永久为 true，牌桌再也开不了下一局。
  服务层先调用 `settleDepartingDebts()`，再通过 `saveSeats()` 一次落盘双方余额和战绩，最后释放座位。
  同一手补赔更新原战绩，计算盈亏扣除追加带入。账单满足应赔 = 实付 + 免除 + 欠款。

**测试**：PokerTableSquidTest.java、PokerRoom.squid.test.js、rules.test.js 及双牌面 RunTwiceTest.java。

## 13. 已知陷阱与排查

### 13.1 `SERVER_PORT` 被环境变量污染 → 后端随机端口
现象：`mvn spring-boot:run` 起来后随机选端口（甚至踩到 WorkBuddy 的 23561），前端 `/api` 全 404。
根因：机器上存在 `SERVER_PORT` 变量，Spring 优先读它。
对策：启动前**显式**设 `$env:SERVER_PORT="8090"`，并把 `vite.config.js` 的 `server.proxy` target 改成同一端口（§8.2）。

### 13.2 vite 代理端口写死
`vite.config.js` 把 `/api` `/actuator` `/ws` 代理到固定端口。改了 `SERVER_PORT` 却忘改这里 —— 症状是前端 500/CORS 报错但后端日志无请求。**两处必须一起改**。

### 13.3 残留 JVM 锁住 jar / 端口假死
现象 A：`mvn clean verify` 报 `target/*.jar` 被占用（测试其实全过，只是 `repackage` 失败）。
现象 B：端口 `LISTEN` 但 `Invoke-WebRequest` 超时——进程卡死的残留 JVM。
对策：`Get-Process java` / `Get-NetTCPConnection -State Listen` 找 PID → `Stop-Process -Id <pid> -Force`；构建时用 `mvn -B verify`（去掉 `clean`）可临时绕过锁。

### 13.4 PowerShell 输出与编码
本机 PowerShell **stdout 不回显**、`Out-File` 默认 GBK 会把中文变 `?`。
对策：结果 `Out-File -Encoding utf8` 落盘，再用 Read 工具读原文；抓 HTTP 响应统一用 `curl.exe -s -o file.json`（比 `Invoke-RestMethod` 稳）。

### 13.5 误以为 STOMP 推送里有状态
推送只有 `{tableId, version, type}`（EMOTE 例外）。看到 UI 不更新先怀疑：是不是没在收到事件后调 REST 拉全量（§3.1 / §5.1）。

### 13.6 锁边界：不要在 Controller/Service 另加 `synchronized`
`PokerTable.access()` 是唯一事务入口，已把指令、AI 动作提交、账号结算、离桌清理合并进同一把锁。外部再包一层锁会死锁或导致 AI 轮询期间读到半状态。

### 13.7 重连沿用原座位凭证
`TableServiceReconnectTest` 校验重连后沿用原 token。重连不踢掉原设备，禁止将 token 放入公共广播。

### 13.8 版本守卫不可绕过
任何来源的 `TableView`（REST 返回、STOMP 触发的刷新、乐观更新）都要经 `applyTable()` → `shouldApplyTable()` 版本比对，否则迟到的旧响应会**覆盖**新状态。

### 13.9 移动端座位是绝对定位在牌桌外侧的
六人及以下的外侧座位会超出桌面轮廓。PokerRoom.vue 通过 ResizeObserver 读取 .table-stage 的 contentRect。最终生效的舞台内边距为 0，roomLayout.js 在紧凑布局预留 76px 横向空间。stageHeight 为常规行动栏预留 168px（宽度超过 1000px 时为 104px）和底部安全区，避免等待与行动切换时整桌跳动。fitTableScene 再按可用宽高缩放，展开加注器、筹码管理或内容超高时让出空间。软键盘挤压高度时保留滚动下限。旋转屏幕时 100dvh 可能晚于窗口边界更新，自己行动期间同时用窗口边界和 100dvh 限制房间高度。横屏宽度至少 520px 且高度不超过 540px 时，等待、行动和结算共用同宽的右侧栏，舞台始终扣除该宽度。手牌、筹码、底池、跟注和时间也在操作栏内显示。

改动后在本地生产构建中验证 320/360/390/414 竖屏、568×320 与 844×390 横屏及桌面。普通与九人桌都要检查公共牌和手牌是否被遮挡，核对滑块、快捷金额、还可投入的筹码、全押二次确认与减少动态效果。真实接口测试仅使用隔离实例并遵守 §7.1。

**历史（已回退，勿照抄）**：2026-12-15 曾在 `d963b87` 里把这三处一起改成
「padding 4px + sideSpace 92 + 座位外扩 16px」，并加了 `roomLayout.test.js` 的回归用例。
**该批改动已于 2026-12-20 被 `5ce68dd` 整体回退**（用户反馈真机显示有问题），
当前代码回到 `328b7f5` 的状态：`sideSpace` 76、座位外扩 -31px、`.table-stage` padding 38px。
原始改动仍在 `d963b87` 里，需要时可以从那取，但要**先在真机验证**再上。

### 13.10 Chrome headless 截图的视口骗人（Windows）
`chrome --headless --window-size=390,844 --screenshot` 在 Windows 上**实际视口被强制成 504px**，
输出图像却是 390px —— 相当于「按 504 布局渲染、裁掉右侧 114px」。
看到「右侧被切」很可能只是这个假象，**别直接当 bug 改**。
**正确测法**：用 Playwright 的 `browser.newContext({ viewport:{width:390,height:844}, isMobile:true, hasTouch:true })`
—— 它的视口是真的（`documentElement.clientWidth` 就是 390），`page.screenshot()` 也不会裁。
（备选：页面里塞一个 390×844 的 `<iframe src="/">`（同源，媒体查询按 iframe 宽度生效），
用 `frame.contentDocument` 量 `getBoundingClientRect()`。）
历史本地脚本未随仓库提供，曾存放在 `.workbuddy/`（gitignore）：`measure_lobby*.mjs` / `measure_prod_lobby.mjs`。
Playwright 在 npx 缓存里可用（`C:/Users/User/AppData/Local/npm-cache/_npx/*/node_modules/playwright`），
配 `chromium.launch({ channel: 'chrome' })`。

**这个假象已经骗过一次（2026-12-18 复查）**：曾据 headless 截图报「移动端大厅横向溢出 —— 390px 下
『NLH 灵活桌型』『创建你的牌桌』卡片、桌型 tab、人数/带入输入框都被切了一半」。
用 Playwright 真视口重测**本地 dist 与生产站点**（320/390/414，默认 / 更多设置展开 / AI 私人桌+鱿鱼 /
账号面板 / 管理面板 / 存档横幅 共 12 种状态）—— **`documentElement.scrollWidth == clientWidth`、
越界元素 0、被裁元素 0**，全部正常，没有 bug。上一轮报的「被切」就是 504 布局裁到 390 截图：
按 504 视口量，`.create-card` 右缘 492（被 390 裁掉 102px）、`.create-mode button:last-child` 右缘 477
（裁掉 87px），与当时描述的「切了一半」完全吻合。
**教训**：**任何「手机端被裁/溢出」的结论，必须先用 Playwright 真视口复核 `scrollWidth vs clientWidth`
再动手改 CSS**——否则会去修一个不存在的 bug。
（反过来说：真视口量出来「没溢出」也不能证明手机上手感没问题，**用户真机反馈优先于自动化测量**。
2026-12-20 用户反馈 12-15 那批改动显示有问题，就是真视口测不出、只有真机能发现的情况。）

### 13.8.1 生产由 systemd 托管：重启一律用 `systemctl`
服务器上装了 `poker-game.service`（`enabled` + `active`），**不要**再手动 `runuser ... nohup java -jar` 去起：
手动起的进程不受 systemd 管，会被后续一次 `systemctl restart` 悄悄换掉（2026-10-24 发生过：手动起的 PID
20 分钟后被 systemd 的实例取代，带的环境变量还不一样，等于白部署一次）。

```bash
systemctl restart poker-game          # 换 jar 后重启
systemctl status poker-game --no-pager
journalctl -u poker-game -f           # 日志不再只往 /var/log/poker-backend.log
```

**管理员密钥的线上来源**：`application.yml` 现在是 `admin-token: ${POKER_ADMIN_TOKEN:}`（默认空），
生产由 drop-in 提供——`/etc/systemd/system/poker-game.service.d/admin.conf` 引入
`EnvironmentFile=-/etc/poker-game.env`，真正的 `POKER_ADMIN_TOKEN` 在那个文件里（root 600）。
**改密钥改这个文件再 `systemctl restart`**；改 `application.yml` 或改手动启动命令都没有用。
查当前生效值最可靠的办法是读进程环境：
`tr "\0" "\n" < /proc/$(ss -ltnp | grep ':18080' | grep -o 'pid=[0-9]*' | head -1 | cut -d= -f2)/environ | grep ADMIN`。
`StateDirectory=poker-game` 也在 drop-in 里，等价 `STATE_DIRECTORY=/var/lib/poker-game`。

### 13.8.2 远程重启别用 `pkill -f <jar 名>`
`pkill -f poker-backend-1.0.0.jar` 会连**正在执行这条命令的 ssh/bash 自身**一起杀掉（它的命令行里就含这个字符串），表现为 ssh 直接断连、输出丢失、退出码 255。

生产现在由 systemd 托管，**要重启就用 `systemctl restart poker-game`**（见 §13.8.1），压根不需要找 PID。
只有临时冒烟实例（18081）才需要手动 kill，而且同样要按端口认：
`PID=$(ss -ltnp | grep ':18081' | grep -o 'pid=[0-9]*' | head -1 | cut -d= -f2); kill "$PID"`。

**按用户过滤同样不安全**：历史上生产是 `runuser -u poker -- ... java -jar`，`runuser` 父进程**属于 root**，
只有 java 子进程属于 `poker`，于是 `pgrep -u root -f <jar 名>` 会同时命中 root 的 runuser 父进程**和**自己的 ssh/bash，
一次误杀就把生产带上（已经发生过两次）。即便现在是 systemd，`pgrep -f java` 依旧会命中自己的 shell。
要区分「生产实例」和「临时冒烟实例」时，**永远按端口认 PID，不要按命令行或用户名猜**。

### 13.10.1 金额输入框不要绑 `step=bigBlind`
HTML `<input type=number>` 的 `step` 校验基准是 `min`，不是 0。曾经给「最低/默认/最高带入」和「调整金额」写了
`min="1" :step="table.bigBlind"`，大盲 50 时合法值变成 `1,51,101…`，想填 5000 会被浏览器拦下并提示“最接近的有效值为 4951 和 5001”
—— 连内置预设 5000/10000/20000 都存不进去。金额类输入统一 `step="1"`（任意整数），规则校验交给服务端 `PokerSettings.validate()`。

### 13.11 推送到 GitHub 走不通 `git push` 时的退路
本机到 `github.com:443` 常被代理拦掉（`CONNECT tunnel failed, response 502`），但 `api.github.com` 可用：用 `gh auth token` + Git Data API（blob → tree → commit → 更新 ref）提交。
**注意**：必须从 git 对象库取内容（`git cat-file blob $(git rev-parse HEAD:<path>)`），不要直接读工作区文件——Windows 工作区是 CRLF，直接上传会把仓库里的 LF 全改成 CRLF。

### 13.12 会改线上真实数据的功能，冒烟要起隔离实例
测试账号执行 §7.1。所有写入冒烟使用独立临时目录、回环地址和空闲端口。显式隔离 POKER_ACCOUNTS_FILE、POKER_SETTINGS_FILE 和 POKER_DATABASE_FILE，避免继承生产路径。记录子进程 PID，核对命令行和监听端口再停止，仅清理本次临时目录。生产侧只做授权范围内的只读核对。

### 13.13 别拿「jar 整体哈希」或「单个 class 哈希」当一致性判据
Spring Boot repackage 的 jar 每次打包时间戳都变，**整体 sha256 必然不同**，不能用来判断"线上是不是同一份代码"。
按 jar 内部 class 比（`unzip -p x.jar BOOT-INF/classes/.../X.class | sha256sum`）在同机同 JDK 下可靠，
但**跨机器要小心**：本机是 Temurin 17.0.20.1，服务器是 Dragonwell 17.0.19，同一份源码编出的字节码可能不同
（实测 `TableService.class` 哈希对不上，实际差异只是 `"/topic/tables/" + id` 的拼接编译方式——
一边 `String.valueOf(Object)` 再 concat，一边直接 concat UUID，行为完全等价）。

判定顺序建议：
1. 先比 `PokerTable.class` / `TableViews.class` 等核心类哈希；
2. 有类对不上就 `javap -p` 比**方法签名**——签名一致说明没有功能分叉；
3. 再看 `javap -p -c` 的 diff 是"逻辑变了"还是"常量池编号 `#416`/`#420` 漂移"（后者无害）；
4. 前端只看 nginx 首页返回的 assets 文件名是否等于本机构建产物。

---

## 原 Repository Guidelines（保留）

### Project Structure & Module Organization

- `backend/`: Spring Boot 3 API, STOMP WebSocket endpoints, poker domain logic, AI/advisor services, and configuration.
- `backend/src/main/java/com/example/poker/`: production Java code organized into `config`, `controller`, `domain`, `dto`, and `service`.
- `backend/src/test/java/com/example/poker/`: JUnit tests mirroring production packages.
- `frontend/`: Vue 3 and Vite client.
- `frontend/src/components/`: Vue table and card components; `frontend/src/services/` contains API, session, rules, and presentation helpers plus colocated Vitest tests.
- `compose.yml`, `Jenkinsfile`, and module `Dockerfile`s define deployment and CI.

Generated directories (`backend/target`, `frontend/dist`, and `frontend/node_modules`) must not be committed.

### Build, Test, and Development Commands

- `cd backend && mvn spring-boot:run`: run the API on port 8080.
- `cd backend && mvn clean verify`: compile and run all backend tests.
- `cd frontend && npm ci`: install locked dependencies.
- `cd frontend && npm run dev`: start Vite on port 5173 with API/WebSocket proxies.
- `cd frontend && npm test`: run Vitest once.
- `cd frontend && npm run build`: create the production bundle in `frontend/dist`.
- `docker compose up -d --build`: build and run both modules at port 8088.

### Coding Style & Naming Conventions

Use four-space indentation for Java and two spaces for JavaScript, Vue, YAML, and CSS. Follow Java conventions: `PascalCase` types, `camelCase` methods/fields, and packages under `com.example.poker`. Use `camelCase` for JavaScript exports and descriptive Vue component names such as `PlayingCard.vue`. The frontend uses ES modules, single quotes, and generally omits semicolons. No formatter or linter is enforced, so preserve nearby style.

### Testing Guidelines

Backend tests use JUnit 5 and end in `Test.java`; frontend tests use Vitest and end in `.test.js`. Add regression tests for betting, side pots, reconnects, chip transfers, AI decisions, and responsive view helpers when changing those areas. For code changes, run both `mvn clean verify` and `npm test` before submitting; also run `npm run build` for UI changes.

### Commit & Pull Request Guidelines

History follows Conventional Commit prefixes such as `feat:`, `fix:`, `test:`, and `chore:`. Write imperative, narrowly scoped subjects. Pull requests should explain behavior changes, list verification commands, link related issues, and include desktop/mobile screenshots for visual changes. Call out configuration or deployment impacts explicitly.

### Security & Configuration

Do not commit `.env` files, credentials, admin tokens, or SSH keys. Configure allowed origins and runtime settings through environment variables or deployment configuration. Poker state is process-local unless explicitly persisted; consider restart and compatibility effects when changing state models.

## 14. CI/CD（GitHub Actions，2026-10-25 上线）

流水线文件：`.github/workflows/deploy.yml`。`push main` 或手动 `workflow_dispatch` 触发。

### 14.1 流程

- PR 和手动 `check` 只验证。推送 main 按完整提交区间判定范围。文档和测试变更不发布。
- 手动可选 `frontend`、`backend`、`both`。仅 main 可发布。找不到比较基准时停止，手动选择范围。
- 测试、构建、发布脚本模拟检查全部通过后，发布任务使用 production 环境，服务器用 flock 串行执行。
- CI 并行执行 mvn -B test 和 npm test，随后模拟发布、打包并构建前端。发布使用 dist。CI 归档的 JAR 不直接上线，发布包携带 backend/src 和 pom.xml，服务器先离线 Maven 打包，失败再在线重试。联合发布先检查后端健康和金额配置，再切换前端。
- 服务器脚本依赖 bash、flock、curl、cmp、Maven、JDK 17、systemd。部署私钥使用仓库 Secret `DEPLOY_SSH_KEY`。

### 14.2 带桌发布

后端允许带桌重启，发布脚本不读取管理员凭证，不查询或关闭牌桌。玩家连接会短暂中断。
恢复对局依赖持久化的 SQLite 快照，默认 JSON 模式只保存账号。修改快照结构时应验证旧版本牌局可恢复。
若有发布被拦截、取消或失败，后续 push 的比较区间不会自动补齐遗漏组件，请从最新 main 手动选择相应范围。

### 14.3 验证与回滚

备份位于 /opt/poker-game/backups/。后端停服后先备份账号、数据库及相关状态文件，再切换 JAR。失败时前端可独立恢复。仅当后端能停止且状态文件与备份一致时才还原旧 JAR 并复检。若出现 STATE_CHANGED_ROLLBACK_BLOCKED，脚本尝试重新启动新版，检查 BACKEND_NEW_VERSION_RETAINED 或 BACKEND_RECOVERY_REQUIRED。禁止自动用旧数据覆盖新交易。回滚成功时任务仍标失败。
进程强杀或主机掉电时需人工核对备份。生产机实际配置以发布时核实为准。

### 14.4 生产环境事实核对（2026-11-04）

- **对外端口是 80**（nginx），不是 8088。站点配置在 `/etc/nginx/default.d/poker-game.conf`
  （`/etc/nginx/conf.d/` 是空的）：`root /opt/poker-game/frontend/dist`，
  `/api/` 与 `/ws` 反代到 `http://127.0.0.1:18080`。
- 后端 systemd 单元 `poker-game.service`，drop-in `admin.conf` 引入 `/etc/poker-game.env`
  （含 `POKER_ADMIN_TOKEN`）并设 `StateDirectory=poker-game`。
- 服务器默认 `java` 是 **JDK 8**，跑不了 Spring Boot 3 的 jar（`UnsupportedClassVersionError`）。
  要手动起实例必须用 systemd 那个 JDK17：
  `/usr/lib/jvm/java-17-alibaba-dragonwell-17.0.19.0.20.10-1.alnx4.x86_64/bin/java`。
- 隔离冒烟见 §13.12。发布后检查健康、配置、实际部署产物和前端资源，按本次范围核实。
