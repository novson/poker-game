<script setup>
import { computed } from 'vue'
import PlayingCard from './PlayingCard.vue'

const props = defineProps({ boards:Array, awards:Array, active:Number, step:String, viewer:String, review:Boolean, spatial:Boolean, highlight:Set })
const rows = computed(() => props.boards.map((cards, i) => {
  const awards = props.awards.filter(a => a.run === i+1 && !a.refund)
  const winners = awards.filter(a => !a.pool).map(a => a.playerId === props.viewer ? '你' : a.nickname)
  return { cards, amount:awards.filter(a => !a.pool).reduce((sum,a) => sum+a.amount,0), winners:winners.join(' / ') }
}))
</script>

<template>
  <div class="run-boards" :class="{ review }" aria-label="跑两次公共牌">
    <div v-for="(row,i) in rows" :key="i" class="run-row" :class="{ live:active === i+1 }">
      <b>{{ i+1 }}</b>
      <div class="run-cards">
        <PlayingCard v-for="(card,k) in row.cards" :key="card" small :spatial="spatial" :value="card"
          :highlighted="active === i+1 && highlight?.has(card)"
          :class="{ 'river-face':active === i+1 && step === 'face' && k === 4 }" />
        <PlayingCard v-if="active === i+1 && step === 'cover'" key="back" small :spatial="spatial" class="river-cover" />
        <template v-else><i v-for="k in 5-row.cards.length" :key="k"></i></template>
      </div>
      <small v-if="row.winners" :title="row.winners">主池 {{ row.amount }} · {{ row.winners }}</small>
    </div>
  </div>
</template>

<style scoped>
.run-boards { display:grid; gap:5px; --run-width:clamp(26px,3.1vw,38px); }
.run-row { position:relative; padding:2px; border:1px solid transparent; border-radius:7px; }
.run-row.live { border-color:#f1cd76; background:#ebbd5720; box-shadow:0 0 14px #efb74645; }
.run-row b { position:absolute; right:100%; margin-right:4px; top:50%; transform:translateY(-50%); font:700 12px var(--font-numeric); color:#ffdb8a; }
.run-cards { display:flex; gap:3px; }
.run-cards .playing-card.small,.run-cards i { width:var(--run-width); aspect-ratio:.7; }
.run-cards .playing-card.small { padding:1px 2px; }
.run-cards :deep(.playing-card.small .rank) { font-size:66cqi; }
.run-cards :deep(.playing-card.small .suit) { font-size:75cqi; right:2px; bottom:1px; }
.run-cards i { border:1px dashed #fff3; border-radius:4px; background:#04191560; }
.run-row small { display:block; max-width:calc(5 * var(--run-width) + 12px); white-space:nowrap; overflow:hidden; text-overflow:ellipsis; color:#ffe19b; background:#061c18b8; border-radius:4px; font-size:11px; text-align:center; line-height:15px; }
.review { width:fit-content; margin:10px auto; --run-width:clamp(29px,8vw,43px); }
@media(max-width:760px) { .run-boards:not(.review) { --run-width:clamp(25px,7.3vw,30px); gap:1px; } }
@media(prefers-reduced-motion:no-preference) {
  .live .playing-card:not(.river-cover,.river-face) { animation:reveal .32s ease-out; }
}
@keyframes reveal { from { opacity:0; transform:perspective(300px) rotateY(80deg); } }
</style>
