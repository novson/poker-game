<script setup>
import { computed } from 'vue'
import { chipStacks } from '../services/showdown'

const props = defineProps({ amount:Number, blind:Number })
const stacks = computed(() => chipStacks(props.amount,props.blind))
</script>

<template>
  <span v-if="stacks.length" class="chip-pile" aria-hidden="true">
    <span v-for="(count,i) in stacks" :key="i" class="pile-column">
      <i v-for="n in count" :key="n" :style="{ '--level': n-1 }"></i>
    </span>
  </span>
</template>
