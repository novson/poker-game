import { bestHand, encode } from './showdown'

// Only consume the public view from useRiver. The face enters the DOM edge-on
// 160 ms before final shares are released. Keep the turn hand during that gap.
export function duelScene(table, viewer) {
  const duel = table.duel
  if (!duel || !table.enhancedAnimations || table.tournament?.paused || table.tournament?.fastForward) return null
  const pair = duel.rows.length === 2
  const rows = pair && duel.rows[1].id === viewer ? [...duel.rows].reverse() : duel.rows
  const players = rows.map(row => table.players.find(p => p.id === row.id))
  if (rows.length < 2 || players.some(p => !p || p.status === 'FOLDED' || p.cards.length !== 2)) return null
  const open = !table.revealingOdds
  const settled = open && duel.complete && table.communityCards.length === 5
  const board = table.communityCards.slice(0,settled ? 5 : 4)
  if (!encode([...board,...players.flatMap(p => p.cards)])) return null
  const winners = settled ? rows.filter(row => row.percent > 0) : []
  const result = winners.length > 1 ? 'split' : winners[0]?.comeback ? 'comeback' : winners.length ? 'win' : ''
  // Round once in the original order, so both viewers see the same 100.0%.
  const first = pair && open ? Number(duel.rows[0].percent.toFixed(1)) : 0
  const seats = new Map()
  const highlight = new Set()
  rows.forEach((row,i) => {
    const hand = open && board.length >= 3 && bestHand([...board,...players[i].cards])
    const won = winners.includes(row)
    if (won && winners.length === 1 && hand) hand.cards.forEach(c => highlight.add(c))
    const percent = pair && row.id === duel.rows[1].id ? 100-first : row.percent
    seats.set(row.id, {
      share:open ? percent.toFixed(1)+'%' : '',
      side:pair ? (i ? 'far' : 'near') : 'field', won,
      label:hand ? hand.label : ''
    })
  })
  return { pair, rows, seats, highlight, result }
}
