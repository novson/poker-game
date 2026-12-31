import { expect, it } from 'vitest'
import { chipPile, streetMovement, movingPile, payoutTarget } from './chipPile'

it('preserves exact values with mixed denominations, including odd chips and huge pots', () => {
  for (const amount of [1, 5, 10, 20, 25, 30, 99, 100, 500, 1000, 1631, 4200, 999999, 2147483647]) {
    for (const compact of [true, false]) {
      const columns = chipPile(amount, 20, compact)
      const layers = columns.flat()
      expect(layers.reduce((sum, chip) => sum + chip.face * chip.count, 0)).toBe(amount)
      expect(columns.length).toBeLessThanOrEqual(compact ? 1 : 3)
      expect(Math.max(...columns.map(c => c.length))).toBeLessThanOrEqual(6)
      expect(layers.every(c => c.count >= 1)).toBe(true)
    }
  }
  expect(chipPile(1631, 20, true).flat().map(c => c.face)).toEqual([1000, 500, 100, 25, 5, 1])
  for (const amount of [0, -5, NaN, Infinity, undefined, 1.5]) expect(chipPile(amount, 20)).toEqual([])
})

it('makes change for big pots but keeps bets compact', () => {
  expect(chipPile(4200, 20)).toHaveLength(3)
  expect(chipPile(4200, 20).flat().length).toBeGreaterThan(6)
  expect(chipPile(4200, 20, true)).toHaveLength(1)
  expect(chipPile(4200, 20, true).flat()).toHaveLength(6)
})

it('separates new payments from chips already on the felt, even on a closing call', () => {
  const before = { handBet:100, streetBet:40 }
  expect(streetMovement(before, { handBet:160, streetBet:100 })).toEqual({ push:60, collect:0 })
  expect(streetMovement(before, before)).toEqual({ push:0, collect:0 })
  expect(streetMovement(before, { handBet:160, streetBet:0 })).toEqual({ push:0, collect:100 })
  expect(streetMovement(before, before, true)).toEqual({ push:0, collect:40 })
  expect(streetMovement(null, { handBet:20, streetBet:20 })).toEqual({ push:20, collect:0 })
  expect(streetMovement(null, { handBet:100, streetBet:0 })).toEqual({ push:0, collect:100 })
})

it('moves large bets in distinct piles while preserving exact chip counts', () => {
  for (const amount of [1, 20, 1631, 4400, 100000, 2147483647]) {
    const columns = movingPile(amount, 20)
    expect(columns.length).toBeLessThanOrEqual(3)
    expect(columns.flat().reduce((sum,c) => sum + c.face*c.count, 0)).toBe(amount)
    if (amount === 4400) expect(columns.length).toBe(3)
    if (amount <= 20) expect(columns.length).toBe(1)
  }
})

it('keeps the payout at the player side, clear of the hero cards and within the scene', () => {
  const area = { left:0, right:390, top:60, bottom:680 }
  const winner = { left:155, right:235, top:580, bottom:624 }
  const target = payoutTarget(winner, area)
  expect(target.x).toBeLessThanOrEqual(area.right - 54)
  expect(target.y).toBeGreaterThanOrEqual(winner.top)
  expect(Math.abs(target.x - 195)).toBeGreaterThanOrEqual(94)
  const edge = payoutTarget({ left:304, right:385, top:88, bottom:130 }, area)
  expect(edge.x).toBeLessThan(250)
  expect(edge.y).toBeGreaterThan(88)
})

it('routes credits away from adjacent seats, the board and earlier split credits', () => {
  const area = { left:0, right:390, top:60, bottom:680 }
  const left = { left:105, right:185, top:165, bottom:200 }
  const right = { left:205, right:285, top:165, bottom:200 }
  const cards = { left:105, right:285, top:116, bottom:165 }
  const first = payoutTarget(left, area, [left, right, cards])
  // A run number plus a side pot and amount wrap to two 15px lines.
  expect(first.bottom - first.top).toBeGreaterThanOrEqual(40)
  expect(first.y).toBeGreaterThanOrEqual(215)
  const second = payoutTarget(right, area, [left,right,cards,first])
  expect(Math.abs(second.x-first.x) >= 106 || Math.abs(second.y-first.y) >= 40).toBe(true)
})
