import { describe, expect, it } from 'vitest'
import { canRebuyAmount, canTopUpAmount, needsRebuy, suggestedRebuy, suggestedTopUp, topUpBounds, topUpToMax } from './chips'

const table = { minBuyIn: 1000, defaultBuyIn: 2000, maxBuyIn: 4000, bigBlind: 20 }

describe('chip top-up suggestions', () => {
  it('suggests returning a busted player to the default buy-in', () => {
    const player = { chips: 0, reserveChips: 198000 }

    expect(topUpBounds(table, player)).toEqual({ minimum: 1000, maximum: 4000 })
    expect(suggestedTopUp(table, player)).toBe(2000)
    expect(canTopUpAmount(table, player, 200)).toBe(false)
    expect(canTopUpAmount(table, player, 2000)).toBe(true)
  })

  it('suggests enough chips to reach the default after a short stack loss', () => {
    expect(suggestedTopUp(table, { chips: 300, reserveChips: 5000 })).toBe(1700)
  })

  it('returns no suggestion when the reserve cannot reach the minimum buy-in', () => {
    expect(suggestedTopUp(table, { chips: 0, reserveChips: 500 })).toBe(0)
  })
})

describe('一键补到带入上限', () => {
  it('tops the stack up to the maximum buy-in', () => {
    // 桌上 2000、上限 4000 → 补 2000
    expect(topUpToMax(table, { chips: 2000, reserveChips: 8000 })).toBe(2000)
    // 桌上 0、上限 4000 → 补 4000
    expect(topUpToMax(table, { chips: 0, reserveChips: 8000 })).toBe(4000)
  })

  it('stops at the reserve when the reserve cannot reach the maximum', () => {
    // 备用只剩 1500 → 最多补 1500（补到 2500）
    expect(topUpToMax(table, { chips: 1000, reserveChips: 1500 })).toBe(1500)
  })

  it('does nothing when the stack is already at the maximum', () => {
    expect(topUpToMax(table, { chips: 4000, reserveChips: 6000 })).toBe(0)
  })

  it('does nothing when the reserve cannot even reach the minimum buy-in', () => {
    // 备用 500 < 最低带入 1000 → 补了也会被服务端拒绝，按钮该禁用
    expect(topUpToMax(table, { chips: 0, reserveChips: 500 })).toBe(0)
  })

  it('returns zero for a missing player', () => {
    expect(topUpToMax(table, null)).toBe(0)
  })
})

describe('追加带入（钱包 → 比赛筹码）', () => {
  const session = { ...table, totalChips: 10000 }

  it('only needs the wallet when the session stack cannot reach the minimum buy-in', () => {
    // 桌上够最低带入 → 不用动钱包
    expect(needsRebuy(session, { chips: 2000, reserveChips: 0, walletChips: 40000 })).toBe(false)
    // 桌上不够、但备用能补回来 → 补码就行，不用动钱包
    expect(needsRebuy(session, { chips: 0, reserveChips: 5000, walletChips: 40000 })).toBe(false)
    // 桌上不够、备用也补不到最低带入 → 才需要追加带入
    expect(needsRebuy(session, { chips: 0, reserveChips: 0, walletChips: 40000 })).toBe(true)
    expect(needsRebuy(session, { chips: 0, reserveChips: 500, walletChips: 40000 })).toBe(true)
    expect(needsRebuy(session, null)).toBe(false)
  })

  it('refills the session stack back to one default session', () => {
    // 比赛筹码输光 → 补回一整场（10,000），钱包不够就有多少补多少
    expect(suggestedRebuy(session, { chips: 0, reserveChips: 0, walletChips: 40000 })).toBe(10000)
    expect(suggestedRebuy(session, { chips: 0, reserveChips: 0, walletChips: 3000 })).toBe(3000)
    // 桌上 500、备用也空了（不够最低带入 1,000）→ 补到一整场 10,000，还差 9,500
    expect(suggestedRebuy(session, { chips: 500, reserveChips: 0, walletChips: 40000 })).toBe(9500)
  })

  it('never suggests below one default stack when the session is nearly full', () => {
    // 比赛筹码 9,000：离一场只差 1,000，但至少补一个默认上桌 2,000
    expect(suggestedRebuy(session, { chips: 4000, reserveChips: 5000, walletChips: 40000 })).toBe(0)
  })

  it('suggests nothing while the session stack is still usable', () => {
    // 比赛筹码还没用完 → 不该露出追加带入菜单
    expect(suggestedRebuy(session, { chips: 2000, reserveChips: 8000, walletChips: 40000 })).toBe(0)
    expect(suggestedRebuy(session, { chips: 0, reserveChips: 5000, walletChips: 40000 })).toBe(0)
  })

  it('suggests nothing without wallet chips', () => {
    expect(suggestedRebuy(session, { chips: 0, reserveChips: 0, walletChips: 0 })).toBe(0)
    expect(suggestedRebuy(session, { chips: 0, reserveChips: 0 })).toBe(0)
  })

  it('only accepts a whole number of chips within the wallet', () => {
    const me = { chips: 0, reserveChips: 0, walletChips: 5000 }
    expect(canRebuyAmount(me, 1)).toBe(true)
    expect(canRebuyAmount(me, 5000)).toBe(true)
    expect(canRebuyAmount(me, 5001)).toBe(false)
    expect(canRebuyAmount(me, 0)).toBe(false)
    expect(canRebuyAmount(me, 100.5)).toBe(false)
    expect(canRebuyAmount({ walletChips: 0 }, 100)).toBe(false)
  })
})
