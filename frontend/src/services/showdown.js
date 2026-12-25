// Only for presentation. The server decides eligibility, winners and amounts.
export const ranks = '23456789TJQKA'
export const suits = '♣♦♥♠'
const rankName = r => r === 10 ? '10' : ranks[r-2]
export const deck = [...suits].flatMap(s => [...ranks].map(r => r+s))
const codes = new Map(deck.map((c,i) => [c, i]))
export function encode(cards) {
  if (new Set(cards).size !== cards.length || cards.some(c => !codes.has(c))) return null
  return cards.map(c => codes.get(c))
}

function highStraight(mask) {
  if (mask & (1 << 14)) mask |= 2
  const runs = mask & (mask << 1) & (mask << 2) & (mask << 3) & (mask << 4)
  return runs ? 31 - Math.clz32(runs) : 0
}

// Category plus five four-bit ranks, ordered by significance. The same scorer
// covers 5–7 cards and can compare whole boards without generating subsets.
function pack(category, prefix, mask, count) {
  let value = category * 0x100000
  let shift = 16
  for (const rank of prefix) {
    value += rank << shift
    shift -= 4
  }
  while (count-- > 0) {
    const r = 31 - Math.clz32(mask)
    value += r << shift
    mask ^= 1 << r
    shift -= 4
  }
  return value
}
export function score(cards) {
  let singles = 0, pairs = 0, trips = 0, quads = 0
  const suitMasks = [0,0,0,0], counts = [0,0,0,0]
  for (const c of cards) {
    const bit = 1 << (c % 13 + 2)
    const suit = Math.floor(c / 13)
    suitMasks[suit] |= bit
    counts[suit]++
    quads |= trips & bit
    trips |= pairs & bit
    pairs |= singles & bit
    singles |= bit
  }
  const flush = suitMasks[counts.findIndex(n => n >= 5)]
  const high = highStraight(flush || singles)
  if (flush && high) return pack(8,[high],0,0)
  if (quads) return pack(7,[31-Math.clz32(quads)],singles ^ quads,1)
  const three = 31 - Math.clz32(trips)
  if (trips && (pairs ^ (1 << three))) return pack(6,[three],pairs ^ (1 << three),1)
  if (flush) return pack(5,[],flush,5)
  if (high) return pack(4,[high],0,0)
  if (trips) return pack(3,[three],singles ^ trips,2)
  if (!pairs) return pack(0,[],singles,5)
  const first = 31 - Math.clz32(pairs)
  const others = pairs ^ (1 << first)
  if (!others) return pack(1,[first],singles ^ pairs,3)
  const second = 31 - Math.clz32(others)
  return pack(2,[first,second],singles ^ (1 << first) ^ (1 << second),1)
}

export function bestHand(cards) {
  const ids = encode(cards)
  if (!ids || ids.length < 5 || ids.length > 7) return null
  const value = score(ids)
  const category = value >> 20
  const keys = [16,12,8,4,0].map(n => (value >> n) & 15).filter(Boolean)
  const [a,b] = keys.map(rankName)
  const label = [a+' 高牌','一对 '+a,'两对 '+a+' 和 '+b,'三条 '+a,a+' 高顺子',
    a+' 高同花','葫芦 '+a+' 带 '+b,'四条 '+a,a+' 高同花顺'][category]
  const suit = [5,8].includes(category) && [...suits].find(s => cards.filter(c => c[1] === s).length >= 5)
  const order = [4,8].includes(category)
    ? Array.from({ length:5 }, (_,i) => keys[0]-i === 1 ? 14 : keys[0]-i) : keys
  const copies = { 1:[2],2:[2,2],3:[3],6:[3,2],7:[4] }
  const five = order.flatMap((r,i) => cards.filter(c =>
    (!suit || c[1] === suit) && ranks.indexOf(c[0])+2 === r).slice(0,copies[category]?.[i] || 1))
  return { value, category, label, keys, cards:five }
}

export function compareHands(top, other) {
  if (top.value === other.value) return '最佳五张相同'
  if (top.category !== other.category) return top.label + ' 胜 ' + other.label
  const i = top.keys.findIndex((r,j) => r !== other.keys[j])
  const a = rankName(top.keys[i]), b = rankName(other.keys[i])
  if ((top.category === 2 && i < 2) || (top.category === 1 && !i) || (top.category === 6 && i === 1))
    return '对 ' + a + ' 大于对 ' + b
  const prefix = i && [1,2,3,7].includes(top.category) ? '踢脚 ' :
    top.category === 6 || top.category === 3 ? '三条 ' : top.category === 7 ? '四条 ' : '比点数 '
  return prefix + a + ' 大于 ' + b
}

export function showdownRows(table) {
  if (table.phase !== 'SHOWDOWN' || table.communityCards?.length !== 5 ||
      !table.players.some(p => p.winner && p.bestCards?.length)) return []
  return table.players.flatMap(p => {
    if (p.status === 'FOLDED' || p.cards?.length !== 2) return []
    const hand = bestHand([...table.communityCards,...p.cards])
    return hand ? [{ id:p.id, name:p.nickname, winner:p.winner, ...hand }] : []
  }).sort((a,b) => b.value - a.value)
}

export function chipStacks(amount, blind) {
  if (!(amount > 0)) return []
  const units = amount / Math.max(1,blind || 1)
  const n = Math.min(18, 1 + Math.floor(2.5 * Math.log2(1 + units)))
  const stacks = Math.ceil(n / 6)
  return Array.from({ length:stacks }, (_,i) => Math.ceil((n-i)/stacks))
}
