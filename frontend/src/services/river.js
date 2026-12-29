import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { remainingUntil } from './clock'

import { bestHand } from './showdown'
import { presentation } from './payout'
import { duelPlayers, equity } from './equity'

function turnScore(board, player) {
  return bestHand([...board.slice(0, 4), ...player.cards])?.value
}

export function comebackWinner(table) {
  if (table.lastHand?.boards?.length || table.phase !== 'SHOWDOWN' || table.communityCards.length !== 5) return null
  const shown = table.players.filter(p => p.status !== 'FOLDED' && p.cards.length === 2 && !p.cards.includes('??'))
  const main = table.lastHand?.handNumber === table.handNumber &&
    table.lastHand?.awards?.filter(a => a.pool === 0 && !a.refund)
  const winners = table.players.filter(p => main?.length ? main.some(a => a.playerId === p.id) : p.winner)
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
  const run = ref(0)
  const comeback = ref(null)
  const duel = ref(null)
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
    run.value = 0
    before = null
    duel.value = null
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
    if (!ready || !wasReady || now?.tournament?.fastForward || now?.tournament?.paused || !now?.enhancedAnimations || now.id !== old?.id ||
        now.handNumber !== old.handNumber || motion?.matches || document.hidden || now.settlementOpen) {
      clear()
      return
    }
    if (now.actionDeadline && remainingUntil(now.actionDeadline) < 5000) return clear()
    if (step.value) {
      if (duel.value && now.phase !== 'SHOWDOWN') clear()
      return
    }
    if (now.communityCards.length !== 5) return
    if (old.communityCards.length === 5) {
      if (now.phase === 'SHOWDOWN' && old.phase !== 'SHOWDOWN') celebrate()
      return
    }
    // Showdown clears the live pot. Only use the review for this hand.
    const pot = now.phase === 'SHOWDOWN' && now.lastHand?.handNumber === now.handNumber
      ? now.lastHand.pot : now.pot
    if (!(now.bigBlind > 0 && pot >= 40 * now.bigBlind)) return
    before = old
    const first = old.communityCards.length
    const shown = duelPlayers(now)
    if (shown && shown.every(p => before.players.some(oldPlayer => oldPlayer.id === p.id))) {
      // Start where betting closed, even if the previous poll missed a street.
      const start = Math.max(first, now.lastHand.runoutFrom)
      if (now.lastHand.boards?.length === 2) {
        const boards = now.lastHand.boards
        const lead = start === 0 ? 1800 : start === 3 ? 900 : 0
        function play(index) {
          run.value = index + 1
          const dead = index ? boards[0].slice(start) : []
          function show(n) {
            count.value = n
            step.value = n === 4 ? 'cover' : 'runout'
            duel.value = equity(shown, boards[index].slice(0, n), dead)
          }
          show(start)
          if (!start) after(900, () => show(3))
          if (lead) after(lead, () => show(4))
          after(lead + 1300, () => { step.value = 'face' })
          after(lead + 2200, index ? finish : () => play(1))
        }
        play(0)
        return
      }
      function reveal(n) {
        count.value = n
        step.value = n === 4 ? 'cover' : 'runout'
        duel.value = equity(shown, now.communityCards.slice(0,n))
      }
      reveal(start)
      if (start === 0) after(1050, () => reveal(3))
      const lead = start === 0 ? 2100 : start === 3 ? 1050 : 0
      if (lead) after(lead, () => reveal(4))
      after(lead + 1300, () => { step.value = 'face' })
      after(lead + 1780, finish)
      return
    }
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
    if (!step.value) return presentation(now)
    const ended = now.phase === 'SHOWDOWN'
    const base = ended ? before : now
    const visible = step.value === 'face' ? 5 : count.value
    const boards = run.value ? now.lastHand.boards.map((cards, i) => cards.slice(0,
      i + 1 < run.value ? 5 : i + 1 === run.value ? visible : now.lastHand.runoutFrom)) : null
    return {
      ...base,
      ...(ended ? {
        players: before.players.map(p => {
          const prior = beforePayout(p, now)
          if (!duel.value) return prior
          if (!duel.value.rows.some(row => row.id === p.id))
            return p.cards.length ? { ...prior, status:'FOLDED' } : prior
          return { ...prior, cards:now.players.find(current => current.id === p.id)?.cards ?? prior.cards }
        }), pots: [],
        pot: now.lastHand?.pot ?? before.pot, actionDeadline: 0, currentBet: 0, lastAiAction: null
      } : {}),
      runVote: null,
      runBoards: boards,
      activeRun: run.value,
      runAwards: boards ? now.lastHand.awards.filter(a => a.run && boards[a.run-1].length === 5) : [],
      duel: duel.value,
      phaseLabel: duel.value && step.value !== 'face' ? ({0:'翻牌前',3:'翻牌',4:'转牌'})[count.value]
        : step.value === 'runout' ? '发牌' : '河牌',
      message: step.value === 'runout' ? '依次揭晓公共牌' : '河牌揭晓',
      communityCards: boards?.[run.value-1] ?? now.communityCards.slice(0, visible),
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
