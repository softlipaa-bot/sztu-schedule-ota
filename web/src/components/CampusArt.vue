<template>
  <!-- 天空、飞行轨迹与教学楼均为可缩放的装饰，文字和进度始终由实际课表渲染。 -->
  <svg class="campus-art" viewBox="0 0 218 204" fill="none" aria-hidden="true">
    <defs>
      <linearGradient id="glass" x2=".2" y2="1">
        <stop stop-color="#c9ebff"/><stop offset=".42" stop-color="#579df5"/><stop offset="1" stop-color="#2357d1"/>
      </linearGradient>
      <linearGradient id="facade" x2="0" y2="1">
        <stop stop-color="#fff"/><stop offset="1" stop-color="#76afff"/>
      </linearGradient>
      <linearGradient id="haze">
        <stop stop-color="white" stop-opacity="0"/><stop offset=".6" stop-color="white" stop-opacity=".8"/><stop offset="1" stop-color="white"/>
      </linearGradient>
      <mask id="horizon"><path fill="url(#haze)" d="M0 0h218v204H0z"/></mask>
    </defs>
    <g mask="url(#horizon)">
      <path class="clouds" d="M30 85q3-9 16-10 3-19 24-13 18-33 40 3 24-6 33 19zM174 78q3-11 20-11 0-21 31-23v34z" fill="#fff" opacity=".2"/>
      <path d="M0 155q40-58 73-32l28-13q20-17 40 0l50-14q11-13 31-3v111H0" fill="#c0e7ff" opacity=".32"/>
      <path d="M23 140v-13l32-9 16 6v34l23-3V99l33-7 17 8v61l48-18v60H23z" fill="#90caff" opacity=".55"/>
      <g class="buildings" opacity=".8">
        <path d="M57 145 149 110v84H57z" fill="url(#glass)"/>
        <path v-for="i in 11" :key="i" :d="'M'+(57+7*i)+' '+(145-2.6*i)+'V190'" stroke="#3879e4" stroke-width="2"/>
        <path v-for="i in 4" :key="i" :d="'M54 '+(138+9*i)+'L150 '+(100+15*i)" stroke="#d7efff" stroke-width="3"/>
        <path d="M101 110 161 87l62 23v83h-30v-66l-32-10-41 14v62h-19z" fill="url(#facade)"/>
        <path d="M161 87v30l32 10v66h30v-83z" fill="#659aea"/>
        <path d="M120 131 161 117l32 10v67h-73z" fill="url(#glass)"/>
        <path d="M161 117 193 127v67h-32z" fill="#205ac8"/>
        <path v-for="i in 9" :key="i" :d="'M'+(120+7*i)+' '+(117+Math.abs(41-7*i)*.34)+'V190'" stroke="#d3eaff" stroke-width="1.5" opacity=".6"/>
        <path d="M120 147 161 137l32 8m-73 16 41-6 32 5M120 177l41-4 32 3" stroke="#b4d9ff" stroke-width="2"/>
        <path d="M109 114l43-16v13l-43 16z" fill="#f2fbff"/>
        <text x="113" y="124" fill="#2974d9" font-family="Arial,sans-serif" font-size="12" font-weight="900" transform="skewY(-20) translate(0 39)">SZTU</text>
        <path d="M183 145 219 135v62h-36z" fill="#558bed"/>
        <path d="M182 143 219 133v6l-37 9zm0 16 37-8v6l-37 7zm0 17 37-5v6l-37 4z" fill="#b1d7ff"/>
      </g>
      <path d="M24 181Q36 158 52 165Q57 150 74 161Q94 132 106 164Q121 157 126 178Q148 169 156 180Q169 164 180 174Q180 152 199 156Q202 133 225 146V204H24Z" fill="#498ef9"/>
      <path d="M40 191Q67 156 81 182Q93 168 110 183Q144 169 149 194Q181 177 190 186Q193 169 208 172Q211 161 220 164V204H40Z" fill="#2863de"/>
    </g>
    <path class="flight-path" d="M47 108C76 104 117 73 99 66c-15-5-22 24 5 19 17-3 30-16 39-24" stroke="white" opacity=".82" stroke-width="1.5" stroke-linecap="round" stroke-dasharray="4 5"/>
    <g class="plane">
      <path d="m125 45 62-22-23 52-12-17-8 8-2-14z" fill="#daedff"/>
      <path d="m142 52 45-29-39 34-4 9z" fill="#87bafe"/>
      <path d="m144 66 4-9 6 4z" fill="#3571da"/>
      <path d="m148 57 39-34-23 52zM125 45l62-22-45 29z" fill="#fff"/>
    </g>
  </svg>
</template>
