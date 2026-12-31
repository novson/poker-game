// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, h, reactive, nextTick } from 'vue'
import PokerRoom from './PokerRoom.vue'
import * as soundModule from '../services/tableFoley'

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

let chipPlans
let actions, app, root, started, chipCalls, seatCalls, rebuyCalls

function mountRoom(table, playerId = 'me', advice = null) {
  root = document.createElement('div')
  document.body.append(root)
  actions = []
  started = []
  chipCalls = []
  chipPlans = []
  seatCalls = []
  rebuyCalls = []
  app = createApp({
    render: () => h(PokerRoom, {
      table, playerId, advice, busy: false, connected: true, refreshing: false,
      onAction: value => actions.push(value),
      onStart: () => started.push(true),
      onChips: (type, amount) => chipCalls.push({ type, amount }),
      onPlanChips: plan => chipPlans.push(plan),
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

  it('blocks manual start while a friend has no chips, without a bypass prompt', async () => {
    const table = reactive(tableWith([
      seat('me', 'Alice', 2000), seat('bob', 'Bob', 1500),
      seat('carl', 'Carl', 0, { reserveChips: 5000 })
    ]))
    mountRoom(table)
    expect(root.querySelector('.start-button')).toBeNull()
    expect(root.textContent).toContain('Carl 补码或离桌')
    expect(window.confirm).not.toHaveBeenCalled()
    table.players[2].chips = 1000
    await nextTick()
    await clickStart()
    expect(started).toHaveLength(1)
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
      .find(item => item.textContent.includes('补码金额'))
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

describe('AI 逐个行动', () => {
  it('shows the thinking seat and previous bet without a human countdown', () => {
    mountRoom(tableWith([
      seat('me', 'Alice', 2000),
      seat('b', '小河', 1940, { seat: 1, ai: true, streetBet: 60 }),
      seat('c', '阿福', 1980, { seat: 2, ai: true, currentTurn: true })
    ], { privateTable: true, phase: 'FLOP', lastAiAction: { playerId: 'b', label: '加注至 60' } }))
    expect(root.querySelector('.seat.active .ai-thinking')).not.toBeNull()
    expect(root.querySelector('.ai-action').textContent).toBe('加注至 60')
    expect(root.querySelector('.status-copy').textContent).toContain('阿福 正在思考')
    expect(root.querySelector('.action-clock')).toBeNull()
    expect(root.querySelector('.actions')).toBeNull()
  })
})

describe('全押确认', () => {
  function setup(bet = 20) {
    const table = reactive(tableWith([seat('me', 'Alice', 50, { currentTurn: true, streetBet: 10 }),
      seat('bob', 'Bob', 900, { seat: 1 })], { phase: 'FLOP', currentBet: bet, pot: 300 }))
    mountRoom(table)
    const dialog = root.querySelector('dialog')
    dialog.showModal = () => { dialog.open = true }
    dialog.close = () => { dialog.open = false }
    return { table, dialog }
  }

  it.each([['.all-in-button', 20], ['.quick-raises button', 20], ['.action-call', 100]])(
    'requires confirmation for %s', (selector, bet) => {
      const { dialog } = setup(bet)
      root.querySelector(selector).click()
      expect(dialog.open).toBe(true)
      expect(actions).toEqual([])
      dialog.querySelector('button').click()
      expect(dialog.open).toBe(false)
      expect(actions).toEqual([])
      root.querySelector(selector).click()
      dialog.querySelector('.confirm-all-in').click()
      expect(actions).toEqual([{ type: 'ALL_IN', raiseTo: null }])
    })

  it('drops pending custom all-in after a table update', async () => {
    const { dialog, table } = setup()
    root.querySelector('.custom-raise-toggle').click()
    await nextTick()
    const input = root.querySelector('.raise-input input')
    input.value = '60'
    input.dispatchEvent(new Event('input'))
    await nextTick()
    root.querySelector('.custom-raise-confirm').click()
    expect(dialog.open).toBe(true)
    table.version++
    await nextTick()
    expect(dialog.open).toBe(false)
    dialog.querySelector('.confirm-all-in').click()
    expect(actions).toEqual([])
  })

  it('dismisses confirmation when the turn expires', async () => {
    const { dialog, table } = setup()
    root.querySelector('.all-in-button').click()
    table.actionDeadline = 1
    await nextTick()
    expect(dialog.open).toBe(false)
    expect(actions).toEqual([])
  })

  it('keeps ordinary calls immediate', () => {
    setup()
    root.querySelector('.action-call').click()
    expect(actions).toEqual([{ type: 'CALL', raiseTo: null }])
  })
})

it('shows the completed hand and closes it before my next action', async () => {
  const table = reactive(tableWith([seat('me', 'Alice', 1000)], {
    lastHand: { handNumber: 1, pot: 30, result: 'Bob 赢得 30',
      events: [{ street: '翻牌前', text: 'Alice 弃牌', pot: 30 }] }
  }))
  mountRoom(table)
  const review = root.querySelector('.hand-review')
  review.showModal = () => { review.open = true }
  review.close = () => { review.open = false }
  root.querySelector('.review-open').click()
  expect(review.open).toBe(true)
  expect(review.textContent).toContain('Bob 赢得 30')
  expect(review.querySelector('li').textContent).toContain('Alice 弃牌')
  table.phase = 'PRE_FLOP'
  table.players[0].currentTurn = true
  await nextTick()
  expect(review.open).toBe(false)
  expect(root.querySelector('.review-open')).toBeNull()
})

it('previews the incremental cost and adjusts by a blind without sending a bet', async () => {
  mountRoom(tableWith([seat('me', 'Alice', 100, { currentTurn: true, streetBet: 10 })],
    { phase: 'TURN', currentBet: 20, myHandCategory: '两对' }))
  expect(root.querySelector('.my-hand').textContent).toBe('两对')
  root.querySelector('.custom-raise-toggle').click()
  await nextTick()
  root.querySelector('[aria-label="增加一个大盲"]').click()
  await nextTick()
  expect(root.querySelector('.raise-editor small').textContent).toContain('再投 50 · 剩余 50')
  const slider = root.querySelector('.raise-slider input')
  slider.value = '85'
  slider.dispatchEvent(new Event('input'))
  await nextTick()
  expect(root.querySelector('.raise-editor small').textContent).toContain('再投 75 · 剩余 25')
  expect(actions).toEqual([])
  root.querySelector('.custom-raise-confirm').click()
  expect(actions).toEqual([{ type: 'RAISE', raiseTo: 85 }])
})

it('hides custom bets for a short all-in and still offers a call', () => {
  mountRoom(tableWith([seat('me', 'Alice', 30, { currentTurn: true })],
    { phase: 'TURN', currentBet: 20 }))
  expect(root.querySelector('.custom-raise-toggle')).toBeNull()
  expect(root.querySelector('.all-in-button').disabled).toBe(false)
  expect(root.querySelector('.action-call').textContent).toContain('跟注 20')
})

describe('table animation mode', () => {
  it('animates only new bets and pays every winner once, without replay on refresh', async () => {
    const table = reactive(tableWith([seat('me', 'Alice', 1980, { handBet: 20 }),
      seat('bob', 'Bob', 1980, { seat: 1, handBet: 20 })], { phase: 'FLOP', enhancedAnimations: true }))
    mountRoom(table)
    expect(root.querySelector('.chip-stream')).toBeNull()
    table.players[0].handBet = 100
    await nextTick()
    expect(root.querySelector('.chip-stream strong').textContent).toBe('+80')
    table.phase = 'SHOWDOWN'
    table.players.forEach(p => { p.winner = true })
    await nextTick()
    table.version++
    table.players = [...table.players]
    await nextTick()
    expect(root.querySelectorAll('.chip-stream.payout')).toHaveLength(2)
    table.handNumber++
    table.phase = 'PREFLOP'
    await nextTick()
    expect(root.querySelector('.payout')).toBeNull()
  })

  it('respects reduced motion while keeping the final board visible', async () => {
    vi.stubGlobal('matchMedia', () => ({ matches: true }))
    const table = reactive(tableWith([seat('me', 'Alice', 1000)], { phase: 'FLOP', enhancedAnimations: true }))
    mountRoom(table)
    table.communityCards = ['A♣', '3♥', '5♠']
    table.players[0].handBet = 20
    await nextTick()
    expect(root.querySelector('.chip-stream')).toBeNull()
    expect(root.querySelectorAll('.community-cards .playing-card')).toHaveLength(3)
  })

  it('keeps original card and chip animations for old tables', async () => {
    const table = reactive(tableWith([seat('me', 'Alice', 1000)], { phase: 'FLOP' }))
    mountRoom(table)
    table.communityCards = ['A♣', '3♥', '5♠']
    table.players[0].handBet = 20
    await nextTick()
    expect(root.querySelectorAll('.motion-flop')).toHaveLength(3)
    expect(root.querySelector('.chip-flight')).not.toBeNull()
    expect(root.querySelector('.motion-layer')).toBeNull()
  })
})

it('keeps preview bets local until confirmation and restores device preferences', async () => {
  localStorage.setItem('poker.quickConfirm', 'preview')
  localStorage.setItem('poker.theme', 'wine')
  localStorage.setItem('poker.face', 'invalid')
  mountRoom(tableWith([seat('me', 'Alice', 1500, { currentTurn: true, streetBet: 10 })],
    { phase: 'TURN', currentBet: 20, pot: 100 }))
  expect(root.querySelector('.room-shell').dataset).toMatchObject({ theme: 'wine', face: 'classic' })
  const quick = root.querySelector('.quick-raises button')
  const target = Number(quick.querySelector('strong').textContent)
  quick.click()
  await nextTick()
  expect(actions).toEqual([])
  expect(Number(root.querySelector('.raise-input input').value)).toBe(target)
  root.querySelector('.custom-raise-confirm').click()
  expect(actions).toEqual([{ type: 'RAISE', raiseTo: target }])
})

it('keeps the deciding pair visible after busting and shows both public hands', () => {
  mountRoom(tableWith([seat('me', 'Alice', 0, { cards:['T♥','2♠'], reserveChips:8000 }),
    seat('bob','Bob',4000,{ seat:1, cards:['Q♥','Q♦'], winner:true, bestCards:['Q♥','Q♦','3♥','3♣','K♦'] })],
    { communityCards:['3♥','3♣','K♦','8♦','T♣'], lastHand:{ handNumber:1, pot:4000, events:[] } }))
  expect(root.querySelector('.verdict').textContent).toContain('对 Q 大于对 10')
  expect(root.querySelectorAll('.best-five .playing-card')).toHaveLength(10)
  expect(root.querySelector('.bankroll-actions')).toBeNull()
})

it('animates split main shares together, then side pots and returns, exactly once', async () => {
  vi.useFakeTimers()
  const table = reactive(tableWith([
    seat('me','Alice',0,{ cards:['Q♦','K♥'], handBet:300 }),
    seat('bob','Bob',0,{ seat:1, cards:['A♣','A♥'], handBet:100 }),
    seat('c','Carol',0,{ seat:2, cards:['2♥','4♣'], handBet:400 })
  ],{ phase:'TURN', enhancedAnimations:true }))
  mountRoom(table)
  table.phase = 'SHOWDOWN'
  table.players[0].winner = table.players[1].winner = true
  table.lastHand = { handNumber:1, pot:800, events:[], awards:[
    { pool:0,playerId:'me',amount:150 },{ pool:0,playerId:'bob',amount:150 },
    { pool:1,playerId:'me',amount:400 },{ pool:2,playerId:'c',amount:100,refund:true }
  ] }
  await nextTick()
  table.players = [...table.players]
  await nextTick()
  const flying = [...root.querySelectorAll('.chip-stream.payout')]
  expect(flying.map(e => e.textContent)).toEqual(['主池 +150','边池 1 +400','主池 +150','退回 +100'])
  expect(flying.map(e => e.querySelector('.chip-pile').dataset.amount)).toEqual(['150','400','150','100'])
  const delay = flying.map(e => parseInt(e.style.getPropertyValue('--lag')))
  expect(delay[0]).toBe(delay[2])
  expect(delay[1]).toBeGreaterThan(delay[0])
  expect(delay[3]).toBeGreaterThan(delay[1])
  expect(root.querySelector('.own-payout').textContent).toContain('收回 550 · 净 +250')
  expect(root.querySelectorAll('.pot-awards > div')).toHaveLength(4)
  expect(root.querySelectorAll('.pool-focus')).toHaveLength(2)
  await vi.advanceTimersByTimeAsync(450)
  expect(root.querySelectorAll('.pool-focus')).toHaveLength(1)
  expect(root.querySelector('.pot').textContent).toContain('边池 1 400')
  expect(root.querySelector('.board-summary .chip-pile').dataset.amount).toBe('400')
  await vi.advanceTimersByTimeAsync(1500)
  expect(root.querySelector('.pool-focus')).toBeNull()
  expect(root.querySelector('.pot').textContent).toContain('结算底池 800')
  vi.useRealTimers()
})

it('shows the final rank immediately without suggesting another deal, buy-in or strategy', () => {
  mountRoom(tableWith([
    seat('me','Alice',0,{ status:'OUT' }), seat('ai','AI·小河',6000,{ ai:true,seat:1 })
  ], { privateTable:true, maxPlayers:2, showdownHoldUntil:Date.now()+5000,
    tournament: { format:'TURBO', champion:'ai', places:{ me:2, ai:1 }, highlights:[], remaining:-1,
      alive:1, level:2, interval:4, ante:50 } }))
  expect(root.querySelector('.race-result').textContent).toContain('第 2 名')
  expect(root.querySelector('.race-exit')).toBeTruthy()
  expect(root.querySelector('.status-copy').textContent).toContain('本场已结束')
  expect(root.querySelector('.status-copy').textContent).not.toContain('下一局')
  expect(root.querySelector('.chip-manager-toggle,.start-button,.strategy-panel')).toBeNull()
})

it('shows the same mapped initial on distinct seats while preserving nicknames', () => {
  localStorage.setItem('poker.portrait', 'fox')
  mountRoom(tableWith([
    seat('me', 'Alice', 2000, { avatarInitial: '小' }),
    seat('bob', 'Bob', 2000, { seat: 1, avatarInitial: '小' }),
    seat('guest', 'Carol', 2000, { seat: 2 })
  ]))
  for (const id of ['me', 'bob']) expect(root.querySelector(`[data-avatar="${id}"]`).textContent).toBe('小')
  expect(root.querySelector('[data-avatar="guest"]').textContent).toBe('C')
  expect([...root.querySelectorAll('.player-name')].map(el => el.textContent).sort()).toEqual(['Alice', 'Bob', 'Carol'])
})

it('offers one exact cash-out only above the table cap', async () => {
  const table = reactive(tableWith([seat('me', 'Alice', 2500), seat('bob', 'Bob', 1500)],
    { minBuyIn: 600, defaultBuyIn: 1500, maxBuyIn: 2500 }))
  mountRoom(table)
  root.querySelector('.chip-manager-toggle').click()
  await nextTick()
  expect(root.querySelector('.cash-excess')).toBeNull()
  table.players[0].chips = 3210
  await nextTick()
  root.querySelector('.cash-excess').click()
  expect(chipCalls).toEqual([{ type: 'CASH_OUT', amount: 710 }])
})

it('offers two preset plans and cancels by clicking the selected one again', async () => {
  const table = reactive(tableWith([seat('me', 'Alice', 900), seat('bob', 'Bob', 1500)],
    { phase: 'FLOP', minBuyIn: 600, defaultBuyIn: 1500, maxBuyIn: 2500 }))
  mountRoom(table)
  root.querySelector('.plan-toggle').click()
  await nextTick()
  expect(root.querySelector('.chip-plan input')).toBeNull()
  const buttons = [...root.querySelectorAll('.chip-plan > button')]
  expect(buttons.map(button => button.textContent.trim())).toEqual(['预约到 600', '预约到 2500'])
  buttons[0].click()
  expect(chipPlans).toEqual([{ action: 'TOP_UP', target: 600, handNumber: 1 }])
  expect(chipCalls).toEqual([])

  root.querySelector('.plan-toggle').click()
  await nextTick()
  root.querySelectorAll('.chip-plan > button')[1].click()
  expect(chipPlans[1]).toEqual({ action: 'ADJUST', target: 2500, handNumber: 1 })

  table.players[0].chipPlan = { action: 'ADJUST', target: 2500 }
  await nextTick()
  root.querySelector('.plan-toggle').click()
  await nextTick()
  const selected = root.querySelectorAll('.chip-plan > button')[1]
  expect(selected.textContent.trim()).toBe('已预约到 2500')
  expect(selected.getAttribute('aria-pressed')).toBe('true')
  selected.click()
  expect(chipPlans[2]).toEqual({ action: 'CANCEL', target: null, handNumber: 1 })
})

it('shows one 72 transfer on the live transition and retains it for review', async () => {
  const players = [seat('me','蓝',1000,{ cards:['7♥','2♣'] }),seat('b','红',1000,{ seat:1,cards:['??','??'] })]
  const table = reactive(tableWith(players, { phase:'FLOP', sevenTwoBB:2, enhancedAnimations:true }))
  mountRoom(table)
  const sevenTwo = { winnerId:'me', nickname:'蓝', total:40, payments:{ b:40 } }
  table.lastHand = { handNumber:1, events:[], awards:[{ playerId:'me', amount:40, pool:0 }], sevenTwo }
  table.phase = 'SHOWDOWN'
  await nextTick()
  expect(root.querySelector('.moment.seven')?.textContent).toContain('蓝 +40')
  expect(root.querySelector('.seven-review')?.textContent).toContain('红 −40')
  table.phase = 'PREFLOP'
  table.handNumber++
  await nextTick()
  expect(root.querySelector('.moment')).toBeNull()
})

it('shows personal equity while waiting for an AI and hides it after folding or disabling', async () => {
  const table = reactive(tableWith([
    seat('me','我',900,{cards:['A♠','K♠']}),
    seat('ai','AI',1000,{seat:1,ai:true,currentTurn:true,cards:['??','??']})
  ], { privateTable:true, phase:'PRE_FLOP' }))
  mountRoom(table)
  const badge = () => root.querySelector('.seat.mine .hand-equity')
  expect(badge().textContent).toMatch(/胜率.*%/)
  expect(root.querySelectorAll('.hand-equity')).toHaveLength(1)
  table.phase = 'RIVER'
  table.communityCards = ['Q♠','J♠','T♠','4♥','5♥']
  await nextTick()
  expect(badge().textContent).toContain('100%')
  table.players[0].status = 'FOLDED'
  await nextTick()
  expect(badge()).toBeNull()
  table.players[0].status = 'ACTIVE'
  root.querySelector('.sound-settings-button').click()
  await nextTick()
  const toggle = root.querySelector('.equity-toggle input')
  expect(toggle.checked).toBe(true)
  toggle.click()
  await nextTick()
  expect(badge()).toBeNull()
  toggle.click()
  table.duel = { rows:[], estimated:false }
  await nextTick()
  expect(badge()).toBeNull()
  table.duel = null
  table.phase = 'SHOWDOWN'
  await nextTick()
  expect(badge()).toBeNull()
})

it('keeps normal-play equity off friend tables and supports AI tournaments without advice', async () => {
  const table = reactive(tableWith([
    seat('me','我',900,{cards:['A♠','K♠']}),
    seat('b','对手',1000,{seat:1,cards:['??','??']})
  ], { phase:'FLOP', communityCards:['T♠','J♠','Q♠'] }))
  mountRoom(table)
  expect(root.querySelector('.hand-equity')).toBeNull()
  table.privateTable = true
  table.players[1].ai = true
  table.tournament = { format:'TURBO', places:{}, prizes:[], highlights:[], level:1 }
  await nextTick()
  expect(root.querySelector('.hand-equity')).not.toBeNull()
  expect(root.querySelector('.strategy-panel')).toBeNull()
})

it('matches the advisor on turn and refreshes only as the visible situation changes', async () => {
  const table = reactive(tableWith([
    seat('me','我',900,{cards:['A♠','K♠'], currentTurn:true}),
    seat('ai','AI',1000,{seat:1,ai:true,cards:['??','??']})
  ], { privateTable:true, phase:'FLOP', communityCards:['T♠','J♠','4♦'] }))
  mountRoom(table, 'me', { available:true, equity:.624 })
  const amount = () => root.querySelector('.hand-equity strong')?.textContent
  expect(amount()).toBe('62%')
  table.players[0].currentTurn = false
  table.players[1].currentTurn = true
  table.version++
  await nextTick()
  expect(amount()).toBe('62%')
  table.phase = 'TURN'
  table.communityCards.push('Q♠')
  await nextTick()
  expect(amount()).toBe('100%')
})

it('announces the next bomb hand and labels only live bomb pots', async () => {
  const table = reactive(tableWith([seat('me','我',1000), seat('b','对手',1000,{ seat:1 })],
    { bombPot:{ interval:5, blinds:3 }, handNumber:4 }))
  mountRoom(table)
  expect(root.querySelector('.bomb-tag').textContent).toContain('下手炸弹')
  Object.assign(table, { handNumber:5, phase:'FLOP', pot:120, bombHand:true, communityCards:['A♠','T♥','3♣'] })
  await nextTick()
  expect(root.querySelector('.pot').textContent).toContain('炸弹底池 120')
  expect(root.querySelector('.bomb-tag').textContent).toContain('3 BB')
  Object.assign(table, { handNumber:6, phase:'PRE_FLOP', pot:30, bombHand:false, communityCards:[] })
  await nextTick()
  expect(root.querySelector('.pot').textContent).not.toContain('炸弹')
  expect(root.querySelector('.bomb-tag').textContent).toContain('第 10 手炸弹')
})

describe('朋友局趣味称号', () => {
  it('lists ties and all awards in standings, shows just one idle badge and keeps action priority', async () => {
    const table = reactive(tableWith([
      seat('me', '甲', 900, { honors: { rivers: 1, allIns: 3 }, form: { title: '全押先锋' } }),
      seat('bob', '乙', 1100, { seat: 1, honors: { rivers: 1 }, winner: true })
    ]))
    mountRoom(table)
    const badges = () => [...root.querySelectorAll('.title-badge')].map(el => el.textContent)
    expect(badges()).toEqual(['河牌之王'])
    const honors = root.querySelector('.friend-titles')
    expect(honors.textContent).toContain('你、乙')
    expect(honors.textContent).toContain('全押狂魔')
    table.players[0].currentTurn = true
    await nextTick()
    expect(badges()).toEqual([])
    table.privateTable = true
    table.players[0].currentTurn = false
    await nextTick()
    expect(root.querySelector('.friend-titles')).toBeNull()
    expect(badges()).toEqual(['全押先锋'])
  })
})

it('pushes a bet, gathers each street once and pays out the actual award on a nine-seat table', async () => {
  const table = reactive(tableWith([
    seat('me','Alice',900,{ handBet:100, streetBet:100 }),
    seat('bob','Bob',900,{ seat:1, handBet:100, streetBet:100 })
  ], { maxPlayers:9, phase:'TURN', pot:200, enhancedAnimations:true }))
  mountRoom(table)
  expect(root.querySelectorAll('.ring .bet-chip .chip-pile')).toHaveLength(2)
  table.players[0].streetBet = table.players[0].handBet = 125
  await nextTick()
  expect(root.querySelector('.chip-stream.push .chip-pile').dataset.amount).toBe('25')
  table.players[1].handBet = 125
  table.players.forEach(p => { p.streetBet = 0 })
  table.phase = 'RIVER'
  table.pot = 250
  await nextTick()
  table.version++
  await nextTick()
  const sums = kind => [...root.querySelectorAll('.chip-stream.' + kind + ' .chip-pile')].map(n => n.dataset.amount)
  expect(sums('collect')).toEqual(['125','125'])
  table.phase = 'SHOWDOWN'
  table.players[0].winner = true
  table.lastHand = { handNumber:1, pot:250, events:[], awards:[{ pool:0, playerId:'me', amount:250 }] }
  await nextTick()
  expect(sums('payout')).toEqual(['250'])
  expect(root.querySelector('.board-summary .chip-pile').dataset.amount).toBe('250')
})

it('shows both dealer and small blind heads up and marks the big blind', () => {
  mountRoom(tableWith([seat('me','A',2000,{ dealer:true, smallBlind:true }),
    seat('b','B',2000,{ seat:1, bigBlind:true })]))
  const labels = id => root.querySelector('[data-avatar="'+id+'"]').closest('.player-chip').querySelector('.seat-positions').textContent
  expect(labels('me')).toBe('DSB')
  expect(labels('b')).toBe('BB')
})

it('builds separate card surfaces only for the enhanced table and never mounts a concealed face', async () => {
  const table = reactive(tableWith([
    seat('me','Alice',1000,{ cards:['A♠','T♥'] }),
    seat('bob','Bob',1000,{ cards:['??','??'], seat:1 })
  ], { phase:'FLOP', communityCards:['2♣','3♥','4♦'], enhancedAnimations:true }))
  mountRoom(table)
  expect(root.querySelectorAll('.community-cards .card-front')).toHaveLength(3)
  expect(root.querySelectorAll('.seat.mine .card-rotor .card-front')).toHaveLength(2)
  expect(root.querySelectorAll('.seat:not(.mine) .card-foil')).toHaveLength(2)
  expect(root.querySelector('.seat:not(.mine) :is(.card-front,.rank,.suit,[data-suit])')).toBeNull()
  table.enhancedAnimations = false
  await nextTick()
  expect(root.querySelector('.card-rotor')).toBeNull()
  expect(root.querySelectorAll('.community-cards .rank')).toHaveLength(3)
})

it('keeps the old deck on classic double boards and in the hand review', async () => {
  const boards = [['A♥','2♥','3♥','4♥','5♥'],['6♣','7♣','8♣','9♣','T♣']]
  const table = reactive(tableWith([seat('me','Alice',1000), seat('bob','Bob',1000,{ seat:1 })],
    { enhancedAnimations:false, lastHand:{ handNumber:1, pot:100, boards, awards:[], events:[] } }))
  mountRoom(table)
  expect(root.querySelectorAll('.poker-table .run-cards .playing-card')).toHaveLength(10)
  expect(root.querySelector('.run-cards .card-rotor')).toBeNull()
  table.enhancedAnimations = true
  await nextTick()
  expect(root.querySelectorAll('.poker-table .run-cards .card-rotor')).toHaveLength(10)
  expect(root.querySelector('.run-boards.review .card-rotor')).toBeNull()
})

it('withholds odds and candidate cards until the flip and keeps seat values aligned with the main pot', async () => {
  const table = reactive(tableWith([
    seat('me','Alex',0,{ status:'ALL_IN', cards:['K♣','K♥'] }),
    seat('b','Bei',0,{ seat:1, status:'ALL_IN', cards:['A♣','A♥'] })
  ], { phase:'TURN', phaseLabel:'转牌', enhancedAnimations:true, revealingOdds:true,
    duel:{ total:44, rows:[
      { id:'me', name:'Alex', percent:4.55, outs:['K♦','K♠'] },
      { id:'b', name:'Bei', percent:95.45, outs:[] }
    ] } }))
  mountRoom(table)
  const panel = root.querySelector('.equity-panel')
  expect(panel.textContent).not.toContain('%')
  expect(panel.querySelector('em')).toBeNull()
  expect(root.querySelector('.duel-share')).toBeNull()
  expect(panel.querySelector('b').style.transform).toBe('scaleX(0)')
  table.revealingOdds = false
  await nextTick()
  expect(panel.textContent).toContain('转牌主池胜率')
  expect(panel.querySelector('.outs').textContent).toContain('K♦K♠')
  expect(root.querySelector('.mine .duel-share').textContent).toEqual('4.5%')
})

it('shows the acting player, then the actual short call cost and clock for the viewer', async () => {
  const table = reactive(tableWith([
    seat('me','Alice',45,{ streetBet:10, cards:['K♠','K♥'] }),
    seat('other','北辰',950,{ seat:1, currentTurn:true })
  ], { phase:'FLOP', currentBet:120, actionDeadline:Date.now()+19000 }))
  mountRoom(table)
  expect(root.querySelector('.acting-player').textContent).toContain('北辰')
  table.players[1].currentTurn = false
  table.players[0].currentTurn = true
  await nextTick()
  expect(root.querySelector('.turn-glance').textContent).toContain('全押跟注 45')
  expect(root.querySelector('.turn-glance-cards').children).toHaveLength(2)
  expect(root.querySelector('.turn-glance-clock')).not.toBeNull()
  expect(root.querySelector('.acting-player')).toBeNull()
})

it('only fills the editor when selecting a preset while editing, even in direct mode', async () => {
  localStorage.setItem('poker.quickConfirm','direct')
  mountRoom(tableWith([seat('me','Alice',1500,{ currentTurn:true, streetBet:10 })],
    { phase:'TURN', currentBet:20, pot:100 }))
  root.querySelector('.custom-raise-toggle').click()
  await nextTick()
  const quick = root.querySelectorAll('.quick-raises button')[1]
  const target = Number(quick.querySelector('strong').textContent)
  quick.click()
  await nextTick()
  expect(actions).toEqual([])
  expect(root.querySelector('.custom-raise-confirm').textContent).toContain(String(target))
  expect(root.querySelector('.raise-slider input').value).toBe(String(target))
  root.querySelector('.custom-raise-confirm').click()
  expect(actions).toEqual([{ type:'RAISE', raiseTo:target }])
})

it('prevents a second touch on a newly opened editor from confirming the minimum', async () => {
  vi.useFakeTimers()
  try {
    mountRoom(tableWith([seat('me','Alice',1500,{ currentTurn:true })], { phase:'TURN', currentBet:20, pot:100 }))
    const tap = new MouseEvent('click', { bubbles:true })
    Object.defineProperty(tap, 'pointerType', { value:'touch' })
    root.querySelector('.custom-raise-toggle').dispatchEvent(tap)
    await nextTick()
    const confirm = root.querySelector('.custom-raise-confirm')
    expect(confirm.disabled).toBe(true)
    confirm.click()
    expect(actions).toEqual([])
    await vi.advanceTimersByTimeAsync(350)
    expect(confirm.disabled).toBe(false)
  } finally { vi.useRealTimers() }
})

it('restores the legal call actions if a refresh removes raising rights', async () => {
  const table = reactive(tableWith([seat('me','Alex',1000,{ currentTurn:true })],
    { phase:'FLOP', currentBet:80, pot:300 }))
  mountRoom(table)
  root.querySelector('.custom-raise-toggle').click()
  await nextTick()
  table.players[0].canRaise = false
  await nextTick()
  expect(root.querySelector('.custom-raise-open')).toBeNull()
  expect(root.querySelector('.raise-editor')).toBeNull()
  expect(root.querySelector('.action-call').disabled).toBe(false)
  expect(root.querySelector('.all-in-button').disabled).toBe(true)
  expect(actions).toEqual([])
})

it('turns one flop packet only once, including on a live second board', async () => {
  const calls = []
  const animate = Element.prototype.animate
  Element.prototype.animate = function(frames, settings) {
    if (this.matches('.playing-card')) calls.push([this,settings])
    return { cancel() {} }
  }
  try {
    const table = reactive(tableWith([seat('me','A',2000), seat('b','B',2000,{ seat:1 })],
      { phase:'PRE_FLOP', enhancedAnimations:true }))
    mountRoom(table)
    table.phase = 'FLOP'
    table.communityCards = ['3♣','8♠','J♠']
    await nextTick()
    expect(calls.map(([,s]) => [s.duration,s.delay])).toEqual([[730,0],[730,0],[730,0]])
    table.version++
    table.players = [...table.players]
    await nextTick()
    expect(calls).toHaveLength(3)
    table.runBoards = [['3♣','8♠','J♠','T♥','T♠'],[]]
    table.activeRun = 2
    table.runAwards = []
    table.communityCards = []
    await nextTick()
    table.communityCards = table.runBoards[1] = ['Q♣','2♣','A♥']
    await nextTick()
    expect(calls).toHaveLength(6)
    expect(calls.slice(3).every(([card]) => card.closest('.run-row.live'))).toBe(true)
  } finally {
    if (animate) Element.prototype.animate = animate
    else delete Element.prototype.animate
  }
})

it('keeps one exact award per recipient while paying in staggered stacks', async () => {
  const table = reactive(tableWith([seat('me','A',0),seat('b','B',0,{ seat:1 })],
    { phase:'RIVER', enhancedAnimations:true, pot:4400 }))
  mountRoom(table)
  table.phase = 'SHOWDOWN'
  table.lastHand = { handNumber:1, pot:4400, events:[], awards:[{ pool:0,playerId:'me',amount:4400 }] }
  await nextTick()
  const stream = root.querySelector('.chip-stream.payout')
  expect(stream.querySelector('.payout-label').textContent).toBe('主池 +4400')
  expect(stream.querySelectorAll('.chip-pile')).toHaveLength(1)
  expect([...stream.querySelectorAll('.pile-column')].map(c => c.style.getPropertyValue('--trail-index')))
    .toEqual(['0','1','2'])
  expect([...stream.querySelectorAll('[data-count]')].reduce((sum,c) => sum+c.dataset.count*c.dataset.face,0)).toBe(4400)
  stream.dispatchEvent(new Event('animationend'))
  await nextTick()
  expect(root.querySelector('.chip-stream.payout')).toBeNull()
})

it('separates simultaneous second-run main and first-run side credits at the same seat', async () => {
  const table = reactive(tableWith([seat('me','A',0),seat('b','B',0,{ seat:1 })],
    { phase:'RIVER', enhancedAnimations:true, pot:4400 }))
  mountRoom(table)
  root.querySelector('.table-stage').getBoundingClientRect = () => new DOMRect(0,0,390,600)
  root.querySelector('[data-avatar="me"]').closest('.player-chip').getBoundingClientRect =
    () => new DOMRect(155,480,80,48)
  table.phase = 'SHOWDOWN'
  table.lastHand = { handNumber:1, pot:4400, events:[], awards:[
    { pool:0, run:1, playerId:'me', amount:1500 }, { pool:0, run:2, playerId:'me', amount:1500 },
    { pool:1, run:1, playerId:'me', amount:700 }, { pool:1, run:2, playerId:'me', amount:700 }
  ] }
  await nextTick()
  const credits = [...root.querySelectorAll('.chip-stream.payout')].map(({style}) =>
    ['--lag','--tx','--ty'].map(key => parseFloat(style.getPropertyValue(key))))
  expect(credits).toHaveLength(4)
  expect(credits.map(([t]) => t - credits[0][0])).toEqual([0,580,410,990])
  for (const [i,[time,x,y]] of credits.entries()) {
    for (const [t,u,v] of credits.slice(0,i)) {
      if (Math.abs(time-t) < 400) expect(Math.abs(x-u) >= 106 || Math.abs(y-v) >= 40).toBe(true)
    }
  }
})

it('does not warm up WebGL on classic or reduced motion tables and handles a denied context', async () => {
  let reduced = true, warm
  vi.stubGlobal('WebGLRenderingContext', class {})
  vi.stubGlobal('matchMedia', () => ({ matches:reduced }))
  vi.stubGlobal('requestIdleCallback', fn => { warm = fn; return 1 })
  vi.stubGlobal('cancelIdleCallback', vi.fn())
  const context = vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(null)
  const cores = vi.spyOn(navigator, 'hardwareConcurrency', 'get').mockReturnValue(8)
  try {
    const table = reactive(tableWith([seat('me','A',1500)], { phase:'TURN', enhancedAnimations:true }))
    mountRoom(table)
    expect(warm).toBeUndefined()
    reduced = false
    table.enhancedAnimations = false
    await nextTick()
    expect(warm).toBeUndefined()
    table.enhancedAnimations = true
    await nextTick()
    warm()
    expect(context).toHaveBeenCalledWith('webgl', expect.objectContaining({ powerPreference:'low-power' }))
    expect(root.querySelector('.river-paper')).toBeNull()
    expect(root.querySelector('.enhanced')).not.toBeNull()
  } finally {
    cores.mockRestore()
    context.mockRestore()
  }
})

it('plays one sweep per street, never one per seat, and keeps action alerts independent', async () => {
  const sound = { play:vi.fn(), stop:vi.fn(), setVolume:vi.fn(), destroy:vi.fn() }
  const spy = vi.spyOn(soundModule,'createTableFoley').mockReturnValue(sound)
  try {
    const table = reactive(tableWith(['me','b','c','d'].map((id,i) => seat(id,id,1900,
      { seat:i, cards:['??','??'], handBet:100, streetBet:100 })),
      { phase:'PRE_FLOP', enhancedAnimations:true, pot:400 }))
    mountRoom(table)
    expect(sound.play).not.toHaveBeenCalled()
    table.players[2].status = table.players[3].status = 'FOLDED'
    await nextTick()
    expect(sound.play.mock.calls.map(c=>c[0])).toEqual(['brush'])
    table.phase = 'FLOP'
    table.communityCards = ['8♥','7♥','9♣']
    table.players.forEach(p => { p.streetBet = 0 })
    await nextTick()
    table.version++
    table.players = [...table.players]
    await nextTick()
    expect(sound.play.mock.calls.map(c=>c[0])).toEqual(['brush','spread','collect'])
    root.querySelector('.sound-settings-button').click()
    await nextTick()
    const toggle = [...root.querySelectorAll('.sound-toggle')].find(el => el.textContent.includes('牌桌音效'))
    toggle.querySelector('input').click()
    await nextTick()
    expect(localStorage.getItem('poker.audio.table')).toBe('false')
    expect(localStorage.getItem('poker.audio.effects')).toBe('true')
    expect(sound.stop).toHaveBeenCalled()
    table.communityCards.push('4♣')
    await nextTick()
    expect(sound.play).toHaveBeenCalledTimes(3)
  } finally { spy.mockRestore() }
})

it('keeps peek mode local and masks both copies of my cards until the showdown', async () => {
  const table = reactive(tableWith([seat('me','A',1950,{ cards:['K♣','8♥'], currentTurn:true }),
    seat('b','B',1950,{ seat:1, cards:['??','??'] })], { phase:'FLOP', enhancedAnimations:true,
    communityCards:['T♠','7♠','3♦'], myHandCategory:'高牌' }))
  mountRoom(table)
  expect(root.querySelectorAll('.seat.mine .card-front')).toHaveLength(2)
  root.querySelector('.sound-settings-button').click()
  await nextTick()
  root.querySelector('.peek-toggle input').click()
  await nextTick()
  expect(localStorage.getItem('poker.peek')).toBe('hold')
  expect(root.querySelectorAll('.peek-handle')).toHaveLength(2)
  expect(root.querySelector('.seat:not(.mine) .peek-handle')).toBeNull()
  expect(root.querySelectorAll('.seat.mine .card-front,.turn-glance-cards .rank,.my-hand')).toHaveLength(0)
  expect(actions).toEqual([])
  table.phase='SHOWDOWN'
  table.players[0].currentTurn=false
  await nextTick()
  expect(root.querySelectorAll('.peek-handle')).toHaveLength(0)
  expect(root.querySelectorAll('.seat.mine .card-front')).toHaveLength(2)
})

it('reacts to a check, fold and all-in once each without duplicate chip payments', async () => {
  const table = reactive(tableWith([seat('me','A',2000,{ currentTurn:true,cards:['T♥','8♦'] }),
    seat('b','B',2000,{ seat:1,cards:['??','??'] }),seat('c','C',2000,{ seat:2,cards:['??','??'] })],
    { phase:'FLOP', enhancedAnimations:true }))
  mountRoom(table)
  table.players[0].currentTurn=false
  table.players[1].currentTurn=true
  await nextTick()
  Object.assign(table.players[1],{handBet:2000,streetBet:2000,chips:0,status:'ALL_IN',currentTurn:false})
  table.currentBet=2000
  table.players[2].currentTurn=true
  await nextTick()
  Object.assign(table.players[2],{status:'FOLDED',currentTurn:false})
  await nextTick()
  table.players=[...table.players]
  await nextTick()
  for (const selector of ['.chip-stream.check','.chip-stream.fold','.chip-stream.push.shove']) {
    expect(root.querySelectorAll(selector)).toHaveLength(1)
  }
  const chips=[...root.querySelectorAll('.shove .pile-column i')]
  expect(chips.length).toBeGreaterThan(6)
  expect(chips.reduce((s,c)=>s+c.dataset.face*c.dataset.count,0)).toBe(2000)
})

it('covers both AI hints and the cards on a new hand, even when a reduced-motion peek was held', async () => {
  localStorage.setItem('poker.peek','hold')
  vi.stubGlobal('matchMedia', query => ({ matches:query.includes('reduced-motion') }))
  const table = reactive(tableWith([
    seat('me','我',900,{cards:['A♠','K♠'], currentTurn:true}),
    seat('ai','AI',1000,{seat:1,ai:true,cards:['??','??']})
  ], { privateTable:true, enhancedAnimations:true, phase:'FLOP', myHandCategory:'高牌',
    communityCards:['T♠','J♠','4♦'] }))
  mountRoom(table, 'me', { available:true, equity:.624, recommendedAction:'RAISE',raiseTo:125 })
  const hidden = () => {
    expect(root.querySelector('.hand-peek .rank,.hand-equity,.my-hand,.recommended,.strategy-panel')).toBeNull()
    expect(root.querySelector('.hand-peek').getAttribute('aria-label')).toBe('')
  }
  const hold = async () => {
    root.querySelector('.turn-glance-cards .peek-handle').dispatchEvent(new KeyboardEvent('keydown',{ key:'Enter' }))
    await nextTick()
    expect(root.querySelectorAll('.hand-peek .rank')).toHaveLength(2)
    expect(root.querySelector('.hand-equity strong').textContent).toBe('62%')
    expect(root.querySelector('.my-hand').textContent).toBe('高牌')
  }
  hidden()
  await hold()
  window.dispatchEvent(new KeyboardEvent('keyup',{ key:'Enter' }))
  await nextTick()
  expect(root.querySelector('.hand-peek .rank')).toBeNull()
  expect(root.querySelector('.hand-equity')).not.toBeNull()
  await hold()
  table.handNumber++
  table.players[0].cards = ['9♣','8♠']
  await nextTick()
  hidden()
  expect(actions).toEqual([])
})

it('frames only exposed duelists, waits for public odds and restores the table on exit', async () => {
  const players = [
    seat('a','秋水',0,{seat:1,status:'ALL_IN',cards:['A♣','A♠']}),
    seat('me','小满',0,{status:'ALL_IN',cards:['K♠','K♦']}),
    seat('z','旁观',1600,{seat:3,status:'FOLDED',cards:['??','??']})
  ]
  const table = reactive(tableWith(players,{phase:'TURN',phaseLabel:'转牌',enhancedAnimations:true,
    communityCards:['9♥','5♣','2♦','J♠'],revealingOdds:true,
    duel:{total:44,rows:[{id:'a',name:'秋水',percent:95.45},{id:'me',name:'小满',percent:4.55,outs:['K♥','K♣']}]}}))
  mountRoom(table)
  expect(root.querySelectorAll('[data-duelist]')).toHaveLength(2)
  expect(root.querySelector('.mine').dataset.duelist).toBe('near')
  expect(root.querySelector('.duel-hand,.duel-meter .boundary,.duel-takes')).toBeNull()
  expect(root.querySelectorAll('.poker-table .seat .hole-cards .playing-card')).toHaveLength(6)
  table.revealingOdds=false
  await nextTick()
  expect(root.querySelector('.mine .duel-hand').textContent).toContain('一对 K')
  expect(root.querySelector('.duel-meter .boundary').style.left).toBe('4.55%')
  table.communityCards.push('K♥')
  await nextTick()
  expect(root.querySelector('.duel-takes,.community-cards .highlighted')).toBeNull()
  table.duel={complete:true,total:1,rows:[{id:'a',name:'秋水',percent:0},{id:'me',name:'小满',percent:100,comeback:true}]}
  await nextTick()
  expect(root.querySelector('.poker-table').dataset.finish).toBe('comeback')
  expect(root.querySelectorAll('.mine.duel-takes .highlighted,.community-cards .highlighted')).toHaveLength(5)
  table.duel=null
  await nextTick()
  expect(root.querySelector('[data-duelist],.duel-lighting,.duel-meter,.duel-takes')).toBeNull()
  expect(actions).toEqual([])
})
