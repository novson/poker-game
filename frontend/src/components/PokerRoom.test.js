// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, h } from 'vue'
import PokerRoom from './PokerRoom.vue'

function seat(id, nickname, chips, extra = {}) {
  return { id, nickname, chips, reserveChips: 0, streetBet: 0, handBet: 0, cards: [],
    status: 'ACTIVE', seat: 0, leaving: false, ai: false, ...extra }
}

function tableWith(players, extra = {}) {
  // 默认把自己当创建人：公开桌的「开始下一局」只给创建人显示
  return { id: 't1', version: 3, name: '测试牌桌', phase: 'SHOWDOWN', handNumber: 1,
    pot: 0, currentBet: 0, minRaise: 20, communityCards: [], message: '',
    minBuyIn: 1000, maxBuyIn: 4000, defaultBuyIn: 2000, smallBlind: 10, bigBlind: 20,
    totalChips: 10000, maxPlayers: 6, privateTable: false, actionTimeSeconds: 25,
    actionDeadline: 0, showdownHoldUntil: 0, canShowCards: false, isOwner: true,
    canSettle: false, settlementOpen: false, settlement: null, players, ...extra }
}

let app, root, started, chipCalls, seatCalls, rebuyCalls

function mountRoom(table, playerId = 'me') {
  root = document.createElement('div')
  document.body.append(root)
  started = []
  chipCalls = []
  seatCalls = []
  rebuyCalls = []
  app = createApp({
    render: () => h(PokerRoom, {
      table, playerId, busy: false, connected: true, refreshing: false,
      onStart: () => started.push(true),
      onChips: (type, amount) => chipCalls.push({ type, amount }),
      onChangeSeat: (seat) => seatCalls.push(seat),
      onRebuy: (amount) => rebuyCalls.push(amount)
    })
  })
  app.mount(root)
}

function clickStart() {
  root.querySelector('.start-button').click()
  return new Promise(resolve => setTimeout(resolve, 0))
}

beforeEach(() => {
  vi.stubGlobal('ResizeObserver', class { observe() {} disconnect() {} })
  window.confirm = vi.fn(() => true)
})

afterEach(() => {
  app?.unmount()
  root?.remove()
  localStorage.clear()
  vi.unstubAllGlobals()
})

describe('追加带入（钱包 → 比赛筹码）', () => {
  it('offers a rebuy from the wallet when the session stack is empty', async () => {
    // 比赛筹码输光、钱包还有 40,000：建议补回一整场 10,000
    mountRoom(tableWith([
      seat('me', 'Alice', 0, { reserveChips: 0, walletChips: 40000, buyIn: 10000 }),
      seat('bob', 'Bob', 1500)
    ]))
    expect(root.querySelector('.bankroll-summary').textContent).toContain('需追加带入')
    root.querySelector('.chip-manager-toggle').click()
    await new Promise(resolve => setTimeout(resolve, 0))

    const row = root.querySelector('.bankroll-rebuy')
    expect(row).not.toBeNull()
    const input = row.querySelector('input')
    expect(input.value).toBe('10000')
    const button = row.querySelector('button.rebuy')
    expect(button.disabled).toBe(false)
    button.click()
    expect(rebuyCalls).toEqual([10000])
  })

  it('hides the wallet and the rebuy row while the session stack is still usable', async () => {
    // 这场的钱还够用：钱包金额不露出，追加带入菜单也不出现
    mountRoom(tableWith([
      seat('me', 'Alice', 2000, { reserveChips: 8000, walletChips: 40000, buyIn: 10000 }),
      seat('bob', 'Bob', 1500)
    ]))
    const summary = root.querySelector('.bankroll-summary').textContent
    expect(summary).toContain('比赛筹码')
    expect(summary).not.toContain('钱包')
    expect(summary).not.toContain('需追加带入')

    root.querySelector('.chip-manager-toggle').click()
    await new Promise(resolve => setTimeout(resolve, 0))
    expect(root.querySelector('.bankroll-rebuy')).toBeNull()
    expect(root.textContent).not.toContain('钱包')
  })

  it('hides the rebuy row when the reserve can still cover the minimum buy-in', async () => {
    // 桌上空了但备用还有 5,000：补码就够，不需要动钱包
    mountRoom(tableWith([
      seat('me', 'Alice', 0, { reserveChips: 5000, walletChips: 40000, buyIn: 10000 }),
      seat('bob', 'Bob', 1500)
    ]))
    expect(root.querySelector('.bankroll-summary').textContent).toContain('需要补码')
    root.querySelector('.chip-manager-toggle').click()
    await new Promise(resolve => setTimeout(resolve, 0))
    expect(root.querySelector('.bankroll-rebuy')).toBeNull()
  })

  it('never shows the wallet during a live hand', async () => {
    mountRoom(tableWith([
      seat('me', 'Alice', 2000, { reserveChips: 8000, walletChips: 40000, buyIn: 10000 }),
      seat('bob', 'Bob', 1500)
    ], { phase: 'FLOP' }))
    expect(root.querySelector('.bankroll-bar')).toBeNull()
    expect(root.textContent).not.toContain('钱包')
    expect(root.textContent).not.toContain('追加带入')
  })

  it('blocks a rebuy above the wallet and hides the row without wallet chips', async () => {
    mountRoom(tableWith([
      seat('me', 'Alice', 0, { reserveChips: 0, walletChips: 3000, buyIn: 10000 }),
      seat('bob', 'Bob', 1500)
    ]))
    root.querySelector('.chip-manager-toggle').click()
    await new Promise(resolve => setTimeout(resolve, 0))
    const row = root.querySelector('.bankroll-rebuy')
    expect(row.querySelector('input').value).toBe('3000')
    const input = row.querySelector('input')
    input.value = '3001'
    input.dispatchEvent(new Event('input', { bubbles: true }))
    await new Promise(resolve => setTimeout(resolve, 0))
    expect(row.querySelector('button.rebuy').disabled).toBe(true)
  })

  it('shows nothing to rebuy when the wallet is empty', async () => {
    mountRoom(tableWith([
      seat('me', 'Alice', 0, { reserveChips: 0, walletChips: 0, buyIn: 10000 }),
      seat('bob', 'Bob', 1500)
    ]))
    root.querySelector('.chip-manager-toggle').click()
    await new Promise(resolve => setTimeout(resolve, 0))
    expect(root.querySelector('.bankroll-rebuy')).toBeNull()
    expect(root.querySelector('.bankroll-summary').textContent).toContain('需要补码')
  })
})

describe('starting the next hand', () => {
  it('starts immediately when every funded player still has chips', async () => {
    mountRoom(tableWith([seat('me', 'Alice', 2000), seat('bob', 'Bob', 1500)]))
    await clickStart()
    expect(started).toHaveLength(1)
    expect(window.confirm).not.toHaveBeenCalled()
  })

  it('asks for confirmation when a human player ran out of table chips', async () => {
    mountRoom(tableWith([
      seat('me', 'Alice', 2000),
      seat('bob', 'Bob', 1500),
      seat('carl', 'Carl', 0, { reserveChips: 5000 })
    ]))
    await clickStart()
    expect(window.confirm).toHaveBeenCalledTimes(1)
    expect(window.confirm.mock.calls[0][0]).toContain('Carl')
    expect(started).toHaveLength(1)
  })

  it('does not start when the confirmation is dismissed', async () => {
    window.confirm = vi.fn(() => false)
    mountRoom(tableWith([
      seat('me', 'Alice', 2000),
      seat('bob', 'Bob', 1500),
      seat('carl', 'Carl', 0, { reserveChips: 5000 })
    ]))
    await clickStart()
    expect(window.confirm).toHaveBeenCalledTimes(1)
    expect(started).toHaveLength(0)
  })

  it('accepts round chip amounts instead of blind-stepped ones', async () => {
    // 桌上筹码低于最低带入时筹码面板会自动展开（bigBlind=50 → 旧实现的合法值是 1,51,101…）
    mountRoom(tableWith([
      seat('me', 'Alice', 0, { reserveChips: 50000 }),
      seat('bob', 'Bob', 1500)
    ]))
    root.querySelector('.chip-manager-toggle').click()
    await new Promise(resolve => setTimeout(resolve, 0))
    const field = [...root.querySelectorAll('.bankroll-actions label')]
      .find(item => item.textContent.includes('调整金额'))
    const input = field.querySelector('input')
    expect(input.getAttribute('step')).toBe('1')
    input.value = '5000'
    expect(input.validity.stepMismatch).toBe(false)
    expect(input.checkValidity()).toBe(true)
  })

  it('tops the stack up to the maximum buy-in in one click', async () => {
    // 桌上 2000、最高带入 4000 → 「补满」一次补 2000 到 4000
    mountRoom(tableWith([
      seat('me', 'Alice', 2000, { reserveChips: 8000 }),
      seat('bob', 'Bob', 1500, { reserveChips: 8500 })
    ]))
    root.querySelector('.chip-manager-toggle').click()
    await new Promise(resolve => setTimeout(resolve, 0))

    const button = root.querySelector('.top-up-max')
    expect(button).not.toBeNull()
    expect(button.disabled).toBe(false)
    // 悬浮说明告诉玩家这一下会补多少、补完变成多少
    expect(button.getAttribute('title')).toContain('2000')
    expect(button.getAttribute('title')).toContain('4000')

    button.click()
    await new Promise(resolve => setTimeout(resolve, 0))
    expect(chipCalls).toEqual([{ type: 'TOP_UP', amount: 2000 }])
  })

  it('caps the one-click top-up at the reserve', async () => {
    // 备用只剩 1500，补不到 4000 → 只能补 1500
    mountRoom(tableWith([
      seat('me', 'Alice', 1000, { reserveChips: 1500 }),
      seat('bob', 'Bob', 1500, { reserveChips: 8500 })
    ]))
    root.querySelector('.chip-manager-toggle').click()
    await new Promise(resolve => setTimeout(resolve, 0))

    const button = root.querySelector('.top-up-max')
    expect(button.disabled).toBe(false)
    button.click()
    await new Promise(resolve => setTimeout(resolve, 0))
    expect(chipCalls).toEqual([{ type: 'TOP_UP', amount: 1500 }])
  })

  it('disables the one-click top-up when there is nothing to add', async () => {
    // 已经在上限 → 没有可补的
    mountRoom(tableWith([
      seat('me', 'Alice', 4000, { reserveChips: 6000 }),
      seat('bob', 'Bob', 1500, { reserveChips: 8500 })
    ]))
    root.querySelector('.chip-manager-toggle').click()
    await new Promise(resolve => setTimeout(resolve, 0))

    const button = root.querySelector('.top-up-max')
    expect(button.disabled).toBe(true)
    expect(button.getAttribute('title')).toContain('已经是最高带入')
  })

  it('tells a player who joined mid-hand that they start next hand', async () => {
    mountRoom(tableWith([
      seat('me', 'Alice', 0, { reserveChips: 50000, status: 'SITTING' }),
      seat('bob', 'Bob', 1500, { status: 'ACTIVE' }),
      seat('carl', 'Carl', 1500, { status: 'ACTIVE' })
    ], { phase: 'FLOP', currentBet: 50 }))
    await new Promise(resolve => setTimeout(resolve, 0))
    expect(root.querySelector('.status-copy').textContent).toContain('下一局开始参与')
  })

  it('marks the winner with a compact badge beside the name plate', async () => {
    mountRoom(tableWith([
      seat('me', 'Alice', 2600, { winner: true, cards: ['As', 'Kd'] }),
      seat('bob', 'Bob', 1400)
    ]))
    await new Promise(resolve => setTimeout(resolve, 0))
    const badge = root.querySelector('.winner-badge')
    expect(badge).not.toBeNull()
    // 只留奖杯图标 + 挂在名牌右侧（样式里 right:-15px、垂直居中）：
    // 带文字的宽徽标会压住昵称和筹码，放在上方又会压住底牌花色
    expect(badge.textContent.trim()).toBe('🏆')
    expect(badge.getAttribute('title')).toContain('胜者')
    expect(badge.parentElement.className).toContain('player-chip')
    // 昵称和筹码仍在牌面里，没有被徽标顶掉
    const plate = badge.parentElement
    expect(plate.querySelector('.player-name').textContent).toContain('Alice')
    expect(plate.querySelector('.player-stack').textContent).toContain('2600')
  })

  it('does not bother the table when only an AI seat is empty', async () => {
    mountRoom(tableWith([
      seat('me', 'Alice', 2000),
      seat('bob', 'Bob', 1500),
      seat('ai', '机器人', 0, { reserveChips: 5000, ai: true })
    ]))
    await clickStart()
    expect(window.confirm).not.toHaveBeenCalled()
    expect(started).toHaveLength(1)
  })
})

describe('changing seats', () => {
  it('renders empty seats as clickable buttons between hands and emits the target seat', async () => {
    mountRoom(tableWith([
      seat('me', 'Alice', 2000, { seat: 0 }),
      seat('bob', 'Bob', 1500, { seat: 2 })
    ], { phase: 'WAITING' }))
    await new Promise(resolve => setTimeout(resolve, 0))

    const emptySeats = root.querySelectorAll('.empty-seat')
    expect(emptySeats).toHaveLength(4) // 6 人桌，0 和 2 已坐
    expect(emptySeats[0].disabled).toBe(false)

    // 点击第一个空座位（viewer seat=0 时，第一个空位是 actualSeat 1）
    emptySeats[0].click()
    await new Promise(resolve => setTimeout(resolve, 0))
    expect(seatCalls).toEqual([1])
  })

  it('disables empty seats during a hand', async () => {
    mountRoom(tableWith([
      seat('me', 'Alice', 2000, { seat: 0 }),
      seat('bob', 'Bob', 1500, { seat: 2 })
    ], { phase: 'FLOP' }))
    await new Promise(resolve => setTimeout(resolve, 0))

    const emptySeats = root.querySelectorAll('.empty-seat')
    expect(emptySeats.length).toBeGreaterThan(0)
    emptySeats.forEach(button => expect(button.disabled).toBe(true))
  })
})
