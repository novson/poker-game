import { it, expect } from 'vitest'
import { potHeat, celebration } from './spectacle'
import { payoutMessage, payoutSummary } from './payout'

const table = (cards, board) => ({
  phase:'SHOWDOWN', handNumber:1, communityCards:board.split(' '),
  players:[{ id:'a', nickname:'蓝', cards:cards.split(' '), handBet:20 },
    { id:'b', nickname:'红', cards:['A♥','A♣'], handBet:20 }],
  lastHand:{ handNumber:1, contenders:['a','b'], awards:[{ playerId:'a', amount:40, nickname:'蓝', pool:0 }] }
})
it('uses dynamic blinds at each threshold', () => {
  expect([0,499,500,999,1000,2000].map(p => potHeat(p,10))).toEqual([0,0,50,50,100,200])
  expect(potHeat(1000,0)).toBe(0)
})
it('distinguishes winning hands, uses the right board, and ignores private folded aces', () => {
  const t = table('A♠ K♠','Q♠ J♠ T♠ 2♣ 4♣')
  expect(celebration(t).kind).toBe('royal')
  t.players[0].cards = ['9♠','8♠']
  expect(celebration(t).kind).toBe('straight')
  t.lastHand.boards = [t.communityCards, ['9♣','9♥','9♦','2♣','4♣']]
  t.lastHand.awards[0].run = 2
  expect(celebration(t).kind).toBe('quads')
  const s = table('7♥ 7♦','7♠ 8♥ K♣ 2♦ 4♣')
  expect(celebration(s).kind).toBe('aces')
  s.lastHand.contenders = []
  expect(celebration(s)).toBeNull()
})
it('accounts for the 72 bonus once even with refunds', () => {
  const t = table('7♥ 2♣','7♠ 8♥ K♣ 2♦ 4♣')
  t.lastHand.sevenTwo = { winnerId:'a', nickname:'蓝', total:40, payments:{ b:40 } }
  t.message = t.lastHand.result = '获胜'
  t.lastHand.awards.push({ refund:true, playerId:'a', amount:10 })
  t.players[0].handBet += 10
  expect(celebration(t).kind).toBe('seven')
  expect(payoutSummary(t,t.players[0]).net).toBe('+60')
  expect(payoutSummary(t,t.players[1]).net).toBe('-60')
  expect(payoutMessage(t,'b')).toContain('72')
  t.handNumber++
  expect(celebration(t)).toBeNull()
})

it('celebrates escaping only when a first marker is also the last available one', () => {
  const t = table('7♥ 7♦','7♠ 8♥ K♣ 2♦ 4♣')
  t.squid = { markersRemaining:0 }
  t.players[0].squidMarkers = 1
  const before = { players:[{ id:'a', squidMarkers:0 }], squid:{ markersRemaining:1 } }
  expect(celebration(t,before).kind).toBe('escape')
  before.players[0].squidMarkers = 1
  expect(celebration(t,before).kind).toBe('aces')
})
