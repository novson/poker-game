import { onBeforeUnmount, ref, watch } from 'vue'
import { currentAwards, poolName } from './payout'
import { streetMovement } from './chipPile'
import { cardMotion } from './cardMotion'

// Snapshot only public transitions. No replay on initial load or a restored connection.
function frame({ table, connected }) {
  if (!table.enhancedAnimations || table.tournament?.paused || table.tournament?.fastForward || !connected) return null
  return {
    id: table.id, hand: table.handNumber, phase: table.phase, board: table.communityCards.length,
    players: table.players.map(p => ({
      id: p.id, seat: p.seat, dealer: p.dealer, status: p.status, handBet: p.handBet, streetBet: p.streetBet,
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
  function flip(card, origin, delay, duration, zoom, board = false) {
    if (!card) return
    const end = center(card)
    const frames = cardMotion({
      dx:origin ? origin.x - end.x : 0, dy:origin ? origin.y - end.y : 0, zoom, board,
      hidden:card.classList.contains('hidden'), reveal:!origin, rest:getComputedStyle(card).transform
    })
    play(card, frames.path, duration, delay)
    play(card.querySelector('.card-rotor'), frames.turn, duration, delay)
    play(card.querySelector('.card-shadow'), frames.shadow, duration, delay)
  }
  function trail(layer, from, to, kind, amount, delay, label = '') {
    const origin = center(layer)
    const scale = layer.getBoundingClientRect().width / layer.offsetWidth || 1
    trails.value.push({ id: ++serial, kind, amount, label, style: {
      left: 'calc(50% + ' + (from.x - origin.x) / scale + 'px)',
      top: 'calc(50% + ' + (from.y - origin.y) / scale + 'px)',
      '--tx': (to.x - from.x) / scale + 'px', '--ty': (to.y - from.y) / scale + 'px', '--lag': delay + 'ms'
    } })
  }
  function removeTrail(id) { trails.value = trails.value.filter(t => t.id !== id) }

  // Read the actual bet locations before Vue removes them at a street change.
  const betOrigins = new Map()
  watch(() => [props.table.phase, ...props.table.players.map(p => p.streetBet)], () => {
    betOrigins.clear()
    if (!props.table.enhancedAnimations) return
    for (const node of stage.value?.querySelectorAll('[data-bettor]') ?? []) {
      betOrigins.set(node.dataset.bettor, center(node))
    }
  })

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
    const pile = center(root.querySelector('.board-summary .chip-pile') || pot)
    const layer = root.querySelector('.motion-layer')
    const zoom = layer.getBoundingClientRect().width / layer.offsetWidth || 1
    const pack = root.querySelector('.deal-pack')
    const source = fresh && pack ? center(pack) : hub
    if (fresh && pack && order.length) {
      play(pack, [
        { opacity:0, translate:'0 -8px' }, { offset:.12, opacity:1, translate:'0 0' },
        { offset:.78, opacity:1 }, { opacity:0, translate:'0 3px' }
      ], order.length * 84 + 210)
    }
    let collecting = false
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
      const origin = pack ? center(pack) : hub
      flip(board[i], origin, boardDelay(i), boardDuration(i), zoom, true)
    }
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
        cards.forEach((card, i) => flip(card, source, (order.indexOf(p.id) + i * order.length) * 42, 390, zoom))
      } else if (p.visible && old && !old.visible) {
        cards.forEach((card, i) => flip(card, null, (props.table.duel ? 0 : wait) + i * 75, 430, zoom))
      }
      if (old && p.status !== old.status && p.status === 'FOLDED') {
        play(seat.querySelector('.hole-cards'), [{ translate: '0 0' }, { translate: '0 10px', rotate: '-9deg' },
          { translate: '0 0', rotate: '0deg' }], 360)
      }
      if (p.status === 'ALL_IN' && (fresh || old?.status !== p.status)) {
        play(chip, [{ boxShadow: '0 0 0 0 #ff8b4f', scale: 1.08 },
          { boxShadow: '0 0 0 18px #ff542000', scale: 1 }], 730)
      }
      if (ended || (now.phase !== 'SHOWDOWN' && now.phase !== 'WAITING')) {
        const { push, collect } = streetMovement(fresh ? null : old, p, ended)
        const target = seat.querySelector('.bet-chip')
        if (push && target) {
          const delay = fresh ? 140 : 0
          trail(layer, center(chip), center(target), 'push', push, delay, '+' + push)
          play(target, [{ opacity:.2 }, { opacity:1 }], 200, delay + 120)
        }
        if (collect) {
          const from = !fresh && old?.streetBet && betOrigins.get(p.id)
          trail(layer, from || center(chip), pile, 'collect', collect, fresh ? 140 : 0, from ? '' : '+' + collect)
          collecting = true
        }
      }
      if (!ended) continue
      const payments = awards.filter(a => a.playerId === p.id)
      const start = wait + 510
      for (const award of payments) {
        const delay = start + award.pool * 410 + (award.run === 2 ? 580 : 0)
        trail(layer, pile, center(chip), 'payout', award.amount, delay, poolName(award) + ' +' + award.amount)
      }
      if (p.winner) {
        const delay = start + (payments[0]?.pool || 0) * 410
        if (!awards.length) trail(layer, pile, center(chip), 'payout', null, delay, '获胜')
        play(seat.querySelector('.winner-badge'), [{ scale: 0 }, { scale: 1.65 }, { scale: 1 }], 490, delay + 370)
        if (p.markers > (old?.markers || 0)) {
          play(seat.querySelector('.squid-marker-badge'), [{ scale: .4 }, { scale: 1.55 }, { scale: 1 }], 460, delay + 650)
        }
      }
    }
    if (collecting) play(pot, [{ scale: 1 }, { scale: 1.13 }, { scale: 1 }], 310, 390)
  }, { flush: 'post' })
  onBeforeUnmount(reset)
  return { trails, removeTrail, focusedPool }
}
