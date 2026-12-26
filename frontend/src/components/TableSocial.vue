<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { remainingUntil } from '../services/clock'
import TableArt from './TableArt.vue'
import { VOICE_EMOTES, emoteById } from '../services/audio'
import { botResponse, gifts, persona, pranks, publicRound, stickers } from '../services/social'

const props = defineProps({ table: Object, playerId: String, connected: Boolean, muted: Boolean, stage: Object })
const emit = defineEmits(['send', 'speak', 'opened', 'react'])
const panel = ref(false)
const tab = ref('表情')
const target = ref(null)
const cooling = ref(false)
const opponents = computed(() => props.table.players.filter(p => p.id !== props.playerId))
const flights = ref([])
const timers = new Set()
const defenses = new Map()
watch(() => props.table.handNumber, () => defenses.clear())
let serial = 0
let lastBot = -Infinity
let lastSpeech = -Infinity
const after = (ms, fn) => {
  const handle = setTimeout(() => {
    timers.delete(handle)
    fn()
  }, ms)
  timers.add(handle)
  return handle
}
function close() { panel.value = false }
function open(id) {
  if (props.muted) return
  target.value = id || opponents.value[0]?.id
  tab.value = id ? '道具' : '表情'
  panel.value = true
  emit('opened')
}
function send(id) {
  if (cooling.value || !props.connected || props.muted) return
  const to = tab.value === '道具' ? target.value : null
  if (tab.value === '道具' && !opponents.value.some(p => p.id === to)) return
  emit('send', id, to)
  close()
  cooling.value = true
  after(1250, () => { cooling.value = false })
}
function react(id, kind, text, duration = 2500) {
  if (props.muted || !props.table.players.some(p => p.id === id)) return
  const key = ++serial
  emit('react', id, { kind, text, key })
  after(duration, () => emit('react', id, null, key))
}

function fly(from, to, kind) {
  if (!props.stage || props.muted) return
  const center = id => {
    const rect = props.stage.querySelector(`[data-avatar="${id}"]`)?.getBoundingClientRect()
    return rect && { x: rect.left + rect.width / 2, y: rect.top + rect.height / 2 }
  }
  const start = center(from)
  const end = center(to)
  if (!start || !end) return
  const key = ++serial
  const dx = start.x - end.x
  const dy = start.y - end.y
  const bend = Math.abs(dy) > Math.abs(dx) ? (end.x < innerWidth / 2 ? 80 : -80) : 0
  const style = { left: end.x + 'px', top: end.y + 'px',
    '--dx': dx + 'px', '--dy': dy + 'px', '--mx': (dx / 2 + bend) + 'px',
    '--my': Math.max(70 - end.y, dy / 2 - 65) + 'px' }
  flights.value.push({ key, kind, style })
  after(580, () => {
    if (props.table.players.some(p => p.id === to)) react(to, kind, '', kind === 'crown' ? 3000 : 1150)
  })
  after(1550, () => { flights.value = flights.value.filter(f => f.key !== key) })
}

function receive(event) {
  if (!props.connected || props.muted || event.type !== 'EMOTE' || event.tableId !== props.table.id) return
  const from = event.playerId
  if (!props.table.players.some(p => p.id === from)) return
  const voice = emoteById(event.emoteId)
  const face = stickers.find(s => s.id === event.emoteId)
  const gift = gifts.find(g => g.id === event.emoteId)
  if (voice) {
    react(from, null, voice.icon + ' ' + voice.label, 3200)
    // Concurrent chat bubbles stay visible. Avoid interrupting a phrase already playing.
    if (Date.now() - lastSpeech > 1500) {
      lastSpeech = Date.now()
      emit('speak', voice.label)
    }
  } else if (face) react(from, face.kind, '')
  else if (gift) {
    const recipient = props.table.players.find(p => p.id === event.targetPlayerId)
    if (!recipient || recipient.id === from) return
    const defense = defenses.get(recipient.id)
    if (defense && pranks.includes(gift.kind)) {
      defenses.delete(recipient.id)
      const reflect = defense === 'mirror'
      fly(from, recipient.id, defense)
      if (reflect) {
        const hand = props.table.handNumber
        after(660, () => { if (props.table.handNumber === hand) fly(recipient.id, from, gift.kind) })
      }
      return
    }
    fly(from, recipient.id, gift.kind)
    if (['mirror','shield'].includes(gift.kind)) {
      defenses.set(recipient.id,gift.kind)
      return
    }
    if (props.table.privateTable && recipient.ai && from === props.playerId && Date.now() - lastBot > 2200) {
      lastBot = Date.now()
      const response = botResponse(recipient, gift.kind)
      const hand = props.table.handNumber
      after(1450, () => {
        if (hand !== props.table.handNumber || !props.connected || document.hidden) return
        react(recipient.id, response.kind, response.text)
        if (response.reply) after(680, () => {
          if (props.connected && hand === props.table.handNumber) fly(recipient.id, from, response.reply)
        })
      })
    }
  }
}

let streak = 0
let raises = 0
let coffeeTimer
watch(() => publicRound(props.table, props.playerId), (now, prev) => {
  if (!now || !now.bots.length || !prev) return
  if (now.hand !== prev.hand) raises = 0
  const bot = now.bots[(now.hand || 0) % now.bots.length]
  if (now.deadline !== prev.deadline || now.myTurn !== prev.myTurn) {
    clearTimeout(coffeeTimer)
    if (now.myTurn && now.deadline && !props.muted) coffeeTimer = setTimeout(() => {
      if (props.muted || !props.connected || document.hidden || remainingUntil(now.deadline) < 4500 || Date.now() - lastBot < 9000) return
      lastBot = Date.now()
      fly(bot.id, props.playerId, 'coffee')
      react(bot.id, 'melon', '喝口咖啡？')
    }, 12500)
  }
  const ended = now.phase === 'SHOWDOWN' && prev.phase !== 'SHOWDOWN'
  if (ended) streak = now.won ? streak + 1 : 0
  if (props.muted || !props.connected || document.hidden) return
  if (ended && streak && streak % 3 === 0) {
    fly(bot.id, props.playerId, 'crown')
    react(bot.id, 'salute', '三连胜，服了！')
  } else if (Date.now() - lastBot < 5500) return
  else if (ended) {
    const winner = now.bots.find(p => p.winner)
    const actor = winner || now.bots.find(p => p.status === 'ALL_IN') || bot
    const face = persona(actor)
    const respond = () => {
      if (props.table.handNumber !== now.hand || props.table.phase !== 'SHOWDOWN' || document.hidden) return
      const memory = props.table.players.find(p => p.id === props.playerId && p.status !== 'OUT')?.form
      const remark = memory?.sample >= 4 && now.hand % 3 === 0
        ? memory.shoves >= 3 ? '又是全押高手！' : memory.raises * 2 >= memory.sample ? '你最近加注挺勤呀' :
          memory.folds * 4 >= memory.sample * 3 ? '这回等到好牌了吗？' : '' : ''
      react(actor.id, winner ? (face.kind === 'fox' ? 'cool' : 'laugh') :
        prev.phase === 'RIVER' ? 'shock' : 'cry', remark || (winner ? face.win : face.loss))
    }
    if (props.table.enhancedAnimations) after(1450, respond)
    else respond()
  } else if (now.hand === prev.hand && prev.myTurn && now.myBet > prev.bet && ++raises === 2) {
    react(bot.id, 'shock', persona(bot).raise)
  } else return
  lastBot = Date.now()
})
watch(() => props.table.players.find(p => p.id === props.playerId)?.currentTurn, turn => { if (turn) close() })
watch(() => props.connected, online => { if (!online) reset() })
watch(() => props.table.players.map(p => p.id), ids => {
  if (panel.value && tab.value === '道具' && target.value && !ids.includes(target.value)) close()
})
function reset() {
  close()
  timers.forEach(clearTimeout)
  timers.clear()
  defenses.clear()
  clearTimeout(coffeeTimer)
  flights.value = []
  cooling.value = false
}
watch(() => props.muted, reset)
onBeforeUnmount(reset)
defineExpose({ open, close, receive })
</script>

<template>
  <aside v-if="!muted" class="social-dock" @keydown.esc="close">
    <button type="button" class="social-trigger" aria-label="牌桌互动" :aria-expanded="panel"
      @click="panel ? close() : open()"><TableArt kind="laugh" /></button>
    <section v-if="panel" class="social-panel" aria-label="互动菜单">
      <header>
        <button v-for="title in ['表情','道具','语音']" :key="title" :aria-pressed="tab === title"
          @click="tab = title">{{ title }}</button>
        <button aria-label="关闭互动" @click="close">×</button>
      </header>
      <label v-if="tab === '道具'">送给
        <select v-model="target" aria-label="选择道具接收人">
          <option v-for="p in opponents" :key="p.id" :value="p.id">{{ p.nickname }}</option>
        </select>
      </label>
      <small v-if="tab === '道具' && opponents.length">护盾或反弹镜可为对方挡住或反弹本手下一次恶作剧。</small>
      <p v-if="!connected">连接恢复后可发送</p>
      <p v-else-if="cooling">稍等一下再发</p>
      <p v-else-if="tab === '道具' && !opponents.length">等朋友入座后再送道具</p>
      <div v-else class="social-grid" :class="{ phrases: tab === '语音' }">
        <button v-for="item in tab === '语音' ? VOICE_EMOTES : tab === '表情' ? stickers : gifts"
          :key="item.id" :data-item="item.id" @click="send(item.id)">
          <TableArt v-if="item.kind" :kind="item.kind" />
          <span v-else>{{ item.icon }}</span>{{ item.label }}
        </button>
      </div>
    </section>
  </aside>
  <div v-for="f in flights" :key="f.key" class="gift-flight" :class="f.kind" :style="f.style" aria-hidden="true">
    <TableArt :kind="f.kind" />
    <TableArt v-if="f.kind === 'beer'" kind="beer" class="second-glass" />
    <span v-if="f.kind === 'bomb'" class="fuse"><b>3<br>2<br>1</b></span>
    <i v-for="i in 8" :key="i" :style="{ '--angle': i * 45 + 'deg' }"></i>
  </div>
</template>
