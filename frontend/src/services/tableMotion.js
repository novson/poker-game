import { onBeforeUnmount, ref, watch } from 'vue'
import { currentAwards, poolName } from './payout'
import { collectBetFlights } from './tableEffects'

// Snapshot only public transitions. No replay on initial load or a restored connection.
function frame({ table, connected }) {
  if (!table.enhancedAnimations || table.tournament?.paused || table.tournament?.fastForward || !connected) return null
  return {
    id: table.id, hand: table.handNumber, phase: table.phase, board: table.communityCards.length,
    players: table.players.map(p => ({
      id: p.id, seat: p.seat, dealer: p.dealer, status: p.status, handBet: p.handBet,
      winner: p.winner, markers: p.squidMarkers || 0, count: p.cards.length,
      visible: p.cards.some(card => card !== '??')
    }))
  }
}

export function dealOrder(players) {
  const seated = players.filter(p => p.count).sort((a, b) => a.seat - b.seat)
  const first = seated.findIndex(p => p.dealer) + 1
  return seated.slice(first).concat(seated.slice(0, first)).map(p => p.id)
}

function center(node) {
  const rect = node.getBoundingClientRect()
  return { x: rect.left + rect.width / 2, y: rect.top + rect.height / 2 }
}

export function useTableMotion(props, stage) {
  const trails = ref([])
  const focusedPool = ref(null)
  const timers = new Set()
  function focusAfter(delay, pool) {
    const timer = setTimeout(() => {
      timers.delete(timer)
      focusedPool.value = pool
    }, delay)
    timers.add(timer)
  }
  const running = new Set()
  let serial = 0
  function reset() {
    timers.forEach(clearTimeout)
    timers.clear()
    focusedPool.value = null
    running.forEach(animation => animation.cancel())
    running.clear()
    trails.value = []
  }
  function play(node, frames, duration, delay = 0) {
    if (!node?.animate) return
    const animation = node.animate(frames, { duration, delay, easing: 'ease-in-out', fill: 'backwards' })
    running.add(animation)
    animation.onfinish = animation.oncancel = () => running.delete(animation)
  }
  function flip(card, origin, delay, duration) {
    const end = center(card)
    const rest = getComputedStyle(card).transform
    const tilt = rest === 'none' ? '' : rest
    const start = origin ? 'translate(' + (origin.x - end.x) + 'px,' + (origin.y - end.y) + 'px) rotate(-18deg) scale(.62) ' : ''
    const hidden = card.classList.contains('hidden')
    play(card, [
      { transform: start + 'perspective(500px) rotateY(' + (hidden ? 0 : 180) + 'deg)', opacity: origin ? 0 : 1 },
      { offset: .22, opacity: 1 },
      { offset: .78, transform: 'perspective(500px) translateY(-4px) rotateY(-7deg) scale(1.05) ' + tilt },
      { transform: rest }
    ], duration, delay)
  }
  function trail(layer, from, to, amount, delay, label = '') {
    const origin = center(layer)
    trails.value.push({ id: ++serial, amount, label, style: {
      left: 'calc(50% + ' + (from.x - origin.x) + 'px)',
      top: 'calc(50% + ' + (from.y - origin.y) + 'px)',
      '--tx': (to.x - from.x) + 'px', '--ty': (to.y - from.y) + 'px', '--lag': delay + 'ms'
    } })
  }
  function removeTrail(id) { trails.value = trails.value.filter(t => t.id !== id) }

  watch(() => frame(props), (now, prev) => {
    if (!now || !prev || now.id !== prev.id || document.hidden ||
        window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) {
      reset()
      return
    }
    const root = stage.value
    if (!root) return
    const fresh = now.hand !== prev.hand
    if (fresh) reset()
    const ended = !fresh && now.phase === 'SHOWDOWN' && prev.phase !== 'SHOWDOWN'
    const awards = ended ? currentAwards(props.table) : []
    const previousDealer = fresh && prev.players.find(p => p.dealer)
    const originSeat = previousDealer && root.querySelector('[data-avatar="' + previousDealer.id + '"]')?.closest('.player-chip')
    const previous = new Map(prev.players.map(p => [p.id, p]))
    const order = dealOrder(now.players)
    const pot = root.querySelector('.pot')
    const hub = center(pot)
    const layer = root.querySelector('.motion-layer')
    const bets = collectBetFlights(new Map(prev.players.map(p => [p.id, p.handBet])), now.players, fresh)
    const board = root.querySelectorAll('.community-cards .playing-card')
    const first = fresh ? 0 : prev.board
    const boardDelay = i => (i - first) * 105
    const skipped = now.board === 5 && first < 5 && !props.riverStep
    const boardDuration = i => props.riverStep ? 340 : [520, 520, 520, 630, 760][i]
    const wait = !skipped && now.board > first ? boardDelay(now.board - 1) + boardDuration(now.board - 1) : 0
    const pools = [...new Set(awards.filter(a => !a.refund).map(a => a.pool))]
    if (pools.length > 1) {
      focusedPool.value = pools[0]
      for (const index of pools.slice(1)) focusAfter(wait + 410 * index, index)
      focusAfter(wait + 410 * pools.at(-1) + 1250, null)
    }
    for (let i = first; i < now.board; i++) {
      if (props.table.runBoards || skipped || (i === 4 && props.riverStep)) continue
      const origin = i < 3 ? { x: hub.x, y: hub.y - 28 } : { x: hub.x + 35, y: hub.y - 8 }
      flip(board[i], origin, boardDelay(i), boardDuration(i))
    }
    if (bets.flights.length) play(pot, [{ scale: 1 }, { scale: 1.13 }, { scale: 1 }], 310, 390)
    for (const p of now.players) {
      const seat = root.querySelector('[data-avatar="' + p.id + '"]')?.closest('.seat')
      if (!seat) continue
      const old = previous.get(p.id)
      const chip = seat.querySelector('.player-chip')
      const cards = seat.querySelectorAll('.hole-cards .playing-card')
      if (fresh) {
        const button = seat.querySelector('.dealer')
        if (button && originSeat && previousDealer.id !== p.id) {
          const from = center(originSeat), to = center(button)
          play(button, [{ translate: (from.x-to.x)+'px '+(from.y-to.y)+'px', rotate:'-120deg' },
            { translate:'0 0', rotate:'0deg' }], 460)
        }
        cards.forEach((card, i) => flip(card, hub, (order.indexOf(p.id) + i * order.length) * 42, 390))
      } else if (p.visible && old && !old.visible) {
        cards.forEach((card, i) => flip(card, null, wait + i * 75, 430))
      }
      if (old && p.status !== old.status && p.status === 'FOLDED') {
        play(seat.querySelector('.hole-cards'), [{ translate: '0 0' }, { translate: '0 10px', rotate: '-9deg' },
          { translate: '0 0', rotate: '0deg' }], 360)
      }
      if (p.status === 'ALL_IN' && (fresh || old?.status !== p.status)) {
        play(chip, [{ boxShadow: '0 0 0 0 #ff8b4f', scale: 1.08 },
          { boxShadow: '0 0 0 18px #ff542000', scale: 1 }], 730)
      }
      const bet = bets.flights.find(b => b.playerId === p.id)
      if (bet) trail(layer, center(chip), hub, bet.amount, fresh ? 140 : 0)
      if (!ended) continue
      const payments = awards.filter(a => a.playerId === p.id)
      const start = wait + 510
      for (const award of payments) {
        trail(layer, hub, center(chip), null, start + award.pool * 410 + (award.run === 2 ? 580 : 0), poolName(award) + ' +' + award.amount)
      }
      if (p.winner) {
        const delay = start + (payments[0]?.pool || 0) * 410
        if (!awards.length) trail(layer, hub, center(chip), null, delay)
        play(seat.querySelector('.winner-badge'), [{ scale: 0 }, { scale: 1.65 }, { scale: 1 }], 490, delay + 370)
        if (p.markers > (old?.markers || 0)) {
          play(seat.querySelector('.squid-marker-badge'), [{ scale: .4 }, { scale: 1.55 }, { scale: 1 }], 460, delay + 650)
        }
      }
    }
  }, { flush: 'post' })
  onBeforeUnmount(reset)
  return { trails, removeTrail, focusedPool }
}
