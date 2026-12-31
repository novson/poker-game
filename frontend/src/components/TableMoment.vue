<script setup>
import { ref, watch } from 'vue'
import { celebration } from '../services/spectacle'
import PlayingCard from './PlayingCard.vue'
import './tableMoment.css'

const props = defineProps({ table:Object, heat:Number, layout:Object, shock:Boolean, reversal:String })
const moment = ref(null)
const dual = () => props.table.lastHand?.boards?.length === 2
let previous = props.table

// Only a live transition, never a restored result or a later show-cards update.
watch([() => props.table.id, () => props.table.handNumber, () => props.table.phase], (now, before, cleanup) => {
  if (now[0] !== before[0] || now[1] !== before[1] || now[2] !== 'SHOWDOWN' || before[2] === 'SHOWDOWN') return
  if (document.hidden || window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return
  moment.value = celebration(props.table, previous)
  if (moment.value?.kind === 'aces' && props.reversal) moment.value.detail = props.reversal
  const timer = setTimeout(() => { moment.value = null }, 2200)
  cleanup(() => { clearTimeout(timer); moment.value = null })
})
watch(() => props.table, value => { previous = value })
</script>

<template>
  <div class="heat-ring" :class="{ shock, lit:heat }" aria-hidden="true"
    :style="{ width:layout.tableWidth + 'px', height:layout.tableHeight + 'px' }">
    <svg width="100%" height="100%" class="rail-inlay">
      <ellipse cx="50%" cy="50%" rx="48.5%" ry="48.5%" pathLength="100" />
    </svg>
    <svg v-if="heat >= 100" width="100%" height="100%">
      <ellipse cx="50%" cy="50%" rx="49%" ry="49%" pathLength="100" />
    </svg>
  </div>
  <div v-if="moment" class="moment" role="status"
    :class="[moment.kind, { dual:dual(), horizontal:layout.tableHeight < 370 || layout.tableWidth > 360,
      tiny:layout.tableHeight < 300 }]">
    <i v-for="n in 12" :key="n" :style="{ '--n':n }" aria-hidden="true"></i>
    <div v-if="moment.cards.length" class="moment-hand" aria-hidden="true">
      <PlayingCard v-for="(card,i) in moment.cards" :key="card" :value="card" small :style="{ '--i':i }" />
    </div>
    <div class="moment-caption">
      <strong>{{ moment.title }}</strong>
      <span>{{ moment.detail }}</span>
    </div>
  </div>
</template>
