import { chipPile, clearSpot, movingPile } from './chipPile'

const clamp = x => Math.max(0, Math.min(x, 1))
export function peekProgress(ms, drag) {
  const p = drag == null ? (ms - 120) / 510 : drag
  return [clamp(p / .68), clamp((p - .32) / .68)]
}

// Walk the paper from the far edge towards the viewer. Each segment keeps
// the same length along the circular bend and the lifted, straight lip.
export function curlRows(progress) {
  const start = .94 - .46*progress
  const rows = [{ y:0, z:0 }]
  let y = 0, z = 0
  for (let i = 0; i < 96; i++) {
    const angle = 2.66 * progress * clamp(((i + .5)/96 - start)/.22)
    const normal = Math.cos(angle)
    y += normal / 96
    z += Math.sin(angle) / 96
    rows.push({ y, z, front:normal < 0, normal })
  }
  return rows
}

// The server can move to the next street and clear streetBet in the same
// snapshot as the action. Cumulative payments still distinguish the moves.
export function actionKind(before, after, bet) {
  if (!before || before.status !== 'ACTIVE') return ''
  if (after.status === 'FOLDED') return 'fold'
  const paid = after.handBet - before.handBet
  if (paid > 0) {
    if (after.status === 'ALL_IN' || paid === before.chips) return 'shove'
    return paid + before.streetBet > bet ? 'raise' : 'call'
  }
  return paid === 0 && before.turn && !after.turn && before.streetBet === bet &&
    after.status === 'ACTIVE' ? 'check' : ''
}

// Project the tap onto the felt, with alternate positions around tall
// hole cards, extra players, and double boards.
export function checkTarget(seat, hub, cards, scene, occupied, zoom) {
  const x = seat.x + (hub.x-seat.x)*.31
  const y = seat.y + (hub.y-seat.y)*.31
  const candidates = [[x,y], [x,cards.top-22*zoom], [cards.right+36*zoom,y],
    [cards.left-36*zoom,y], [x,seat.y+45*zoom], [x,seat.y-45*zoom]]
  return clearSpot(candidates, scene, occupied, 28*zoom, 15*zoom)
}

// A straight push from a bottom nameplate would be hidden by both cards.
export function pushOrigin(seat, cards, target, zoom) {
  if (target.y > cards.top || Math.abs(target.x - seat.x) > cards.width) return seat
  return { x:cards.right + 21*zoom, y:cards.top + 4*zoom }
}

export function motionStacks(amount, blind, kind) {
  if (kind === 'call') return chipPile(amount,blind,true)
  if (kind !== 'raise' && kind !== 'shove') return movingPile(amount,blind)
  const chips = chipPile(amount,blind).flat()
  // Make change for a single large chip without altering the displayed value.
  if (chips.length === 1 && chips[0].face >= 5) {
    const chip = chips.pop()
    const face = { 5:1, 25:5, 100:25, 500:100, 1000:500 }[chip.face]
    for (let i = 0; i < chip.face/face; i++) chips.push({ face, count:chip.count })
  }
  if (kind === 'shove') return chips.map(c => [c])
  const per = Math.ceil(chips.length / (chips.length > 10 ? 3 : 2))
  const stacks = []
  for (let i = 0; i < chips.length; i += per) stacks.push(chips.slice(i,i+per))
  return stacks
}

// Stagger neighbouring discs around the landing spot. Compress the depth
// component to match the viewing angle of ChipStack.
export function scatterPoint(index) {
  const angle = index * 2.39996
  const r = Math.sqrt(index) * 7.9
  return { x:Math.round(Math.cos(angle)*r), y:Math.round(Math.sin(angle)*r*.64) }
}
