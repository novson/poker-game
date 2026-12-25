<script setup>
import { computed, ref } from 'vue'
import { deck, bestHand } from '../services/showdown'
import PlayingCard from './PlayingCard.vue'
import { riverOptions } from '../services/equity'

const props = defineProps({ players:Array, board:Array, viewer:String })
const open = ref(false)
const guess = ref(null)
const turn = ref(props.board[3])
const river = ref(props.board[4])
const fixed = computed(() => [...props.board.slice(0,3), props.board[4], ...props.players.flatMap(p => p.cards)])
const turns = computed(() => deck.filter(c => !fixed.value.includes(c)))
const firstFour = computed(() => [...props.board.slice(0,3), turn.value])
const options = computed(() => riverOptions(props.players, firstFour.value, props.viewer))
const wins = computed(() => options.value.filter(o => o.outcome === '独赢'))
const splits = computed(() => options.value.filter(o => o.outcome === '平分').length)
const buckets = ['0 张','1–3 张','4–9 张','10 张以上']
const answer = computed(() => wins.value.length === 0 ? 0 : wins.value.length <= 3 ? 1 : wins.value.length <= 9 ? 2 : 3)
function reset() {
  river.value = props.board[4]
  guess.value = null
}
</script>

<template>
  <details class="river-quiz" @toggle="open = $event.target.open">
    <summary>河牌挑战 · 猜猜有几张能赢</summary>
    <template v-if="open">
      <div class="quiz-board">
        <span class="quiz-flop"><PlayingCard v-for="card in firstFour" :key="card" :value="card" small />
          <PlayingCard :value="guess === null ? '??' : river" small /></span>
        <label>转牌 <select v-model="turn" @change="reset">
          <option v-for="card in turns" :key="card" :value="card">{{ card.replace('T','10') }}{{ card === board[3] ? ' 原牌' : '' }}</option>
        </select></label>
      </div>
      <div v-for="p in players" :key="p.id" class="quiz-player">
        <span>{{ p.id === viewer ? '你' : p.nickname }} · {{ p.cards.join(' ').replaceAll('T','10') }}</span>
        <strong v-if="guess !== null">{{ bestHand([...firstFour,river,...p.cards]).label }}</strong>
      </div>
      <p v-if="guess === null">{{ options.length }} 张未知牌中，有几张能让你独赢主池？</p>
      <div v-if="guess === null" class="choices">
        <button v-for="(text,i) in buckets" :key="i" type="button" @click="guess = i">{{ text }}</button>
      </div>
      <template v-else>
        <p role="status">{{ guess === answer ? '猜对了！' : '答案揭晓 · ' }}独赢 {{ wins.length }} 张 · 平分 {{ splits }} 张</p>
        <small v-if="wins.length">胜张 {{ wins.map(o => o.card).join(' ').replaceAll('T','10') }}</small>
        <label>试换河牌 <select v-model="river">
          <option v-for="o in options" :key="o.card" :value="o.card">{{ o.card.replace('T','10') }} · {{ o.outcome }}{{ o.card === board[4] ? '（原牌）' : '' }}</option>
        </select></label>
        <button type="button" @click="turn = board[3]; reset()">还原</button>
      </template>
      <small>仅根据公开牌推演，不计边池，不改变本手结果。</small>
    </template>
  </details>
</template>

<style scoped>
.river-quiz { padding:10px; margin:10px 0; background:#081c18; border-radius:10px; font-size:13px; }
summary { cursor:pointer; color:#ffdc8c; line-height:26px; }
.quiz-board,.quiz-player { display:flex; align-items:center; justify-content:space-between; gap:6px; margin:6px 0; flex-wrap:wrap; }
.quiz-flop { display:flex; gap:2px; }
.quiz-flop .playing-card.small { width:clamp(23px,7vw,32px); padding:2px; }
.quiz-board { font-weight:700; font-size:15px; }
.quiz-player strong { color:#95d9bd; }
.choices { display:grid; grid-template-columns:1fr 1fr; gap:6px; }
button,select { padding:6px; font-size:13px; width:auto; min-height:36px; }
small { display:block; margin:7px 0; line-height:1.6; }
</style>
