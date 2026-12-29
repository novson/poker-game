import { describe, expect, it } from 'vitest'
import { handEquity, opponentCount } from './handEquity'

describe('private AI hand equity', () => {
  it('counts only live opposing seats, including all-ins', () => {
    const seats = ['ACTIVE','ALL_IN','FOLDED','OUT','SITTING','ACTIVE'].map((status,id) => ({ id, status }))
    expect(opponentCount(seats,0)).toBe(2)
  })
  it('uses the same random range for the same inputs and updates with the field', () => {
    const headsUp = handEquity(['A♠','A♥'], [], 1)
    expect(headsUp).toBeGreaterThan(.81)
    expect(headsUp).toBeLessThan(.90)
    expect(handEquity(['A♠','A♥'], [], 1)).toBe(headsUp)
    expect(handEquity(['A♠','A♥'], [], 8)).toBeLessThan(.44)
  })
  it('enumerates the heads-up river and divides shared boards among all players', () => {
    expect(handEquity(['A♠','K♠'], ['Q♠','J♠','T♠','4♥','5♥'], 1)).toBe(1)
    const shared = ['Q♠','J♠','T♠','A♠','K♠']
    expect(handEquity(['2♥','3♥'], shared, 1)).toBe(.5)
    expect(handEquity(['2♥','3♥'], shared, 8)).toBeCloseTo(1/9)
  })
  it('rejects hidden, repeated or incomplete cards and empty fields', () => {
    expect(handEquity(['??','??'], [], 2)).toBeNull()
    expect(handEquity(['2♥','3♥'], ['2♥','4♠','5♥'], 1)).toBeNull()
    expect(handEquity(['2♥','3♥'], ['4♠'], 1)).toBeNull()
    expect(handEquity(['2♥','3♥'], [], 0)).toBeNull()
  })
})
