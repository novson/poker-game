// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, h } from 'vue'
import PokerRoom from './PokerRoom.vue'

function seat(id, nickname, chips, extra = {}) {
  return { id, nickname, chips, reserveChips: 0, streetBet: 0, handBet: 0, cards: [],
    status: 'ACTIVE', seat: 0, leaving: false, ai: false, ...extra }
}

function tableWith(extra = {}) {
  return { id: 't1', version: 4, name: '测试牌桌', phase: 'SHOWDOWN', handNumber: 3,
    pot: 0, currentBet: 0, minRaise: 20, communityCards: [], message: 'Alice 赢得 120（其他玩家弃牌）',
    minBuyIn: 1000, maxBuyIn: 4000, defaultBuyIn: 2000, smallBlind: 10, bigBlind: 20,
    totalChips: 10000, maxPlayers: 6, privateTable: true, actionTimeSeconds: 25,
    actionDeadline: 0, players: [seat('me', 'Alice', 2600), seat('bob', 'Bob', 1400, { status: 'FOLDED' })],
    showdownHoldUntil: 0, canShowCards: false, canSettle: false, settlementOpen: false, settlement: null,
    ...extra }
}

let app, root, revealCalls

function mountRoom(table, playerId = 'me') {
  root = document.createElement('div')
  document.body.append(root)
  revealCalls = []
  app = createApp({
    render: () => h(PokerRoom, {
      table, playerId, busy: false, connected: true, refreshing: false,
      onShowCards: () => revealCalls.push(true)
    })
  })
  app.mount(root)
}

const nextTick = () => new Promise(resolve => setTimeout(resolve, 0))

beforeEach(() => {
  vi.stubGlobal('ResizeObserver', class { observe() {} disconnect() {} })
})

afterEach(() => {
  app?.unmount()
  root?.remove()
  localStorage.clear()
  vi.unstubAllGlobals()
})

describe('每手结束后主动亮牌', () => {
  it('uses the server reveal permission on private tables', async () => {
    mountRoom(tableWith({ canShowCards: false }))
    await nextTick()
    expect(root.querySelector('.reveal-button')).toBeNull()

    app.unmount(); root.remove()
    mountRoom(tableWith({ canShowCards: true }))
    await nextTick()
    const button = root.querySelector('.reveal-button')
    expect(button).not.toBeNull()
    expect(button.textContent).toContain('亮出我的底牌')
    expect(root.querySelector('.reveal-controls').textContent).toContain('只有你点头')
  })

  it('lets a folded friend show and displays revealed folded cards clearly', async () => {
    mountRoom(tableWith({ privateTable: false, canShowCards: true, players: [
      seat('me', 'Alice', 2600, { status: 'FOLDED', cards: ['As', 'Kd'] }),
      seat('bob', 'Bob', 1400, { seat: 1, status: 'FOLDED', cards: ['2s', '3d'] }),
      seat('eve', 'Eve', 2000, { seat: 2, winner: true, cards: ['??', '??'] })
    ] }))
    await nextTick()
    expect(root.querySelector('.reveal-controls').textContent).not.toContain('其他人都弃牌')
    expect(root.querySelector('.seat.folded:not(.mine) .hole-cards.visible')).not.toBeNull()
    root.querySelector('.reveal-button').click()
    expect(revealCalls).toEqual([true])
  })

  it('asks the server to reveal the hole cards', async () => {
    mountRoom(tableWith({ canShowCards: true }))
    await nextTick()
    root.querySelector('.reveal-button').click()
    await nextTick()
    expect(revealCalls).toEqual([true])
  })

  it('hides the button once the cards are public', async () => {
    // 服务端亮牌后会重新下发 canShowCards=false，按钮自然消失
    mountRoom(tableWith({ canShowCards: false, players: [
      seat('me', 'Alice', 2600, { cards: ['As', 'Kd'] }),
      seat('bob', 'Bob', 1400, { status: 'FOLDED' })
    ] }))
    await nextTick()
    expect(root.querySelector('.reveal-button')).toBeNull()
    // 亮牌后自己的牌当然还是看得见的
    expect(root.querySelectorAll('.hole-cards').length).toBeGreaterThan(0)
  })

  it('hides the next-hand button while the hold window is open', async () => {
    mountRoom(tableWith({
      canShowCards: true,
      showdownHoldUntil: Date.now() + 4_000,
      players: [seat('me', 'Alice', 2600), seat('bob', 'Bob', 1400, { status: 'FOLDED' })]
    }))
    await nextTick()
    // 结果保留期内既没有自动倒计时，也不该出现「开始下一局」
    expect(root.querySelector('.cancel-countdown')).toBeNull()
    expect(root.querySelector('.start-button')).toBeNull()
    expect(root.querySelector('.hand-hold').textContent).toContain('秒后可开始下一局')
  })

  it('shows the next-hand button once the hold window closes', async () => {
    mountRoom(tableWith({ showdownHoldUntil: Date.now() + 4_000 }))
    await nextTick()
    expect(root.querySelector('.start-button')).toBeNull()

    app.unmount(); root.remove()
    mountRoom(tableWith({ showdownHoldUntil: Date.now() - 1_000 }))
    await nextTick()
    expect(root.querySelector('.start-button')).not.toBeNull()
    expect(root.querySelector('.hand-hold')).toBeNull()
  })
})
