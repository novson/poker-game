<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { remainingUntil } from '../services/clock'

const props = defineProps({ vote:Object, hand:Number, now:Number, ready:Boolean, automatic:Boolean })
const emit = defineEmits(['vote'])
const remaining = computed(() => remainingUntil(props.vote.deadline, props.now))
const seconds = computed(() => Math.ceil(remaining.value/1000))
const enabled = computed(() => props.vote.canVote && remaining.value > 0 && props.ready)
const dialog = ref(null)
onMounted(() => dialog.value?.showModal?.())
let sent = false
watch(enabled, ready => {
  if (ready && props.automatic && !sent) {
    sent = true
    emit('vote', props.hand, true)
  }
}, { immediate:true })
</script>

<template>
  <dialog ref="dialog" class="run-vote" aria-label="全押投票" @cancel.prevent>
    <header>RUN IT TWICE <b role="timer">{{ seconds }} 秒</b></header>
    <div class="track"><i :style="{ transform:'scaleX(' + Math.min(1, remaining/5000) + ')' }"></i></div>
    <h2 autofocus tabindex="-1">{{ vote.canVote ? '要跑两次吗？' : '等待投票结果' }}</h2>
    <p>有效底池 <strong>{{ vote.pot }}</strong> · 已同意 {{ vote.agreed }}/{{ vote.required }}</p>
    <small>每个底池分两份，剩余公共牌发两次。<br>全员同意才生效，超时只跑一次。</small>
    <footer v-if="vote.canVote">
      <button type="button" :disabled="!enabled" @click="emit('vote', hand, false)">只跑一次</button>
      <button type="button" :disabled="!enabled" class="gold" @click="emit('vote', hand, true)">跑两次</button>
    </footer>
  </dialog>
</template>

<style scoped>
.run-vote { margin:auto; width:min(320px,92vw); border:1px solid #b4985a; border-radius:18px; padding:20px; text-align:center;
  color:#f8f3dd; background:radial-gradient(ellipse at top,#164435,#081d19 80%); box-shadow:0 16px 58px #0009; }
.run-vote::backdrop { background:#020d0b66; }
header,footer { display:flex; align-items:center; justify-content:space-between; gap:10px; }
header { color:#ffdb88; font-size:11px; letter-spacing:.2em; font-weight:800; }
header b { letter-spacing:0; font-size:15px; }
.track { height:3px; margin:10px 0 18px; background:#ffffff18; }
i { display:block; height:100%; background:#ebbd65; transform-origin:left; transition:transform .2s linear; }
h2 { outline:none; margin:0; font-size:22px; }
p { font-size:14px; margin:10px 0; }
strong { color:#ffdc91; }
small { color:#b3cec5; font-size:12px; line-height:1.6; }
footer { margin-top:16px; }
button:not(.gold) { color:#e1eae5; background:#173b32; border:1px solid #53796e; }
button { border-radius:10px; flex:1; min-height:44px; }
</style>
