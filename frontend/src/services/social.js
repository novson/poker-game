export const stickers = [
  { id: 'face-laugh', kind: 'laugh', label: '笑到捶桌' },
  { id: 'face-cry', kind: 'cry', label: '输到流泪' },
  { id: 'face-cool', kind: 'cool', label: '墨镜一戴' },
  { id: 'face-shock', kind: 'shock', label: '震惊' },
  { id: 'face-angry', kind: 'angry', label: '气冒烟' },
  { id: 'face-cold', kind: 'cold', label: '瑟瑟发抖' },
  { id: 'face-clown', kind: 'clown', label: '小丑竟是我' },
  { id: 'face-pray', kind: 'pray', label: '求神牌' },
  { id: 'face-melon', kind: 'melon', label: '吃瓜' },
  { id: 'face-salute', kind: 'salute', label: '甘拜下风' }
]
export const gifts = [
  { id:'gift-freeze', kind:'freeze', label:'冰冻' },
  { id:'gift-rod', kind:'rod', label:'钓鱼竿' },
  { id:'gift-cloud', kind:'cloud', label:'乌云' },
  { id:'gift-fireworks', kind:'fireworks', label:'烟花' },
  { id:'gift-tissue', kind:'tissue', label:'纸巾' },
  { id:'gift-lens', kind:'lens', label:'放大镜' },
  { id:'gift-shield', kind:'shield', label:'护盾' },
  { id:'gift-mirror', kind:'mirror', label:'反弹镜' },
  { id: 'gift-tomato', kind: 'tomato', label: '番茄' },
  { id: 'gift-egg', kind: 'egg', label: '鸡蛋' },
  { id: 'gift-slipper', kind: 'slipper', label: '拖鞋' },
  { id: 'gift-bomb', kind: 'bomb', label: '炸弹' },
  { id: 'gift-rose', kind: 'rose', label: '鲜花' },
  { id: 'gift-beer', kind: 'beer', label: '碰杯' },
  { id: 'gift-coffee', kind: 'coffee', label: '咖啡' },
  { id: 'gift-fish', kind: 'fish', label: '咸鱼' },
  { id: 'gift-crown', kind: 'crown', label: '皇冠' },
  { id: 'gift-cash', kind: 'cash', label: '撒钞票' }
]

const personas = {
  'AI·闪电': ['tiger','闪电','等你很久了！','快了一步','下把见','接好了！'],
  'AI·阿岚': ['panda','阿岚','我再想想','稳稳拿下','我记下了','送你一杯茶'],
  'AI·星尘': ['fox','星尘','再试一次？','星光闪耀','下手加油','还你一个！'],
  'AI·小河': ['fox', '小狐狸', '又来这一招？', '嘿嘿，承让啦', '被你看穿了！', '来而不往非礼也'],
  'AI·阿福': ['panda', '熊猫', '好家伙，慢点儿', '运气不错呀', '没事，下一手', '先喝口茶吧'],
  'AI·梅花': ['tiger', '老虎', '有点胆量！', '气势拿捏！', '下局再战！', '接我这一招！'],
  'AI·红桃': ['rabbit', '兔子', '哇，又加？', '真的赢啦！', '差一点点…', '哎呀，吓我一跳'],
  'AI·黑桃': ['wolf', '灰狼', '记住你了', '承让', '好牌', '收到。']
}

export function persona(player) {
  const number = /^AI·(\d+)$/.exec(player.nickname)
  const fallback = number ? ['AI·小河','AI·阿福','AI·梅花','AI·红桃','AI·黑桃'][Number(number[1]) % 5] : 'AI·小河'
  const [kind, name, raise, win, loss, hit] = personas[player.nickname] || personas[fallback]
  return { kind, name, raise, win, loss, hit }
}

// This projection deliberately excludes cards, estimated equity and action advice.
export function publicRound(table, viewer) {
  if (!table.privateTable) return null
  const me = table.players.find(p => p.id === viewer)
  if (!me) return null
  return {
    hand: table.handNumber, phase: table.phase, bet: table.currentBet, myBet: me.streetBet,
    myTurn: me.currentTurn, won: me.winner, deadline: table.actionDeadline,
    bots: table.players.filter(p => p.ai && p.status !== 'OUT').map(({ id, nickname, winner, status }) =>
      ({ id, nickname, winner, status }))
  }
}

export const pranks = ['tomato','egg','slipper','bomb','fish','freeze','rod','cloud','lens']

export function botResponse(bot, kind, roll = Math.random()) {
  const actor = persona(bot)
  if (kind === 'fireworks') return { kind:'cool', text:'庆祝一下！', reply:'fireworks' }
  if (kind === 'tissue') return { kind:'cry', text:'这就擦干眼泪' }
  if (pranks.includes(kind)) {
    const chance = { fox: .6, tiger: .8, rabbit: .15, panda: .1, wolf: .3 }[actor.kind]
    return { kind: actor.kind === 'rabbit' ? 'shock' : 'angry', text: actor.hit,
      reply: roll < chance ? (actor.kind === 'tiger' ? 'fish' : 'egg') : null }
  }
  return { kind: kind === 'crown' ? 'cool' : 'salute',
    text: kind === 'beer' ? '碰一个！' : '谢啦！', reply: kind === 'beer' ? 'beer' : null }
}
