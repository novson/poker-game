import { currentAwards } from './payout'
import { bestHand } from './showdown'

export function potHeat(amount, blind) {
  if (!(blind > 0)) return 0
  return [200,100,50].find(n => amount >= n * blind) ?? 0
}

// Only evaluate public, completed showdowns. Never guess a hidden hand or
// treat a returned bet as a win. On two boards, keep the best single moment.
export function celebration(table, previous) {
  const awards = currentAwards(table).filter(a => !a.refund && !a.pool)
  if (!awards.length) return null
  const { sevenTwo, boards, contenders } = table.lastHand
  if (sevenTwo) {
    const winner = table.players.find(p => p.id === sevenTwo.winnerId)
    return { kind:'seven', title:'72 互付', detail:sevenTwo.nickname + ' +' + sevenTwo.total, cards:winner?.cards ?? [] }
  }
  let best
  for (const award of awards) {
    const player = table.players.find(p => p.id === award.playerId)
    const board = award.run ? boards?.[award.run - 1] : table.communityCards
    if (!contenders?.includes(award.playerId) || player?.cards.length !== 2 || board?.length !== 5) continue
    const hand = bestHand([...board, ...player.cards])
    if (!hand || hand.category < 7 || hand.value <= (best?.value ?? 0)) continue
    const royal = hand.category === 8 && hand.keys[0] === 14
    const quads = hand.category === 7
    best = { kind:royal ? 'royal' : quads ? 'quads' : 'straight', value:hand.value,
      title:royal ? '皇家同花顺' : quads ? '四条' : '同花顺',
      detail:(award.run ? '第' + award.run + '次 · ' : '') + player.nickname,
      cards:hand.cards.slice(0,quads ? 4 : 5) }
  }
  if (best) return best
  if (previous?.squid?.markersRemaining === 1 && table.squid?.markersRemaining === 0) {
    const safe = table.players.find(p => p.squidMarkers === 1 &&
      previous.players.some(old => old.id === p.id && old.squidMarkers === 0))
    if (safe) return { kind:'escape', title:'压哨脱险', detail:safe.nickname, cards:[] }
  }
  const cracked = table.players.find(p => contenders?.includes(p.id) &&
    p.cards.length === 2 && p.cards.every(c => c[0] === 'A') &&
    !awards.some(a => a.playerId === p.id))
  return cracked ? { kind:'aces', title:'AA 被破', detail:cracked.nickname, cards:cracked.cards } : null
}
