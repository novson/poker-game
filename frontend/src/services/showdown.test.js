import { expect, it } from 'vitest'
import { bestHand, compareHands, showdownRows, chipStacks } from './showdown'

const board = ['3♥','3♣','K♦','8♦','T♣']
const hand = (...cards) => bestHand([...board, ...cards])
it('shows the deciding pair and the exact five cards', () => {
  const queens = hand('Q♥','Q♦')
  expect(queens.label).toBe('两对 Q 和 3')
  expect(queens.cards).toEqual(['Q♥','Q♦','3♥','3♣','K♦'])
  expect(compareHands(queens,hand('4♠','T♠'))).toBe('对 Q 大于对 10')
  expect(compareHands(hand('A♣','T♠'),hand('4♠','T♦'))).toBe('踢脚 A 大于 K')
})
it('distinguishes wheels, full houses, flushes, ties and hidden cards', () => {
  expect(bestHand(['A♠','5♠','4♠','3♠','2♠','K♥','K♦']).label).toBe('5 高同花顺')
  expect(bestHand(['Q♣','Q♠','Q♦','K♠','K♦','K♥','2♦']).label).toBe('葫芦 K 带 Q')
  expect(hand('??','??')).toBeNull()
  expect(compareHands(hand('7♣','4♥'),hand('7♦','4♠'))).toBe('最佳五张相同')
})
it('never infers concealed, folded or uncontested hands', () => {
  const t = { phase:'SHOWDOWN', communityCards:board, players:[
    { id:'x',cards:['Q♥','Q♦'],winner:true,bestCards:hand('Q♥','Q♦').cards },
    { id:'y',cards:['??','??'] }, { id:'z',cards:['A♣','A♦'],status:'FOLDED' }] }
  expect(showdownRows(t).map(r => r.id)).toEqual(['x'])
  t.players[0].bestCards = []
  expect(showdownRows(t)).toEqual([])
})
it('keeps even the largest pots bounded and scales with blinds', () => {
  expect(chipStacks(0,20)).toEqual([])
  expect(chipStacks(100,20)).toEqual(chipStacks(250,50))
  expect(chipStacks(999999,1)).toHaveLength(3)
  expect(Math.max(...chipStacks(999999,1))).toBeLessThanOrEqual(6)
})
