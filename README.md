# River Room — 实时多人德州扑克 MVP

一个可直接运行的 2–9 人实时德州扑克项目。前端使用 Vue 3，后端使用 Spring Boot 3 + STOMP WebSocket，默认以 Docker Compose 的 bridge 网络部署。

## V2.7 和 AI 锦标赛

从大厅点「AI 锦标赛」，在「赛制」里选「900 人主赛」，也可保留 2–9 人的单桌赛。主赛起始结构参考 [2025 WSOP 主赛首日](https://www.pokernews.com/tours/wsop/2025-wsop/event-81-10000-wsop-main-event/day1a/)，游戏按手数升盲，后续级别为游戏自定。没有奖金或延迟报名。

| 赛制 | 初始筹码 | 小盲 / 大盲 | 大盲前注 | 每级手数 |
| --- | ---: | ---: | ---: | ---: |
| 900 人主赛 | 60,000 | 100 / 200 | 200 | 8 |
| 单桌深筹 | 60,000 | 100 / 200 | 200 | 8 |
| 极速赛 | 3,000 | 15 / 30 | 30 | 4 |

- 900 人主赛由 1 名真人和 899 名 AI 组成。100 张九人桌按相同手数推进。你所在的桌使用原有 AI 和难度设置，其余桌采用简化决策，复用洗牌、盲注、下注、边池和比牌规则。每手结束后结算全场，下一手发牌前合桌并平衡人数。赛事栏可查看个人名次、剩余人数、桌数、平均筹码和全场前九名。
- 决赛桌前主动弃牌会自动加快剩余 AI 行动，跳过河牌动画，缩短结算等待和自动开局倒计时。剩余 9 人或更少时合为金色决赛桌，恢复正常速度和所选动画设置。
- 所有 AI 锦标赛自动保存。右上角「暂停」冻结行动和结算计时，可返回大厅，之后点击「继续牌局」再「继续比赛」。切到后台时页面也会尝试暂停，断网或强制关闭时无法保证请求送达。需要离开较长时间请先确认显示「比赛已暂停」。主动退出比赛会清除存档。
- 每手大盲先付盲注，再向主池付最多 1 个大盲的前注。前注不抵跟注。筹码用完即淘汰，不能补码、重入或使用策略提示。比赛内筹码和普通战绩保持独立。报名费从 AI 金币扣除，名次奖励返入同一 AI 金币账户；提前退出不退报名费。旧版已开始的锦标赛不追溯收费或发奖。
- 点赛事栏查看升盲进度、筹码排名、称号和最大三手底池。未被跟注的部分不计入底池。同手淘汰按该手开始时的筹码排名，筹码相同则并列。出局后可继续观赛到产生冠军。暂离保留座位，退出结束比赛。
- 普通桌点右上角皇冠查看本桌战绩。AI 在本桌累计 4 手后按性格调整打法，记忆限最近 12 手的公开加注、弃牌和全押情况。更换牌桌会重置。称号依据连胜和行动等表现更新。
- 新增冰冻、钓鱼竿、乌云、烟花、纸巾、放大镜、护盾和反弹镜。护盾和反弹镜保护收礼人在本手中免受下一次恶作剧或将其反弹。效果仅在当前页面播放，不影响发牌和结算。

## 已实现

- 创建牌桌、浏览牌桌、匿名昵称加入
- 2–9 人座位、庄家位、大小盲注和行动顺序
- 翻牌前、翻牌、转牌、河牌四轮下注
- 过牌、跟注、加注、弃牌、**全押与边池**
- 5–7 张牌最佳牌型计算、摊牌比较、平局分池
- WebSocket 实时刷新；公共消息只推送状态版本号，**底牌永不外泄**
- **无密码账号**：本地存储跨设备登录码，长期筹码与战绩落盘
- **断线身份恢复**：`reconnectToken` 在刷新、关闭浏览器后能回到原座位
- **朋友局预约筹码**。低档只补不收，高档按结算后余额补足或回收。归零时自动尝试补到最低带入，仍为零须补码或离桌才能开始下一手。
- **离桌换桌**：两局之间直接结算离桌；局中预约本手结束后离桌，结算完成后释放座位，最后一名真人离桌时清理牌桌
- **超时推进**：服务端每 500ms 检查 25 秒行动时限，到期自动过牌（无需跟注时）或弃牌；断线和暂离不暂停计时，AI 桌超时后暂停自动下一局
- **移动端操作**：牌桌按可用高度布局，操作栏常驻显示自己的手牌、筹码和倒计时；断线时提示恢复同步，极短屏可滚动查看牌桌
- **AI 难度和打法**：创建 AI 私人桌时可选入门、标准、进阶。难度调整抽样次数和决策波动，未标定实际胜率。可选均衡、谨慎、激进，至少两名 AI 时还可选择混合。旧桌沿用标准均衡设置。
- **个人走势**：账号页从最近 100 手中筛选全部、人机或人人对局，再取其中最近 20、50 或 100 手。累计盈亏从零开始，最大回撤为区间内从累计盈亏峰值到后续低点的最大降幅。拖动滑块可逐手查看。
- **牌桌操作**：翻牌后显示自己的当前牌型，结算后保留本手底池金额。自定义加注支持滑块、按大盲增减和精确输入，确认前显示实际追加额和余量。
- **全押确认**：全押跟注、直接全押、快捷或自定义加注用完筹码时，先显示本次投入和本轮累计。确认期间仍计时，断线或牌桌版本变化会关闭确认框。
- **上一手复盘**：参与该手的玩家可在未轮到自己时点顶部「复盘」，查看盲注、行动、公共牌、底池变化和结算。只保留最近结束的一手，不记录底牌。开启 SQLite 后可跨重启恢复。
- **牌桌动画**。新建朋友桌和 AI 私人桌默认选择「动画全面升级版」，按座位分两轮发牌、逐张翻开公共牌，下注和派奖时筹码在座位与底池间飞行。选择「旧版简洁版」即可沿用原动效。模式随桌保存，旧快照保留原效果。升级版遵循系统的减少动态效果偏好。
- **鱿鱼游戏**。建桌界面默认勾选，可直接取消。默认 6 个标记，标记发完后每位没有标记的玩家向每位有标记的玩家各赔付 2 BB。可在「更多设置」调整。
- **牌桌互动**。点击自己的头像或右上角笑脸，选择 10 个动态表情或 16 条快捷语音。点击其他玩家头像，向对方投送 18 种免费道具。音符菜单可分别关闭语音或屏蔽全部互动。朗读效果取决于浏览器的语音支持。
- **AI 互动**。私人桌的五类动物对手拥有各自的打法、台词和回礼偏好。连续加注、长时间思考和三连胜都可能触发回应。小河在诈唬加注无人跟注后可能主动亮牌。互动动画与连胜计数仅保留在当前页面。
- **私人 AI 牌桌**：可加 1–8 个 AI 对手。对手依次行动，座位旁显示思考状态、最近的动作和下注金额。轮到你时才请求策略建议。单挑河牌按随机范围枚举全部 990 种对手底牌，其余场景使用抽样。跟注赔率排除自己无法赢得的边池。
- **管理员后台**：调整盲注与买入范围，强制删除牌桌（需要 `POKER_ADMIN_TOKEN`）
- 后端单元测试、前端 Vitest 与生产构建、Docker Compose 和 Jenkins Pipeline

单实例运行。默认使用 JSON 保存账号，锦标赛快照保存在同目录的 `<账号文件名>.tournaments.db`，普通桌仍在重启时清空。备份须包含该目录，切换存储方式前应先结束所有比赛。可选 SQLite 同步保存账号、筹码流水和牌桌快照。金额规则仍由 properties 文件保存。多实例水平扩容、观察者、聊天等功能不在范围内。详细接口、领域规则与修改指南见 [`AGENTS.md`](./AGENTS.md)。

`POST /api/tables/{id}/leave` 使用 `playerId + reconnectToken`，返回 `{pending, table}`：`pending=true` 表示已预约；`pending=false` 表示离桌完成。客户端仅接受当前牌桌、不低于当前 `version` 的状态；收到关闭事件或失效座位错误后停止订阅和重试，并返回大厅。上述功能需要前后端一同更新。

## 可选的 SQLite 断点恢复

首次切换时先清桌并停服，备份账号文件。确认 `POKER_ACCOUNTS_FILE` 或 `STATE_DIRECTORY/accounts.json` 指向原文件。
指定新的 `POKER_DATABASE_FILE`（例如 systemd 使用 `/var/lib/poker-game/game.db`，Compose 使用 `/var/lib/poker/game.db`）。
数据库目录应仅服务账号可访问，且须跨重启保留。仅运行一个写入实例。

首次创建数据库时自动导入现有 v2 账号和战绩。没有旧文件时从空库开始，损坏或版本不兼容时停止启动。
旧 JSON 原样保留，之后仅 SQLite 更新。先核对账号数、余额和历史，再开放对局。
不要直接取消环境变量或回滚到只读 JSON 的旧程序，否则会读到迁移前余额。恢复时停服备份整个数据库目录，
使用支持相同数据库版本的程序和对应数据备份。尚无从 SQLite 反向同步 JSON 的功能。

每次牌桌状态变更在广播前保存。重启按原凭证恢复座位，保留牌堆和行动顺序，行动时间不足 10 秒时补到 10 秒。
最后一位真人离桌或管理员关桌后清除快照。后端发布允许带桌重启，牌局恢复依赖持久化的 SQLite 快照。
账号分为两套虚拟金币：朋友局 `chips`（保留旧余额），AI 私人局 / 锦标赛 `aiChips`（新账号及旧账号一次性初始化为当前配置总筹码；旧的正在进行的普通 AI 桌沿用其原共享余额）。两套金币之间不互转。锦标赛报名费为建桌时当前默认带入（已登录客户端须发送所看到的报名费，配置变更或旧客户端缺少报价时要求刷新确认）；固定赛制起始筹码不来自钱包。奖励为总额（报名费已单独扣除）：2 人冠军得 2 倍报名费；3–5 人前两名分配模拟奖池 65/35%；6–9 人前三名分配 50/30/20%；900 人主赛前 135 名依次按 50、30、20、10（4–9）、4（10–45）、1.5 倍（46–135，向下取整）获得。所有金币仅游戏内虚拟数值，不可提现。AI 金币上限为 Java 整数上限。
`chip_ledger` 记录账号金币净变动，新增 `wallet` 列（`HUMAN`、`AI`；旧账记录 `LEGACY`）。同一钱包的桌上与备用筹码互转不会新增流水。锦标赛每个唯一赛事 ID 的报名、奖励事件持久化并去重；SQLite 与快照同事务，旧 JSON 路径通过侧车事件日志保证重启可重放且不重复扣发。JSON 账户版本 3、SQLite schema 2 自动迁移；部署前备份账户文件和数据库，旧程序不兼容新格式，不可直接降级。
活动快照含私有底牌、牌堆、重连凭证，禁止公开数据库或备份。

## 一键启动

要求 Docker 24+ 和 Docker Compose v2：

```bash
docker compose up -d --build
docker compose ps
```

浏览器访问 `http://服务器IP:8088`。停止服务：

```bash
docker compose down
```

如需从其他域名访问，修改 `compose.yml` 中的 `POKER_ALLOWED_ORIGINS`，多个来源使用英文逗号分隔。

## 本地开发

要求 JDK 17、Maven 3.9+、Node.js 22+：

```bash
cd backend
mvn spring-boot:run
```

另开终端：

```bash
cd frontend
npm install
npm run dev
```

前端开发地址为 `http://localhost:5173`，Vite 会代理 `/api` 与 `/ws` 到后端 8080 端口。

## 测试与构建

```bash
cd backend && mvn clean verify
cd frontend && npm ci && npm test -- --passWithNoTests && npm run build
```

## GitHub Actions 发布

PR 仅测试和构建。推送 main 按改动范围发布，手动触发默认仅验证。后端发布不查询或关闭牌桌；发布停服时备份运行实例的持久化账号、SQLite 文件及侧车日志。若失败且新版本已改变任何持久化文件，禁止自动降级旧程序或覆盖新数据，保留原始备份和新数据，等待人工恢复。重启时玩家会短暂断线，未配置 POKER_DATABASE_FILE 的实例会丢失普通桌，锦标赛从单独的存档恢复。
发布失败会尝试恢复本次替换的组件。运行 `bash .github/scripts/test-release.sh` 验证发布脚本，详见 AGENTS.md §14。

## Jenkins 自动 CI

流水线顺序为：`git push → GitHub webhook → Jenkins → 后端测试 → 前端测试/构建 → 归档产物`。

### 1. Jenkins 安装插件

- Pipeline
- Git
- GitHub Integration
- Maven Integration
- NodeJS
- JUnit

### 2. 配置全局工具

进入 **Manage Jenkins → Tools**，工具名称必须与 `Jenkinsfile` 一致：

| 工具 | Jenkins 名称 | 建议版本 |
|---|---|---|
| JDK | `jdk17` | Temurin 17 |
| Maven | `maven3` | 3.9.x |
| NodeJS | `node22` | 22.x |

### 3. 创建 Pipeline Job

1. New Item → Pipeline，名称填写 `poker-game`。
2. Definition 选择 **Pipeline script from SCM**。
3. SCM 选择 Git，填写 GitHub 仓库地址和凭据。
4. Branch Specifier 填 `*/main`，Script Path 填 `Jenkinsfile`。
5. 在 Build Triggers 勾选 **GitHub hook trigger for GITScm polling**。

### 4. GitHub Webhook

仓库进入 **Settings → Webhooks → Add webhook**：

- Payload URL：`https://你的Jenkins域名/github-webhook/`
- Content type：`application/json`
- Events：`Just the push event`
- Active：启用

Jenkins 地址必须能被 GitHub 公网访问并具有有效 HTTPS 证书。若 Jenkins 只在内网，可使用 GitHub Actions、自建反向代理/隧道，或让 Jenkins 定时 Poll SCM。

推送后可在 GitHub Webhook 的 **Recent Deliveries** 查看 HTTP 状态，在 Jenkins 的 Console Output 查看每个阶段。只有所有测试和构建命令成功，流水线才会显示绿色。

## 主要接口

> 完整接口、字段约束与认证方式见 [`AGENTS.md` §4](./AGENTS.md#4-完整-rest-接口清单)。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/settings` | 获取全局金额规则 |
| GET | `/api/tables` | 公开牌桌列表 |
| POST | `/api/tables` | 创建牌桌（可附账号入座） |
| POST | `/api/tables/{id}/join` | 加入公开牌桌 |
| GET | `/api/tables/{id}?playerId=...&reconnectToken=...` | 获取本玩家可见状态 |
| GET | `/api/tables/{id}/advice?...` | 策略建议（仅私人 AI 桌） |
| POST | `/api/tables/{id}/reconnect` | 断线重连，沿用座位 token |
| POST | `/api/tables/{id}/start` | 开始下一局 |
| POST | `/api/tables/{id}/actions` | 执行下注动作 |
| POST | `/api/tables/{id}/chips/top-up` | 桌上补码 |
| POST | `/api/tables/{id}/chips/cash-out` | 一键回收超出最高带入的筹码至备用 |
| POST | `/api/tables/{id}/chips/plan` | 本手结束后按目标调整筹码（TOP_UP 只补、ADJUST 补或回收），可取消 |
| POST | `/api/tables/{id}/emotes` | 发送快捷语音、表情或定向道具（道具需传 targetPlayerId） |
| POST | `/api/accounts` | 创建长期账号 |
| POST | `/api/accounts/login` | 用昵称 + 跨设备登录码登录 |
| GET | `/api/accounts/{id}` | 个人主页（筹码 + 战绩） |
| GET | `/api/accounts/{id}/active-seat` | 查询账号是否有保留座位 |
| GET / PUT | `/api/admin/settings` | 管理员读写金额规则 |
| GET / DELETE | `/api/admin/tables` | 管理员列出 / 删除牌桌 |
| WS | `/ws` | STOMP 连接，订阅 `/topic/tables/{id}` |

## 项目结构

```text
backend/    Spring Boot API、牌局状态、牌型算法、测试
frontend/   Vue 3 大厅与实时牌桌
compose.yml bridge 网络的一键部署
Jenkinsfile GitHub push 自动触发的 CI 流水线
```

更详细的模块说明、领域规则、修改工作流见 [`AGENTS.md`](./AGENTS.md)。

本项目使用虚拟筹码，仅用于技术演示，不包含充值、提现或真钱赌博功能。
