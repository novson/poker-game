export function poolName(award) {
  const label = award.refund ? '退回' : award.pool ? '边池 ' + award.pool : '主池'
  return award.run ? '第' + award.run + '次 · ' + label : label
}

export function currentAwards(table) {
  if (table.phase !== 'SHOWDOWN' || table.lastHand?.handNumber !== table.handNumber) return []
  return table.lastHand?.awards ?? []
}

// Some older winner flags include returns of unmatched bets. Display only
// contested winners when the server supplies the individual transfers.
export function presentation(table) {
  if (!table) return table
  const awards = currentAwards(table)
  if (!awards.some(a => a.refund)) return table
  const winners = new Set(awards.filter(a => !a.refund).map(a => a.playerId))
  return { ...table, players:table.players.map(p =>
    p.winner && !winners.has(p.id) ? { ...p, winner:false, bestCards:[] } : p) }
}

export function payoutSummary(table, viewer) {
  const awards = currentAwards(table)
  if (!awards.length || !viewer || viewer.cards.length !== 2) return null
  const received = awards.filter(a => a.playerId === viewer.id).reduce((total,a) => total + a.amount,0)
  const transfer = table.lastHand.sevenTwo
  const adjustment = transfer?.winnerId === viewer.id ? transfer.total : -(transfer?.payments[viewer.id] ?? 0)
  const delta = received - viewer.handBet + adjustment
  return { received, net:(delta > 0 ? '+' : '') + delta }
}

export function payoutMessage(table, viewerId) {
  const awards = currentAwards(table)
  if (awards.length < 2 || !table.message?.startsWith(table.lastHand.result)) return table.message
  const wins = new Map()
  const refunds = []
  for (const a of awards) {
    const name = a.playerId === viewerId ? '你' : a.nickname
    if (a.refund) refunds.push(name + ' 退回 ' + a.amount)
    else wins.set(a.playerId, { name, amount:(wins.get(a.playerId)?.amount || 0) + a.amount })
  }
  const paid = Array.from(wins.values(), a => a.name + ' 赢得 ' + a.amount)
  const transfer = table.lastHand.sevenTwo
  if (transfer) refunds.push('72 互付 ' + transfer.nickname + ' +' + transfer.total)
  return paid.concat(refunds).join(' · ') + table.message.slice(table.lastHand.result.length)
}
