import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { remainingUntil } from './clock'

import { bestHand } from './showdown'

function turnScore(board, player) {
  return bestHand([...board.slice(0, 4), ...player.cards])?.value
}

export function comebackWinner(table) {
  if (table.phase !== 'SHOWDOWN' || table.communityCards.length !== 5) return null
  const shown = table.players.filter(p => p.status !== 'FOLDED' && p.cards.length === 2 && !p.cards.includes('??'))
  const winners = table.players.filter(p => p.winner)
  if (winners.length !== 1 || !shown.includes(winners[0])) return null
  const score = turnScore(table.communityCards, winners[0])
  return shown.some(p => p !== winners[0] && turnScore(table.communityCards, p) > score) ? winners[0].id : null
}

// Reconstruct only the last contribution, never copy payouts or revealed cards early.
function beforePayout(player, now) {
  const latest = now.players.find(p => p.id === player.id)
  const paid = Math.max(0, (latest?.handBet ?? 0) - (player.handBet ?? 0))
  const chips = Math.max(0, player.chips - paid)
  return {
    ...player, chips, handBet: latest?.handBet ?? player.handBet, streetBet: 0, currentTurn: false,
    status: paid && !chips ? 'ALL_IN' : player.status
  }
}

export function useRiver(table, online) {
  const step = ref('')
  const count = ref(0)
  const comeback = ref(null)
  const timers = new Set()
  const motion = window.matchMedia?.('(prefers-reduced-motion: reduce)')
  let before
  function after(ms, fn) {
    const timer = setTimeout(() => { timers.delete(timer); fn() }, ms)
    timers.add(timer)
  }
  function clear() {
    timers.forEach(clearTimeout)
    timers.clear()
    step.value = ''
    comeback.value = null
    before = null
  }
  function celebrate() {
    comeback.value = comebackWinner(table.value)
    if (comeback.value) after(1900, () => { comeback.value = null })
  }
  function finish() {
    if (!step.value) return
    clear()
    celebrate()
  }

  // Keep receiving live updates throughout the reveal. Never restore an old snapshot on finish.
  watch([table, online], ([now, ready], [old, wasReady]) => {
    if (!ready || !wasReady || !now?.enhancedAnimations || now.id !== old?.id ||
        now.handNumber !== old.handNumber || motion?.matches || document.hidden || now.settlementOpen) {
      clear()
      return
    }
    if (now.actionDeadline && remainingUntil(now.actionDeadline) < 5000) return clear()
    if (step.value || now.communityCards.length !== 5) return
    if (old.communityCards.length === 5) {
      if (now.phase === 'SHOWDOWN' && old.phase !== 'SHOWDOWN') celebrate()
      return
    }
    before = old
    const first = old.communityCards.length
    count.value = Math.min(4, first + 1)
    const lead = first === 4 ? 0 : (4 - first) * 240 + 130
    step.value = lead ? 'runout' : 'cover'
    for (let n = first + 2; n <= 4; n++) after((n - first - 1) * 240, () => { count.value = n })
    if (lead) after(lead, () => { step.value = 'cover' })
    after(lead + 1300, () => { step.value = 'face' })
    after(lead + 1780, finish)
  })
  const display = computed(() => {
    const now = table.value
    if (!step.value) return now
    const ended = now.phase === 'SHOWDOWN'
    const base = ended ? before : now
    return {
      ...base,
      ...(ended ? {
        players: before.players.map(p => beforePayout(p, now)), pots: [],
        pot: now.lastHand?.pot ?? before.pot, actionDeadline: 0, currentBet: 0, lastAiAction: null
      } : {}),
      phaseLabel: step.value === 'runout' ? '发牌' : '河牌',
      message: step.value === 'runout' ? '依次揭晓公共牌' : '河牌揭晓',
      communityCards: now.communityCards.slice(0, step.value === 'face' ? 5 : count.value),
      myHandCategory: null
    }
  })
  const hide = () => { if (document.hidden || motion?.matches) clear() }
  document.addEventListener('visibilitychange', hide)
  motion?.addEventListener?.('change', hide)
  onBeforeUnmount(() => {
    clear()
    document.removeEventListener('visibilitychange', hide)
    motion?.removeEventListener?.('change', hide)
  })
  return { display, step, finish, comeback }
}
