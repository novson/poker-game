import { deck, encode, score } from './showdown'

const preferenceKey = 'poker.showEquity'

export function readEquityPreference() {
  try { return localStorage.getItem(preferenceKey) !== 'false' }
  catch { return true }
}

export function saveEquityPreference(enabled) {
  try { localStorage.setItem(preferenceKey, String(enabled)) }
  catch { /* Keep the in-memory choice if storage is unavailable. */ }
}

export function opponentCount(players, viewer) {
  return players.filter(p => p.id !== viewer && ['ACTIVE','ALL_IN'].includes(p.status)).length
}

// Equity against uniformly random holdings, with ties split by share.
// Only the viewer's cards, visible board and number of opponents enter this calculation.
export function handEquity(hole, board, opponents) {
  if (hole?.length !== 2 || ![0,3,4,5].includes(board?.length) ||
      !Number.isInteger(opponents) || opponents < 1 || opponents > 8) return null
  const known = encode([...hole,...board])
  if (!known) return null
  const pool = deck.map((_,i) => i).filter(i => !known.includes(i))
  const cards = [...known]
  let shares = 0
  if (board.length === 5 && opponents === 1) {
    const hero = score(cards)
    for (let i = 0; i < pool.length; i++) {
      cards[0] = pool[i]
      for (let j = i+1; j < pool.length; j++) {
        cards[1] = pool[j]
        const rival = score(cards)
        shares += hero > rival ? 1 : hero === rival ? .5 : 0
      }
    }
    return shares / (pool.length * (pool.length-1) / 2)
  }

  // Repeatable partial shuffle, drawing only as many cards as this trial needs.
  let seed = 0x6d2b79f5
  function draw(index) {
    seed ^= seed << 13
    seed ^= seed >>> 17
    seed ^= seed << 5
    const j = index + Math.floor((seed >>> 0) / 4294967296 * (pool.length-index))
    const card = pool[j]
    pool[j] = pool[index]
    pool[index] = card
    return card
  }
  const trials = 4000
  for (let n = 0; n < trials; n++) {
    let next = 0
    cards[0] = known[0]
    cards[1] = known[1]
    for (let i = known.length; i < 7; i++) cards[i] = draw(next++)
    const hero = score(cards)
    let tied = 1
    for (let i = 0; i < opponents; i++) {
      cards[0] = draw(next++)
      cards[1] = draw(next++)
      const rival = score(cards)
      if (rival > hero) { tied = 0; break }
      if (rival === hero) tied++
    }
    if (tied) shares += 1 / tied
  }
  return shares / trials
}
