// Profile history arrives newest first. Balance adjustments are not hand results.
export function handTrend(history, limit) {
  const hands = history.slice(0, limit).reverse()
  const totals = [0]
  let net = 0
  let high = 0
  let drawdown = 0
  for (const hand of hands) {
    net += hand.netChips
    totals.push(net)
    high = Math.max(high, net)
    drawdown = Math.max(drawdown, high - net)
  }
  const low = Math.min(...totals)
  const points = totals.map((total, index) => ({
    total,
    x: 100 * index / Math.max(1, hands.length),
    y: high === low ? 50 : 6 + 88 * (high - total) / (high - low)
  }))
  return { hands, points, net, drawdown, average: hands.length ? Number((net / hands.length).toFixed(1)) : 0 }
}
