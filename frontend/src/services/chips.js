export function topUpBounds(table, player) {
  const chips = Number(player?.chips) || 0
  const reserve = Number(player?.reserveChips) || 0
  const minimumStack = Number(table?.minBuyIn) || 0
  const maximumStack = Number(table?.maxBuyIn) || 0
  return {
    minimum: chips < minimumStack ? minimumStack - chips : 1,
    maximum: Math.max(0, Math.min(reserve, maximumStack - chips))
  }
}

export function canTopUpAmount(table, player, amount) {
  const value = Number(amount) || 0
  const bounds = topUpBounds(table, player)
  return value >= bounds.minimum && value <= bounds.maximum
}

export function suggestedTopUp(table, player) {
  const bounds = topUpBounds(table, player)
  if (bounds.maximum < bounds.minimum) return 0
  const chips = Number(player?.chips) || 0
  const target = Math.max(Number(table?.minBuyIn) || 0,
    Math.min(Number(table?.defaultBuyIn) || 0, Number(table?.maxBuyIn) || 0))
  const desired = Math.max(bounds.minimum, target - chips,
    (Number(table?.bigBlind) || 1) * 10)
  return Math.min(bounds.maximum, desired)
}

/**
 * 「一键补到带入上限」要补多少筹码。
 *
 * 目标是补满到 maxBuyIn，但备用筹码不够时只能补到备用筹码那么多。
 * 补完还达不到最低带入（minBuyIn）的话返回 0 —— 那种情况补了也会被服务端拒绝
 * （「补码后至少需要达到最低带入」），按钮应该直接禁用。
 * 已经在上限时也返回 0。
 */
export function topUpToMax(table, player) {
  const bounds = topUpBounds(table, player)
  if (bounds.maximum <= 0 || bounds.maximum < bounds.minimum) return 0
  return bounds.maximum
}

/**
 * 是不是真的需要从钱包追加带入。
 *
 * 追加带入只在「比赛筹码已经不够继续」时才需要：
 * - 桌上筹码够最低带入 → 不需要
 * - 桌上不够、但比赛备用还能补到最低带入 → 补码就行，不需要动钱包
 * - 桌上不够、比赛备用也补不到最低带入 → 才需要从钱包追加
 *
 * 反过来，只要比赛筹码还没用完就不该露出钱包金额和「追加带入」菜单，
 * 否则玩家会以为要把钱包里的钱也压进这一场。
 */
export function needsRebuy(table, player) {
  if (!player) return false
  const chips = Number(player?.chips) || 0
  const reserve = Number(player?.reserveChips) || 0
  const minimum = Number(table?.minBuyIn) || 0
  if (chips >= minimum) return false
  return chips + reserve < minimum
}

/**
 * 追加带入建议金额：把比赛筹码（桌上 + 备用）补回到「一场默认比赛带入」的量，
 * 至少补一个默认上桌；钱包不够就有多少补多少。
 * 不需要追加（比赛筹码还够用）或钱包为空时返回 0。
 */
export function suggestedRebuy(table, player) {
  if (!needsRebuy(table, player)) return 0
  const wallet = Number(player?.walletChips) || 0
  if (wallet <= 0) return 0
  const session = (Number(player?.chips) || 0) + (Number(player?.reserveChips) || 0)
  const target = Math.max(Number(table?.minBuyIn) || 0,
    Math.min(Number(table?.defaultBuyIn) || 0, Number(table?.maxBuyIn) || 0))
  const desired = Math.max(target, (Number(table?.totalChips) || target) - session)
  return Math.min(wallet, desired)
}

export function canRebuyAmount(player, amount) {
  const value = Number(amount) || 0
  return Number.isInteger(value) && value > 0 && value <= (Number(player?.walletChips) || 0)
}
