import { onBeforeUnmount, ref, watch } from 'vue'
import { currentAwards, poolName } from './payout'
import { streetMovement, payoutTarget } from './chipPile'
import { cardMotion, flopMotion } from './cardMotion'
import { useRiverSurface } from './riverSurface'
import { dealTimes, stereoPosition } from './tableFoley'
import { actionKind, checkTarget, pushOrigin } from './handFeel'

// Snapshot only public transitions. No replay on initial load or a restored connection.
function frame({ table, connected, riverStep }) {
  if (!table.enhancedAnimations || table.tournament?.paused || table.tournament?.fastForward || !connected) return null
  return {
    id: table.id, hand: table.handNumber, phase: table.phase, board: table.communityCards.length,
    riverStep, run:table.activeRun, bet:table.currentBet, duel:!!table.duel,
    players: table.players.map(p => ({
      id: p.id, seat: p.seat, dealer: p.dealer, status: p.status, handBet: p.handBet, streetBet: p.streetBet,
      chips:p.chips, turn:p.currentTurn,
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

export function useTableMotion(props, stage, sound) {
  useRiverSurface(props, stage)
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
    sound.stop()
    timers.forEach(clearTimeout)
    timers.clear()
    focusedPool.value = null
    running.forEach(animation => animation.cancel())
    running.clear()
    trails.value = []
  }
  function play(node, frames, duration, delay = 0, easing = 'ease-in-out') {
    if (!node?.animate) return
    const animation = node.animate(frames, { duration, delay, easing, fill: 'backwards' })
    running.add(animation)
    animation.onfinish = animation.oncancel = () => running.delete(animation)
  }
  function glint(card, duration, delay) {
    play(card.querySelector('.card-glint'), [
      { opacity:0, backgroundPosition:'120% 0' },
      { opacity:.85, offset:.42 },
      { opacity:0, backgroundPosition:'-20% 0' }
    ], duration, delay, 'linear')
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
    if (board || !origin) glint(card, duration*.43, delay + duration*.54)
  }
  function spreadFlop(cards, zoom, duration) {
    const middle = center(cards[1])
    for (const card of Array.from(cards).slice(0, 3)) {
      const frames = flopMotion(middle.x - center(card).x, zoom)
      play(card, frames.path, duration, 0, 'linear')
      play(card.querySelector('.card-rotor'), frames.turn, duration, 0, 'linear')
      play(card.querySelector('.card-shadow'), frames.shadow, duration, 0, 'linear')
      glint(card, duration*.48, duration*.31)
    }
  }
  function trail(layer, from, to, kind, amount, delay, label = '', move = '') {
    const origin = center(layer)
    const scale = layer.getBoundingClientRect().width / layer.offsetWidth || 1
    trails.value.push({ id: ++serial, kind, move, amount, label, style: {
      left: 'calc(50% + ' + (from.x - origin.x) / scale + 'px)',
      top: 'calc(50% + ' + (from.y - origin.y) / scale + 'px)',
      '--arc': (kind === 'payout' ? .38 : 0),
      '--tx': (to.x - from.x) / scale + 'px', '--ty': (to.y - from.y) / scale + 'px', '--lag': delay + 'ms'
    } })
  }
  function removeTrail(id) { trails.value = trails.value.filter(t => t.id !== id) }

  // Read the old seats before the two close-ups move onto their marks.
  const seatOrigins = new Map()
  watch(() => props.table.duel?.rows.length === 2, paired => {
    seatOrigins.clear()
    if (!paired) return
    for (const avatar of stage.value?.querySelectorAll('[data-avatar]') ?? []) {
      seatOrigins.set(avatar.dataset.avatar, center(avatar.closest('.seat')))
    }
  })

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
    // A quick all-in may interrupt the deal. Do not let an old flight
    // cover a contender, or let the entrance play over a skipped result.
    if (fresh || now.duel !== prev.duel) reset()
    else if (prev.riverStep && (!now.riverStep || now.run !== prev.run)) sound.stop()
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
    const bounds = layer.getBoundingClientRect()
    const zoom = bounds.width / layer.offsetWidth || 1
    if (now.riverStep !== prev.riverStep || now.run !== prev.run) {
      if (now.riverStep === 'cover') {
        if (props.table.duel) sound.play('pulse', 530)
        sound.play('brush', 715, .16)
      }
      if (now.riverStep === 'face') sound.play('land', 310, .16)
    }
    const pack = root.querySelector('.deal-pack')
    const source = fresh && pack ? center(pack) : hub
    if (fresh && pack && order.length) {
      for (const delay of dealTimes(order.length)) sound.play('deal', delay)
      play(pack, [
        { opacity:0, translate:'0 -8px' }, { offset:.12, opacity:1, translate:'0 0' },
        { offset:.78, opacity:1 }, { opacity:0, translate:'0 3px' }
      ], order.length * 84 + 210)
    }
    let collections = 0
    const board = root.querySelectorAll(props.table.runBoards
      ? '.run-row.live .run-cards .playing-card' : '.community-cards .playing-card')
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
    const flop = !skipped && first === 0 && now.board >= 3 && board.length >= 3
    // In a runout, the equity panel may update 470 ms after a three-card flop.
    if (flop) {
      const duration = now.board > 3 ? 310 : props.riverStep ? 440 : wait
      spreadFlop(board, zoom, duration)
      sound.play('spread', duration*.32)
    }
    if (flop || (!skipped && now.board > first && now.board < 5)) {
      play(root.querySelector('.felt-light b'), [
        { opacity:0, transform:'scale(.42,.7)' }, { opacity:1, offset:.46 },
        { opacity:0, transform:'scale(1.08,1)' }
      ], wait)
    }
    if (skipped && first === 4 && !prev.riverStep) sound.play('land')
    for (let i = flop ? 3 : first; i < now.board; i++) {
      if (skipped || (i === 4 && props.riverStep)) continue
      const origin = pack ? center(pack) : hub
      flip(board[i], origin, boardDelay(i), boardDuration(i), zoom, true)
      if (i === 3 || i === first) sound.play('flip', boardDelay(i) + boardDuration(i)*.59)
    }
    function obstacles() {
      return [...root.querySelectorAll(
        '.seat .hole-cards, .player-chip, .seat-positions, .community-cards, .run-boards, .board-summary, .bet-chip, .action-clock'
      )].map(node => node.getBoundingClientRect())
    }
    const occupied = ended ? obstacles() : []
    const paidAt = new Set()
    let pushed = false, revealed = false, folded = false
    for (const p of now.players) {
      const seat = root.querySelector('[data-avatar="' + p.id + '"]')?.closest('.seat')
      if (!seat) continue
      const startSeat = seatOrigins.get(p.id)
      if (startSeat && seat.dataset.duelist) {
        const end = center(seat)
        const x = (startSeat.x-end.x)/zoom, y = (startSeat.y-end.y)/zoom
        // Limit the travel for opposite corners to keep the public board clear.
        const k = Math.min(1, 82/Math.max(1,Math.hypot(x,y)))
        play(seat,[{ opacity:0, scale:.74, translate:(k*x)+'px '+(k*y)+'px' },
          { opacity:1, scale:1, translate:'0 0' }],310,0,'cubic-bezier(.16,.7,.26,1)')
      }
      const old = previous.get(p.id)
      const move = fresh ? '' : actionKind(old,p,prev.bet)
      const chip = seat.querySelector('.player-chip')
      const hand = seat.querySelector('.hole-cards')
      const cards = hand.querySelectorAll('.playing-card')
      if (fresh) {
        const button = seat.querySelector('.dealer')
        if (button && originSeat && previousDealer.id !== p.id) {
          const from = center(originSeat), to = center(button)
          play(button, [{ translate: (from.x-to.x)+'px '+(from.y-to.y)+'px', rotate:'-120deg' },
            { translate:'0 0', rotate:'0deg' }], 460)
        }
        cards.forEach((card, i) => flip(card, source, (order.indexOf(p.id) + i * order.length) * 42, 390, zoom))
      } else if (p.visible && old && !old.visible) {
        if (!revealed && cards.length) sound.play('flip', (props.table.duel ? 0 : wait) + 145)
        revealed = true
        cards.forEach((card, i) => flip(card, null, (props.table.duel ? 0 : wait) + i * 75, 430, zoom))
      }
      if (move === 'check' && !now.riverStep && !prev.riverStep) {
        const tap = checkTarget(center(chip), hub, hand.getBoundingClientRect(), root.getBoundingClientRect(),
          ended ? occupied : obstacles(), zoom)
        trail(layer, tap, tap, 'check', null, 0)
      }
      if (move === 'fold') {
        if (!folded && !ended && !now.riverStep && first === now.board) {
          sound.play('brush', 0, stereoPosition(center(chip).x, bounds))
          folded = true
        }
        const from = center(hand)
        const muck = { x:bounds.left + bounds.width*.34, y:bounds.top + bounds.height*.67 }
        play(hand,[{ opacity:1 },{ opacity:.85,offset:.6 },{ opacity:0 }],155)
        cards.forEach((card,i) => {
          play(card,[{translate:'0 0'},{translate:(i ? '-41%' : '41%')+' 0'}],145)
          if (!card.classList.contains('hidden')) play(card.querySelector('.card-rotor'),
            [{transform:'rotateY(0deg)'},{transform:'rotateY(180deg)'}],145)
        })
        trail(layer,from,muck,'fold',null,95)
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
          if (!pushed) {
            const heavy = push >= 8 * props.table.bigBlind
            sound.play(heavy ? 'stack' : 'chip', delay + 190, stereoPosition(center(chip).x, bounds))
            pushed = true
          }
          const to = center(target)
          const start = center(chip)
          const from = pushOrigin(start, hand.getBoundingClientRect(), to, zoom)
          // Let the leading chips run past the bet marker on the felt.
          if (from !== start) {
            const space = Math.max(0, to.y - hub.y - 40*zoom)
            to.y -= Math.min(space, (move === 'shove' ? 30 : 22)*zoom)
          }
          trail(layer, from, to, 'push', push, delay, '+' + push, move)
          play(target, [{ opacity:.12 }, { opacity:1 }], 200, delay + (move === 'shove' ? 340 : 120))
        }
        if (collect) {
          const from = !fresh && old?.streetBet && betOrigins.get(p.id)
          const launch = move === 'shove' ? pushOrigin(center(chip), hand.getBoundingClientRect(), pile, zoom) : from || center(chip)
          trail(layer, launch, pile, 'collect', collect, (fresh ? 140 : 0) + collections * 12,
            from ? '' : '+' + collect, move === 'shove' ? move : '')
          collections++
        }
      }
      if (!ended) continue
      const payments = awards.filter(a => a.playerId === p.id)
      const start = wait + 510
      if (!payments.length && !p.winner) continue
      const nameplate = chip.getBoundingClientRect(), scene = root.getBoundingClientRect()
      function pay(amount, delay, label) {
        // A second run can land between two side pots for the same player.
        // Reserve each label's space for the 400 ms of payout-credit.
        const blocked = occupied.filter(box => box.delay == null || Math.abs(box.delay - delay) < 400)
        const target = payoutTarget(nameplate, scene, blocked, zoom)
        occupied.push({ ...target, delay })
        if (!paidAt.has(delay)) {
          sound.play('pay', delay + 205, stereoPosition(target.x,bounds))
          paidAt.add(delay)
        }
        trail(layer, pile, target, 'payout', amount, delay, label)
      }
      for (const award of payments) {
        const delay = start + award.pool * 410 + (award.run === 2 ? 580 : 0)
        pay(award.amount, delay, poolName(award) + ' +' + award.amount)
      }
      if (p.winner) {
        const delay = start + (payments[0]?.pool || 0) * 410
        if (!awards.length) pay(null, delay, '获胜')
        play(seat.querySelector('.winner-badge'), [{ scale: 0 }, { scale: 1.65 }, { scale: 1 }], 490, delay + 370)
        if (p.markers > (old?.markers || 0)) {
          play(seat.querySelector('.squid-marker-badge'), [{ scale: .4 }, { scale: 1.55 }, { scale: 1 }], 460, delay + 650)
        }
      }
    }
    seatOrigins.clear()
    if (collections) {
      const landing = (fresh ? 140 : 0) + 350 + collections * 12
      sound.play('collect', landing - 260)
      play(pot, [{ scale: 1 }, { scale: 1.045 }, { scale: 1 }], 220, landing)
    }
  }, { flush: 'post' })
  const motion = window.matchMedia?.('(prefers-reduced-motion: reduce)')
  function interrupt() {
    if (document.hidden || motion?.matches) reset()
  }
  document.addEventListener('visibilitychange', interrupt)
  motion?.addEventListener?.('change', interrupt)
  onBeforeUnmount(() => {
    reset()
    document.removeEventListener('visibilitychange', interrupt)
    motion?.removeEventListener?.('change', interrupt)
  })
  return { trails, removeTrail, focusedPool }
}
