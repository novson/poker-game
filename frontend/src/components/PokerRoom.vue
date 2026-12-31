<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { levels, styles } from '../services/aiProfile'
import TableArt from './TableArt.vue'
import Standings from './Standings.vue'
import { friendTitles, seatTitle } from '../services/friendTitles'
import TableSocial from './TableSocial.vue'
import { persona } from '../services/social'
import TableMoment from './TableMoment.vue'
import { potHeat } from '../services/spectacle'
import ChipStack from './ChipStack.vue'
import RiverChallenge from './RiverChallenge.vue'
import RunVote from './RunVote.vue'
import RunBoards from './RunBoards.vue'
import EquityPanel from './EquityPanel.vue'
import { bombFrequency, bombLabel } from '../services/lobby'
import { handEquity, opponentCount } from '../services/handEquity'
import { reversal } from '../services/equity'
import { currentAwards, payoutMessage, payoutSummary, poolName } from '../services/payout'
import ShowdownHands from './ShowdownHands.vue'
import { compareHands, showdownRows } from '../services/showdown'
import './social.css'
import './tableMotion.css'
import './cardDepth.css'
import './tableFeel.css'
import './duelScene.css'
import { duelScene } from '../services/duelScene'
import HandPeek from './HandPeek.vue'
import { useTableMotion } from '../services/tableMotion'
import { useFeltLight } from '../services/feltLight'
import PlayingCard from './PlayingCard.vue'
import { createPokerAudio, readAudioPreferences, saveAudioPreferences } from '../services/audio'
import { canTopUpAmount, canRebuyAmount, needsRebuy, suggestedTopUp, suggestedRebuy, topUpToMax } from '../services/chips'
import { callAmount as getCallAmount, canAllIn, canAutoStartNextHand, canStart as getCanStart,
  maxRaiseTo, minimumRaiseTo, playersNeedingTopUp, quickRaiseTo, shouldAutoOpenTopUp, showdownHoldRemaining,
  soloWaitingSeat, squidPenaltyPrompt, squidPenaltyPending, topUpWaitPrompt, validRaise } from '../services/rules'
import { boardMotion, collectBetFlights, turnClock, winningCardState } from '../services/tableEffects'
import { remainingUntil } from '../services/clock'
import { seatsFromViewer, ringPosition } from '../services/tableView'
import { roomLayout, fitTableScene, stageHeight } from '../services/roomLayout'

const props = defineProps({
  table: Object,
  riverStep: String,
  comeback: String,
  playerId: String,
  advice: Object,
  busy: Boolean,
  connected: Boolean,
  refreshing: Boolean
})
const emit = defineEmits(['run-vote', 'pause', 'skip-river', 'action', 'chips', 'plan-chips', 'rebuy', 'start', 'cancel-auto-start', 'emote', 'leave', 'choose-ai', 'settle-leave', 'settle', 'show-cards', 'refresh', 'settle-squid', 'change-seat'])
const showEquity = defineModel('showEquity', { type:Boolean, default:true })
const leavePanelOpen = ref(false)
const standings = ref(null)
const awards = computed(() => friendTitles(props.table))
const tournament = computed(() => props.table.tournament)
const place = computed(() => tournament.value?.places[props.playerId])
const ring = computed(() => props.table.maxPlayers > 6)
// 非创建人可以关掉自己眼前的试算面板，但服务端状态不变，刷新后仍会看到
const settlementDismissed = ref(false)
const tableStage = ref(null)
const themes = { emerald:'翡翠绿', night:'午夜蓝', noir:'黑金', wine:'酒红' }
const faces = { classic:'双色', four:'四色', large:'大字', dark:'黑金' }
const portraits = { initial:'首字', fox:'狐狸', panda:'熊猫', tiger:'老虎', rabbit:'兔子', wolf:'灰狼' }
function preference(key, choices) {
  const stored = localStorage.getItem(key)
  const selected = ref(Object.hasOwn(choices, stored) ? stored : Object.keys(choices)[0])
  watch(selected, value => localStorage.setItem(key, value))
  return selected
}
const theme = preference('poker.theme', themes)
const face = preference('poker.face', faces)
const portrait = preference('poker.portrait', portraits)
const customRaiseExpanded = ref(false)
const quickConfirm = preference('poker.quickConfirm', { direct:true, preview:true })
// During a touch layout change a second tap can land on a newly placed
// confirmation button. Keyboard users and an already open editor don't move.
const settlingEditor = ref(false)
let editorTimer
function toggleEditor(event) {
  clearTimeout(editorTimer)
  customRaiseExpanded.value = !customRaiseExpanded.value
  settlingEditor.value = customRaiseExpanded.value && event.pointerType === 'touch'
  if (settlingEditor.value) editorTimer = setTimeout(() => { settlingEditor.value = false }, 320)
}
function quickRaise(option, event) {
  if (!customRaiseExpanded.value && (quickConfirm.value !== 'preview' || option.allIn)) return act('RAISE', option.amount)
  raiseTo.value = option.amount
  if (!customRaiseExpanded.value) toggleEditor(event)
}
const shot = computed(() => props.connected ? duelScene(props.table,props.playerId) : null)
const reversalBadge = computed(() => reversal(props.table, props.comeback))
const ownPayout = computed(() => payoutSummary(props.table, me.value))
const runs = computed(() => props.table.runBoards || (props.table.phase === 'SHOWDOWN' &&
  props.table.lastHand?.handNumber === props.table.handNumber && props.table.lastHand.boards?.length === 2
  ? props.table.lastHand.boards : null))
const autoVote = ref(false)
const autoKey = computed(() => `run-twice:${props.table.id}:${props.playerId}`)
watch(autoKey, key => {
  try { autoVote.value = localStorage.getItem(key) === 'yes' } catch { autoVote.value = false }
}, { immediate:true })
function saveVotePreference() {
  try {
    if (autoVote.value) localStorage.setItem(autoKey.value, 'yes')
    else localStorage.removeItem(autoKey.value)
  } catch { /* This session still remembers the choice. */ }
}
const runResult = computed(() => {
  const winners = currentAwards(props.table).filter(a => !a.pool && !a.refund && a.run)
  if (winners.length === 2 && winners[0].playerId === winners[1].playerId)
    return (winners[0].playerId === props.playerId ? '你' : winners[0].nickname) + ' · 主池双杀'
  return winners.length === 2 ? '主池各赢一次' : '主池分账'
})
const comparisons = computed(() => runs.value ? [] : showdownRows(props.table))
const challengePlayers = computed(() => props.table.players.filter(p =>
  props.table.lastHand?.contenders?.includes(p.id)))
const canChallenge = computed(() => props.table.phase === 'SHOWDOWN' &&
  props.table.lastHand?.handNumber === props.table.handNumber && comparisons.value.length >= 2 &&
  challengePlayers.value.length === props.table.lastHand.contenders?.length &&
  challengePlayers.value.every(p => comparisons.value.some(r => r.id === p.id)) &&
  challengePlayers.value.some(p => p.id === props.playerId))
const verdict = computed(() => {
  const rows = comparisons.value
  if (!rows.length || !rows[0].winner) return ''
  const top = rows[0]
  const mine = rows.find(r => r.id === props.playerId)
  const other = mine && mine !== top && !mine.winner ? mine : rows[1]
  if (!other) return top.label
  if (rows.filter(r => r.winner).length > 1)
    return rows.some(r => r.winner && r.value !== top.value) ? '多个赢家 · 查看分池' : '最佳五张相同 · 平分'
  return compareHands(top, other)
})
const sceneZoom = ref(1)
const sceneTop = ref(0)
const sceneLayout = ref(roomLayout(375, 435, true))
let stageObserver
const savedAudio = readAudioPreferences()
const pokerAudio = createPokerAudio()
const raiseTo = ref(40)
const chipAmount = ref(100)
const rebuyAmount = ref(0)
const rebuyEdited = ref(false)
const autoNext = ref(localStorage.getItem('poker.autoNext') !== 'false')
const autoCountdown = ref(0)
const strategyExpanded = ref(false)
const chipManagerOpen = ref(false)
const soundPanelOpen = ref(false)
const social = ref(null)
const muted = ref(localStorage.getItem('poker.social.muted') === 'true')
const reactions = ref(new Map())
const ringSpeech = computed(() => {
  if (!ring.value || props.riverStep) return ''
  const recent = [...reactions.value].filter(([, r]) => r.text).sort((a, b) => b[1].key - a[1].key)[0]
  const actor = recent && props.table.players.find(p => p.id === recent[0])
  return actor ? actor.nickname + ' · ' + recent[1].text : ''
})
watch(() => props.connected, online => { if (!online) reactions.value.clear() })
function onReaction(id, reaction, key) {
  if (reaction) reactions.value.set(id, reaction)
  else if (reactions.value.get(id)?.key === key) reactions.value.delete(id)
}
function dismissTray(event) {
  if (!event.target.closest('.social-dock, .seat-avatar')) social.value?.close()
}
function speak(text) {
  if (voiceEnabled.value && audioVolume.value > 0) pokerAudio.speak(text, audioVolume.value)
}
watch(muted, value => {
  localStorage.setItem('poker.social.muted', String(value))
  reactions.value.clear()
  if (value) window.speechSynthesis?.cancel()
})
defineExpose({ receiveEmote: event => social.value?.receive(event) })
const musicEnabled = ref(savedAudio.musicEnabled)
const voiceEnabled = ref(savedAudio.voiceEnabled)
const effectsEnabled = ref(savedAudio.effectsEnabled)
const tableEnabled = ref(savedAudio.tableEnabled)
const audioVolume = ref(savedAudio.volume)
const { trails, removeTrail, focusedPool } = useTableMotion(props, tableStage, {
  play(...args) { if (tableEnabled.value) pokerAudio.table.play(...args) },
  stop: pokerAudio.table.stop
})
const musicStatus = ref(savedAudio.musicEnabled ? '点击页面后开始播放' : '')
// actionNow 每 200ms 刷新一次，亮牌窗口一过这里就会自己重新算出来
// 这里存的是**本机时刻**；服务端时间戳的换算统一交给 services/clock.js
const actionNow = ref(Date.now())
const chipFlights = ref([])
let autoTimer
let clockTimer
let flightSequence = 0
let previousHandNumber = props.table.handNumber
let previousBets = new Map()
let betsInitialized = false
const flightTimers = new Set()

const me = computed(() => props.table.players.find(player => player.id === props.playerId))
const peekMode = preference('poker.peek', { direct:true, hold:true })
const peek = ref(null)
const handSeen = ref(false)
const peekKey = computed(() => [props.table.id, props.table.handNumber, props.playerId].join('/'))
const covered = computed(() => props.table.enhancedAnimations && peekMode.value === 'hold' &&
  !['SHOWDOWN','WAITING'].includes(props.table.phase) && !props.table.duel &&
  me.value?.cards.length === 2 && !me.value.cards.includes('??'))
const canPeek = computed(() => covered.value && props.connected && !tournament.value?.paused &&
  !tournament.value?.fastForward && me.value.status !== 'FOLDED')
const unread = computed(() => covered.value && !handSeen.value)
const myCards = computed(() => covered.value ? ['??','??'] : me.value?.cards)
const tip = computed(() => unread.value ? null : props.advice)
watch([peekKey,peekMode], () => { handSeen.value = false })
function liftCards() {
  if (tableEnabled.value) pokerAudio.table.play('brush')
  if (effectsEnabled.value) navigator.vibrate?.(12)
}
const peekInput = {
  type:'button', class:'peek-handle', 'aria-label':'长按或上滑看牌，松开盖回',
  onPointerdown:event => peek.value?.begin(event),
  onKeydown:event => peek.value?.begin(event),
  onContextmenu:event => event.preventDefault(),
  onBlur:() => peek.value?.cancel()
}
const thinkingAi = computed(() => props.table.privateTable
  ? props.table.players.find(player => player.ai && player.currentTurn) : null)
const myTurn = computed(() => me.value?.currentTurn)
const actingPlayer = computed(() => !myTurn.value && props.connected && !props.riverStep &&
  !props.table.runVote && !betweenHands.value && !tournament.value?.paused && !tournament.value?.fastForward
  ? props.table.players.find(p => p.currentTurn && !p.ai) : null)
// Reuse a result across version-only updates and bets. Never read a hidden AI hand.
const rivals = computed(() => opponentCount(props.table.players, props.playerId))
const equityKey = computed(() => {
  const t = props.table
  if (unread.value || !showEquity.value || !t.privateTable || !props.connected || t.duel || props.riverStep ||
      t.tournament?.paused || t.tournament?.fastForward || t.tournament?.champion ||
      ['WAITING','SHOWDOWN'].includes(t.phase) || !['ACTIVE','ALL_IN'].includes(me.value?.status)) return null
  if (!rivals.value || me.value.cards?.length !== 2 || me.value.cards.includes('??')) return null
  return JSON.stringify([t.id, t.handNumber, me.value.cards, t.communityCards, rivals.value])
})
const liveEquity = ref(null)
watch([equityKey, () => myTurn.value && props.advice?.available ? props.advice.equity : null],
  ([key, advised], [oldKey]) => {
    if (!key) liveEquity.value = null
    else if (Number.isFinite(advised)) liveEquity.value = advised
    else if (key !== oldKey) liveEquity.value = handEquity(me.value.cards, props.table.communityCards, rivals.value)
  }, { immediate:true })
const callAmount = computed(() => getCallAmount(props.table, me.value))
const callCost = computed(() => Math.min(callAmount.value, me.value?.chips ?? 0))
const callLabel = computed(() => callAmount.value === 0 ? '过牌' :
  callAmount.value >= me.value?.chips ? '全押跟注' : '跟注')
const canStart = computed(() => getCanStart(props.table))
const topUpWaiting = computed(() => playersNeedingTopUp(props.table)
  .map(player => player.nickname || '未知玩家'))
const minRaiseTo = computed(() => minimumRaiseTo(props.table))
const maxTarget = computed(() => maxRaiseTo(props.table, me.value))
const customAvailable = computed(() => me.value?.canRaise !== false && maxTarget.value > minRaiseTo.value)
const payment = computed(() => Number(raiseTo.value) - (me.value?.streetBet || 0))
const settledPot = computed(() => props.table.phase === 'SHOWDOWN'
  && props.table.lastHand?.handNumber === props.table.handNumber ? props.table.lastHand?.pot : null)

const heat = computed(() => props.table.enhancedAnimations
  ? potHeat(settledPot.value ?? props.table.pot, props.table.bigBlind) : 0)
const sevenPayment = computed(() => props.table.lastHand?.sevenTwo)
const payers = computed(() => Object.entries(sevenPayment.value?.payments ?? {}).map(([id,amount]) => ({
  id, amount, name:props.table.players.find(p => p.id === id)?.nickname ?? '已离桌'
})))
let impactHand
watch(heat, tier => {
  const hand = props.table.id + '/' + props.table.handNumber
  if (tier !== 200 || impactHand === hand) return
  impactHand = hand
  if (tableEnabled.value && props.connected && !tournament.value?.fastForward && !tournament.value?.paused && !document.hidden)
    pokerAudio.impact(audioVolume.value)
})

function stepRaise(direction) {
  const current = Number(raiseTo.value)
  const target = Number.isSafeInteger(current) ? current + direction * props.table.bigBlind : minRaiseTo.value
  raiseTo.value = Math.max(minRaiseTo.value, Math.min(maxTarget.value, target))
}

const canRaise = computed(() => validRaise(props.table, me.value, Number(raiseTo.value)))
const allInAllowed = computed(() => canAllIn(props.table, me.value))
// 自定义加注填到「全部筹码」时，这一下其实是全押：按钮文案要跟着变，
// 否则玩家点了才发现跟「全押」按钮是一回事。
const raiseToIsAllIn = computed(() => {
  const amount = Number(raiseTo.value)
  const max = maxRaiseTo(props.table, me.value)
  return max > 0 && amount - (me.value?.streetBet || 0) === (me.value?.chips || 0)
})
const seats = computed(() => seatsFromViewer(props.table.players, props.table.maxPlayers, props.playerId))
const betweenHands = computed(() => ['WAITING', 'SHOWDOWN'].includes(props.table.phase))
// 牌局进行中入座的人：本手旁观，下一局才发牌
const waitingForNextHand = computed(() => !betweenHands.value && me.value?.status === 'SITTING')
const transferAmount = computed(() => Number(chipAmount.value) || 0)
const canTopUp = computed(() => canTopUpAmount(props.table, me.value, transferAmount.value))
// 「一键补满」：补到最高带入上限。备用筹码不够就补到备用筹码那么多；
// 补完还够不到最低带入就返回 0（那种情况补了也会被服务端拒绝，按钮直接禁用）。
const topUpMaxAmount = computed(() => topUpToMax(props.table, me.value))
const canTopUpMax = computed(() => topUpMaxAmount.value > 0)
// 补满按钮的悬浮说明：告诉玩家这一下会补多少、补完桌上变成多少
const topUpMaxHint = computed(() => {
  const amount = topUpMaxAmount.value
  if (!amount) {
    const chips = Number(me.value?.chips) || 0
    if (chips >= (Number(props.table?.maxBuyIn) || 0)) return '桌上已经是最高带入，无需补码'
    return '备用筹码不足以补到最高带入'
  }
  const target = (Number(me.value?.chips) || 0) + amount
  const cap = Number(props.table?.maxBuyIn) || 0
  return `补码 ${amount} 筹码，桌上变成 ${target}${target >= cap ? '（最高带入）' : ''}`
})
const cashExcess = computed(() => Math.max(0, (me.value?.chips || 0) - props.table.maxBuyIn))
const planOpen = ref(false)
function togglePlan() {
  planOpen.value = !planOpen.value
}
function planMatches(action, target) {
  return me.value?.chipPlan?.action === action && me.value?.chipPlan?.target === target
}
function submitPlan(action, target = null) {
  if (betweenHands.value || props.busy || !props.connected) return
  // 再点一次已预约的档位 = 取消预约
  const next = planMatches(action, target) ? 'CANCEL' : action
  emit('plan-chips', { action: next, target: next === 'CANCEL' ? null : target, handNumber: props.table.handNumber })
  planOpen.value = false
}
watch([() => props.table.handNumber, betweenHands], () => { planOpen.value = false })
// 追加带入：钱包里还有金币、且填的金额在 (0, 钱包] 之间
const walletChips = computed(() => Number(me.value?.walletChips) || 0)
// 比赛筹码真的不够继续了才需要动钱包（桌上不够最低带入、备用也补不回来）
const rebuyNeeded = computed(() => needsRebuy(props.table, me.value))
const canRebuy = computed(() => canRebuyAmount(me.value, rebuyAmount.value))
const autoNextEligible = computed(() => canAutoStartNextHand(props.table, me.value, actionNow.value))
// 别人都弃牌获胜时底牌默认不公开，赢家可以自己决定亮出来
const canShowCards = computed(() => Boolean(props.table.canShowCards))
// 每手打完都留 5 秒看结果，这段时间不显示「开始下一局」
const holdRemaining = computed(() => showdownHoldRemaining(props.table, actionNow.value))
const holdSeconds = computed(() => Math.ceil(holdRemaining.value / 1000))
// 牌桌创建人（第一个入座的人）：公开桌的下一局节奏由 TA 掌握
const isOwner = computed(() => Boolean(props.table.isOwner))
const startReady = computed(() => canStart.value && !me.value?.leaving && !holdSeconds.value)
// 私人桌谁都能开；公开桌只给创建人，避免陌生人抢着开局
const startButtonVisible = computed(() => startReady.value
  && (props.table.privateTable || isOwner.value))
// 公开桌摊牌用「本手结束 + 10 秒」的绝对截止时间：亮牌/短暂 busy 都不会重置它
const publicAutoReady = computed(() => !props.table.privateTable && isOwner.value
  && canStart.value && !me.value?.leaving)
const publicShowdown = computed(() => !props.table.privateTable
  && props.table.phase === 'SHOWDOWN')
const publicAutoDeadline = computed(() => {
  const holdUntil = Number(props.table.showdownHoldUntil) || 0
  return publicShowdown.value && holdUntil > 0 ? holdUntil + 5_000 : 0
})
// 剩余秒数走 clock.js 换算，本机时钟不准时也不会算错
const publicAutoSeconds = computed(() => publicAutoDeadline.value
  ? Math.ceil(remainingUntil(publicAutoDeadline.value, actionNow.value) / 1000)
  : 0)
const cancelledHand = ref(null)
const handKey = computed(() => `${props.table.id}:${props.table.handNumber}`)
const publicAutoCancelled = computed(() => !props.table.privateTable
  && (props.table.autoStartCancelled || cancelledHand.value === handKey.value))
const autoStartEmitted = ref(false)
// 没有服务端保留时间戳时（旧状态/兜底），沿用原来的相对倒计时
const autoStartSeconds = computed(() => {
  if (props.table.privateTable) return startButtonVisible.value && autoNext.value ? (tournament.value?.fastForward ? 1 : 3) : 0
  if (publicAutoCancelled.value || publicAutoDeadline.value) return 0
  return startButtonVisible.value ? 10 : 0
})
const nextHandCountdown = computed(() => publicAutoDeadline.value
  ? (publicAutoCancelled.value ? 0 : publicAutoSeconds.value)
  : autoCountdown.value)
const publicCountdownVisible = computed(() => canStart.value && Boolean(publicAutoDeadline.value)
  && !publicAutoCancelled.value && publicAutoSeconds.value > 0)
// 私人桌的筹码/超时限制不参与公开桌计时，否则 5 秒保留期结束会重启倒计时
const autoTimerEligible = computed(() => props.table.privateTable ? autoNextEligible.value : true)
// 公开桌的非创建人：只等房主开下一局
const waitingForOwner = computed(() => startReady.value && !startButtonVisible.value)
// 鱿鱼游戏：赔付没结清就不允许开下一局
const squidPending = computed(() => squidPenaltyPending(props.table))
const squidPendingText = computed(() => squidPenaltyPrompt(props.table))
const mySquidDebt = computed(() => me.value?.squidDebt || 0)
// 一轮结束后的赔付结算框：逐条显示「谁赔给谁多少罚金」
const squidSettlements = computed(() => props.table?.squid?.settlements || [])
const squidSettlementTotal = computed(() =>
  squidSettlements.value.reduce((sum, item) => sum + (Number(item.amount) || 0), 0))
// 鱿鱼面板默认收起成一条状态条：牌桌上下留给公共牌和手牌的空间很紧张，
// 平时常驻一整块面板会把牌桌压扁。明细按需展开。
const squidExpanded = ref(false)
// 本轮结算完时自动展开明细：这一轮的信息（谁拿了标记、谁被判鱿鱼、
// 谁赔了谁多少）只有这一刻最该被看到。
//
// 这里记的是「已经自动展开过的轮次号」，不是「刚刚结算」这种瞬时状态。
// 用瞬时状态的话，标记和复位发生在同一帧，展开出来只会闪一下又收回去。
// 服务端的赔付明细会保留到下一局开始才清空（resetSquidRound），
// 所以「轮次号 + 明细条数」足够稳定地认出这一轮结算过。
const squidRound = computed(() => Number(props.table?.squid?.round) || 0)
// 用户在这一轮手动收起过：之后别再自动弹回来打扰 TA
const squidCollapsedRound = ref(0)
const squidAutoRound = ref(0)
watch(() => `${props.table?.squid?.round}:${squidSettlements.value.length}`,
  () => {
    const round = Number(props.table?.squid?.round) || 0
    if (round > 0 && squidSettlements.value.length > 0 && squidAutoRound.value !== round) {
      squidAutoRound.value = round
    }
  }, { immediate: true })
// 自动展开的条件：本轮结算过、明细还在、用户没手动收起过
const squidAutoOpen = computed(() => squidAutoRound.value > 0
  && squidAutoRound.value === squidRound.value
  && squidAutoRound.value !== squidCollapsedRound.value
  && squidSettlements.value.length > 0)
// 有待结清赔付时强制展开：警告和「结算赔付」按钮是必须看到的信息，
// 不能被折叠藏起来（赔付没结清本来就不允许开下一局）。
const squidDetailOpen = computed(() => squidExpanded.value
  || Boolean(squidPendingText.value) || squidAutoOpen.value)
// 状态条整条可点：展开时点一下收起（自动展开的那次也要记住收起意愿），
// 收起时点一下展开。
function toggleSquidDetail() {
  if (squidDetailOpen.value) {
    squidExpanded.value = false
    if (squidAutoOpen.value) squidCollapsedRound.value = squidAutoRound.value
  } else {
    squidExpanded.value = true
  }
}
// 标记进度用一条进度条表示，而不是 N 个槽位：标记数最多能配到 60 个，
// 槽位画法在多标记时会换行，把面板撑高好几行。
const squidProgressPercent = computed(() => {
  const total = Number(props.table?.squid?.markerTotal) || 0
  if (total <= 0) return 0
  const sent = total - (Number(props.table?.squid?.markersRemaining) || 0)
  return Math.max(0, Math.min(100, Math.round((sent / total) * 100)))
})
// 本局试算：只有创建人能开关，打开后所有人都会收到 settlement
const canSettle = computed(() => Boolean(props.table.canSettle))
const settlement = computed(() => props.table.settlement || null)
const settlementVisible = computed(() => Boolean(settlement.value) && !settlementDismissed.value)
const actionClock = computed(() => turnClock(
  props.table.actionDeadline,
  props.table.actionTimeSeconds,
  actionNow.value
))
const focusedAwards = computed(() => currentAwards(props.table).filter(a => !a.refund && a.pool === focusedPool.value))
const focusedWinners = computed(() => focusedPool.value == null ? null : new Set(focusedAwards.value.map(a => a.playerId)))
useFeltLight(props, tableStage, sceneLayout, focusedWinners)
const potLabel = computed(() => focusedPool.value != null ? poolName({ pool:focusedPool.value })
  : props.table.bombHand ? '炸弹底池' : settledPot.value != null ? '结算底池' : '底池')
const potAmount = computed(() => focusedPool.value == null ? settledPot.value ?? props.table.pot
  : focusedAwards.value.reduce((sum,a) => sum+a.amount,0))
const winningCards = computed(() => {
  const active = focusedWinners.value
  return winningCardState(active ? { ...props.table, players:props.table.players.filter(p => active.has(p.id)) } : props.table)
})
const statusMessage = computed(() => payoutMessage(props.table, props.playerId))
const showdownHighlight = computed(() => props.table.phase === 'SHOWDOWN' && winningCards.value.active)
const quickRaises = computed(() => {
  const options = [
    { label: '½ 池', amount: quickRaiseTo(props.table, me.value, 0.5) },
    { label: '¾ 池', amount: quickRaiseTo(props.table, me.value, 0.75) },
    { label: '满池', amount: quickRaiseTo(props.table, me.value, 1) }
  ]
  if (tip.value?.recommendedAction === 'RAISE' && tip.value.raiseTo) {
    options.unshift({ label: '建议', amount: tip.value.raiseTo })
  }
  const seen = new Set()
  // 快捷加注会被筹码上限截断（之前上限是「全部筹码 − 1」，必然剩 1 枚）。
  // 现在上限是「全部筹码」，一旦被截到那一档，这一下就是全押，标签得说清楚，
  // 不能还写着「½ 池」让人以为只加了一半。
  const allInTarget = maxRaiseTo(props.table, me.value)
  return options.filter(option => option.amount && validRaise(props.table, me.value, option.amount)
    && !seen.has(option.amount) && seen.add(option.amount))
    .map(option => option.amount >= allInTarget && allInTarget > 0
      ? { ...option, label: '全押', allIn: true }
      : option)
})

watch([minRaiseTo, myTurn, () => props.table.phase, () => props.table.handNumber, customAvailable], ([minimum]) => {
  customRaiseExpanded.value = false
  raiseTo.value = minimum
}, { immediate: true })
watch(() => ({
  handNumber: props.table.handNumber,
  players: props.table.players.map(player => ({
    id: player.id,
    handBet: player.handBet
  }))
}), snapshot => {
  if (props.table.enhancedAnimations) return
  if (!betsInitialized) {
    previousBets = new Map(snapshot.players.map(player => [player.id, Number(player.handBet) || 0]))
    previousHandNumber = snapshot.handNumber
    betsInitialized = true
    return
  }
  const reset = snapshot.handNumber !== previousHandNumber
  const result = collectBetFlights(previousBets, snapshot.players, reset)
  previousBets = result.next
  previousHandNumber = snapshot.handNumber
  result.flights.forEach((flight, index) => {
    const seat = seats.value.find(item => item.player?.id === flight.playerId)
    if (!seat) return
    const id = ++flightSequence
    chipFlights.value.push({
      ...flight,
      id,
      position: seat.position,
      delay: index * 70
    })
    const timer = window.setTimeout(() => {
      chipFlights.value = chipFlights.value.filter(item => item.id !== id)
      flightTimers.delete(timer)
    }, 1_050 + index * 70)
    flightTimers.add(timer)
  })
}, { deep: true, immediate: true })
watch([
  () => props.table.phase,
  () => me.value?.chips,
  () => me.value?.reserveChips,
  () => props.table.defaultBuyIn
], () => {
  if (!betweenHands.value || canTopUp.value) return
  // 罚金赔付导致的低筹码不算「缺钱」，别把建议补码金额刷成一大笔覆盖用户输入
  if (!shouldAutoOpenTopUp(props.table, me.value)) return
  const suggestion = suggestedTopUp(props.table, me.value)
  if (suggestion > 0) chipAmount.value = suggestion
}, { immediate: true })
// 追加带入金额：没改过时跟着服务端状态刷新建议值；改过就尊重用户填的数
const rebuySuggestion = computed(() => suggestedRebuy(props.table, me.value))
watch(rebuySuggestion, (value) => {
  if (!rebuyEdited.value) rebuyAmount.value = value
}, { immediate: true })
function submitRebuy() {
  if (!canRebuy.value) return
  rebuyEdited.value = false
  emit('rebuy', Number(rebuyAmount.value))
}
watch([autoStartSeconds, autoTimerEligible, () => props.busy, () => props.connected], ([seconds, eligible, busy, connected]) => {
  clearAutoTimer()
  // 私人桌：保留窗口结束且勾选自动后倒 3 秒；公开桌：本手结束立即倒 10 秒
  if (!seconds || !eligible || busy || !connected) return
  autoCountdown.value = seconds
  autoTimer = window.setInterval(() => {
    autoCountdown.value--
    if (autoCountdown.value <= 0) {
      clearAutoTimer()
      if (!publicAutoCancelled.value) emit('start', false, props.table.handNumber)
    }
  }, 1000)
}, { immediate: true })
// 新保留窗口只重置发送标记，取消状态始终按手数判断
watch(() => `${props.table.id}:${props.table.handNumber}:${props.table.showdownHoldUntil}:${props.table.phase}`, () => {
  autoStartEmitted.value = false
})
// 绝对倒计时到 0：创建人在场且连接正常才自动开，只发一次
watch([publicAutoSeconds, publicShowdown, publicAutoReady, () => props.busy, () => props.connected],
  ([seconds, showdown, ready, busy, connected]) => {
    // 没有服务端保留时间戳的状态不走绝对自动开，交给相对倒计时兜底
    if (!showdown || !publicAutoDeadline.value || !ready
      || publicAutoCancelled.value || autoStartEmitted.value) return
    if (seconds > 0 || busy || !connected) return
    autoStartEmitted.value = true
    emit('start', false, props.table.handNumber)
  }, { immediate: true })
watch(myTurn, value => {
  if (value && effectsEnabled.value && navigator.vibrate) navigator.vibrate(70)
  if (!value) customRaiseExpanded.value = false
  if (value) {
    soundPanelOpen.value = false
    social.value?.close()
  }
})
watch(() => actionClock.value.seconds, (seconds, previous) => {
  if (!myTurn.value || !effectsEnabled.value || seconds === previous || seconds <= 0 || seconds > 5) return
  pokerAudio.tick(seconds, audioVolume.value)
  if (navigator.vibrate) navigator.vibrate(seconds <= 2 ? [35, 35, 35] : 24)
})
watch([betweenHands, () => me.value?.chips], ([between, chips]) => {
  if (!between) chipManagerOpen.value = false
  // 罚金赔付把筹码打到最低带入以下时不要自动弹补码菜单：
  // 那是应缴的罚款，不是「没钱继续」，弹出来既突兀又会打断赔付结算画面。
  else if (shouldAutoOpenTopUp(props.table, me.value)) {
    chipManagerOpen.value = chips === 0 || !comparisons.value.length || squidPending.value
  }
})
watch(settlement, value => { if (value) settlementDismissed.value = false })
const reviewDialog = ref(null)
watch([myTurn, () => props.table.lastHand?.handNumber], () => {
  if (reviewDialog.value?.open) reviewDialog.value.close()
})

const allInDialog = ref(null)
const turnExpired = computed(() => Boolean(props.table.actionDeadline) && !actionClock.value.seconds)
const actionLocked = computed(() => props.busy || !props.connected || turnExpired.value || !!props.riverStep)
watch([myTurn, () => props.connected, () => props.table.version, turnExpired], () => {
  if (allInDialog.value?.open) allInDialog.value.close()
})

function act(type, amount = raiseTo.value) {
  if (props.riverStep || props.busy || !props.connected || !myTurn.value || turnExpired.value) return
  if (type === 'ALL_IN' || (type === 'RAISE' && Number(amount) === maxRaiseTo(props.table, me.value))) {
    if (allInAllowed.value) allInDialog.value.showModal()
    return
  }
  emit('action', { type, raiseTo: type === 'RAISE' ? Number(amount) : null })
}

function confirmAllIn() {
  if (!allInDialog.value.open) return
  allInDialog.value.close()
  if (props.riverStep || props.busy || !props.connected || !myTurn.value || !allInAllowed.value || turnExpired.value) return
  emit('action', { type: 'ALL_IN', raiseTo: null })
}

function startHand() {
  if (!canStart.value || props.busy || !props.connected) return
  clearAutoTimer()
  autoStartEmitted.value = true
  // 有人桌上没筹码时先确认一次：确定立即开始，取消则留时间等 TA 补码
  const prompt = topUpWaitPrompt(props.table)
  if (prompt && !window.confirm(prompt)) return
  emit('start', true, props.table.handNumber)
}

function cancelAutoStart() {
  clearAutoTimer()
  if (props.table.privateTable) return
  cancelledHand.value = handKey.value
  emit('cancel-auto-start', props.table.handNumber)
}

function clearAutoTimer() {
  if (autoTimer) window.clearInterval(autoTimer)
  autoTimer = null
  autoCountdown.value = 0
}

function toggleAutoNext() {
  localStorage.setItem('poker.autoNext', String(autoNext.value))
}

function saveSoundSettings() {
  saveAudioPreferences({
    musicEnabled: musicEnabled.value,
    volume: audioVolume.value,
    voiceEnabled: voiceEnabled.value,
    effectsEnabled: effectsEnabled.value,
    tableEnabled: tableEnabled.value
  })
}

function toggleSoundPanel() {
  soundPanelOpen.value = !soundPanelOpen.value
  if (soundPanelOpen.value) social.value?.close()
}

function unlockAudio() {
  pokerAudio.unlock(audioVolume.value, tableEnabled.value && props.table.enhancedAnimations)
  if (musicEnabled.value) {
    pokerAudio.startMusic(audioVolume.value).then(playing => {
      musicStatus.value = playing ? '正在播放' : '播放被浏览器阻止，请再次点击'
    })
  }
}

async function toggleMusic() {
  saveSoundSettings()
  if (musicEnabled.value) {
    musicStatus.value = '正在启动…'
    const playing = await pokerAudio.startMusic(audioVolume.value)
    musicStatus.value = playing ? '正在播放' : '播放被浏览器阻止，请再次点击'
  } else {
    pokerAudio.stopMusic()
    musicStatus.value = ''
  }
}

function updateVolume() {
  pokerAudio.setVolume(audioVolume.value)
  if (audioVolume.value && tableEnabled.value && props.table.enhancedAnimations) pokerAudio.unlock(audioVolume.value, true)
  saveSoundSettings()
}

function toggleTableSound() {
  saveSoundSettings()
  if (tableEnabled.value) pokerAudio.unlock(audioVolume.value, true)
  else pokerAudio.table.stop()
}

function toggleVoice() {
  saveSoundSettings()
  if (!voiceEnabled.value) window.speechSynthesis?.cancel()
}

function toggleEffects() {
  saveSoundSettings()
  if (effectsEnabled.value) pokerAudio.tick(4, audioVolume.value)
}

function transfer(type, amount = transferAmount.value) {
  emit('chips', type, Number(amount))
}

function percent(value) {
  return `${Math.round((Number(value) || 0) * 100)}%`
}

// 盈亏带上符号，方便一眼看出谁该收钱、谁该付钱
function signed(value) {
  const amount = Number(value) || 0
  return amount > 0 ? `+${amount}` : String(amount)
}

function communityEffect(index) {
  return boardMotion(index)
}

function communityHighlighted(card) {
  if (shot.value) return shot.value.highlight.has(card)
  return showdownHighlight.value && winningCards.value.community.has(card)
}

function communityMuted(card) {
  return showdownHighlight.value && !winningCards.value.community.has(card)
}

function holeCardMotion(player, card) {
  if (props.table.phase === 'SHOWDOWN' && card !== '??' && player.id !== props.playerId) return 'reveal'
  return 'deal'
}

function holeCardHighlighted(player, card) {
  if (shot.value) return shot.value.seats.get(player.id)?.won && shot.value.highlight.has(card)
  return showdownHighlight.value && Boolean(player.winner)
    && Boolean(winningCards.value.bestByPlayer.get(player.id)?.has(card))
}

function holeCardMuted(player, card) {
  if (!showdownHighlight.value || player.status === 'FOLDED') return false
  const best = winningCards.value.bestByPlayer.get(player.id)
  return !player.winner || !best?.has(card)
}

onMounted(() => {
  clockTimer = window.setInterval(() => { actionNow.value = Date.now() }, 200)
  stageObserver = new ResizeObserver(([entry]) => {
    const { width, height } = entry.contentRect
    const compact = window.matchMedia('(max-width: 700px)').matches
    const stage = entry.target
    const shell = stage.closest('.room-shell')
    const footer = shell.getBoundingClientRect().bottom - stage.getBoundingClientRect().bottom
    const safe = parseFloat(getComputedStyle(shell).getPropertyValue('--safe-bottom')) || 0
    const budget = stageHeight(height, footer, shell.clientWidth, safe)
    const { layout, zoom } = fitTableScene(width, budget, compact)
    sceneTop.value = Math.max(0, (budget / zoom - layout.sceneHeight) / 2)
    sceneLayout.value = layout
    sceneZoom.value = zoom
  })
  stageObserver.observe(tableStage.value)
})

onBeforeUnmount(() => {
  clearAutoTimer()
  clearTimeout(editorTimer)
  stageObserver?.disconnect()
  if (clockTimer) window.clearInterval(clockTimer)
  flightTimers.forEach(timer => window.clearTimeout(timer))
  flightTimers.clear()
  pokerAudio.destroy()
})
</script>

<template>
  <svg class="svg-defs" aria-hidden="true" focusable="false">
    <!-- 章鱼标记：不用 emoji，避免系统字形跳色 -->
    <symbol id="squid-glyph" viewBox="0 0 16 16">
      <!-- 用 mask 把眼睛挖空，这样图标放在任何底色上都清晰 -->
      <mask id="squid-glyph-mask">
        <rect width="16" height="16" fill="#fff" />
        <circle cx="6.4" cy="4.9" r="1.15" fill="#000" />
        <circle cx="9.6" cy="4.9" r="1.15" fill="#000" />
      </mask>
      <g fill="currentColor" mask="url(#squid-glyph-mask)">
        <!-- 圆脑袋 -->
        <ellipse cx="8" cy="5.4" rx="3.9" ry="3.5" />
        <!-- 四条触手：左右各两条，向下张开 -->
        <path d="M5.2 7.6c-1.5.6-2.6 1.9-2.7 3.3-.05.75.6 1.05 1.05.6.4-.4.5-1.15.85-1.85.25.55.3 1.35.15 2.05-.2.8.5 1.2 1.05.8.4-.3.5-.95.8-1.6.3.65.4 1.3.8 1.6.55.4 1.25 0 1.05-.8-.15-.7-.1-1.5.15-2.05.35.7.45 1.45.85 1.85.45.45 1.1.15 1.05-.6-.1-1.4-1.2-2.7-2.7-3.3z" />
      </g>
    </symbol>
  </svg>
  <main class="room-shell" :data-theme="theme" :data-face="face" :class="{
    'final-table': tournament?.field?.finalTable,
    'fast-hand': tournament?.fastForward,
    'has-turn-controls': myTurn,
    'active-hand': !betweenHands,
    'between-hands': betweenHands,
    'can-start': startButtonVisible || canShowCards,
    'chip-manager-open': betweenHands && chipManagerOpen,
    'strategy-open': !betweenHands && strategyExpanded,
    'custom-raise-open': myTurn && customRaiseExpanded
  }" @pointerdown="unlockAudio(); dismissTray($event)" @keydown.esc="leavePanelOpen = false">
    <RunVote v-if="table.runVote" :key="handKey" :vote="table.runVote" :hand="table.handNumber"
      :now="actionNow" :ready="connected && !busy" :automatic="autoVote"
      @vote="(hand, agree) => emit('run-vote', hand, agree)" />
    <dialog ref="allInDialog" class="poker-dialog" aria-labelledby="all-in-title">
      <h2 id="all-in-title">{{ callAmount >= me?.chips ? '确认全押跟注？' : '确认全押？' }}</h2>
      <p>再投入 <strong>{{ me?.chips }}</strong>，本轮累计 {{ maxRaiseTo(table, me) }}。桌上剩余 0。</p>
      <p v-if="table.actionDeadline">剩余 {{ actionClock.seconds }} 秒，确认期间继续计时。</p>
      <footer>
        <button type="button" autofocus @click="allInDialog.close()">取消</button>
        <button type="button" class="danger confirm-all-in" :disabled="busy || !connected || turnExpired"
          @click="confirmAllIn">全押 {{ me?.chips }}</button>
      </footer>
    </dialog>
    <dialog v-if="table.lastHand" ref="reviewDialog" class="poker-dialog hand-review" aria-labelledby="review-title">
      <header>
        <h2 id="review-title">第 {{ table.lastHand.handNumber }} 手复盘</h2>
        <button type="button" aria-label="关闭复盘" @click="reviewDialog.close()">×</button>
      </header>
      <template v-if="table.handNumber === table.lastHand.handNumber && verdict">
        <strong class="compare-reason">{{ verdict }}</strong>
        <ShowdownHands :rows="comparisons" :viewer="playerId" />
      </template>
      <RunBoards v-if="table.lastHand.boards?.length === 2" review :boards="table.lastHand.boards"
        :awards="table.lastHand.awards" :viewer="playerId" />
      <p v-if="ownPayout" class="own-payout">你本手收回 {{ ownPayout.received }} · 净 {{ ownPayout.net }}<template v-if="table.squid">（不含鱿鱼赔付）</template></p>
      <div v-if="sevenPayment" class="seven-review">
        <strong>72 互付 · {{ sevenPayment.nickname }} +{{ sevenPayment.total }}</strong>
        <span v-for="p in payers" :key="p.id">{{ p.name }} −{{ p.amount }}</span>
      </div>
      <p><strong>底池 {{ table.lastHand.pot }}</strong><template v-if="!table.lastHand.awards?.length"> · {{ table.lastHand.result }}</template></p>
      <div v-if="table.lastHand.awards?.length" class="pot-awards" aria-label="派彩明细">
        <div v-for="(award, index) in table.lastHand.awards" :key="index">
          <small>{{ poolName(award) }}</small>
          <span>{{ award.playerId === playerId ? '你' : award.nickname }}</span>
          <strong>+{{ award.amount }}</strong>
        </div>
      </div>
      <RiverChallenge v-if="canChallenge" :key="table.handNumber" :players="challengePlayers"
        :board="table.communityCards" :viewer="playerId" />
      <ol>
        <li v-for="(event, index) in table.lastHand.events" :key="index">
          <small>{{ event.street }}</small><span>{{ event.text }}</span><small>池 {{ event.pot }}</small>
        </li>
      </ol>
    </dialog>
    <header class="room-header">
      <button class="ghost-button room-back" aria-label="离桌选项" :aria-expanded="leavePanelOpen"
        @click="leavePanelOpen = !leavePanelOpen"><span aria-hidden="true">←</span><span>离桌</span></button>
      <div class="room-identity">
        <div class="room-meta"><span>{{ table.phaseLabel }}</span><i></i><span>HAND {{ table.handNumber || 0 }}</span>
          <button v-if="table.lastHand && !myTurn" class="review-open" type="button" aria-label="上一手复盘"
            @click="reviewDialog.showModal()">复盘</button></div>
        <h1><b v-if="table.sevenTwoBB" class="seven-tag">72 · {{ table.sevenTwoBB }} BB</b>{{ table.name }}</h1>
      </div>
      <div class="room-tools">
        <button v-if="!betweenHands && !tournament && me && !me.leaving" type="button"
          class="chip-manager-toggle plan-toggle" :aria-expanded="planOpen" @click="togglePlan">
          {{ me.chipPlan ? '已约 ' + me.chipPlan.target : '预约筹码' }}
        </button>
        <button v-if="tournament && !tournament.champion" class="form-open pause-open" type="button"
          :disabled="busy || !connected || me?.leaving" @click="emit('pause', !tournament.paused)"
          :aria-label="tournament.paused ? '继续比赛' : '暂停并存档'">{{ tournament.paused ? '▶' : '暂停' }}</button>
        <button v-if="!tournament" class="form-open" @click="standings.open()" aria-label="本桌战绩与称号">♛</button>
        <div class="connection" :class="{ online: connected }">
          <span></span>{{ connected ? '实时在线' : '正在重连' }}
        </div>
        <button v-if="canSettle" class="settlement-toggle" aria-label="本局试算" type="button" :class="{ active: settlementVisible }"
          :aria-expanded="Boolean(settlement)" :disabled="busy" title="本局试算：计算所有人的盈亏与最快转账方案"
          @click="emit('settle', !settlement)"><span aria-hidden="true">¥</span><b>本局试算</b></button>
        <button class="sound-settings-button" type="button" :class="{ active: musicEnabled || voiceEnabled || effectsEnabled || (table.enhancedAnimations && tableEnabled) }"
          :aria-expanded="soundPanelOpen" aria-label="牌桌与声音设置" @click="toggleSoundPanel"><span aria-hidden="true">⚙</span><b>设置</b></button>
      </div>
    </header>

    <section v-if="planOpen && !betweenHands && !tournament && me && !me.leaving" class="leave-panel chip-plan" aria-label="预约筹码">

      <button class="gold" :class="{ active: planMatches('TOP_UP', table.minBuyIn) }"
        :aria-pressed="planMatches('TOP_UP', table.minBuyIn)" :disabled="busy || !connected"
        @click="submitPlan('TOP_UP', table.minBuyIn)">
        {{ planMatches('TOP_UP', table.minBuyIn) ? '已预约到' : '预约到' }} {{ table.minBuyIn }}
      </button>
      <button class="ghost-button" :class="{ active: planMatches('ADJUST', table.maxBuyIn) }"
        :aria-pressed="planMatches('ADJUST', table.maxBuyIn)" :disabled="busy || !connected"
        @click="submitPlan('ADJUST', table.maxBuyIn)">
        {{ planMatches('ADJUST', table.maxBuyIn) ? '已预约到' : '预约到' }} {{ table.maxBuyIn }}
      </button>
    </section>
    <Standings ref="standings" :awards="awards" :table="table" :viewer="playerId" />
    <section v-if="leavePanelOpen" class="leave-panel" aria-label="离桌选项">
      <header><strong>离开牌桌</strong><button type="button" aria-label="关闭离桌选项" @click="leavePanelOpen = false">×</button></header>
      <p v-if="tournament">退出后本场比赛结束。<template v-if="tournament.entryFee > 0">已扣报名费 {{ tournament.entryFee }} AI 金币，提前退出不退，已结算奖励不受影响。</template><template v-else>本场为免费锦标赛，账号金币不变。</template>暂离会暂停比赛，保留手牌、筹码和剩余行动时间。</p>
      <p v-else>{{ betweenHands ? '结算离桌后可加入其他牌桌，筹码与战绩会保留。' : '本手结束后结算离桌，不影响本手下注和获胜资格。等待期间仍可行动。' }}</p>
      <button class="gold" :disabled="busy || !connected || me?.leaving" @click="leavePanelOpen = false; clearAutoTimer(); emit('settle-leave')">
        {{ me?.leaving ? '已预约本手结束后离桌' : tournament && betweenHands ? '退出锦标赛' : betweenHands ? '结算离桌' : '本手结束后离桌' }}
      </button>
      <button class="ghost-button" @click="emit('leave')">{{ tournament && !tournament.champion ? '暂停并返回大厅' : '暂离并保留座位' }}</button>
    </section>

    <section v-if="settlementVisible" class="settlement-panel" aria-label="本局试算">
      <header>
        <div><p class="eyebrow">SETTLEMENT</p><strong>本局试算</strong></div>
        <div class="settlement-head-actions">
          <button v-if="canSettle" type="button" :disabled="busy" @click="emit('settle', false)">对全员收起</button>
          <button type="button" aria-label="关闭本局试算" @click="settlementDismissed = true">×</button>
        </div>
      </header>
      <div class="settlement-rows">
        <div class="settlement-row settlement-legend">
          <span>玩家</span><span>累计带入</span><span>比赛筹码</span><span>盈亏</span>
        </div>
        <div v-for="row in settlement.players" :key="row.id" class="settlement-row">
          <span class="settlement-name">
            {{ row.nickname }}<i v-if="row.owner" class="settlement-tag">房主</i><i v-if="row.ai" class="settlement-tag">AI</i>
          </span>
          <span>{{ row.bankroll }}</span>
          <span>{{ row.current }}</span>
          <span :class="{ 'settlement-win': row.net > 0, 'settlement-loss': row.net < 0 }">{{ signed(row.net) }}</span>
        </div>
      </div>
      <div class="settlement-plan">
        <strong>最快转账方案<template v-if="settlement.transfers.length">（{{ settlement.transfers.length }} 笔）</template></strong>
        <p v-if="!settlement.transfers.length" class="settlement-empty">现在不输不赢，不需要转账。</p>
        <ul v-else class="settlement-transfers">
          <li v-for="(transfer, index) in settlement.transfers" :key="index">
            <span class="settlement-from">{{ transfer.from }}</span>
            <i aria-hidden="true">→</i>
            <span class="settlement-to">{{ transfer.to }}</span>
            <strong>{{ transfer.amount }}</strong>
          </li>
        </ul>
      </div>
      <small class="settlement-note">{{ settlement.note }}</small>
    </section>

    <div v-if="!connected" class="connection-banner" role="status">
      <span><strong>正在恢复连接</strong><small>行动计时仍由服务器继续，恢复同步后可操作</small></span>
      <button type="button" :disabled="refreshing" @click="emit('refresh')">{{ refreshing ? '同步中…' : '重试同步' }}</button>
    </div>

    <section v-if="soundPanelOpen" class="sound-panel" aria-label="声音设置">
      <header><strong>牌桌与声音设置</strong><button type="button" @click="soundPanelOpen = false">关闭</button></header>
      <div class="table-preferences">
        <label>桌布<select v-model="theme"><option v-for="(text,key) in themes" :key="key" :value="key">{{ text }}</option></select></label>
        <label>牌面<select v-model="face"><option v-for="(text,key) in faces" :key="key" :value="key">{{ text }}</option></select></label>
        <label>我的头像（本机）<select v-model="portrait"><option v-for="(text,key) in portraits" :key="key" :value="key">{{ text }}</option></select></label>
        <label>快捷加注<select v-model="quickConfirm"><option value="direct">直接加注</option><option value="preview">预览后确认</option></select></label>
      </div>
      <label v-if="table.enhancedAnimations" class="sound-toggle peek-toggle">
        <span><strong>手动搓牌</strong><small>长按或上滑看牌，松开盖回</small></span>
        <input v-model="peekMode" type="checkbox" true-value="hold" false-value="direct" />
      </label>
      <label v-if="table.privateTable" class="sound-toggle equity-toggle">
        <span><strong>显示手牌胜率</strong><small>按随机对手手牌估算，平局按份额计算</small></span>
        <input v-model="showEquity" type="checkbox" />
      </label>
      <p v-if="table.bombPot" class="bomb-terms">炸弹底池 · {{ bombFrequency(table.bombPot.interval) }}触发，每人 {{ table.bombPot.blinds }} BB（{{ table.bombPot.blinds * table.bigBlind }}）</p>
      <label v-if="table.runTwice" class="sound-toggle">
        <span><strong>本桌始终同意跑两次</strong><small>全押后有效底池超过 60 BB 时自动同意</small></span>
        <input v-model="autoVote" type="checkbox" @change="saveVotePreference" />
      </label>
      <label class="sound-toggle">
        <span><strong>背景音乐</strong><small :class="{ playing: musicStatus === '正在播放' }">{{ musicStatus || '轻柔牌桌氛围音乐' }}</small></span>
        <input v-model="musicEnabled" type="checkbox" @change="toggleMusic" />
      </label>
      <label class="volume-setting">
        <span>音量 <strong>{{ audioVolume }}%</strong></span>
        <input v-model.number="audioVolume" type="range" min="0" max="100" step="1" @input="updateVolume" />
      </label>
      <label class="sound-toggle">
        <span><strong>语音表情</strong><small>朗读牌桌玩家的快捷短语</small></span>
        <input v-model="voiceEnabled" type="checkbox" @change="toggleVoice" />
      </label>
      <label class="sound-toggle">
        <span><strong>屏蔽互动</strong><small>隐藏表情、道具和 AI 回应，关闭互动语音</small></span>
        <input v-model="muted" type="checkbox" />
      </label>
      <label v-if="table.enhancedAnimations" class="sound-toggle">
        <span><strong>牌桌音效</strong><small>发牌、翻牌与筹码碰撞声</small></span>
        <input v-model="tableEnabled" type="checkbox" @change="toggleTableSound" />
      </label>
      <label class="sound-toggle">
        <span><strong>行动提示</strong><small>最后 5 秒滴答音与轻震动</small></span>
        <input v-model="effectsEnabled" type="checkbox" @change="toggleEffects" />
      </label>
    </section>

    <section v-if="table.squid" class="squid-panel" :class="{ expanded: squidDetailOpen }" aria-label="鱿鱼游戏">
      <button class="squid-bar" type="button" :aria-expanded="squidDetailOpen"
        @click="toggleSquidDetail">
        <span class="squid-mark" aria-hidden="true"><svg viewBox="0 0 16 16"><use href="#squid-glyph" /></svg></span>
        <span class="squid-bar-title">
          <strong>鱿鱼游戏</strong>
          <small>第 {{ table.squid.round }} 轮 · 罚金 {{ table.squid.penaltyBigBlinds }} BB</small>
        </span>
        <span class="squid-bar-progress" role="img"
          :aria-label="`已发出 ${table.squid.markerTotal - table.squid.markersRemaining} 个标记，共 ${table.squid.markerTotal} 个`">
          <i><b :style="{ width: `${squidProgressPercent}%` }"></b></i>
          <small>{{ table.squid.markerTotal - table.squid.markersRemaining }}/{{ table.squid.markerTotal }}</small>
        </span>
        <span class="squid-bar-stat"><small>剩余标记</small><strong>{{ table.squid.markersRemaining }} <i>/ {{ table.squid.markerTotal }}</i></strong></span>
        <span class="squid-bar-stat"><small>赔付</small><strong>{{ table.squid.penaltyAmount }} <i>筹码</i></strong></span>
        <span v-if="!squidPendingText" class="squid-bar-toggle" aria-hidden="true">{{ squidDetailOpen ? '收起' : '明细' }}</span>
      </button>

      <div v-if="squidDetailOpen" class="squid-detail">
        <small class="squid-round-info">第 {{ table.squid.round }} 轮 · 剩余 {{ table.squid.markersRemaining }} 个标记 · 每位鱿鱼向每位有标记者赔付 {{ table.squid.penaltyAmount }} 筹码</small>
        <div class="squid-markers">
          <span v-for="player in table.squid.players" :key="player.id" class="squid-chip"
            :class="{ squid: player.squidId, marked: player.markers > 0 }">
            <strong>{{ player.nickname }}</strong>
            <small v-if="player.markers > 0"><svg class="squid-glyph" viewBox="0 0 16 16" aria-hidden="true"><use href="#squid-glyph" /></svg> ×{{ player.markers }}</small>
            <small v-else-if="player.squidId" class="squid-chip-debt">鱿鱼<template v-if="player.debt > 0"> · 欠 {{ player.debt }}</template></small>
            <small v-else>无标记</small>
          </span>
        </div>
        <p v-if="squidPendingText" class="squid-warning" role="alert">{{ squidPendingText }}</p>
        <div v-if="squidSettlements.length" class="squid-settlement-box" aria-label="鱿鱼赔付结算">
          <header>
            <span class="squid-settlement-title">本轮赔付结算</span>
            <span class="squid-settlement-total">应赔共 {{ squidSettlementTotal }} 筹码</span>
          </header>
          <ul class="squid-settlement-list">
            <li v-for="item in squidSettlements" :key="`${item.squidId}-${item.recipientId}`"
              class="squid-settlement-row" :class="{ pending: !item.settled }">
              <span class="squid-settlement-flow">
                <strong class="squid-payer">{{ item.squid }}</strong>
                <span class="squid-arrow" aria-hidden="true">→</span>
                <strong class="squid-recipient">{{ item.recipient }}</strong>
              </span>
              <span class="squid-settlement-amount">{{ item.amount }} 筹码</span>
              <span class="squid-settlement-state" :class="{ pending: !item.settled }">
                {{ item.waived > 0 ? `实赔 ${item.paid}，免除 ${item.waived}` : item.settled ? '已赔付' : `已赔 ${item.paid}，还欠 ${item.outstanding}` }}
              </span>
            </li>
          </ul>
        </div>
        <p v-if="mySquidDebt > 0 && me.goldChips === 0" class="squid-warning">还欠 {{ mySquidDebt }}，余额已用完。请在离桌选项中结算离桌，剩余欠款将免除。</p>
        <button v-else-if="mySquidDebt > 0" class="gold squid-settle" type="button" :disabled="busy || !connected"
          @click="emit('settle-squid')">结算鱿鱼赔付 {{ mySquidDebt }} 筹码</button>
      </div>
    </section>

    <section ref="tableStage" class="table-stage">
      <div v-if="tournament?.paused" class="pause-cover">
        <section role="status">
          <small>第 {{ table.handNumber }} 手 · {{ tournament.alive }} 人在赛</small>
          <strong>比赛已暂停</strong>
          <span>进度已保存，行动计时已冻结</span>
          <button class="gold" :disabled="busy || !connected" @click="emit('pause', false)">继续比赛</button>
          <button class="ghost-button" :disabled="busy" @click="emit('leave')">返回大厅</button>
        </section>
      </div>
      <div class="table-scene" :inert="tournament?.paused" :class="{ ring, 'duel-field':shot }" :style="{ zoom: sceneZoom, marginTop: sceneTop + 'px', width: `${sceneLayout.sceneWidth}px`, height: `${sceneLayout.sceneHeight}px` }">
      <div class="poker-table" :data-heat="heat" :data-finish="shot?.result || null" :class="{ enhanced: table.enhancedAnimations, 'short-table': sceneLayout.tableHeight < 370,
        'duel-live': shot, 'duel-pair': shot?.pair, 'major-pot': (settledPot ?? table.pot) >= 20 * table.bigBlind, 'river-focus': riverStep && riverStep !== 'runout' }" :style="{ width: `${sceneLayout.tableWidth}px`, height: `${sceneLayout.tableHeight}px` }">
        <div v-if="table.enhancedAnimations" class="rail-skin" aria-hidden="true"
          :style="{ width:sceneLayout.tableWidth+'px',height:sceneLayout.tableHeight+'px' }">
          <svg v-for="inset in [0,1]" :key="inset" focusable="false">
            <ellipse cx="50%" cy="50%" rx="50%" ry="50%"/>
          </svg>
        </div>
        <div v-if="table.enhancedAnimations && connected && !tournament?.fastForward && !tournament?.paused"
          class="felt-light" aria-hidden="true"><i></i><b></b><span></span></div>
        <TableMoment v-if="table.enhancedAnimations && connected && !tournament?.fastForward && !tournament?.paused" :table="table" :heat="heat" :layout="sceneLayout"
          :reversal="reversalBadge?.text" :shock="['one','rare'].includes(reversalBadge?.tier)" />
        <div class="felt-copy">
          <span><i>♠</i> RIVER ROOM <i>♦</i></span>
          <small>NO LIMIT · {{ table.smallBlind }}/{{ table.bigBlind }}</small>
        </div>
        <div class="board" :class="{ 'double-board':runs }">
          <template v-if="runs">
            <RunBoards :spatial="table.enhancedAnimations" :boards="runs" :awards="table.runAwards || table.lastHand.awards" :active="table.activeRun"
              :step="riverStep" :viewer="playerId" :highlight="shot?.highlight" />
            <button v-if="riverStep" type="button" class="run-skip" @click="emit('skip-river')">
              第 {{ table.activeRun }} 次 · 跳过 ›
            </button>
          </template>
          <div v-else class="community-cards" :class="{ 'bomb-board':table.bombPot }">
            <span v-if="table.enhancedAnimations" class="deal-pack" aria-hidden="true"></span>
            <span v-if="ringSpeech" role="status" class="ring-speech">{{ ringSpeech }}</span>
            <PlayingCard v-for="(card, index) in table.communityCards" :spatial="table.enhancedAnimations"
              :key="`${table.handNumber}-${card}-${index}`"
              :value="card"
              :class="{ 'river-face': index === 4 && riverStep === 'face' }"
              :motion="table.enhancedAnimations ? '' : communityEffect(index).name"
              :delay="communityEffect(index).delay"
              :highlighted="communityHighlighted(card)"
              :muted="communityMuted(card)" />
            <PlayingCard v-if="riverStep === 'cover'" key="river-cover" spatial class="river-cover" />
            <template v-else>
              <div v-for="index in 5 - table.communityCards.length" :key="`slot-${index}`" class="empty-card"></div>
            </template>
            <span v-if="shot?.pair" class="duel-mark" aria-hidden="true">ALL IN</span>
            <button v-if="riverStep" class="river-skip" type="button" @click="emit('skip-river')">
              <template v-if="!shot?.pair">{{ riverStep === 'runout' ? '全押发牌' : '河牌' }} · </template>跳过 ›
            </button>
            <b v-if="table.bombPot && !riverStep && !ringSpeech && !reversalBadge" class="bomb-tag"
              :class="{ live:table.bombHand && !betweenHands }">{{ bombLabel(table) }}</b>
            <span v-if="reversalBadge" class="river-comeback" :data-tier="reversalBadge.tier" role="status">{{ reversalBadge.text }}</span>
          </div>
          <div class="board-summary">
            <ChipStack v-if="table.enhancedAnimations" :amount="potAmount" :blind="table.bigBlind" />
            <div class="pot" :class="{ collecting: chipFlights.length, 'bomb-live':table.bombHand }">{{ potLabel }} <strong>{{ potAmount }}</strong></div>
            <span v-if="!unread && table.myHandCategory && !verdict && !runs" class="my-hand" aria-label="我的当前牌型">{{ table.myHandCategory }}</span>
          </div>
          <div v-if="table.pots?.length > 1" class="side-pots">
            <span v-for="(amount, index) in table.pots" :key="index">{{ index ? `边池 ${index}` : '主池' }} {{ amount }}</span>
          </div>
        </div>

        <div v-if="shot" class="duel-lighting" aria-hidden="true">
          <i></i><i></i>
          <span v-if="riverStep === 'cover'" :key="table.activeRun" class="duel-pulse"></span>
          <span v-if="shot.result" class="duel-burst"></span>
        </div>
        <div v-if="table.enhancedAnimations" class="motion-layer" aria-hidden="true">
          <div v-for="t in trails" :key="t.id" class="chip-stream" :class="[t.kind,t.move]"
            :style="t.style" @animationend.self="removeTrail(t.id)" @animationcancel.self="removeTrail(t.id)">
            <ChipStack v-if="t.amount" moving compact :amount="t.amount" :blind="table.bigBlind" :move="t.move" />
            <template v-if="t.kind === 'fold'"><i></i><i></i></template>
            <i v-if="t.kind === 'check'">过牌</i>
            <strong v-if="t.label" :class="{ 'payout-label':t.kind === 'payout' }">{{ t.label }}</strong>
          </div>
        </div>
        <div v-else class="chip-flight-layer" aria-hidden="true">
          <div v-for="flight in chipFlights" :key="flight.id"
            class="chip-flight" :class="`chip-flight-${flight.position}`"
            :style="{ '--flight-delay': `${flight.delay}ms` }">
            <i></i><i></i><i></i><strong>+{{ flight.amount }}</strong>
          </div>
        </div>

        <div v-for="seat in seats" :key="seat.actualSeat" class="seat"
          :data-duelist="shot?.seats.get(seat.player?.id)?.side"
          :style="ringPosition(table.maxPlayers, seat.position)" :class="[`seat-${seat.position}`, {
          empty: !seat.player,
          knocked: tournament?.places[seat.player?.id] > 1 && !seat.player?.cards.length,
          active: seat.player?.currentTurn && connected,
          'time-low': seat.player?.currentTurn && actionClock.urgent,
          mine: seat.player?.id === playerId,
          winner: seat.player?.winner,
          'last-marker': table.squid?.markersRemaining === 1 && seat.player?.squidMarkers === 0 && seat.player.cards.length === 2,
          'duel-takes': shot?.seats.get(seat.player?.id)?.won,
          'pool-focus': focusedWinners?.has(seat.player?.id),
          comeback: comeback && seat.player?.id === comeback,
           'all-in': !betweenHands && seat.player?.status === 'ALL_IN',
           folded: seat.player?.status === 'FOLDED'
        }]">
          <template v-if="seat.player">
            <div class="hole-cards" :class="{ visible: table.phase === 'SHOWDOWN' && seat.player.cards.some(card => card !== '??') }">
              <PlayingCard v-for="(card, index) in seat.player.id === playerId ? myCards : seat.player.cards" :spatial="table.enhancedAnimations"
                :key="`${table.handNumber}-${seat.player.id}-${card}-${index}`"
                :value="card"
                :motion="table.enhancedAnimations ? '' : holeCardMotion(seat.player, card)"
                :delay="seat.position * 45 + index * 100"
                :highlighted="holeCardHighlighted(seat.player, card)"
                :muted="holeCardMuted(seat.player, card)"
                small />
              <button v-if="seat.player.id === playerId && canPeek" v-bind="peekInput">搓牌</button>
              <span v-if="seat.player.id === playerId && liveEquity != null" class="hand-equity"
                title="对随机手牌的预计摊牌胜率，平局按份额计算">
                <small>胜率</small><strong>{{ percent(liveEquity) }}</strong>
                <i aria-hidden="true" :style="{ transform:'scaleX(' + liveEquity + ')' }"></i>
              </span>
            </div>
            <div class="player-chip" :title="seat.player.status">
              <button class="seat-avatar" type="button" :data-avatar="seat.player.id"
                :disabled="muted" :aria-label="seat.player.id === playerId ? '发送表情' : '给' + seat.player.nickname + '送道具'"
                @click="social?.open(seat.player.id === playerId ? null : seat.player.id)">
                <TableArt v-if="seat.player.ai" :kind="persona(seat.player).kind" />
                <span v-else-if="seat.player.avatarInitial">{{ seat.player.avatarInitial }}</span>
                <TableArt v-else-if="seat.player.id === playerId && portrait !== 'initial'" :kind="portrait" />
                <span v-else>{{ Array.from(seat.player.nickname)[0] }}</span>
                <i v-if="table.enhancedAnimations && seat.player.form?.streak >= 3" class="form-emblem hot" aria-label="至少三连胜">🔥</i>
                <i v-else-if="table.enhancedAnimations && seat.player.form?.losses >= 5" class="form-emblem cold" aria-label="至少五连败">☁</i>
                <span v-if="reactions.get(seat.player.id)?.kind" :key="reactions.get(seat.player.id).key"
                    class="seat-reaction" :class="reactions.get(seat.player.id).kind">
                    <TableArt :kind="reactions.get(seat.player.id).kind" animated />
                </span>
              </button>
              <div v-if="seat.player.currentTurn && !seat.player.ai" class="action-clock"
                :class="{ urgent: actionClock.urgent, expired: actionClock.seconds === 0 }"
                role="timer"
                :aria-label="`剩余行动时间 ${actionClock.seconds} 秒`">
                <svg viewBox="0 0 40 40" aria-hidden="true">
                  <circle class="clock-track" cx="20" cy="20" r="17" pathLength="100"></circle>
                  <circle class="clock-progress" cx="20" cy="20" r="17" pathLength="100"
                    :style="{ strokeDashoffset: 100 - actionClock.progress * 100 }"></circle>
                </svg>
                <strong>{{ actionClock.seconds || '!' }}</strong>
              </div>
              <span v-if="seat.player.dealer || seat.player.smallBlind || seat.player.bigBlind" class="seat-positions">
                <span v-if="seat.player.dealer" class="dealer" title="庄位 Dealer" aria-label="庄位 Dealer">D</span>
                <span v-if="seat.player.smallBlind" class="blind-small" title="小盲" aria-label="小盲">SB</span>
                <span v-if="seat.player.bigBlind" class="blind-big" title="大盲" aria-label="大盲">BB</span>
              </span>
              <span v-if="thinkingAi?.id === seat.player.id" class="ai-badge ai-thinking"
                :aria-label="`${seat.player.nickname} 正在思考`">AI <i></i><i></i><i></i></span>
              <span v-else-if="!betweenHands && table.lastAiAction?.playerId === seat.player.id"
                :key="`${table.handNumber}-${table.version}`" class="ai-badge ai-action">{{ table.lastAiAction.label }}</span>
              <span v-else-if="!seat.player.winner && !seat.player.currentTurn && seatTitle(awards, seat.player)"
                class="ai-badge title-badge">{{ seatTitle(awards, seat.player) }}</span>
              <span v-else-if="seat.player.ai && !seat.player.winner" class="ai-badge"
                :title="levels[table.aiProfile?.level]">{{ styles[seat.player.aiStyle] || 'AI' }}</span>
              <span v-if="seat.player.winner" class="winner-badge" title="本手胜者" aria-label="本手胜者">🏆</span>
              <span v-if="table.squid && seat.player.squidMarkers > 0" class="squid-marker-badge"
                :title="`鱿鱼标记 ×${seat.player.squidMarkers}`" aria-label="鱿鱼标记">
                <svg viewBox="0 0 16 16" aria-hidden="true"><use href="#squid-glyph" /></svg>{{ seat.player.squidMarkers }}
              </span>
              <span v-if="table.squid && seat.player.squidId" class="squid-id-badge"
                :title="seat.player.squidDebt > 0 ? `鱿鱼，待赔付 ${seat.player.squidDebt}` : '本轮鱿鱼'"
                aria-label="本轮鱿鱼">鱿鱼</span>
              <strong class="player-name">{{ seat.player.nickname }}</strong>
              <span v-if="shot?.pair && shot.seats.get(seat.player.id)?.label" class="duel-hand">
                {{ shot.seats.get(seat.player.id).label }}
              </span>
              <span v-if="seat.player.status === 'FOLDED'" class="player-state">已弃牌</span>
              <small v-if="shot?.seats.get(seat.player.id)?.share" class="player-stack duel-share"
                :aria-label="(table.duel.complete ? '主池份额 ' : '主池胜率 ') + shot.seats.get(seat.player.id).share">
                {{ shot.seats.get(seat.player.id).share }}
              </small>
              <small v-else class="player-stack" :title="`比赛备用 ${seat.player.reserveChips} · 累计带入 ${seat.player.buyIn}`"><span aria-hidden="true">◉</span>{{ tournament?.places[seat.player.id] > 1 ? '第 ' + tournament.places[seat.player.id] + ' 名' : seat.player.chips }}</small>
            </div>
            <span v-if="reactions.get(seat.player.id)?.text" class="seat-speech"
              :key="reactions.get(seat.player.id).key" role="status">{{ reactions.get(seat.player.id).text }}</span>
            <span v-if="seat.player.streetBet && !(table.enhancedAnimations && betweenHands)"
              class="bet-chip" :data-bettor="seat.player.id">
              <ChipStack v-if="table.enhancedAnimations" compact :amount="seat.player.streetBet" :blind="table.bigBlind" />
              {{ seat.player.streetBet }}
            </span>
          </template>
          <span v-else-if="tournament" class="empty-seat">空位</span>
          <button v-else class="empty-seat" type="button"
            :disabled="!betweenHands || busy"
            :title="betweenHands ? '点击坐到这个座位' : '牌局进行中不能换座'"
            :aria-label="`坐到座位 ${seat.actualSeat + 1}`"
            @click="emit('change-seat', seat.actualSeat)"><span aria-hidden="true">+</span> 空位</button>
        </div>
        <HandPeek v-if="canPeek" :key="peekKey" ref="peek" :cards="me.cards" :face="face" @lift="liftCards" @seen="handSeen = true" />
      </div>
      </div>
    </section>

    <div class="table-controls">
    <section v-if="betweenHands && me && (!tournament || verdict || place)" class="bankroll-bar">
      <button v-if="runs && settledPot != null" class="verdict" type="button" @click="reviewDialog.showModal()">
        <span class="verdict-name">跑两次<small v-if="ownPayout">你净 {{ ownPayout.net }}</small></span>
        <strong>{{ runResult }}</strong><small>分池 ›</small>
      </button>
      <button v-else-if="verdict && settledPot != null" class="verdict" type="button" @click="reviewDialog.showModal()">
        <span class="verdict-name">{{ comparisons[0].id === playerId ? '你' : comparisons[0].name }}<small v-if="ownPayout">你净 {{ ownPayout.net }}</small></span>
        <strong>{{ verdict }}</strong><small>比牌 ›</small>
      </button>
      <button v-if="tournament && place" class="race-result" @click="standings.open()">
        {{ place === 1 ? '♛ 恭喜夺冠！' : '你获得第 ' + place + ' 名' }}<template v-if="tournament.entryFee > 0 && tournament.reward != null"> · 奖励 {{ tournament.reward }} AI 金币</template> · {{ tournament.champion ? '本场战报' : '已淘汰，可继续观赛' }} ›
      </button>
      <div v-if="!tournament" class="bankroll-summary">
        <span v-if="me.chipNotice" class="chip-notice">{{ me.chipNotice }}</span>
        <span>桌上 <strong>{{ me.chips }}</strong></span>
        <span>备用 <strong>{{ me.reserveChips }}</strong></span>
        <span>比赛筹码 <strong>{{ me.totalChips }}</strong></span>
        <span v-if="rebuyNeeded && walletChips" class="bankroll-warning">需追加带入</span>
        <span v-else-if="me.chips < table.minBuyIn" class="bankroll-warning">需要补码</span>
        <button class="chip-manager-toggle" type="button" :aria-expanded="chipManagerOpen"
          @click="chipManagerOpen = !chipManagerOpen">{{ chipManagerOpen ? '收起' : '管理筹码' }}</button>
      </div>
      <div v-if="chipManagerOpen" class="bankroll-actions">
        <label>补码金额<input v-model.number="chipAmount" type="number" min="1" step="1" /></label>
        <button :disabled="busy || !connected || !canTopUp" @click="transfer('TOP_UP')">补码</button>
        <button class="top-up-max" :disabled="busy || !connected || !canTopUpMax"
          :title="topUpMaxHint" @click="transfer('TOP_UP', topUpMaxAmount)">补满</button>
        <button v-if="cashExcess > 0" class="cash-excess" :disabled="busy || !connected"
          @click="transfer('CASH_OUT', cashExcess)">回收到 {{ table.maxBuyIn }}</button>
      </div>
      <!-- 追加带入只在「比赛筹码真的不够继续」时才出现：钱包有钱但这场的钱还够用时不该露出这个菜单 -->
      <div v-if="chipManagerOpen && rebuyNeeded && walletChips" class="bankroll-rebuy">
        <label>追加金额<input v-model.number="rebuyAmount" type="number" min="1" :max="walletChips" step="1" @input="rebuyEdited = true" /></label>
        <button class="rebuy" :disabled="busy || !connected || !canRebuy" @click="submitRebuy">追加带入</button>
        <small>钱包还有 {{ walletChips }}，追加 {{ rebuyAmount }} 进比赛备用（累计带入 {{ me.buyIn }} → {{ me.buyIn + (canRebuy ? Number(rebuyAmount) : 0) }}），之后用「补码」拿到桌上。</small>
      </div>
      <small v-if="chipManagerOpen">只可在两局之间调整；补码范围为 {{ table.minBuyIn }}–{{ table.maxBuyIn }}，超过上限可一键回收到 {{ table.maxBuyIn }}。累计带入 {{ me.buyIn }}，本局试算按它算盈亏。</small>
      <small v-if="!tournament && table.privateTable && me.chips < table.minBuyIn" class="top-up-reminder">桌上筹码低于最低带入 {{ table.minBuyIn }}，自动下一局已暂停；补码后会自动恢复。</small>
      <small v-else-if="!tournament?.champion && table.privateTable && me.timedOut" class="top-up-reminder">上一手已超时，自动下一局已暂停；准备好后请手动开始。</small>
    </section>

    <section class="control-panel" :class="{ 'turn-controls': myTurn, busy }" :aria-busy="busy">
      <div v-if="myTurn" class="turn-glance">
        <div class="turn-glance-cards" aria-label="你的手牌">
          <PlayingCard v-for="(card, index) in myCards" :key="index" :value="card" small />
          <button v-if="canPeek" v-bind="peekInput">搓牌</button>
        </div>
        <div class="turn-amount turn-glance-stack"><small>筹码</small><strong>{{ me.chips }}</strong></div>
        <div class="turn-amount turn-pot"><small>底池</small><strong>{{ table.pot }}</strong></div>
        <div class="turn-decision">
          <small role="status">{{ !connected ? '重新连接中' : turnExpired ? '等待同步' : riverStep ? '揭牌中' : '轮到你' }}</small>
          <strong>{{ callAmount ? callLabel + ' ' + callCost : '可以过牌' }}</strong>
          <span v-if="table.message && !riverStep" class="last-action">{{ table.message }}</span>
        </div>
        <div class="turn-glance-clock" :class="{ urgent: actionClock.urgent }" role="timer" :aria-label="`剩余行动时间 ${actionClock.seconds} 秒`">
          <strong>{{ actionClock.seconds || '…' }}</strong><small>{{ actionClock.seconds ? '秒' : '处理中' }}</small>
        </div>
      </div>
      <EquityPanel v-if="shot" :key="table.activeRun" :shot="shot" :duel="table.duel" :viewer="playerId"
        :street="riverStep === 'face' ? '转牌' : table.phaseLabel" :run="table.activeRun" :revealing="table.revealingOdds" />
      <div v-else-if="actingPlayer" class="status-copy waiting-turn">
        <strong class="acting-player" role="status"><b>{{ actingPlayer.nickname }}</b> 行动中</strong>
        <span>{{ waitingForNextHand ? '你已入座，本手旁观，下一局开始参与' : statusMessage }}</span>
        <strong v-if="table.actionDeadline" class="waiting-clock" :class="{ urgent:actionClock.urgent }" role="timer">
          {{ actionClock.seconds ? actionClock.seconds + ' 秒' : '处理中' }}
        </strong>
      </div>
      <div v-else-if="!myTurn || tournament?.paused" class="status-copy">
        <span class="status-kicker">{{ betweenHands ? 'TABLE STATUS' : 'LIVE ACTION' }}</span>
        <p>{{ tournament?.paused ? '比赛已暂停' : tournament?.fastForward && !betweenHands ? '已弃牌 · 正在快进到结算' : statusMessage }}</p>
        <small v-if="tournament?.paused">恢复后从当前进度继续</small>
        <small v-else-if="tournament?.champion">本场已结束 · 点击排名查看精彩牌局</small>
        <small v-else-if="tournament?.fastForward && !betweenHands">其他桌同步结算中</small>
        <small v-else-if="thinkingAi" class="thinking-status" role="status">{{ thinkingAi.nickname }} 正在思考…</small>
        <small v-else-if="waitingForNextHand">你已入座，本手旁观，下一局开始参与</small>
        <small v-else-if="betweenHands && !table.privateTable && !squidPending && topUpWaiting.length" class="hand-hold">
          等待 {{ topUpWaiting.join('、') }} 补码或离桌
        </small>
        <small v-else-if="holdSeconds && publicCountdownVisible" class="hand-hold">{{ nextHandCountdown }} 秒后自动开始下一局</small>
        <small v-else-if="tournament?.field?.finalTable && holdSeconds" class="hand-hold">决赛桌 · 已恢复正常节奏</small>
        <small v-else-if="holdSeconds" class="hand-hold">本手结果保留中 · {{ holdSeconds }} 秒后可开始下一局</small>
        <small v-else-if="waitingForOwner" class="hand-hold">等待房主开始下一局</small>
        <small v-else-if="soloWaitingSeat(table, playerId)">{{ table.privateTable ? '当前没有 AI 入座，可重新建桌' : '朋友牌桌 · 等待好友加入' }}</small>
        <small v-else-if="tournament && betweenHands">{{ place ? '观赛中' : '淘汰制 · 不补码' }}</small>
        <small v-else-if="!canStart">{{ betweenHands ? '等待至少两名玩家准备好筹码' : '等待其他玩家行动' }}</small>
        <small v-else>{{ topUpWaiting.length ? `${topUpWaiting.join('、')} 桌上没筹码了，可等 TA 补码后再开始` : '至少两人即可开始下一局' }}</small>
      </div>
      <button v-if="soloWaitingSeat(table, playerId)" type="button" class="gold choose-ai"
        :disabled="busy" @click="emit('choose-ai')">改玩 AI 私人桌</button>
      <div v-if="myTurn" :inert="!!riverStep" class="actions" @keydown.esc="customRaiseExpanded = false" :class="{ 'call-only': !customAvailable }" aria-label="牌局操作">
        <div class="time-track" :class="{ urgent: actionClock.urgent }" aria-hidden="true"><i :style="{ transform: 'scaleX(' + actionClock.progress + ')' }"></i></div>
        <button class="danger action-fold" :class="{ recommended: tip?.recommendedAction === 'FOLD' }" :disabled="actionLocked" @click="act('FOLD')">弃牌</button>
        <button v-if="callAmount === 0" class="action-call" :class="{ recommended: tip?.recommendedAction === 'CHECK' }" :disabled="actionLocked" @click="act('CHECK')">过牌</button>
        <button v-else class="action-call" :class="{ recommended: ['CALL','ALL_IN'].includes(tip?.recommendedAction) }" :disabled="actionLocked" @click="act(callAmount >= me.chips ? 'ALL_IN' : 'CALL')">{{ callLabel }} {{ callCost }}</button>
        <div v-if="quickRaises.length && customAvailable" class="quick-raises" role="group" :aria-label="customRaiseExpanded ? '选择加注总额' : '快捷加注'">
          <button v-for="option in quickRaises" :key="option.amount" :class="{ recommended: option.label === '建议', selected: customRaiseExpanded && raiseTo === option.amount }" :aria-pressed="customRaiseExpanded ? raiseTo === option.amount : undefined"
            :disabled="actionLocked" @click="quickRaise(option, $event)">{{ option.label }} <strong>{{ option.amount }}</strong></button>
        </div>
        <button v-if="customAvailable" class="custom-raise-toggle action-raise" :disabled="actionLocked && !customRaiseExpanded" :aria-expanded="customRaiseExpanded" type="button" :class="{ active: customRaiseExpanded }" @click="toggleEditor">{{ customRaiseExpanded ? '返回' : '自定义加注' }}</button>
        <button v-if="callAmount < me.chips && !customRaiseExpanded" class="all-in-button" :class="{ recommended: tip?.recommendedAction === 'ALL_IN' }" :disabled="actionLocked || !allInAllowed" @click="act('ALL_IN')">全押 {{ me.chips }}</button>
        <div v-if="customRaiseExpanded && customAvailable" class="raise-editor" :inert="actionLocked">
          <div class="raise-slider">
            <button type="button" aria-label="减少一个大盲" :disabled="raiseTo <= minRaiseTo" @click="stepRaise(-1)">−</button>
            <input v-model.number="raiseTo" type="range" :min="minRaiseTo" :max="maxTarget" step="1" aria-label="调整加注总额" :aria-valuetext="`加注至 ${raiseTo}，再投 ${payment}`" />
            <button type="button" aria-label="增加一个大盲" :disabled="raiseTo >= maxTarget" @click="stepRaise(1)">+</button>
          </div>
          <label class="raise-input">加注至 <input v-model.number="raiseTo" type="number" inputmode="numeric"
            :min="minRaiseTo" :max="maxTarget" step="1" :aria-invalid="!canRaise" /></label>
          <small v-if="canRaise">再投 {{ payment }} · 剩余 {{ me.chips - payment }}</small>
          <small v-else class="negative">请输入 {{ minRaiseTo }}–{{ maxTarget }} 的整数</small>
          <button class="gold custom-raise-confirm" :disabled="actionLocked || !canRaise || settlingEditor"
            @click="act('RAISE')">{{ raiseToIsAllIn ? '全押预览' : '确认加注' }}<strong v-if="canRaise">{{ raiseTo }}</strong></button>
        </div>
      </div>
      <button v-else-if="tournament?.champion" class="gold race-exit" @click="emit('settle-leave')" :disabled="busy || !connected">结束比赛</button>
      <div v-else-if="startButtonVisible" class="next-hand-controls">
        <button class="gold start-button" :disabled="busy || !connected" @click="startHand">{{ nextHandCountdown ? `${nextHandCountdown} 秒后自动开始下一局` : place ? '继续观赛' : table.handNumber ? '开始下一局' : tournament ? '开始锦标赛' : '开始第一局' }}</button>
        <button v-if="nextHandCountdown" class="cancel-countdown" type="button" @click="cancelAutoStart">取消倒计时</button>
        <button v-else-if="publicAutoCancelled && !table.autoStartCancelled && !busy" class="cancel-countdown" type="button" @click="cancelAutoStart">重试取消倒计时</button>
        <label v-if="table.privateTable" class="auto-next-toggle"><input v-model="autoNext" type="checkbox" @change="toggleAutoNext" /><span>自动下一局</span></label>
      </div>
      <div v-if="canShowCards" class="reveal-controls">
        <button class="gold reveal-button" type="button" :disabled="busy || !connected"
          @click="emit('show-cards')">亮出我的底牌</button>
        <small>只有你点头后底牌才会公开，全桌可见</small>
      </div>
    </section>
    </div>
    <TableSocial ref="social" :table="table" :player-id="playerId" :stage="tableStage" :connected="connected"
      :muted="muted" @react="onReaction" @speak="speak" @opened="soundPanelOpen = false; strategyExpanded = false"
      @send="(id, target) => emit('emote', id, target)" />
    <p v-if="!tournament" class="mvp-note">规则：2–9 人、盲注 {{ table.smallBlind }}/{{ table.bigBlind }}、带入 {{ table.minBuyIn }}–{{ table.maxBuyIn }}；支持补码、回收、全押、边池与断线身份恢复。</p>

    <section v-if="!unread && table.privateTable && !tournament && !betweenHands && !table.duel" class="strategy-panel" :class="{ expanded: strategyExpanded }">
      <header>
        <div><p class="eyebrow">{{ levels[table.aiProfile?.level] || '标准' }} AI · {{ styles[table.aiProfile?.style] || '均衡' }}</p><strong>胜率与近似 GTO 参考</strong></div>
        <div class="strategy-head-actions"><span>需要时再查看</span><button type="button" :aria-expanded="strategyExpanded" @click="strategyExpanded = !strategyExpanded">{{ strategyExpanded ? '收起' : '策略' }}</button></div>
      </header>
      <template v-if="strategyExpanded && advice?.available">
        <div class="strategy-metrics">
          <div><small>模拟摊牌胜率</small><strong>{{ percent(advice.equity) }}</strong></div>
          <div><small>底池赔率</small><strong>{{ percent(advice.potOdds) }}</strong></div>
          <div><small>胜率优势</small><strong :class="{ negative: advice.edge < 0 }">{{ advice.edge >= 0 ? '+' : '' }}{{ percent(advice.edge) }}</strong></div>
          <div class="strategy-action"><small>建议动作</small><strong>{{ advice.actionLabel }}</strong></div>
        </div>
        <div class="strategy-mix">
          <div><span>弃牌 {{ advice.foldPercent }}%</span><i><b :style="{ width: `${advice.foldPercent}%` }"></b></i></div>
          <div><span>{{ advice.passiveLabel }} {{ advice.checkCallPercent }}%</span><i><b :style="{ width: `${advice.checkCallPercent}%` }"></b></i></div>
          <div><span>加注 {{ advice.raisePercent }}%</span><i><b :style="{ width: `${advice.raisePercent}%` }"></b></i></div>
        </div>
        <p>{{ advice.summary }}</p>
        <small class="strategy-note">{{ advice.note }}</small>
      </template>
      <div v-else-if="strategyExpanded && !myTurn" class="strategy-loading">轮到你时显示策略建议</div>
      <div v-else-if="strategyExpanded" class="strategy-loading">正在根据手牌、公共牌和对手数量模拟胜率…</div>
    </section>
  </main>
</template>

<style scoped>
.board.double-board { gap:3px; }
.double-board .board-summary { font-size:11px; }
.run-skip { border:1px solid #e8c66a88; background:#092a21; padding:2px 10px; min-height:24px; font-size:11px; color:#ffdd94; border-radius:20px; }
</style>
