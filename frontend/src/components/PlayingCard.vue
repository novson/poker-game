<script setup>
import { computed } from 'vue'
import { displayRank } from '../services/cards'

const props = defineProps({
  value: { type: String, default: '??' },
  small: Boolean,
  spatial: Boolean,
  motion: { type: String, default: '' },
  delay: { type: Number, default: 0 },
  highlighted: Boolean,
  muted: Boolean
})
const hidden = computed(() => props.value === '??')
const red = computed(() => /[♥♦]/.test(props.value))
const rank = computed(() => displayRank(props.value))
const motionStyle = computed(() => ({ '--card-delay': `${Math.max(0, props.delay)}ms` }))
</script>

<template>
  <div class="playing-card" :data-suit="hidden ? null : value.slice(-1)" :class="[
    { hidden, red, small, highlighted, muted, spatial },
    motion ? `motion-${motion}` : ''
  ]" :style="motionStyle">
    <template v-if="spatial">
      <span class="card-shadow" aria-hidden="true"></span>
      <span class="card-rotor">
        <span class="card-foil" aria-hidden="true"></span>
        <span v-if="!hidden" class="card-front">
          <span class="rank">{{ rank }}</span>
          <span class="suit">{{ value.slice(-1) }}</span>
          <i class="card-glint" aria-hidden="true"></i>
        </span>
      </span>
    </template>
    <span v-else-if="hidden" class="card-back">R</span>
    <template v-else>
      <span class="rank">{{ rank }}</span>
      <span class="suit">{{ value.slice(-1) }}</span>
    </template>
  </div>
</template>

