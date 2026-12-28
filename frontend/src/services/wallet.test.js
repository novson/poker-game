import { describe, expect, it } from 'vitest'
import { walletBalance, prizeBands } from './wallet'

describe('separate AI wallet', () => {
  it('does not use the friend balance for AI, including zero balance', () => {
    expect(walletBalance({ chips: 1234, aiChips: 0 }, true, 10000)).toBe(0)
    expect(walletBalance({ chips: 1234, aiChips: 0 }, false, 10000)).toBe(1234)
    expect(walletBalance({ chips: 1234 }, true, 10000)).toBe(0)
    expect(walletBalance(null, true, 10000)).toBe(10000)
  })
  it('previews the same gross prize schedule as backend', () => {
    expect(prizeBands(1000, 2)).toEqual([{ first: 1, last: 1, reward: 2000 }])
    expect(prizeBands(999, 5).reduce((sum, band) => sum + band.reward, 0)).toBe(4995)
    expect(prizeBands(1000, 9).map(band => band.reward)).toEqual([4500, 2700, 1800])
    expect(prizeBands(1000, 900).at(-1)).toEqual({ first: 46, last: 135, reward: 1500 })
  })
})
