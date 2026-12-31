import { chipStacks } from './showdown'

const faces = [1000, 500, 100, 25, 5, 1]

// BB sets the density, never the value. Start with exact change and split
// larger chips to build up the pot. Keep one layer for every denomination.
export function chipPile(amount, blind, compact = false) {
  if (!Number.isSafeInteger(amount) || amount <= 0) return []
  const target = compact ? 0 : chipStacks(amount, blind).reduce((sum, n) => sum + n, 0)
  let rest = amount
  const stock = faces.map(face => {
    const count = Math.floor(rest / face)
    rest %= face
    return count
  })
  let total = stock.reduce((sum, n) => sum + n, 0)
  for (let i = 0; i < faces.length - 1 && total < target; i++) {
    const ratio = faces[i] / faces[i + 1]
    if (stock[i] > (total === 1 ? 0 : 1) && total + ratio - 1 <= target) {
      stock[i]--
      stock[i + 1] += ratio
      total += ratio - 1
    }
  }

  // Bound rendering cost even for a tournament stack of millions.
  const layers = []
  let reserved = stock.filter(Boolean).length
  const limit = compact ? 6 : 18
  stock.forEach((count, i) => {
    if (!count) return
    reserved--
    const visible = Math.min(count, limit - layers.length - reserved)
    for (let n = 0; n < visible; n++) {
      layers.push({ face:faces[i], count:n === 0 ? count - visible + 1 : 1 })
    }
  })
  if (layers.length <= 6) return [layers]
  if (layers.length <= 12) {
    const split = Math.floor(layers.length / 2)
    return [layers.slice(0, split), layers.slice(split)]
  }
  const left = Math.ceil((layers.length - 6) / 2)
  return [layers.slice(0, left), layers.slice(left, left + 6), layers.slice(left + 6)]
}

// A closing call and a street reset can arrive in the same public snapshot.
export function streetMovement(before, now, ended = false) {
  const paid = Math.max(0, now.handBet - (before?.handBet ?? 0)) || 0
  const previous = before?.streetBet ?? 0
  const kept = ended ? 0 : now.streetBet ?? 0
  const push = Math.min(kept, paid)
  return { push, collect: Math.max(0, previous + paid - kept) }
}

// Use the same denominations as the centre pile for a large transfer, but
// keep a single compact stack for routine bets and smaller returns.
export function movingPile(amount, blind) {
  return chipPile(amount, blind, !(blind > 0 && amount >= 8 * blind))
}

// Prefer the nameplate's inside edge. Full tables and split awards may
// occupy it, so try the other side and the gaps just below the player too.
export function payoutTarget(seat, scene, occupied = [], zoom = 1) {
  const x = (seat.left + seat.right) / 2, y = (seat.top + seat.bottom) / 2
  const sides = [seat.right + 60*zoom, seat.left - 60*zoom]
  if (scene.right - seat.right < seat.left - scene.left) sides.reverse()
  const below = seat.bottom + 21*zoom
  const candidates = [
    [sides[0],y], [sides[1],y], [x,below], [sides[0],below], [sides[1],below],
    [sides[0],seat.top - 21*zoom], [sides[1],seat.top - 21*zoom]
  ]
  // Reserve the full two-line label (106 x 40) for run and side pot names.
  return clearSpot(candidates, scene, occupied, 53 * zoom, 20 * zoom)
}

export function clearSpot(candidates, scene, occupied, w, h) {
  let best, cost = Infinity
  for (const [cx,cy] of candidates) {
    const px = Math.max(scene.left+w, Math.min(scene.right-w,cx))
    const py = Math.max(scene.top+h, Math.min(scene.bottom-h,cy))
    let overlap = 0
    for (const box of occupied) {
      const width = Math.min(px+w,box.right) - Math.max(px-w,box.left)
      const height = Math.min(py+h,box.bottom) - Math.max(py-h,box.top)
      overlap += Math.max(0,width) * Math.max(0,height)
    }
    if (overlap < cost) {
      cost = overlap
      best = { x:px, y:py, left:px-w, right:px+w, top:py-h, bottom:py+h }
      if (!cost) break
    }
  }
  return best
}
