<script setup>
defineProps({ kind: String, animated: Boolean })
const coats = { fox: '#ed8741', panda: '#fffbec', tiger: '#ffb842', rabbit: '#ffddd8', wolf: '#91afc4' }
</script>

<template>
  <svg class="table-art" :class="[kind,{ animated }]" viewBox="0 0 64 64" aria-hidden="true"
    stroke="#302336" stroke-width="2.6" fill="#fff1cd" stroke-linecap="round" stroke-linejoin="round">
    <g v-if="coats[kind]" :fill="coats[kind]">
      <g v-if="kind==='rabbit'">
        <ellipse cx="21" cy="19" rx="7" ry="17" transform="rotate(-12 21 19)"/>
        <ellipse cx="43" cy="19" rx="7" ry="17" transform="rotate(12 43 19)"/>
        <path d="M20 10l3 12m21-12-3 12" stroke="#ea8896" stroke-width="4"/>
      </g>
      <g v-else-if="kind==='panda'||kind==='tiger'" :fill="kind==='panda'?'#352c3b':'#ffb842'">
        <circle cx="13" cy="18" r="10"/><circle cx="51" cy="18" r="10"/>
      </g>
      <path v-else d="M9 34 6 6Q18 7 27 19H37Q46 7 58 6L55 34"/>
      <path d="M6 38Q6 15 32 15T58 38Q62 58 32 60Q2 58 6 38Z"/>
      <path d="M8 37Q18 30 32 44Q46 30 56 37Q59 53 32 58Q5 53 8 37" fill="#fff9e4" stroke="none"/>
      <path v-if="kind==='tiger'" d="M24 17 27 25 28 16 32 28 36 16 37 25 40 17M7 33l9 4-10 2M57 33l-9 4 10 2" fill="#422539" stroke-width="1"/>
      <path v-if="kind==='wolf'" d="M10 24 27 31M54 24 37 31" stroke-width="4"/>
      <g v-if="kind==='panda'" fill="#352c3b">
        <ellipse cx="20" cy="36" rx="8" ry="10"/><ellipse cx="44" cy="36" rx="8" ry="10"/>
      </g>
      <g class="eyes" fill="#302336" stroke="none">
        <ellipse v-for="x in [21,43]" :key="x" :cx="x" cy="35" rx="3.6" ry="5"/>
        <circle v-for="x in [20,42]" :key="x" :cx="x" cy="33" r="1.6" fill="white"/>
      </g>
      <path d="M28 43Q32 40 36 43L32 46Z" fill="#302336"/>
      <path d="M32 46q-3 7-8 2m8-2q3 7 8 2" fill="none"/>
    </g>
    <g v-else-if="kind==='tomato'">
      <path d="M32 14C-7 1-2 61 32 58C66 61 71 1 32 14" fill="#ff493c"/>
      <path d="M32 14 19 5 23 15 12 20 28 19 34 27 37 19 50 20 40 13 46 5Z" fill="#81d064"/>
      <path d="M13 33q0-5 4-7" stroke="white" stroke-width="5"/>
    </g>
    <g v-else-if="kind==='egg'">
      <path d="M12 39C12 18 30-8 43 13Q66 49 40 57Q14 64 12 39" fill="#fff6da"/>
      <circle cx="33" cy="39" r="12" fill="#ffbe23"/><circle cx="29" cy="35" r="3" fill="white" stroke="none"/>
    </g>
    <g v-else-if="kind==='slipper'" transform="rotate(24 32 32)">
      <rect x="16" y="3" width="32" height="58" rx="16" fill="#65d9d8"/>
      <path d="M15 32V16Q32 2 49 16V32Q32 22 15 32" fill="#ff8571"/>
      <path d="M21 20Q32 12 43 20M25 45H39M27 51H37" fill="none"/>
    </g>
    <g v-else-if="kind==='bomb'">
      <path d="M36 19Q35 3 51 10" fill="none" stroke-width="5"/>
      <circle cx="27" cy="37" r="22" fill="#434459"/>
      <path d="M14 33Q17 25 23 25" stroke="white" stroke-width="5"/>
      <path d="M49 9 49 2 54 7 61 4 58 11 62 16 54 15 50 21 49 14 42 11Z" fill="#ffbe24" stroke="#ed632e"/>
    </g>
    <g v-else-if="kind==='rose'">
      <path d="M32 30 28 61M30 52Q14 56 9 38Q26 37 30 52M31 45Q35 28 55 33Q47 48 31 45" fill="#74ca67"/>
      <path d="M32 36Q9 36 13 13L21 14Q32-3 43 11L53 8Q55 35 32 36Z" fill="#ff5372"/>
      <path d="M14 13Q35 17 35 35M31 21 51 10M24 13 33 16 36 12" fill="none"/>
    </g>
    <g v-else-if="kind==='beer'">
      <path d="M40 23H57V43H40" fill="none" stroke="#fff1bf" stroke-width="6"/>
      <rect x="10" y="12" width="35" height="46" rx="5" fill="#ffb92f"/>
      <path d="M8 22Q3 10 14 9Q21-1 30 8Q50 2 47 22H22Q18 39 14 22Z" fill="white"/>
      <path d="M25 29V49M35 29V49" stroke="#fff5a3" stroke-width="4"/>
    </g>
    <g v-else-if="kind==='coffee'">
      <path d="M40 27Q67 20 57 39L44 45M5 54H55" fill="none" stroke="#fff2ce" stroke-width="5"/>
      <path d="M7 23H48Q48 55 27 55T7 23" fill="#ffc89d"/>
      <ellipse cx="27" cy="23" rx="20" ry="5" fill="#7e4529"/>
      <path d="M20 15Q25 9 19 5M32 14Q37 8 31 3" fill="none" stroke="white"/>
    </g>
    <g v-else-if="kind==='fish'">
      <path d="M5 34Q20 7 46 29L60 16 57 34 60 50 46 40Q17 57 5 34" fill="#73d9ef"/>
      <path d="M20 19 31 10 38 23M27 29 37 35 26 39" fill="#4783b9"/>
      <circle cx="16" cy="32" r="3" fill="#342941"/>
    </g>
    <g v-else-if="kind==='crown'">
      <path d="M5 17 20 30 32 9 44 30 59 17 52 53H12Z" fill="#ffd14d"/>
      <path d="M11 45H53M32 27 26 35 32 41 38 35Z" fill="#ff5d75"/>
      <circle v-for="x in [6,32,58]" :key="x" :cx="x" :cy="x===32?8:16" r="4" fill="#fff491"/>
    </g>
    <g v-else-if="kind==='freeze'" fill="#a9f3ff">
      <path d="M6 15 41 5 57 21 54 52 21 59 5 45Z"/><path d="M6 15 22 28 57 21M22 28 21 59" fill="#68b2ee"/>
      <path d="M32 35l13 10m-13 0 13-12m-7-3v20" stroke="white" stroke-width="4"/>
    </g>
    <g v-else-if="kind==='rod'" fill="none">
      <path d="M7 57Q10 12 44 6" stroke="#f6af55" stroke-width="6"/><path d="M44 6Q56 20 48 39" stroke="#c8f4ff"/>
      <path d="M26 43Q40 27 58 44 41 64 26 49L16 56 17 38Z" fill="#61d8d7"/><circle cx="48" cy="43" r="2"/>
    </g>
    <g v-else-if="kind==='cloud'">
      <path d="M12 38C-2 35 2 15 16 19 18 1 46 1 47 19 63 15 66 38 49 38Z" fill="#8493bc"/>
      <path class="accent" d="M31 30 20 48H31L27 61 47 39H36L42 30Z" fill="#ffe563"/>
    </g>
    <g v-else-if="kind==='fireworks'">
      <path v-for="n in 12" :key="n" d="M32 19V6" :transform="'rotate('+n*30+' 32 32)'" :stroke="['#ff846b','#83f5ec','#ffde78'][n%3]" stroke-width="5"/>
      <path d="M32 14 37 27 50 32 37 37 32 50 27 37 14 32 27 27Z" fill="#ffc957"/>
    </g>
    <g v-else-if="kind==='tissue'">
      <rect x="4" y="27" width="56" height="29" rx="5" fill="#fa94a0"/><path d="M12 35H52M10 46H54" stroke="#ffe5be"/>
      <path d="M25 31Q22 19 12 11L32 5 39 16 53 13 40 31Z" fill="#fff"/>
    </g>
    <g v-else-if="kind==='lens'">
      <path d="M38 39 55 56" stroke="#ffd06b" stroke-width="10"/><circle cx="26" cy="26" r="21" fill="#a1eaff"/>
      <path d="M14 24Q15 13 27 13" stroke="white" stroke-width="5" fill="none"/>
    </g>
    <g v-else-if="kind==='shield'">
      <path d="M32 4 56 13V28Q56 47 32 61 8 47 8 28V13Z" fill="#70c6ff"/>
      <path d="M32 11 49 17V30Q48 42 32 53Z" fill="#4078cd"/><path d="M20 30 29 39 45 21" fill="none" stroke="#fff4a9" stroke-width="5"/>
    </g>
    <g v-else-if="kind==='mirror'">
      <rect x="27" y="39" width="10" height="22" rx="4" fill="#fbc46b"/><ellipse cx="32" cy="24" rx="21" ry="21" fill="#ffd678"/>
      <circle cx="32" cy="24" r="16" fill="#dfcaff"/><path d="M23 21H39L33 13M39 21 33 29" fill="none" stroke="#6e40ba" stroke-width="4"/>
    </g>
    <g v-else-if="kind==='cash'" transform="rotate(-20 32 32)">
      <rect x="4" y="20" width="56" height="30" rx="4" fill="#459e75"/>
      <rect x="4" y="14" width="56" height="30" rx="4" fill="#8eeab7"/>
      <circle cx="32" cy="29" r="11" fill="#fff3a3"/>
      <path d="M28 25 32 29 36 25M28 31H36M32 29V35M11 29H14M50 29H53" fill="none"/>
    </g>
    <g v-else>
      <rect x="7" y="5" width="50" height="54" rx="15" :fill="kind==='angry'?'#ff8664':kind==='cold'?'#a7eaff':'#ffe39c'"/>
      <path d="M32 7 38 14 32 20 26 14Z" fill="#ed4d43" stroke="none"/>
      <path d="M12 39h7m26 0h7" stroke="#ff996b" stroke-width="5"/>
      <g class="eyes">
        <path v-if="kind==='cool'" d="M9 25H55L51 37H37L32 30 27 37H13Z" fill="#302336"/>
        <path v-else-if="kind==='laugh'||kind==='pray'" d="M16 31q5-10 11 0m10 0q6-10 11 0" fill="none"/>
        <path v-else-if="kind==='angry'||kind==='cry'" d="M15 24 26 31 15 33M49 24 38 31 49 33" fill="none"/>
        <g v-else><circle v-for="x in [21,43]" :key="x" :cx="x" cy="29" :r="kind==='shock'?7:4" fill="#fff"/>
          <path d="M21 28v3m22-3v3" stroke-width="5"/></g>
      </g>
      <path v-if="kind==='laugh'" d="M18 37H46Q32 70 18 37Z" fill="#ef5f69"/>
      <path v-else-if="kind==='cold'" d="M19 44l5-5 5 5 5-5 5 5 5-5" fill="none"/>
      <ellipse v-else-if="kind==='shock'||kind==='cry'" cx="32" cy="45" rx="6" ry="8" fill="#723542"/>
      <path v-else-if="kind==='angry'" d="M25 48q7-10 14 0" fill="none"/>
      <path v-else d="M23 44q10 9 18-1" fill="none"/>
      <g class="accent">
        <path v-if="kind==='cry'" d="M18 36l-3 18m31-18 3 18" stroke="#44b8ff" stroke-width="6"/>
        <circle v-if="kind==='clown'" cx="32" cy="38" r="8" fill="#fa4444"/>
        <path v-if="kind==='melon'" d="M7 39Q32 81 57 39Z" fill="#ff5062" stroke="#4caf68" stroke-width="5"/>
        <path v-if="kind==='pray'" d="M32 58V36L18 55 32 59 46 55 32 36" fill="#fff"/>
        <path v-if="kind==='salute'" d="M58 38 39 18 49 17 62 27Z" fill="#ffb254"/>
        <path v-if="kind==='angry'" d="M9 15Q-3 4 14 5M54 15Q67 4 50 5" fill="none" stroke="white" stroke-width="5"/>
        <circle v-if="kind==='laugh'" cx="53" cy="48" r="8" fill="#fff"/>
      </g>
    </g>
  </svg>
</template>
<style scoped>
.table-art { width: 100%; height: 100%; display: block; overflow: visible; }
.animated { animation: bounce .55s ease-in-out infinite alternate; }
.animated:is(.angry,.cold,.laugh,.shock) { animation: shake .14s infinite alternate; }
.animated .accent { animation: lift .4s infinite alternate; }
.animated .eyes { transform-origin: center; animation: blink 1.6s infinite; }
@keyframes blink { 0%,88%,100% { transform:scaleY(1) } 94% { transform:scaleY(.08) } }
@keyframes bounce { to { transform:translateY(-8%) rotate(8deg) } }
@keyframes shake { from { transform:rotate(-6deg) } to { transform:rotate(6deg) scale(1.06) } }
@keyframes lift { to { transform:translateY(-6px) } }
</style>
