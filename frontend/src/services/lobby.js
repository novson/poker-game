/**
 * 入座时填的是「本场比赛带入」：不低于该桌最低带入、不超过账号金币（游客是整份额度）。
 * 上桌金额由服务端按默认带入自动放，所以这里不再拿最高带入卡上限。
 */
export function buyInState(rules, amount, balance = rules.totalChips) {
  const minimum = Number(rules.minBuyIn)
  const maximum = Number(balance)
  const value = Number(amount)
  let message = ''
  if (maximum < minimum) message = `余额不足，至少需要 ${minimum} 筹码`
  else if (!Number.isInteger(value)) message = '请输入整数筹码'
  else if (value < minimum || value > maximum) message = `比赛带入 ${minimum}–${maximum} 筹码`
  return { minimum, maximum, message, valid: !message }
}

/** 入座输入框的默认比赛带入：默认比赛带入和账号金币取小。 */
export function defaultSessionBuyIn(rules, balance = rules.totalChips) {
  return Math.min(Number(rules.totalChips) || 0, Number(balance) || 0)
}

/**
 * 牌局进行中也可以入座：只要还有空位，新人坐下后从下一局开始参与。
 */
export function tableAvailability(table) {
  if (table.playerCount >= table.maxPlayers) return { available: false, label: '已满座' }
  if (!['WAITING', 'SHOWDOWN'].includes(table.phase)) return { available: true, label: '入座（下一局）' }
  return { available: true, label: '入座' }
}
