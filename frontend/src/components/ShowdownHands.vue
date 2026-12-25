<script setup>
import PlayingCard from './PlayingCard.vue'
defineProps({ rows:Array, viewer:String })
</script>

<template>
  <section class="showdown-hands" aria-label="公开手牌对比">
    <div v-for="row in rows" :key="row.id" :class="{ victor:row.winner }">
      <span><strong>{{ row.id === viewer ? '你' : row.name }}</strong><small>{{ row.label }}</small></span>
      <span class="best-five">
        <PlayingCard v-for="c in row.cards" :key="c" :value="c" small />
      </span>
    </div>
  </section>
</template>
