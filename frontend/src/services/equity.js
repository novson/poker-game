import { deck, encode, score } from './showdown'

// Only the visible board and the contenders' exposed hole cards are dead cards.
// In particular, never exclude the next street, burns or a folded viewer's hand.
export function equity(players, board, dead = []) {
  if (![0,3,4,5].includes(board.length) || players.length < 2 || players.length > 9 ||
      players.some(p => p.status === 'FOLDED' || p.cards?.length !== 2)) return null
  const known = encode([...board, ...players.flatMap(p => p.cards), ...dead])
  if (!known) return null
  const remaining = deck.map((_,i) => i).filter(i => !known.includes(i))
  const hands = players.map((_,i) => {
    const start = board.length + i * 2
    return [...known.slice(start,start+2), ...known.slice(0,board.length)]
  })
  const points = players.map(() => 0)
  const wins = players.map(() => 0)
  const values = players.map(() => 0)
  const outs = players.map(() => [])
  // Compare made hands, not percentages. A strong draw can be the equity favourite.
  const turn = board.length >= 4 ? hands.map(hand => score(hand.slice(0,6))) : []
  const leader = Math.max(...turn)
  const behind = turn.map(value => value < leader)
  let total = 0
  function evaluate() {
    let best = -1, tied = 0
    for (let i = 0; i < hands.length; i++) {
      const hand = hands[i]
      for (let j = board.length; j < 5; j++) hand[j+2] = remaining[j-board.length]
      const value = values[i] = score(hand)
      if (value > best) { best = value; tied = 1 }
      else if (value === best) tied++
    }
    for (let i = 0; i < hands.length; i++) {
      if (values[i] !== best) continue
      points[i] += 1 / tied
      if (tied === 1) {
        wins[i]++
        if (board.length === 4 && behind[i]) outs[i].push(deck[remaining[0]])
      }
    }
    total++
  }
  function swap(i,j) {
    const card = remaining[i]
    remaining[i] = remaining[j]
    remaining[j] = card
  }
  if (board.length === 5) evaluate()
  else if (!board.length) {
    // Deterministic partial shuffles keep the estimate stable across refreshes.
    let seed = 0x6d2b79f5
    for (let trial = 0; trial < 4000; trial++) {
      for (let i = 0; i < 5; i++) {
        seed ^= seed << 13
        seed ^= seed >>> 17
        seed ^= seed << 5
        swap(i, i + Math.floor((seed >>> 0) / 4294967296 * (remaining.length - i)))
      }
      evaluate()
    }
  } else {
    for (let i = 0; i < remaining.length; i++) {
      swap(0,i)
      if (board.length === 4) evaluate()
      else for (let j = i+1; j < remaining.length; j++) {
        swap(1,j)
        evaluate()
        swap(1,j)
      }
      swap(0,i)
    }
  }
  return {
    estimated: !board.length, complete: board.length === 5, total,
    rows: players.map((p,i) => ({
      id:p.id, name:p.nickname, percent:100 * points[i] / total, wins:wins[i], outs:outs[i],
      comeback:board.length === 5 && behind[i] && wins[i] === 1
    }))
  }
}

export function duelPlayers(table) {
  const review = table.lastHand
  // runoutFrom is set by runOutBoard only after betting closes with <2 active stacks.
  if (table.phase !== 'SHOWDOWN' || table.runVote || table.actionDeadline ||
      table.players.some(p => p.currentTurn) || table.communityCards.length !== 5 ||
      review?.handNumber !== table.handNumber ||
      ![0,3,4].includes(review?.runoutFrom) || !Array.isArray(review.contenders)) return null
  const shown = table.players.filter(p => review.contenders.includes(p.id))
  if (!table.privateTable && !shown.some(p => p.status === 'ALL_IN')) return null
  const boards = review.boards ?? []
  const from = review.runoutFrom
  if (!Array.isArray(boards) || (boards.length && (boards.length !== 2 ||
      boards.some(board => !Array.isArray(board) || board.length !== 5) ||
      boards[0].some((card,i) => card !== table.communityCards[i] || (i < from && boards[1][i] !== card))))) return null
  if (shown.length < 2 || shown.length > 9 || shown.length !== review.contenders.length ||
      new Set(shown.map(p => p.id)).size !== shown.length ||
      shown.some(p => p.status === 'FOLDED' || p.cards?.length !== 2) ||
      !encode([...table.communityCards, ...shown.flatMap(p => p.cards), ...(boards[1]?.slice(from) ?? [])])) return null
  return shown
}

export function reversal(table, id) {
  if (!id) return null
  const players = table.players.filter(p => p.status !== 'FOLDED' && p.cards.length === 2)
  const odds = equity(players, table.communityCards.slice(0,4))?.rows.find(row => row.id === id)
  if (odds?.wins === 1) return { tier:'one', text:'唯一胜张 · 绝境翻盘' }
  if (odds?.percent < 5) return { tier:'rare', text:'绝境翻盘' }
  if (odds?.percent < 20) return { tier:'long', text:'爆冷逆转' }
  return { tier:'normal', text:'河牌逆转' }
}

// Post-hand hypothetical. The real river is one of the candidates, never dead.
export function riverOptions(players, board, viewer) {
  if (board.length !== 4 || players.length < 2 || !players.some(p => p.id === viewer) ||
      players.some(p => p.cards.length !== 2 || p.status === 'FOLDED')) return []
  const known = encode([...board,...players.flatMap(p => p.cards)])
  if (!known) return []
  const hands = players.map(p => encode([...p.cards,...board]))
  const me = players.findIndex(p => p.id === viewer)
  return deck.flatMap((card,i) => {
    if (known.includes(i)) return []
    const values = hands.map(hand => score([...hand,i]))
    const best = Math.max(...values)
    const winners = values.filter(value => value === best).length
    const outcome = values[me] < best ? '未赢' : winners === 1 ? '独赢' : '平分'
    return [{ card, outcome }]
  })
}
