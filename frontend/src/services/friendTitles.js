// Order also sets priority for the one badge that fits on a seat.
export const titleRules = [
  { key: 'rivers', name: '河牌之王', icon: '♠', rule: '单牌面摊牌，转牌落后、河牌独赢主池' },
  { key: 'sevenTwos', name: '72大师', icon: '♦', rule: '触发 72 互付' },
  { key: 'bombs', name: '炸弹专家', icon: '✹', rule: '炸弹手主池份额独自领先' },
  { key: 'steals', name: '偷鸡大师', icon: '♣', min: 2, rule: '下注或加注后其余人全弃，至少 2 手' },
  { key: 'allIns', name: '全押狂魔', icon: '♠', min: 3, rule: '主动全押或跟注到全押，至少 3 手' },
  { key: 'squids', name: '鱿鱼专业户', icon: '≈', min: 2, rule: '一轮结束时没拿到标记，至少 2 轮' },
  { key: 'bestGain', name: '一手暴富', icon: '★', rule: '单手底池净赢至少 10 BB，不含额外互付' }
]

export function friendTitles(table) {
  if (table.privateTable || table.tournament) return []
  const awards = []
  for (const rule of titleRules) {
    const score = p => p.honors?.[rule.key] ?? 0
    const value = Math.max(0, ...table.players.map(score))
    const gain = rule.key === 'bestGain'
    if (!value || value < (gain ? 10 * table.bigBlind : rule.min ?? 1)) continue
    awards.push({ ...rule, value, leaders: table.players.filter(p => score(p) === value),
      result: gain ? '+' + value.toLocaleString('zh-CN') : value + (rule.key === 'squids' ? ' 轮' : ' 手') })
  }
  return awards
}

export function seatTitle(awards, player) {
  return awards.find(a => a.leaders.some(p => p.id === player.id))?.name || player.form?.title
}
