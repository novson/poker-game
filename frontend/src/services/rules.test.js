import { describe, expect, it } from 'vitest'
import { callAmount, canAllIn, canAutoStartNextHand, canStart, isSquidPayer, maxRaiseTo, minimumRaiseTo,
  playersNeedingTopUp, quickRaiseTo, shouldAutoOpenTopUp, showdownHoldRemaining,
  squidPenaltyPaidBy, squidPenaltyPending, squidPenaltyPrompt, topUpWaitPrompt, validRaise } from './rules'

describe('poker action rules', () => {
  const table = { phase: 'PRE_FLOP', currentBet: 40, minRaise: 20, players: [{ chips: 1000 }, { chips: 1000 }] }
  const player = { streetBet: 20, chips: 500 }

  it('calculates the outstanding call', () => {
    expect(callAmount(table, player)).toBe(20)
  })

  it('requires a full minimum raise and allows filling the whole stack', () => {
    expect(minimumRaiseTo(table)).toBe(60)
    expect(validRaise(table, player, 59)).toBe(false)
    expect(validRaise(table, player, 60.5)).toBe(false)
    expect(validRaise(table, player, 60)).toBe(true)
    // 超过手里的筹码必须被拒
    expect(validRaise(table, player, 521)).toBe(false)
    // 填满全部筹码（streetBet 20 + chips 500 = 520）等同于全押，合法
    expect(validRaise(table, player, 520)).toBe(true)
    expect(validRaise(table, { ...player, canRaise: false }, 60)).toBe(false)
  })

  it('treats a fill that is below the minimum raise as a legal short all-in', () => {
    // table: currentBet 40、minRaise 20 → 最小加注到 60。
    // 手里只剩 5 枚时，填到 45（streetBet 40 + chips 5）既是全押，
    // 又因为幅度不够最小加注而属于「短全押」——和点「全押」按钮语义一致，合法。
    const short = { streetBet: 40, chips: 5 }
    expect(validRaise(table, short, 45)).toBe(true)
    // 填得比手里的筹码还多仍然不行
    expect(validRaise(table, short, 46)).toBe(false)
    // 填到比当前注额还低的数不构成加注
    expect(validRaise(table, short, 44)).toBe(false)
  })

  it('caps quick raises at the whole stack instead of leaving one chip behind', () => {
    const raiseTable = { ...table, pot: 100, bigBlind: 20 }
    expect(quickRaiseTo(raiseTable, player, 0.5)).toBe(100)
    expect(quickRaiseTo(raiseTable, player, 1)).toBe(160)
    // 筹码少到连最小加注都够不到：给不出快捷加注
    expect(quickRaiseTo(raiseTable, { ...player, chips: 35 }, 1)).toBeNull()
    // 快捷加注被筹码截断时应当正好落在全押那一档，而不是停在「剩 1 枚」
    const capped = quickRaiseTo(raiseTable, { ...player, chips: 50 }, 1)
    expect(capped).toBe(70)
    expect(capped).toBe(maxRaiseTo(raiseTable, { ...player, chips: 50 }))
  })

  it('allows a locked player to go all-in only as a call', () => {
    expect(canAllIn(table, { streetBet: 20, chips: 20, canRaise: false })).toBe(true)
    expect(canAllIn(table, { streetBet: 20, chips: 30, canRaise: false })).toBe(false)
  })

  it('starts only from a completed phase with two players', () => {
    expect(canStart(table)).toBe(false)
    expect(canStart({ ...table, phase: 'WAITING' })).toBe(true)
    expect(canStart({ ...table, phase: 'SHOWDOWN', players: [{ chips: 100 }, { chips: 0 }] })).toBe(false)
    expect(canStart({ ...table, phase: 'SHOWDOWN', minBuyIn: 1000,
      players: [{ chips: 100 }, { chips: 0, ai: true, reserveChips: 900 }] })).toBe(false)
    expect(canStart({ ...table, phase: 'SHOWDOWN', minBuyIn: 1000,
      players: [{ chips: 100 }, { chips: 0, ai: true, reserveChips: 1000 }] })).toBe(true)
  })

  it('blocks a friend table with any zero stack, regardless of reserve', () => {
    for (const reserveChips of [0, 5000]) {
      const t = { phase:'SHOWDOWN', privateTable:false, minBuyIn:1000,
        players:[{ chips:1200 }, { chips:400 }, { chips:0, reserveChips }] }
      expect(canStart(t)).toBe(false)
      t.players[2].chips = 1000
      expect(canStart(t)).toBe(true)
    }
  })

  it('spots human players who are out of table chips but can still top up', () => {
    const base = { privateTable:true, phase: 'SHOWDOWN', minBuyIn: 1000, players: [
      { id: 'me', nickname: 'Alice', chips: 2000, reserveChips: 0 },
      { id: 'bob', nickname: 'Bob', chips: 1500, reserveChips: 0 }
    ] }
    expect(playersNeedingTopUp(base)).toEqual([])
    expect(topUpWaitPrompt(base)).toBeNull()

    expect(playersNeedingTopUp({ ...base, players: [...base.players,
      { id: 'carl', nickname: 'Carl', chips: 0, reserveChips: 5000 }] })
      .map(player => player.id)).toEqual(['carl'])

    // 备用筹码不够最低买入 → 等也补不进来，不提示
    expect(playersNeedingTopUp({ ...base, players: [...base.players,
      { id: 'carl', nickname: 'Carl', chips: 0, reserveChips: 400 }] })).toEqual([])

    // AI 自己会补码；已预约离桌的人不再等
    expect(playersNeedingTopUp({ ...base, players: [...base.players,
      { id: 'ai', nickname: '机器人', chips: 0, reserveChips: 5000, ai: true }] })).toEqual([])
    expect(playersNeedingTopUp({ ...base, players: [...base.players,
      { id: 'carl', nickname: 'Carl', chips: 0, reserveChips: 5000, leaving: true }] })).toEqual([])

    expect(playersNeedingTopUp(null)).toEqual([])
    expect(playersNeedingTopUp({})).toEqual([])
  })

  it('builds the confirm copy for players who still need to top up', () => {
    const table = { privateTable:true, phase: 'SHOWDOWN', minBuyIn: 1000, players: [
      { id: 'me', nickname: 'Alice', chips: 2000 },
      { id: 'carl', nickname: 'Carl', chips: 0, reserveChips: 5000 },
      { id: 'dora', nickname: 'Dora', chips: 0, reserveChips: 3000 }
    ] }
    const prompt = topUpWaitPrompt(table)
    expect(prompt).toContain('Carl、Dora')
    expect(prompt).toContain('确定')
    expect(prompt).toContain('取消')
    expect(topUpWaitPrompt({ ...table, players: table.players.slice(0, 1) })).toBeNull()
  })

  it('auto-starts only a funded player in a completed private hand', () => {
    const privateTable = { ...table, privateTable: true, phase: 'SHOWDOWN', minBuyIn: 1000,
      players: [{ id: 'me', chips: 1000 }, { id: 'ai', chips: 0, reserveChips: 5000, ai: true }] }
    expect(canAutoStartNextHand(privateTable, privateTable.players[0])).toBe(true)
    expect(canAutoStartNextHand(privateTable, { ...privateTable.players[0], chips: 900 })).toBe(false)
    expect(canAutoStartNextHand({ ...privateTable, privateTable: false }, privateTable.players[0])).toBe(false)
    expect(canAutoStartNextHand(privateTable, { ...privateTable.players[0], leaving: true })).toBe(false)
    expect(canAutoStartNextHand(privateTable, { ...privateTable.players[0], timedOut: true })).toBe(false)
  })

  it('waits out the showdown hold window before auto-starting', () => {
    const privateTable = { ...table, privateTable: true, phase: 'SHOWDOWN', minBuyIn: 1000,
      players: [{ id: 'me', chips: 1000 }, { id: 'ai', chips: 0, reserveChips: 5000, ai: true }] }
    const me = privateTable.players[0]
    const held = { ...privateTable, showdownHoldUntil: 5_000 }
    expect(canAutoStartNextHand(held, me, 4_999)).toBe(false)
    expect(canAutoStartNextHand(held, me, 5_000)).toBe(true)
    expect(canAutoStartNextHand({ ...held, showdownHoldUntil: 0 }, me, 0)).toBe(true)
  })

  it('counts down the result hold window', () => {
    expect(showdownHoldRemaining({ showdownHoldUntil: 5_000 }, 4_000)).toBe(1_000)
    expect(showdownHoldRemaining({ showdownHoldUntil: 5_000 }, 5_000)).toBe(0)
    // 已经过了也不会变负数，0 表示可以开下一局了
    expect(showdownHoldRemaining({ showdownHoldUntil: 5_000 }, 9_000)).toBe(0)
    expect(showdownHoldRemaining({}, 0)).toBe(0)
    expect(showdownHoldRemaining(null, 0)).toBe(0)
  })
})


describe('鱿鱼游戏规则', () => {
  const waitingTable = { phase: 'SHOWDOWN', currentBet: 0, minRaise: 20, minBuyIn: 1000,
    players: [{ chips: 1000 }, { chips: 1000 }] }

  it('blocks the next hand while a squid penalty is pending', () => {
    const pending = { ...waitingTable, squid: { penaltyPending: true } }
    expect(canStart(pending)).toBe(false)
    expect(squidPenaltyPending(pending)).toBe(true)
    expect(canStart(waitingTable)).toBe(true)
    expect(squidPenaltyPending(waitingTable)).toBe(false)
    expect(squidPenaltyPending({})).toBe(false)
    expect(squidPenaltyPending(null)).toBe(false)
  })

  it('builds a penalty prompt from the server state', () => {
    const pending = { squid: { penaltyPending: true, penaltyPrompt: 'Bob 需要赔付' } }
    expect(squidPenaltyPrompt(pending)).toBe('Bob 需要赔付')
    expect(squidPenaltyPrompt({ squid: { penaltyPending: true } })).toContain('补码')
    expect(squidPenaltyPrompt(waitingTable)).toBeNull()
  })

  it('knows which player still owes chips', () => {
    const pending = { squid: { penaltyPending: true } }
    expect(isSquidPayer(pending, { squidDebt: 60 })).toBe(true)
    expect(isSquidPayer(pending, { squidDebt: 0 })).toBe(false)
    expect(isSquidPayer(waitingTable, { squidDebt: 60 })).toBe(false)
    expect(isSquidPayer(pending, null)).toBe(false)
  })
})

describe('罚金赔付后的补码提示', () => {
  // 实测场景（本地后端跑出来）：buyIn=1000、罚金=500 筹码
  // 手 1 结束时桌上 990，手 2 被罚 500 → 桌上 470（minBuyIn=1000）
  // 罚之前是 970，加上罚金 500 才够最低带入，属于「罚金扣的」，不该弹补码
  const penaltyTable = {
    phase: 'SHOWDOWN', minBuyIn: 1000, maxBuyIn: 4000, defaultBuyIn: 2000, bigBlind: 20,
    squid: {
      markerTotal: 2, markersRemaining: 0, round: 1, penaltyPending: false,
      players: [
        { id: 'me', nickname: 'Alice', markers: 0, squidId: true, debt: 0, penaltyPaid: 500 },
        { id: 'bob', nickname: 'Bob', markers: 1, squidId: false, debt: 0, penaltyPaid: 0 }
      ],
      settlements: [
        { squidId: 'me', squid: 'Alice', recipientId: 'bob', recipient: 'Bob',
          amount: 500, paid: 500, outstanding: 0, settled: true }
      ]
    }
  }

  it('sums the penalty a player paid this round', () => {
    expect(squidPenaltyPaidBy(penaltyTable, { id: 'me' })).toBe(500)
    expect(squidPenaltyPaidBy(penaltyTable, { id: 'bob' })).toBe(0)
    expect(squidPenaltyPaidBy(penaltyTable, null)).toBe(0)
    expect(squidPenaltyPaidBy({}, { id: 'me' })).toBe(0)
  })

  it('keeps the penalty snapshot after the settlement list is cleared', () => {
    // 下一局开始时赔付明细会被服务端清空，但「刚被罚过」这个事实要留着，
    // 否则下一局一开又会误判成缺钱、弹出补码菜单
    const nextHand = { ...penaltyTable, squid: { ...penaltyTable.squid, round: 2, settlements: [] } }
    expect(squidPenaltyPaidBy(nextHand, { id: 'me' })).toBe(500)
    expect(shouldAutoOpenTopUp(nextHand, { id: 'me', chips: 470, reserveChips: 9000 })).toBe(false)
  })

  it('does not ask for a top-up when the stack only dropped because of the penalty', () => {
    // 桌上 470，被罚 500 → 罚之前是 970，本来就够开局，不是缺钱
    expect(shouldAutoOpenTopUp(penaltyTable, { id: 'me', chips: 470, reserveChips: 9000 })).toBe(false)
    // 被罚 500，罚完还剩 500（罚之前 1000）→ 同样不算缺钱
    expect(shouldAutoOpenTopUp(penaltyTable, { id: 'me', chips: 500, reserveChips: 9000 })).toBe(false)
  })

  it('still asks for a top-up when the stack is short for other reasons', () => {
    // 桌上 470 但一笔罚金都没付过 → 真的是输光了
    expect(shouldAutoOpenTopUp(penaltyTable, { id: 'bob', chips: 470, reserveChips: 9000 })).toBe(true)
    // 罚金还挂着欠款 → 得先补码才赔得掉，必须弹
    expect(shouldAutoOpenTopUp(penaltyTable,
      { id: 'me', chips: 470, reserveChips: 9000, squidDebt: 200 })).toBe(true)
    // 真的输光了（筹码 0）→ 不管有没有罚金都要弹
    expect(shouldAutoOpenTopUp(penaltyTable,
      { id: 'me', chips: 0, reserveChips: 9000, squidDebt: 0 })).toBe(true)
  })

  it('does not open the top-up menu when the stack is healthy', () => {
    expect(shouldAutoOpenTopUp(penaltyTable, { id: 'me', chips: 2000, reserveChips: 9000 })).toBe(false)
    expect(shouldAutoOpenTopUp(penaltyTable, null)).toBe(false)
  })
})

it('allows an eliminated viewer to continue watching until a champion is declared', () => {
  const viewer = { chips: 0, reserveChips: 0 }
  const table = { phase:'SHOWDOWN', privateTable:true, tournament: { champion:null }, minBuyIn:1,
    players: [viewer, { chips:3000, ai:true }, { chips:6000, ai:true }] }
  expect(shouldAutoOpenTopUp(table, viewer)).toBe(false)
  expect(topUpWaitPrompt(table)).toBeNull()
  expect(canAutoStartNextHand(table, viewer)).toBe(true)
  table.tournament.champion = 'bot'
  expect(canStart(table)).toBe(false)
  expect(canAutoStartNextHand(table, viewer)).toBe(false)
})

it('allows a lone survivor to receive players from other tables after the pause ends', () => {
  const table = { privateTable:true, phase:'SHOWDOWN', players:[{chips:500}],
    tournament:{ field:{tables:2}, alive:12, paused:true } }
  expect(canStart(table)).toBe(false)
  expect(canAutoStartNextHand(table,table.players[0])).toBe(false)
  table.tournament.paused = false
  expect(canStart(table)).toBe(true)
  expect(canAutoStartNextHand(table,table.players[0])).toBe(true)
})
