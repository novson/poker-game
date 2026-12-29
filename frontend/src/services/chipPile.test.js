import { expect, it } from 'vitest'
import { chipPile, streetMovement } from './chipPile'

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
