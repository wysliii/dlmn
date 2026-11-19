<template>
  <g class="scada-node-graphic">
    <!-- ==================== 0. 2.5D 分区底座平台 (zone_platform) ==================== -->
    <g v-if="node.type === 'zone_platform'">
      <defs>
        <linearGradient :id="`${uid}_zoneBg`" x1="0%" y1="0%" x2="100%" y2="100%">
          <stop offset="0%" :stop-color="strokeColor" :stop-opacity="isLight ? 0.08 : 0.18" />
          <stop offset="55%" :stop-color="strokeColor" :stop-opacity="isLight ? 0.04 : 0.06" />
          <stop offset="100%" :stop-color="strokeColor" :stop-opacity="isLight ? 0.02 : 0.02" />
        </linearGradient>
        <linearGradient :id="`${uid}_zoneEdge`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" :stop-color="strokeColor" stop-opacity="0.9" />
          <stop offset="50%" :stop-color="strokeColor" stop-opacity="0.35" />
          <stop offset="100%" :stop-color="strokeColor" stop-opacity="0.85" />
        </linearGradient>
      </defs>
      <!-- 底座厚度投影 -->
      <rect
        x="4"
        y="7"
        :width="w"
        :height="h"
        rx="14"
        :fill="shadowColor"
        :fill-opacity="isLight ? 0.14 : 0.48"
      />
      <!-- 洁净白底微透分区面板 -->
      <rect
        v-if="isLight"
        x="0"
        y="0"
        :width="w"
        :height="h"
        rx="14"
        fill="#ffffff"
        fill-opacity="0.72"
      />
      <rect
        x="0"
        y="0"
        :width="w"
        :height="h"
        rx="14"
        :fill="`url(#${uid}_zoneBg)`"
        :stroke="strokeColor"
        stroke-opacity="0.52"
        stroke-width="1.5"
        stroke-dasharray="8 4"
      />
      <!-- 内圈微光框线 -->
      <rect
        x="6"
        y="6"
        :width="Math.max(12, w - 12)"
        :height="Math.max(12, h - 12)"
        rx="10"
        fill="none"
        :stroke="`url(#${uid}_zoneEdge)`"
        stroke-opacity="0.28"
        stroke-width="1"
      />
      <!-- 四角 L 型科技角标 + 端点铆钉 -->
      <path
        :d="`M 2 22 L 2 6 Q 2 2 6 2 L 24 2 M ${w - 24} 2 L ${w - 6} 2 Q ${w - 2} 2 ${w - 2} 6 L ${w - 2} 22 M 2 ${h - 22} L 2 ${h - 6} Q 2 ${h - 2} 6 ${h - 2} L 24 ${h - 2} M ${w - 24} ${h - 2} L ${w - 6} ${h - 2} Q ${w - 2} ${h - 2} ${w - 2} ${h - 22}`"
        fill="none"
        :stroke="strokeColor"
        stroke-width="2.6"
        stroke-linecap="round"
      />
      <circle cx="6" cy="6" r="2" :fill="strokeColor" />
      <circle :cx="w - 6" cy="6" r="2" :fill="strokeColor" />
      <circle cx="6" :cy="h - 6" r="2" :fill="strokeColor" />
      <circle :cx="w - 6" :cy="h - 6" r="2" :fill="strokeColor" />
      <!-- 区域标题胶囊 -->
      <rect
        x="14"
        y="-13"
        :width="Math.max(128, node.name.length * 13 + 28)"
        height="25"
        rx="12.5"
        :fill="hudBg"
        :stroke="strokeColor"
        stroke-width="1.5"
      />
      <circle cx="27" cy="-0.5" r="4.2" :fill="strokeColor" />
      <circle cx="27" cy="-0.5" r="2" fill="#ffffff" fill-opacity="0.65" />
      <text x="38" y="3.5" :fill="textColor" font-size="11.5" font-weight="bold">
        {{ node.name }}
      </text>
    </g>

    <!-- ==================== 1. 2.5D 配电室 (distribution_room) ==================== -->
    <svg
      v-else-if="node.type === 'distribution_room'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 200 155"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_roof`" x1="0%" y1="0%" x2="100%" y2="100%">
          <stop offset="0%" stop-color="#93c5fd" />
          <stop offset="55%" stop-color="#3b82f6" />
          <stop offset="100%" stop-color="#2563eb" />
        </linearGradient>
        <linearGradient :id="`${uid}_wallL`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#f8fafc" />
          <stop offset="100%" stop-color="#dbe2ea" />
        </linearGradient>
        <linearGradient :id="`${uid}_wallR`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#e2e8f0" />
          <stop offset="100%" stop-color="#cbd5e1" />
        </linearGradient>
        <linearGradient :id="`${uid}_pad`" x1="0%" y1="0%" x2="100%" y2="100%">
          <stop offset="0%" :stop-color="strokeColor" stop-opacity="0.16" />
          <stop offset="100%" :stop-color="strokeColor" stop-opacity="0.04" />
        </linearGradient>
      </defs>

      <!-- 2.5D 等轴测混凝土基座平台与投影 -->
      <polygon points="100,122 184,86 100,50 16,86" :fill="shadowColor" :fill-opacity="shadowOpacity" transform="translate(0, 6)" />
      <polygon points="100,120 182,85 100,50 18,85" :fill="isLight ? '#f8fafc' : 'transparent'" fill-opacity="0.95" />
      <polygon points="100,120 182,85 100,50 18,85" :fill="`url(#${uid}_pad)`" :stroke="strokeColor" stroke-width="1.4" stroke-opacity="0.72" />
      <!-- 基础混凝土台阶边沿 -->
      <polygon points="28,87 108,120 108,123 28,90" fill="#cbd5e1" />
      <polygon points="108,120 172,92 172,95 108,123" fill="#94a3b8" />

      <!-- 建筑左侧正面预制舱墙体 + 竖向拼缝 -->
      <polygon points="32,53 108,85 108,117 32,85" :fill="`url(#${uid}_wallL)`" stroke="#475569" stroke-width="1.05" />
      <!-- 右侧侧面墙体 -->
      <polygon points="108,85 168,59 168,91 108,117" :fill="`url(#${uid}_wallR)`" stroke="#475569" stroke-width="1.05" />
      <!-- 底部踢脚墙裙 -->
      <polygon points="32,80 108,112 108,117 32,85" fill="#94a3b8" fill-opacity="0.5" />
      <polygon points="108,112 168,86 168,91 108,117" fill="#64748b" fill-opacity="0.55" />

      <!-- 屋顶悬挑屋檐与蓝白金属顶盖 -->
      <polygon points="100,24 174,55 108,85 28,51" fill="#1d4ed8" transform="translate(0, 3)" />
      <polygon points="100,23 174,54 108,83 28,50" :fill="`url(#${uid}_roof)`" stroke="#60a5fa" stroke-width="1.2" />
      <polyline points="28,50 108,83 174,54" fill="none" stroke="#dbeafe" stroke-width="1.6" />

      <!-- 屋顶新风空调机组与避雷针 -->
      <polygon points="90,36 122,49 104,57 72,44" fill="#ffffff" stroke="#cbd5e1" stroke-width="0.9" />
      <polygon points="72,44 104,57 104,64 72,51" fill="#e2e8f0" />
      <polygon points="104,57 122,49 122,56 104,64" fill="#cbd5e1" />
      <ellipse cx="97" cy="46" rx="7" ry="3.8" fill="#334155" stroke="#94a3b8" stroke-width="0.8" />
      <line x1="154" y1="50" x2="154" y2="27" stroke="#64748b" stroke-width="1.4" />
      <circle cx="154" cy="26" r="2" fill="#0284c7" />

      <!-- 透视观察窗内的 3 面高压 KYN28 开关柜 -->
      <polygon points="39,60 101,86 101,109 39,83" fill="#1e293b" stroke="#38bdf8" stroke-width="1.2" />
      <g>
        <!-- 1# 进线柜 -->
        <polygon points="43,64 59,70.5 59,91.5 43,85" fill="#e2e8f0" stroke="#94a3b8" stroke-width="0.8" />
        <polygon points="45,66 57,71 57,75 45,70" fill="#0284c7" fill-opacity="0.7" />
        <circle cx="48" cy="78" r="1.8" :fill="statusColor" />
        <circle cx="53.5" cy="80.5" r="1.8" fill="#ef4444" />
        <!-- 2# 计量柜 -->
        <polygon points="62,72 78,78.5 78,99.5 62,93" fill="#e2e8f0" stroke="#94a3b8" stroke-width="0.8" />
        <polygon points="64,74 76,79 76,83 64,78" fill="#0284c7" fill-opacity="0.7" />
        <circle cx="67" cy="86" r="1.8" fill="#22c55e" />
        <circle cx="72.5" cy="88.5" r="1.8" fill="#38bdf8" />
        <!-- 3# 出线柜 -->
        <polygon points="81,80 97,86.5 97,107.5 81,101" fill="#e2e8f0" stroke="#94a3b8" stroke-width="0.8" />
        <polygon points="83,82 95,87 95,91 83,86" fill="#0284c7" fill-opacity="0.7" />
        <circle cx="86" cy="94" r="1.8" fill="#22c55e" />
        <circle cx="91.5" cy="96.5" r="1.8" fill="#facc15" />
      </g>
      <!-- 玻璃窗高光反射条 -->
      <polygon points="44,62 54,66 47,86 39,83" fill="#ffffff" fill-opacity="0.22" />

      <!-- 底部黄黑安全警戒条纹 -->
      <polygon points="90,127 170,88 170,92 90,131" fill="#facc15" opacity="0.92" />
      <g stroke="#0f172a" stroke-width="2.1" opacity="0.82">
        <line x1="97" y1="125" x2="101" y2="123" />
        <line x1="109" y1="119" x2="113" y2="117" />
        <line x1="121" y1="113" x2="125" y2="111" />
        <line x1="133" y1="107" x2="137" y2="105" />
        <line x1="145" y1="101" x2="149" y2="99" />
        <line x1="157" y1="95" x2="161" y2="93" />
      </g>
      <!-- 右侧配电室安全双开门 + 观察窗 + 不锈钢把手 + 散热百叶框 + 高压警示牌 -->
      <polygon points="115,85 137,75 137,104 115,114" fill="#f1f5f9" stroke="#475569" stroke-width="1" />
      <line x1="126" y1="80" x2="126" y2="109" stroke="#64748b" stroke-width="1.1" />
      <!-- 左门观察窗与门锁把手 -->
      <polygon points="118,88 123,85.7 123,93.7 118,96" fill="#0f172a" stroke="#64748b" stroke-width="0.6" />
      <polygon points="119,89 122,87.6 122,92 119,93.4" :fill="isRunning ? '#38bdf8' : '#334155'" opacity="0.75" />
      <line x1="124.2" y1="96" x2="124.2" y2="101" stroke="#334155" stroke-width="1.3" stroke-linecap="round" />
      <line x1="127.8" y1="94.5" x2="127.8" y2="99.5" stroke="#334155" stroke-width="1.3" stroke-linecap="round" />
      <!-- framed 百叶排风窗 -->
      <polygon points="140,74 163,63.5 163,84 140,94.5" fill="#1e293b" stroke="#64748b" stroke-width="0.9" />
      <line x1="142" y1="77" x2="161" y2="68.5" stroke="#cbd5e1" stroke-width="1.4" />
      <line x1="142" y1="81.5" x2="161" y2="73" stroke="#cbd5e1" stroke-width="1.4" />
      <line x1="142" y1="86" x2="161" y2="77.5" stroke="#cbd5e1" stroke-width="1.4" />
      <line x1="142" y1="90.5" x2="161" y2="82" stroke="#cbd5e1" stroke-width="1.4" />
      <!-- 高压警告牌（黄底闪电） -->
      <polygon points="154,88 161,96.5 148,102.5" fill="#facc15" stroke="#0f172a" stroke-width="0.8" />
      <polyline points="154.2,91.5 152.8,95 155.2,94.5 153.6,98" fill="none" stroke="#0f172a" stroke-width="0.9" />

      <!-- 悬浮 HUD 信息铭牌 -->
      <rect x="14" y="122" width="172" height="29" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="27" cy="136.5" r="4" :fill="statusColor" />
      <text x="36" y="135" :fill="textColor" font-size="11" font-weight="bold">
        {{ node.name }}
      </text>
      <text x="176" y="136" :fill="strokeColor" font-size="11.5" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower) }}{{ node.props?.unit || 'kW' }}
      </text>
      <text x="36" y="146" :fill="subTextColor" font-size="8.8">
        {{ node.props?.voltage || '10kV/0.4kV' }} · {{ node.props?.temperature ?? 24 }}℃
      </text>
    </svg>

    <!-- ==================== 2. 2.5D 光伏发电阵列 (pv_array) ==================== -->
    <svg
      v-else-if="node.type === 'pv_array'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 185 145"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_pvGlass`" x1="0%" y1="0%" x2="100%" y2="100%">
          <stop offset="0%" stop-color="#0284c7" />
          <stop offset="45%" stop-color="#0369a1" />
          <stop offset="100%" stop-color="#0f2d5c" />
        </linearGradient>
        <radialGradient :id="`${uid}_sunGlow`" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#fef08a" stop-opacity="0.95" />
          <stop offset="55%" stop-color="#f59e0b" stop-opacity="0.45" />
          <stop offset="100%" stop-color="#f59e0b" stop-opacity="0" />
        </radialGradient>
      </defs>

      <!-- 地面投影底座 -->
      <polygon points="92,108 170,78 92,48 14,78" :fill="shadowColor" :fill-opacity="shadowOpacity" transform="translate(0, 5)" />
      <polygon points="92,106 168,77 92,48 16,77" :fill="isLight ? '#ffffff' : '#f59e0b'" :fill-opacity="isLight ? 0.9 : 0.08" :stroke="strokeColor" stroke-opacity="0.55" stroke-width="1.2" />

      <!-- 发光太阳与光芒线 -->
      <g transform="translate(152, 24)">
        <circle cx="0" cy="0" r="21" :fill="`url(#${uid}_sunGlow)`" />
        <g stroke="#f59e0b" stroke-width="1.4" stroke-linecap="round" opacity="0.9">
          <line x1="0" y1="-14" x2="0" y2="-11" />
          <line x1="0" y1="11" x2="0" y2="14" />
          <line x1="-14" y1="0" x2="-11" y2="0" />
          <line x1="11" y1="0" x2="14" y2="0" />
          <line x1="-10" y1="-10" x2="-8" y2="-8" />
          <line x1="8" y1="8" x2="10" y2="10" />
          <line x1="-10" y1="10" x2="-8" y2="8" />
          <line x1="8" y1="-8" x2="10" y2="-10" />
        </g>
        <circle cx="0" cy="0" r="8" fill="#fbbf24" stroke="#d97706" stroke-width="1">
          <animate v-if="isRunning" attributeName="r" values="7.5;9.2;7.5" dur="2.2s" repeatCount="indefinite" />
        </circle>
      </g>

      <!-- 后排混凝土配重块与镀锌钢架立柱 -->
      <rect x="61" y="77" width="9" height="5" rx="1" fill="#64748b" />
      <rect x="111" y="64" width="9" height="5" rx="1" fill="#64748b" />
      <line x1="65" y1="54" x2="65" y2="78" stroke="#94a3b8" stroke-width="3" />
      <line x1="115" y1="40" x2="115" y2="65" stroke="#94a3b8" stroke-width="3" />
      <!-- 后排 3D 光伏板（铝边框厚度+电池栅格） -->
      <polygon points="56,30 138,16 122,52 40,66" fill="#94a3b8" transform="translate(0, 3.5)" />
      <polygon points="56,30 138,16 122,52 40,66" :fill="`url(#${uid}_pvGlass)`" stroke="#e2e8f0" stroke-width="2" />
      <g stroke="#38bdf8" stroke-width="0.85" stroke-opacity="0.72">
        <line x1="72" y1="27" x2="56" y2="63" />
        <line x1="89" y1="24" x2="73" y2="60" />
        <line x1="105" y1="21.5" x2="89" y2="57.5" />
        <line x1="122" y1="18.5" x2="106" y2="54.5" />
        <line x1="48" y1="48" x2="130" y2="34" />
        <line x1="52" y1="39" x2="134" y2="25" stroke-opacity="0.4" />
      </g>

      <!-- 前排混凝土配重块与镀锌钢架立柱 -->
      <rect x="52" y="96" width="10" height="5.5" rx="1" fill="#64748b" />
      <rect x="104" y="85" width="10" height="5.5" rx="1" fill="#64748b" />
      <line x1="57" y1="80" x2="57" y2="97" stroke="#94a3b8" stroke-width="3.2" />
      <line x1="109" y1="68" x2="109" y2="86" stroke="#94a3b8" stroke-width="3.2" />
      <!-- 前排组串直流汇流盒与直流引出线 -->
      <path d="M 57 88 C 57 98, 72 99, 84 95" fill="none" stroke="#f59e0b" stroke-width="1.5" stroke-linecap="round" />
      <rect x="53" y="85" width="9" height="7.5" rx="1.5" fill="#f8fafc" stroke="#d97706" stroke-width="0.9" />
      <circle cx="57.5" cy="88.8" r="1.4" :fill="statusColor" />
      <!-- 前排 3D 光伏板 -->
      <polygon points="48,54 133,40 114,79 29,93" fill="#64748b" transform="translate(0, 4)" />
      <polygon points="48,54 133,40 114,79 29,93" :fill="`url(#${uid}_pvGlass)`" stroke="#f8fafc" stroke-width="2" />
      <g stroke="#7dd3fc" stroke-width="0.85" stroke-opacity="0.82">
        <line x1="65" y1="51" x2="46" y2="90" />
        <line x1="82" y1="48.5" x2="63" y2="87.5" />
        <line x1="99" y1="45.5" x2="80" y2="84.5" />
        <line x1="116" y1="42.5" x2="97" y2="81.5" />
        <line x1="38.5" y1="73.5" x2="123.5" y2="59.5" />
        <line x1="43" y1="64" x2="128" y2="50" stroke-opacity="0.45" />
        <line x1="34" y1="83" x2="119" y2="69" stroke-opacity="0.45" />
      </g>
      <!-- 玻璃斜向高光 -->
      <polygon points="56,53 74,50 58,88 40,91" fill="#ffffff" fill-opacity="0.2" />

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="12" y="112" width="161" height="29" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="25" cy="126.5" r="4" :fill="statusColor" />
      <text x="34" y="125" :fill="textColor" font-size="11" font-weight="bold">{{ node.name }}</text>
      <text x="163" y="126" :fill="strokeColor" font-size="11.5" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower) }}{{ node.props?.unit || 'kW' }}
      </text>
      <text x="34" y="136" :fill="subTextColor" font-size="8.8">
        辐照 {{ node.props?.irradiance ?? 860 }}W/m² · 日发 {{ node.props?.dailyEnergy ?? 3820 }}kWh
      </text>
    </svg>

    <!-- ==================== 3. 2.5D 风力发电机组 (wind_turbine) ==================== -->
    <svg
      v-else-if="node.type === 'wind_turbine'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 170 165"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_tower`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#f8fafc" />
          <stop offset="45%" stop-color="#e2e8f0" />
          <stop offset="100%" stop-color="#64748b" />
        </linearGradient>
        <linearGradient :id="`${uid}_blade`" x1="0%" y1="0%" x2="100%" y2="100%">
          <stop offset="0%" stop-color="#ffffff" />
          <stop offset="60%" stop-color="#e2e8f0" />
          <stop offset="100%" stop-color="#94a3b8" />
        </linearGradient>
      </defs>

      <!-- 地面圆形发光基座与检修台 -->
      <ellipse cx="85" cy="122" rx="46" ry="16" :fill="shadowColor" :fill-opacity="shadowOpacity" />
      <ellipse cx="85" cy="120" rx="40" ry="13" :fill="isLight ? '#ffffff' : '#06b6d4'" :fill-opacity="isLight ? 0.92 : 0.14" :stroke="strokeColor" stroke-width="1.4" />
      <ellipse cx="85" cy="120" rx="18" ry="6.8" fill="#e2e8f0" stroke="#64748b" stroke-width="1" />

      <!-- 3D 渐变锥形塔筒 + 法兰节环 + 航空警示色环 + 底部检修门 -->
      <polygon points="80.5,46 89.5,46 95,120 75,120" :fill="`url(#${uid}_tower)`" stroke="#64748b" stroke-width="0.9" />
      <polygon points="79,66 91,66 91.6,71 78.4,71" fill="#ef4444" fill-opacity="0.88" />
      <line x1="77.5" y1="88" x2="92.5" y2="88" stroke="#64748b" stroke-width="0.9" />
      <rect x="82.5" y="109" width="5" height="9" rx="1" fill="#475569" stroke="#94a3b8" stroke-width="0.6" />

      <!-- 立体流线型机舱 + 尾部散热栅 + 顶部测风仪 & 航标灯 -->
      <ellipse cx="97" cy="44" rx="15" ry="7.2" fill="#94a3b8" />
      <rect x="78" y="36.5" width="21" height="14" rx="5.5" fill="#ffffff" stroke="#64748b" stroke-width="0.9" />
      <line x1="103" y1="41" x2="108" y2="41" stroke="#64748b" stroke-width="1" />
      <line x1="103" y1="45" x2="108" y2="45" stroke="#64748b" stroke-width="1" />
      <line x1="94" y1="36.5" x2="94" y2="29" stroke="#64748b" stroke-width="1.3" />
      <circle cx="94" cy="28" r="2.2" fill="#ef4444">
        <animate v-if="isRunning" attributeName="opacity" values="1;0.3;1" dur="1.4s" repeatCount="indefinite" />
      </circle>

      <!-- 旋转三叶气动风轮 -->
      <g transform="translate(80, 44)">
        <g>
          <animateTransform
            v-if="isRunning"
            attributeName="transform"
            type="rotate"
            from="0 0 0"
            to="360 0 0"
            dur="2.8s"
            repeatCount="indefinite"
          />
          <path d="M -2,-5 L -4.5,-15 L -2.2,-44 L 1.2,-44 L 3.8,-14 L 1.5,-5 Z" :fill="`url(#${uid}_blade)`" stroke="#475569" stroke-width="0.8" />
          <path d="M 4.5,2 L 14,5 L 39,20.5 L 36.5,23.5 L 10,11 L 3,5 Z" :fill="`url(#${uid}_blade)`" stroke="#475569" stroke-width="0.8" />
          <path d="M -3,5 L -10,11 L -36.5,23.5 L -39,20.5 L -14,5 L -4.5,2 Z" :fill="`url(#${uid}_blade)`" stroke="#475569" stroke-width="0.8" />
          <circle cx="0" cy="0" r="7" fill="#ffffff" :stroke="strokeColor" stroke-width="2" />
          <circle cx="0" cy="0" r="3" :fill="statusColor" />
        </g>
      </g>

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="10" y="132" width="150" height="29" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="23" cy="146.5" r="4" :fill="statusColor" />
      <text x="32" y="145" :fill="textColor" font-size="11" font-weight="bold">{{ node.name }}</text>
      <text x="150" y="146" :fill="strokeColor" font-size="11.5" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower) }}{{ node.props?.unit || 'kW' }}
      </text>
      <text x="32" y="156" :fill="subTextColor" font-size="8.8">
        风速 {{ node.props?.windSpeed ?? 7.8 }}m/s · {{ node.props?.rpm ?? 18 }}rpm
      </text>
    </svg>

    <!-- ==================== 4B. 2.5D 撬装式变流储能一体舱 (bess_skid) ==================== -->
    <svg
      v-else-if="node.type === 'bess_skid'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 225 148"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_skidWhite`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#f8fafc" />
          <stop offset="100%" stop-color="#dbe2ea" />
        </linearGradient>
        <linearGradient :id="`${uid}_skidSide`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#e2e8f0" />
          <stop offset="100%" stop-color="#cbd5e1" />
        </linearGradient>
        <linearGradient :id="`${uid}_skidBase`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#475569" />
          <stop offset="100%" stop-color="#1e293b" />
        </linearGradient>
      </defs>

      <!-- 底座投影 -->
      <polygon points="10,105 128,117 216,100 105,88" :fill="shadowColor" :fill-opacity="shadowOpacity" transform="translate(0, 4)" />

      <!-- 底部共用重型钢制撬装底座 -->
      <polygon points="13,100 128,112 213,95 213,100 128,117 13,105" :fill="`url(#${uid}_skidBase)`" stroke="#334155" stroke-width="0.9" />
      <polygon points="13,100 104,84 213,95 128,112" fill="#64748b" />

      <!-- 左侧 1# 后排 PCS 变流控制柜 -->
      <g>
        <polygon points="16,30 34,27 34,101 16,99" :fill="`url(#${uid}_skidWhite)`" stroke="#475569" stroke-width="1" />
        <polygon points="34,27 48,30 48,101 34,101" :fill="`url(#${uid}_skidSide)`" stroke="#64748b" stroke-width="0.9" />
        <!-- 顶部百叶风帽与面板按钮 -->
        <polygon points="15,28 34,24.5 49,28 34,31" fill="#334155" />
        <rect x="17.5" y="30" width="15" height="6" fill="#475569" />
        <line x1="18.5" y1="32" x2="31.5" y2="32" stroke="#94a3b8" stroke-width="0.8" />
        <line x1="18.5" y1="34" x2="31.5" y2="34" stroke="#94a3b8" stroke-width="0.8" />
        <circle cx="22" cy="43" r="1.4" fill="#0284c7" />
        <circle cx="22" cy="50" r="1" :fill="statusColor" />
        <circle cx="25.5" cy="50" r="1" fill="#eab308" />
        <circle cx="29" cy="50" r="1" fill="#ef4444" />
        <circle cx="27" cy="57" r="2.2" fill="#facc15" />
        <circle cx="27" cy="57" r="1.2" fill="#dc2626" />
      </g>

      <!-- 左侧 2# 主 PCS 变流控制柜（含双侧挂空调冷机） -->
      <g>
        <!-- 正面与暗灰框架 -->
        <polygon points="44,24 72,21 72,107 44,105" :fill="`url(#${uid}_skidWhite)`" stroke="#334155" stroke-width="1.1" />
        <!-- 侧面 -->
        <polygon points="72,21 114,25 114,105 72,107" :fill="`url(#${uid}_skidSide)`" stroke="#475569" stroke-width="1" />
        <!-- 顶部散热风帽 -->
        <polygon points="43,22 72,18.5 115,23 72,27" fill="#334155" />
        <rect x="46" y="24" width="24" height="7" fill="#475569" />
        <line x1="48" y1="26.5" x2="68" y2="25.5" stroke="#cbd5e1" stroke-width="0.8" />
        <line x1="48" y1="29" x2="68" y2="28" stroke="#cbd5e1" stroke-width="0.8" />
        <!-- 侧面顶部排风格栅 -->
        <polygon points="75,24 111,27 111,33 75,30.5" fill="#475569" />
        <line x1="77" y1="26.5" x2="109" y2="29" stroke="#cbd5e1" stroke-width="0.8" />
        <line x1="77" y1="29" x2="109" y2="31.5" stroke="#cbd5e1" stroke-width="0.8" />
        <!-- 正面面板细节：蓝logo、红黄绿指示灯、急停旋钮、门锁 -->
        <circle cx="52" cy="40" r="2" fill="#2563eb" />
        <line x1="56" y1="40" x2="66" y2="39.5" stroke="#64748b" stroke-width="1" />
        <circle cx="51" cy="48" r="1.2" :fill="statusColor" />
        <circle cx="56" cy="48" r="1.2" fill="#f59e0b" />
        <circle cx="61" cy="48" r="1.2" fill="#ef4444" />
        <circle cx="53" cy="56" r="1.8" fill="#1e293b" />
        <circle cx="61" cy="56" r="2.7" fill="#facc15" />
        <circle cx="61" cy="56" r="1.5" fill="#dc2626" />
        <line x1="45" y1="68" x2="71" y2="68" stroke="#cbd5e1" stroke-width="0.9" />
        <rect x="47" y="45" width="1.8" height="6" rx="0.8" fill="#334155" />
        <rect x="47" y="79" width="1.8" height="6" rx="0.8" fill="#334155" />

        <!-- 侧面 2 台外挂式机柜空调单元 -->
        <g v-for="(ax, idx) in [76, 94]" :key="`pcs_ac_${idx}`">
          <polygon :points="`${ax},38 ${ax+12},39 ${ax+12},88 ${ax},88`" fill="#f8fafc" stroke="#475569" stroke-width="0.9" />
          <polygon :points="`${ax+12},39 ${ax+15},40.5 ${ax+15},86.5 ${ax+12},88`" fill="#cbd5e1" stroke="#475569" stroke-width="0.6" />
          <rect :x="ax+2" y="54" width="8.5" height="6" rx="0.6" fill="#334155" />
          <line :x1="ax+2" y1="57" x2="ax+10.5" y2="57" stroke="#94a3b8" stroke-width="0.6" />
          <circle :cx="ax+6.2" cy="77" r="4.2" fill="#334155" stroke="#94a3b8" stroke-width="0.7" />
          <circle :cx="ax+6.2" cy="77" r="2.6" fill="#64748b" />
          <circle :cx="ax+6.2" cy="77" r="1" fill="#e2e8f0" />
        </g>
      </g>

      <!-- 中段集装箱过渡壁与顶部液冷/风道罩壳 -->
      <polygon points="114,22 126,18 126,104 114,104" fill="#cbd5e1" stroke="#475569" stroke-width="0.9" />
      <g stroke="#94a3b8" stroke-width="1">
        <line x1="117" y1="30" x2="117" y2="100" />
        <line x1="120" y1="29" x2="120" y2="100" />
        <line x1="123" y1="28" x2="123" y2="100" />
      </g>
      <polygon points="103,14 126,17 126,32 103,29" fill="#e2e8f0" stroke="#475569" stroke-width="0.9" />

      <!-- 右侧：集装箱式电池储能舱 (4扇百叶对开门 + 外部立式锁杆 + ISO角件) -->
      <g>
        <polygon points="124,13 210,20 210,96 124,106" :fill="`url(#${uid}_skidWhite)`" stroke="#475569" stroke-width="1.15" />
        <!-- ISO 顶部四角角件 -->
        <rect x="122" y="11" width="6" height="5" fill="#cbd5e1" stroke="#475569" stroke-width="0.7" />
        <rect x="205" y="18" width="5.5" height="4.5" fill="#cbd5e1" stroke="#475569" stroke-width="0.7" />
        <!-- 顶部边缘饰条 -->
        <polygon points="124,13 210,20 210,24 124,17" fill="#cbd5e1" stroke="#64748b" stroke-width="0.6" />

        <!-- 4 扇集装箱门及百叶散热窗 -->
        <g v-for="(dx, di) in [129, 149, 169, 189]" :key="`bdoor_${di}`">
          <rect :x="dx" :y="22 + di * 1.4" width="17" :height="75 - di * 2.2" fill="#f8fafc" stroke="#64748b" stroke-width="0.8" />
          <!-- 上下两组百叶进排风栅 -->
          <g fill="#64748b">
            <rect :x="dx + 2.5" :y="45 + di * 1" width="12" height="1.5" rx="0.4" />
            <rect :x="dx + 2.5" :y="48.5 + di * 1" width="12" height="1.5" rx="0.4" />
            <rect :x="dx + 2.5" :y="52 + di * 1" width="12" height="1.5" rx="0.4" />
            <rect :x="dx + 2.5" :y="70 + di * 0.6" width="12" height="1.5" rx="0.4" />
            <rect :x="dx + 2.5" :y="73.5 + di * 0.6" width="12" height="1.5" rx="0.4" />
            <rect :x="dx + 2.5" :y="77 + di * 0.6" width="12" height="1.5" rx="0.4" />
          </g>
          <!-- 垂直锁杆与银色把手 -->
          <line :x1="dx + 14.5" :y1="21 + di * 1.4" :x2="dx + 14.5" :y2="96 - di * 1" stroke="#94a3b8" stroke-width="1.2" />
          <rect :x="dx + 12.5" :y="60 + di * 0.8" width="4" height="2.2" rx="0.6" fill="#475569" />
        </g>
        <!-- 首扇门蓝色品牌徽标 -->
        <circle cx="137.5" cy="33" r="3" fill="#1d4ed8" />
        <circle cx="137.5" cy="33" r="1.4" fill="#ffffff" fill-opacity="0.8" />
      </g>

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="14" y="117" width="197" height="28" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="27" cy="131" r="4" :fill="statusColor" />
      <text x="36" y="129.5" :fill="textColor" font-size="11" font-weight="bold">{{ node.name }}</text>
      <text x="200" y="130.5" :fill="strokeColor" font-size="11.5" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower) }}{{ node.props?.unit || 'kW' }}
      </text>
      <text x="36" y="140.5" :fill="subTextColor" font-size="8.6">
        SOC {{ node.props?.soc ?? 82 }}% · {{ node.props?.chargeMode === 'CHARGE' ? '充电' : node.props?.chargeMode === 'STANDBY' ? '待机' : '放电' }} · PCS+BESS一体撬
      </text>
    </svg>

    <!-- ==================== 4C. 堆叠式模块化储能电池塔 (stacked_battery) ==================== -->
    <svg
      v-else-if="node.type === 'stacked_battery'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 145 172"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_stkFront`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#ffffff" />
          <stop offset="10%" stop-color="#f1f5f9" />
          <stop offset="84%" stop-color="#e2e8f0" />
          <stop offset="100%" stop-color="#cbd5e1" />
        </linearGradient>
        <linearGradient :id="`${uid}_stkSide`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#cbd5e1" />
          <stop offset="100%" stop-color="#94a3b8" />
        </linearGradient>
        <linearGradient :id="`${uid}_stkTop`" x1="0%" y1="0%" x2="100%" y2="100%">
          <stop offset="0%" stop-color="#f8fafc" />
          <stop offset="100%" stop-color="#cbd5e1" />
        </linearGradient>
        <linearGradient :id="`${uid}_stkBaseDark`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#0f172a" />
          <stop offset="100%" stop-color="#334155" />
        </linearGradient>
      </defs>

      <!-- 白底强对比接地底座垫与双层环境阴影 -->
      <ellipse cx="73" cy="136.5" rx="48" ry="6.2" fill="#94a3b8" opacity="0.28" />
      <rect x="29" y="133.5" width="88" height="4" rx="2" fill="#cbd5e1" stroke="#64748b" stroke-width="0.7" />
      <rect x="33" y="134.5" width="14" height="2" rx="0.8" fill="#1e293b" opacity="0.7" />
      <rect x="87" y="134.5" width="14" height="2" rx="0.8" fill="#1e293b" opacity="0.7" />

      <!-- 底部桥拱镂空底座支架 -->
      <polygon points="100,120 113,116.5 113,131.5 100,135" :fill="`url(#${uid}_stkSide)`" stroke="#475569" stroke-width="1" stroke-linejoin="round" />
      <!-- 拱洞内部深黑散热腔与肋片 -->
      <polygon points="44,126 90,126 92.5,135 41.5,135" :fill="`url(#${uid}_stkBaseDark)`" />
      <g stroke="#64748b" stroke-width="0.95" opacity="0.85">
        <line x1="48" y1="126.8" x2="48" y2="134.5" />
        <line x1="55" y1="126.8" x2="55" y2="134.5" />
        <line x1="62" y1="126.8" x2="62" y2="134.5" />
        <line x1="69" y1="126.8" x2="69" y2="134.5" />
        <line x1="76" y1="126.8" x2="76" y2="134.5" />
        <line x1="83" y1="126.8" x2="83" y2="134.5" />
      </g>
      <!-- 前侧桥拱白框裙围 -->
      <path
        d="M33,120 L100,120 L100,135.2 L89.5,135.2 L86,127 L47,127 L43.5,135.2 L33,135.2 Z"
        :fill="`url(#${uid}_stkFront)`"
        stroke="#475569"
        stroke-width="1.05"
        stroke-linejoin="round"
      />
      <line x1="34" y1="121.2" x2="99" y2="121.2" stroke="#ffffff" stroke-width="0.9" />

      <!-- 3层堆叠式珍珠白 LFP 电池模组箱体 (由下至上) -->
      <g v-for="(topY, mIdx) in [93, 66, 39]" :key="mIdx">
        <!-- 前面板 -->
        <rect x="33" :y="topY" width="67" height="27" rx="1" :fill="`url(#${uid}_stkFront)`" stroke="#475569" stroke-width="1.05" />
        <!-- 左侧立体高光棱边 + 顶部拼接高光 -->
        <line x1="34.4" :y1="topY + 1" x2="34.4" :y2="topY + 26" stroke="#ffffff" stroke-width="1.3" opacity="0.95" />
        <line x1="34.4" :y1="topY + 1.1" x2="99" :y2="topY + 1.1" stroke="#ffffff" stroke-width="1" />
        <!-- 模块间深色卡缝阴影槽 -->
        <line x1="33.5" :y1="topY + 26.7" x2="99.5" :y2="topY + 26.7" stroke="#64748b" stroke-width="1.1" />
        <!-- 右侧 2.5D 阴影侧面板 -->
        <polygon
          :points="`100,${topY} 113,${topY - 3.5} 113,${topY + 23.5} 100,${topY + 27}`"
          :fill="`url(#${uid}_stkSide)`"
          stroke="#475569"
          stroke-width="1"
          stroke-linejoin="round"
        />
        <!-- 侧棱沉孔安装螺钉 -->
        <circle cx="96.5" :cy="topY + 3.4" r="1.1" fill="#94a3b8" stroke="#475569" stroke-width="0.55" />
        <circle cx="96.5" :cy="topY + 23.2" r="1.1" fill="#94a3b8" stroke="#475569" stroke-width="0.55" />
        <circle cx="106" :cy="topY + 1.5" r="1.1" fill="#cbd5e1" stroke="#475569" stroke-width="0.55" />
        <circle cx="106" :cy="topY + 21.2" r="1.1" fill="#cbd5e1" stroke="#475569" stroke-width="0.55" />
      </g>

      <!-- 顶部主控 BMS 机头箱体 -->
      <!-- 顶盖 2.5D 透视斜顶面（微阴灰描深边确保白底轮廓锐利） -->
      <polygon points="33,11 46,7.5 113,7.5 100,11" :fill="`url(#${uid}_stkTop)`" stroke="#475569" stroke-width="1.05" stroke-linejoin="round" />
      <!-- BMS 前面板 -->
      <rect x="33" y="11" width="67" height="28" rx="1" :fill="`url(#${uid}_stkFront)`" stroke="#475569" stroke-width="1.05" />
      <line x1="34.4" y1="12" x2="34.4" y2="38" stroke="#ffffff" stroke-width="1.3" />
      <!-- BMS 右侧 2.5D 面板 -->
      <polygon points="100,11 113,7.5 113,35.5 100,39" :fill="`url(#${uid}_stkSide)`" stroke="#475569" stroke-width="1" stroke-linejoin="round" />

      <!-- BMS 左上角红色品牌微标 -->
      <g transform="translate(37.5, 14)">
        <rect x="0" y="0" width="13.5" height="2.6" rx="1" fill="#dc2626" />
        <rect x="0" y="3.5" width="8.5" height="1.5" rx="0.7" fill="#ef4444" />
      </g>

      <!-- BMS 居中黑底玻璃 OLED 显示屏与动态环形 SOC 仪表 -->
      <rect x="51" y="17.2" width="31" height="16.2" rx="2.8" fill="#0f172a" stroke="#64748b" stroke-width="1" />
      <circle cx="54.8" cy="20.6" r="0.8" :fill="statusColor" />
      <circle cx="54.8" cy="23.6" r="0.8" fill="#38bdf8" />
      <circle cx="54.8" cy="26.6" r="0.8" fill="#38bdf8" />
      <circle cx="54.8" cy="29.6" r="0.8" :fill="isAlarmVisual ? '#ef4444' : '#64748b'" />
      <circle cx="66.5" cy="25.3" r="5.5" fill="#020617" stroke="#1e293b" stroke-width="1.7" />
      <circle
        cx="66.5"
        cy="25.3"
        r="5.5"
        fill="none"
        :stroke="isAlarmVisual ? '#ef4444' : '#38bdf8'"
        stroke-width="1.7"
        stroke-linecap="round"
        stroke-dasharray="34.56"
        :stroke-dashoffset="34.56 * (1 - Math.max(0, Math.min(100, Number(node.props?.soc ?? 100))) / 100)"
        transform="rotate(-90 66.5 25.3)"
      />
      <text x="66.5" y="26.9" fill="#f8fafc" font-size="4.6" font-weight="bold" text-anchor="middle">
        {{ Math.round(node.props?.soc ?? 100) }}%
      </text>
      <circle cx="77.5" cy="21.8" r="0.85" fill="#94a3b8" />
      <circle cx="77.5" cy="25.3" r="0.85" fill="#38bdf8" />
      <circle cx="77.5" cy="28.8" r="0.85" fill="#94a3b8" />

      <!-- 右上角凹陷接口仓：黑色(-极)与醒目橙红(+极) 90°直角 HV DC 快插 -->
      <polygon points="97.5,11.8 112.5,8 112.5,31.2 97.5,35" fill="#334155" stroke="#1e293b" stroke-width="0.8" stroke-linejoin="round" />
      <polygon points="98.5,12.5 108,10 108,29.5 98.5,32" fill="#1e293b" />
      <!-- 左上黑色(-) HV 90° 弯头快插 -->
      <path d="M99.5,11.5 L105.5,11.5 L105.5,19.8 L104,19.8 L104,23.8 L101,23.8 L101,19.8 L99.5,19.8 Z" fill="#0f172a" stroke="#64748b" stroke-width="0.55" />
      <!-- COM/CAN 圆形接口 -->
      <circle cx="109.2" cy="13.5" r="1.4" fill="#0f172a" stroke="#94a3b8" stroke-width="0.6" />
      <circle cx="109.2" cy="17.5" r="1.2" fill="#0f172a" stroke="#94a3b8" stroke-width="0.55" />
      <!-- 右下橙红(+) HV 90° 弯头快插（带锁扣微突出底沿） -->
      <path d="M105.5,19.8 L112,19.8 L112,29.5 L110.2,29.5 L110.2,34.5 L107.2,34.5 L107.2,29.5 L105.5,29.5 Z" fill="#ea580c" stroke="#9a3412" stroke-width="0.65" />
      <rect x="106.5" y="21.5" width="4.4" height="2" rx="0.5" fill="#fb923c" opacity="0.6" />

      <!-- 运行状态呼吸光条 -->
      <rect v-if="isRunning" x="42" y="119.2" width="50" height="1.5" rx="0.7" fill="#0284c7" opacity="0.8">
        <animate attributeName="opacity" values="0.35;0.95;0.35" dur="2.2s" repeatCount="indefinite" />
      </rect>

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="4" y="141" width="137" height="28" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.35" />
      <circle cx="16" cy="155" r="3.8" :fill="statusColor" />
      <text x="24" y="153.5" :fill="textColor" font-size="10.2" font-weight="bold">{{ node.name }}</text>
      <text x="132" y="154" :fill="strokeColor" font-size="10.5" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower) }}{{ node.props?.unit || 'kW' }}
      </text>
      <text x="24" y="164" :fill="subTextColor" font-size="8.2">
        SOC {{ Math.round(node.props?.soc ?? 100) }}% · {{ node.props?.chargeMode === 'CHARGE' ? '充电' : node.props?.chargeMode === 'STANDBY' ? '待机' : '放电' }} · {{ node.props?.modules || 3 }}层叠放
      </text>
    </svg>

    <!-- ==================== 4D. 工商业液冷储能一体柜 (ci_ess_cabinet) ==================== -->
    <svg
      v-else-if="node.type === 'ci_ess_cabinet'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 155 172"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_ciFront`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#f8fafc" />
          <stop offset="78%" stop-color="#eef2f6" />
          <stop offset="100%" stop-color="#dbe2ea" />
        </linearGradient>
        <linearGradient :id="`${uid}_ciSide`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#cbd5e1" />
          <stop offset="100%" stop-color="#94a3b8" />
        </linearGradient>
      </defs>

      <!-- 白底强对比接地投影与黑色重型槽钢底座 -->
      <polygon points="10,131 112,135 147,127 42,124" fill="#94a3b8" opacity="0.28" />
      <polygon points="18,125 110,129 110,134.5 18,130.5" fill="#1e293b" stroke="#0f172a" stroke-width="0.7" />
      <polygon points="110,129 138,122 138,127.5 110,134.5" fill="#334155" stroke="#0f172a" stroke-width="0.7" />

      <!-- 2.5D 顶盖冷银边缘 & 右侧面（带 HV 高压闪电三角警示牌） -->
      <polygon points="16,13 46,9.5 140,12.5 111,16" fill="#dbe2ea" stroke="#475569" stroke-width="0.95" stroke-linejoin="round" />
      <polygon points="111,16 140,12.5 140,123 111,129.5" :fill="`url(#${uid}_ciSide)`" stroke="#475569" stroke-width="1" stroke-linejoin="round" />
      <polygon points="126.5,95 132,107 121,109" fill="#facc15" stroke="#0f172a" stroke-width="0.8" />
      <polyline points="126.6,99.5 125.2,103.5 127.6,103 126,106.5" fill="none" stroke="#0f172a" stroke-width="0.95" />

      <!-- 正面黑色贯穿竖向中柱与底层背景 -->
      <polygon points="16,13 111,16 111,129.5 16,125.5" fill="#0f172a" stroke="#475569" stroke-width="1" />

      <!-- 左侧宽主门板 / 门开时外翻显露内部液冷电芯Pack -->
      <template v-if="!isDoorOpen">
        <polygon points="16,13 73,14.8 73,128 16,125.5" :fill="`url(#${uid}_ciFront)`" stroke="#475569" stroke-width="1" stroke-linejoin="round" />
        <path d="M16.5,14 L21.5,14.1 L21.5,24.5 L16.5,22.5 Z" fill="#cbd5e1" />
        <path d="M16.5,23.5 L21.5,25.5 L21.5,58 L16.5,58 Z" fill="#dc2626" />
        <rect x="65" y="75" width="4.2" height="12" rx="2" fill="#0f172a" stroke="#475569" stroke-width="0.6" />
        <circle cx="67.1" cy="79" r="0.8" fill="#cbd5e1" />

        <g>
          <rect
            v-for="idx in 7"
            :key="`led${idx}`"
            x="74.6"
            :y="22 + (idx - 1) * 3.8"
            width="2.2"
            height="1.6"
            rx="0.6"
            :fill="isAlarmVisual ? '#ef4444' : isRunning && idx <= Math.ceil((Number(node.props?.soc ?? 88) / 100) * 7) ? '#22c55e' : '#334155'"
          />
        </g>
        <circle cx="75.7" cy="56" r="2.2" fill="#dc2626" stroke="#facc15" stroke-width="0.6" />

        <polygon points="78.5,15 111,16 111,129.5 78.5,128.2" :fill="`url(#${uid}_ciFront)`" stroke="#475569" stroke-width="1" stroke-linejoin="round" />
        <rect x="80.5" y="75.5" width="4.2" height="12" rx="2" fill="#0f172a" stroke="#475569" stroke-width="0.6" />
        <circle cx="82.6" cy="79.5" r="0.8" fill="#cbd5e1" />
        <g fill="#475569" opacity="0.85">
          <rect v-for="r in 9" :key="`cg1_${r}`" x="88" :y="20 + (r - 1) * 3.3" width="17.5" height="1.5" rx="0.5" />
          <rect v-for="r in 9" :key="`cg2_${r}`" x="88" :y="53 + (r - 1) * 3.3" width="17.5" height="1.5" rx="0.5" />
          <rect v-for="r in 9" :key="`cg3_${r}`" x="88" :y="86 + (r - 1) * 3.3" width="17.5" height="1.5" rx="0.5" />
        </g>
      </template>

      <template v-else>
        <!-- 打开的左/右柜门透视侧翼 -->
        <polygon points="3,8 16,13 16,125.5 3,131" fill="#e2e8f0" stroke="#475569" stroke-width="0.9" />
        <polygon points="111,16 122,10 122,133 111,129.5" fill="#cbd5e1" stroke="#475569" stroke-width="0.9" />
        <!-- 内部深色电芯舱室：5层可点击液冷 Pack + 底部 PCS 变流模块 -->
        <polygon points="20,17 107,19.5 107,125.5 20,122.5" fill="#0f172a" stroke="#475569" stroke-width="0.8" />
        <line x1="24" y1="21" x2="24" y2="100" stroke="#dc2626" stroke-width="1.3" />
        <line x1="103" y1="21" x2="103" y2="100" stroke="#0ea5e9" stroke-width="1.4" />
        <g
          v-for="pIdx in 5"
          :key="`cip_${pIdx}`"
          style="cursor: pointer"
          @mousedown.stop
          @click.stop="triggerInspectPack(1, pIdx)"
        >
          <rect
            x="27"
            :y="21 + (pIdx - 1) * 14.5"
            width="73"
            height="12"
            rx="1"
            fill="#f1f5f9"
            :stroke="isAlarmVisual && pIdx === 2 ? '#ef4444' : '#64748b'"
            :stroke-width="isAlarmVisual && pIdx === 2 ? 1.2 : 0.7"
          />
          <rect x="29" :y="23.5 + (pIdx - 1) * 14.5" width="4.5" height="5" rx="0.6" fill="#f97316" />
          <rect x="37" :y="24.5 + (pIdx - 1) * 14.5" width="38" height="2" rx="1" fill="#cbd5e1" />
          <rect x="37" :y="24.5 + (pIdx - 1) * 14.5" :width="Math.max(4, Math.min(38, (38 * (node.props?.soc ?? 88)) / 100))" height="2" rx="1" :fill="isAlarmVisual && pIdx === 2 ? '#ef4444' : '#10b981'" />
          <circle cx="94" :cy="27 + (pIdx - 1) * 14.5" r="1.5" :fill="isAlarmVisual && pIdx === 2 ? '#ef4444' : statusColor" />
        </g>
        <!-- 底部 PCS 变流单元 -->
        <rect x="27" y="96" width="73" height="22" rx="1.2" fill="#334155" stroke="#64748b" stroke-width="0.8" />
        <rect x="32" y="101" width="16" height="8" rx="0.8" fill="#0f172a" stroke="#38bdf8" stroke-width="0.6" />
        <text x="64" y="109" fill="#94a3b8" font-size="4.6" font-weight="bold">PCS-100kW · 点击Pack查电芯</text>
      </template>

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="4" y="141" width="147" height="28" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.35" />
      <circle cx="16.5" cy="155" r="3.8" :fill="statusColor" />
      <text x="24.5" y="153.5" :fill="textColor" font-size="10.2" font-weight="bold">{{ node.name }}</text>
      <text x="142" y="154" :fill="strokeColor" font-size="10.5" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower) }}{{ node.props?.unit || 'kW' }}
      </text>
      <text x="24.5" y="164" :fill="subTextColor" font-size="8.2">
        SOC {{ Math.round(node.props?.soc ?? 88) }}% · {{ node.props?.capacity ?? 215 }}kWh工商业柜
      </text>
    </svg>

    <!-- ==================== 4E. 6门全液冷集装箱储能舱 (liquid_bess_container) ==================== -->
    <svg
      v-else-if="node.type === 'liquid_bess_container'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 235 148"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_lcFront`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#f8fafc" />
          <stop offset="100%" stop-color="#e2e8f0" />
        </linearGradient>
        <linearGradient :id="`${uid}_lcRoof`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#e2e8f0" />
          <stop offset="100%" stop-color="#cbd5e1" />
        </linearGradient>
      </defs>

      <!-- 地面投影 + 黑色箱底纵梁（带吊钩锚环） -->
      <polygon points="8,108 188,113 227,102 48,96" fill="#94a3b8" opacity="0.28" />
      <polygon points="14,104 187,109 187,114.5 14,109.5" fill="#1e293b" stroke="#0f172a" stroke-width="0.7" />
      <polygon points="187,109 221,98 221,103 187,114.5" fill="#334155" stroke="#0f172a" stroke-width="0.7" />

      <!-- 2.5D 顶棚波纹屋顶 + 右侧瓦楞端墙 -->
      <polygon points="48,14 221,19 187,29 14,24" :fill="`url(#${uid}_lcRoof)`" stroke="#475569" stroke-width="0.9" />
      <g stroke="#94a3b8" stroke-width="0.8">
        <line x1="65" y1="14.5" x2="31" y2="24.5" />
        <line x1="88" y1="15.2" x2="54" y2="25.2" />
        <line x1="111" y1="15.9" x2="77" y2="25.9" />
        <line x1="134" y1="16.5" x2="100" y2="26.5" />
        <line x1="157" y1="17.2" x2="123" y2="27.2" />
        <line x1="180" y1="17.9" x2="146" y2="27.9" />
        <line x1="203" y1="18.5" x2="169" y2="28.5" />
      </g>
      <polygon points="187,29 221,19 221,98 187,109" fill="#cbd5e1" stroke="#475569" stroke-width="0.95" />
      <g stroke="#94a3b8" stroke-width="1">
        <line x1="194" y1="27" x2="194" y2="107" />
        <line x1="201" y1="25" x2="201" y2="105" />
        <line x1="208" y1="23" x2="208" y2="102" />
        <line x1="215" y1="21" x2="215" y2="100" />
      </g>

      <!-- 顶部黑色顶梁（角落黄黑安全警示带） -->
      <polygon points="14,24 187,29 187,33 14,28" fill="#1e293b" stroke="#0f172a" stroke-width="0.7" />
      <polygon points="187,29 221,19 221,22.5 187,33" fill="#0f172a" />
      <rect x="20" y="25" width="12" height="2.2" fill="#facc15" />
      <rect x="168" y="29" width="12" height="2.2" fill="#facc15" />

      <!-- 前立面：最左冷却格栅塔 + 6扇独立带灰红斜条与圆形泄爆口的洁白仓门 -->
      <polygon points="14,28 187,33 187,109 14,104" fill="#334155" stroke="#475569" stroke-width="0.95" />
      <!-- 左端满高百叶风冷散热栅 -->
      <rect x="20" y="29.5" width="14" height="73.5" fill="#e2e8f0" stroke="#475569" stroke-width="0.7" />
      <g stroke="#334155" stroke-width="0.95">
        <line v-for="r in 14" :key="`lcg${r}`" x1="22" :y1="33 + (r - 1) * 5" x2="32" :y2="33 + (r - 1) * 5" />
      </g>

      <!-- 6扇仓门：关闭显示带灰红斜条+泄爆口门板；打开后向外翻折显露内部 6 簇可点击电池模组 -->
      <g
        v-for="idx in 6"
        :key="`lcdoor${idx}`"
        :transform="`translate(${35 + (idx - 1) * 25.2}, ${29.6 + (idx - 1) * 0.72}) skewY(1.65)`"
      >
        <template v-if="!isDoorOpen">
          <rect x="0" y="0" width="24" height="74" rx="0.5" :fill="`url(#${uid}_lcFront)`" stroke="#475569" stroke-width="0.75" />
          <polygon points="0.6,0.6 3.5,0.6 3.5,9.5 0.6,8.2" fill="#cbd5e1" />
          <polygon points="0.6,9 3.5,10.3 3.5,31 0.6,31" fill="#dc2626" />
          <template v-if="idx === 1">
            <rect x="6" y="4" width="6.5" height="6.5" fill="#f8fafc" stroke="#94a3b8" stroke-width="0.5" />
            <rect x="14.5" y="4" width="6.5" height="6.5" fill="#f8fafc" stroke="#94a3b8" stroke-width="0.5" />
          </template>
          <circle cx="13.5" cy="18.5" r="3.6" fill="#cbd5e1" stroke="#64748b" stroke-width="0.65" />
          <rect x="1.8" y="40" width="1.8" height="6.5" rx="0.6" fill="#0f172a" />
          <polygon points="13.5,63 16.3,68 10.7,68" fill="#facc15" stroke="#0f172a" stroke-width="0.45" />
        </template>
        <template v-else>
          <!-- 深黑开放舱内壁 + 5层可点击液冷 Pack -->
          <rect x="0" y="0" width="24" height="74" fill="#0f172a" stroke="#475569" stroke-width="0.75" />
          <g
            v-for="pIdx in 6"
            :key="`lcp_${idx}_${pIdx}`"
            style="cursor: pointer"
            @mousedown.stop
            @click.stop="triggerInspectPack(idx, pIdx)"
          >
            <rect
              x="2"
              :y="3 + (pIdx - 1) * 11"
              width="19"
              height="8.5"
              rx="0.6"
              fill="#f1f5f9"
              :stroke="isAlarmVisual && idx === 1 && pIdx === 2 ? '#ef4444' : '#64748b'"
              stroke-width="0.6"
            />
            <rect x="3" :y="4.8 + (pIdx - 1) * 11" width="2.2" height="4.5" fill="#f97316" />
            <circle cx="18" :cy="7.2 + (pIdx - 1) * 11" r="1.2" :fill="isAlarmVisual && idx === 1 && pIdx === 2 ? '#ef4444' : statusColor" />
          </g>
          <!-- 左铰外翻仓门薄片示意 -->
          <polygon points="-4,2 0,0 0,74 -4,76" fill="#cbd5e1" stroke="#475569" stroke-width="0.5" />
        </template>
      </g>

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="14" y="117" width="207" height="28" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.35" />
      <circle cx="27" cy="131" r="3.8" :fill="statusColor" />
      <text x="36" y="129.5" :fill="textColor" font-size="10.8" font-weight="bold">{{ node.name }}</text>
      <text x="210" y="130" :fill="strokeColor" font-size="11" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower) }}{{ node.props?.unit || 'kW' }}
      </text>
      <text x="36" y="139.5" :fill="subTextColor" font-size="8.4">
        SOC {{ Math.round(node.props?.soc ?? 85) }}% · {{ node.props?.capacity ?? 5015 }}kWh全液冷储能舱
      </text>
    </svg>

    <!-- ==================== 4F. 门挂空调式储能集装箱 (ac_bess_container) ==================== -->
    <svg
      v-else-if="node.type === 'ac_bess_container'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 230 148"
      preserveAspectRatio="xMidYMid meet"
    >
      <!-- 地面投影 + 黑钢底框与起吊环 -->
      <polygon points="8,108 186,113 223,102 45,96" fill="#94a3b8" opacity="0.28" />
      <polygon points="14,104 185,109 185,114.5 14,109.5" fill="#1e293b" stroke="#0f172a" stroke-width="0.7" />
      <polygon points="185,109 218,98 218,103 185,114.5" fill="#334155" />

      <!-- 2.5D 顶棚波纹屋顶 + 右侧墙体（带空调散热风口） -->
      <polygon points="46,14 218,19 185,29 14,24" fill="#dbe2ea" stroke="#475569" stroke-width="0.9" />
      <g stroke="#94a3b8" stroke-width="0.8">
        <line v-for="k in 7" :key="`acr${k}`" :x1="46 + k * 22" :y1="14 + k * 0.65" :x2="14 + k * 22" :y2="24 + k * 0.65" />
      </g>
      <polygon points="185,29 218,19 218,98 185,109" fill="#cbd5e1" stroke="#475569" stroke-width="0.95" />
      <rect x="204" y="28" width="8" height="9" fill="#f8fafc" stroke="#64748b" stroke-width="0.6" />
      <circle cx="208" cy="32.5" r="2.6" fill="#1e293b" />

      <!-- 顶部黑梁（黄黑警戒带）+ 四门白色集装箱主体（深黑门封胶框线） -->
      <polygon points="14,24 185,29 185,33 14,28" fill="#1e293b" />
      <polygon points="14,28 185,33 185,109 14,104" fill="#f1f5f9" stroke="#475569" stroke-width="1" />

      <!-- 4块门扇 / 门开时显现 4 组可点击电池簇模块 + 外翻门挂空调侧翼 -->
      <g transform="translate(18, 29.5) skewY(1.6)">
        <template v-if="!isDoorOpen">
          <!-- 门1（左侧控制室门：上下各一仪表窗与触摸HMI） -->
          <rect x="0" y="0" width="27" height="72" fill="#f8fafc" stroke="#1e293b" stroke-width="1.5" />
          <rect x="7" y="7" width="12" height="10" fill="#ffffff" stroke="#94a3b8" stroke-width="0.7" />
          <rect x="7" y="21" width="12" height="8" fill="#0f172a" stroke="#64748b" stroke-width="0.6" />
          <rect x="8.5" y="22.5" width="9" height="5" fill="#0ea5e9" opacity="0.8" />
          <polygon points="13.5,57 16.5,62.5 10.5,62.5" fill="#facc15" stroke="#0f172a" stroke-width="0.45" />

          <!-- 门2-3（左对开门：含红标 + 门挂1号立式空调柜） -->
          <rect x="29" y="0" width="60" height="72" fill="#f8fafc" stroke="#1e293b" stroke-width="1.5" />
          <line x1="59" y1="0" x2="59" y2="72" stroke="#1e293b" stroke-width="1.5" />
          <rect x="36" y="13" width="16" height="2.4" rx="0.8" fill="#dc2626" />
          <rect x="63" y="6" width="21" height="48" rx="1" fill="#ffffff" stroke="#475569" stroke-width="0.9" />
          <rect x="66.5" y="15" width="14" height="19" fill="#334155" />
          <g stroke="#cbd5e1" stroke-width="0.8">
            <line v-for="r in 6" :key="`ac1g${r}`" x1="67" :y1="17 + (r - 1) * 2.8" x2="80" :y2="17 + (r - 1) * 2.8" />
          </g>
          <circle cx="73.5" cy="43" r="4.8" fill="#1e293b" stroke="#64748b" stroke-width="0.7" />
          <polygon points="73.5,58 76.5,63.5 70.5,63.5" fill="#facc15" stroke="#0f172a" stroke-width="0.45" />

          <!-- 门4-5（右对开门：含门挂2号立式空调柜） -->
          <rect x="91" y="0" width="62" height="72" fill="#f8fafc" stroke="#1e293b" stroke-width="1.5" />
          <line x1="122" y1="0" x2="122" y2="72" stroke="#1e293b" stroke-width="1.5" />
          <rect x="126" y="6" width="21" height="48" rx="1" fill="#ffffff" stroke="#475569" stroke-width="0.9" />
          <rect x="129.5" y="15" width="14" height="19" fill="#334155" />
          <g stroke="#cbd5e1" stroke-width="0.8">
            <line v-for="r in 6" :key="`ac2g${r}`" x1="130" :y1="17 + (r - 1) * 2.8" x2="143" :y2="17 + (r - 1) * 2.8" />
          </g>
          <circle cx="136.5" cy="43" r="4.8" fill="#1e293b" stroke="#64748b" stroke-width="0.7" />
          <polygon points="105,58 108,63.5 102,63.5" fill="#facc15" stroke="#0f172a" stroke-width="0.45" />
          <polygon points="136.5,58 139.5,63.5 133.5,63.5" fill="#facc15" stroke="#0f172a" stroke-width="0.45" />
        </template>

        <template v-else>
          <!-- 门开态：控制舱门 + 4列内部可点击高压电池簇 -->
          <rect x="0" y="0" width="27" height="72" fill="#e2e8f0" stroke="#1e293b" stroke-width="1.2" />
          <rect x="7" y="21" width="12" height="8" fill="#0f172a" />
          <rect x="8.5" y="22.5" width="9" height="5" fill="#38bdf8" />
          <rect x="29" y="0" width="124" height="72" fill="#0f172a" stroke="#1e293b" stroke-width="1.5" />
          <g v-for="col in 4" :key="`acc${col}`">
            <g
              v-for="pIdx in 6"
              :key="`acp_${col}_${pIdx}`"
              style="cursor: pointer"
              @mousedown.stop
              @click.stop="triggerInspectPack(col, pIdx)"
            >
              <rect
                :x="32 + (col - 1) * 30"
                :y="4 + (pIdx - 1) * 11"
                width="26"
                height="8.8"
                rx="0.7"
                fill="#f1f5f9"
                :stroke="isAlarmVisual && col === 1 && pIdx === 2 ? '#ef4444' : '#64748b'"
                stroke-width="0.6"
              />
              <rect :x="33.5 + (col - 1) * 30" :y="5.8 + (pIdx - 1) * 11" width="2.6" height="4.8" fill="#f97316" />
              <circle :cx="54 + (col - 1) * 30" :cy="8.4 + (pIdx - 1) * 11" r="1.2" :fill="isAlarmVisual && col === 1 && pIdx === 2 ? '#ef4444' : statusColor" />
            </g>
          </g>
        </template>
      </g>

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="12" y="117" width="206" height="28" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.35" />
      <circle cx="25" cy="131" r="3.8" :fill="statusColor" />
      <text x="34" y="129.5" :fill="textColor" font-size="10.8" font-weight="bold">{{ node.name }}</text>
      <text x="207" y="130" :fill="strokeColor" font-size="11" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower) }}{{ node.props?.unit || 'kW' }}
      </text>
      <text x="34" y="139.5" :fill="subTextColor" font-size="8.4">
        SOC {{ Math.round(node.props?.soc ?? 79) }}% · 双挂式空调温控储能舱
      </text>
    </svg>

    <!-- ==================== 4G. 开放视窗多簇储能电池方舱 (bess_rack_container) ==================== -->
    <svg
      v-else-if="node.type === 'bess_rack_container'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 225 148"
      preserveAspectRatio="xMidYMid meet"
    >
      <!-- 地面投影 + 重型灰白工业框架方舱 -->
      <polygon points="10,111 198,104 214,96 24,102" fill="#94a3b8" opacity="0.3" />
      <!-- 左透视立柱侧边 -->
      <polygon points="14,16 28,11 28,111 14,106" fill="#cbd5e1" stroke="#475569" stroke-width="1" />
      <!-- 主方舱外框 -->
      <polygon points="28,11 206,20 206,101 28,111" fill="#e2e8f0" stroke="#475569" stroke-width="1.05" stroke-linejoin="round" />
      <!-- 顶部左右黄黑警示条与接地铜标 -->
      <rect x="37" y="14" width="22" height="3.2" fill="#facc15" stroke="#0f172a" stroke-width="0.4" />
      <rect x="176" y="21" width="18" height="2.8" fill="#facc15" stroke="#0f172a" stroke-width="0.4" />
      <circle cx="56" cy="106" r="2" fill="#22c55e" stroke="#0f172a" stroke-width="0.4" />

      <!-- 内部深色开放电池架凹仓：门开态直接点击每个电池插箱查看工况；门关态合上双开门护罩 -->
      <polygon points="34,20 183,26 183,95 34,102" fill="#0f172a" stroke="#334155" stroke-width="0.9" />
      <g v-for="col in 6" :key="`rackc${col}`">
        <g
          v-for="row in 7"
          :key="`rm${col}_${row}`"
          :style="isDoorOpen ? 'cursor: pointer' : ''"
          @mousedown="isDoorOpen ? $event.stopPropagation() : undefined"
          @click="isDoorOpen ? ($event.stopPropagation(), triggerInspectPack(col, row)) : undefined"
        >
          <rect
            :x="36 + (col - 1) * 24.4"
            :y="22 + (row - 1) * 8.1"
            width="21.5"
            height="6.4"
            rx="0.6"
            fill="#f1f5f9"
            :stroke="isAlarmVisual && col === 1 && row === 2 ? '#ef4444' : '#64748b'"
            :stroke-width="isAlarmVisual && col === 1 && row === 2 ? 0.95 : 0.45"
          />
          <rect :x="36.8 + (col - 1) * 24.4" :y="23.2 + (row - 1) * 8.1" width="2.4" height="3.8" fill="#f97316" />
          <rect :x="42 + (col - 1) * 24.4" :y="23.2 + (row - 1) * 8.1" width="9" height="4" rx="0.4" fill="#ffffff" />
        </g>
        <!-- 底部高压控制盒 -->
        <rect
          :x="36 + (col - 1) * 24.4"
          :y="80.5 - (col - 1) * 0.5"
          width="21.5"
          height="11.5"
          rx="0.6"
          fill="#e2e8f0"
          stroke="#64748b"
          stroke-width="0.55"
        />
        <rect :x="37.5 + (col - 1) * 24.4" :y="86 - (col - 1) * 0.5" width="3" height="4.2" fill="#f97316" />
        <circle :cx="48 + (col - 1) * 24.4" :cy="85 - (col - 1) * 0.5" r="1.4" :fill="statusColor" />
      </g>

      <!-- 关门时覆盖的保护双开门与透视小窗 -->
      <template v-if="!isDoorOpen">
        <polygon points="34,20 108.5,23 108.5,98.5 34,102" fill="#f1f5f9" fill-opacity="0.96" stroke="#475569" stroke-width="0.95" />
        <polygon points="108.5,23 183,26 183,95 108.5,98.5" fill="#e2e8f0" fill-opacity="0.96" stroke="#475569" stroke-width="0.95" />
        <rect x="64" y="34" width="16" height="34" rx="1" fill="#0f172a" fill-opacity="0.68" stroke="#64748b" stroke-width="0.7" />
        <rect x="136" y="37" width="16" height="32" rx="1" fill="#0f172a" fill-opacity="0.68" stroke="#64748b" stroke-width="0.7" />
        <rect x="104" y="54" width="2.2" height="12" rx="0.8" fill="#0f172a" />
        <rect x="111" y="54" width="2.2" height="12" rx="0.8" fill="#0f172a" />
      </template>

      <!-- 右侧电气控制立柱区：红色「非气勿入」警示牌 + 大急停 + 高压箱 -->
      <rect x="187" y="29" width="14" height="5.5" rx="0.6" fill="#dc2626" />
      <text x="194" y="33.2" fill="#ffffff" font-size="3.4" font-weight="bold" text-anchor="middle">非气勿入</text>
      <circle cx="195.5" cy="40" r="3.2" fill="#dc2626" stroke="#991b1b" stroke-width="0.6" />
      <rect x="188.5" y="49" width="12.5" height="22" rx="0.8" fill="#f8fafc" stroke="#64748b" stroke-width="0.7" />
      <polygon points="194.8,54 198,60 191.5,60" fill="#facc15" stroke="#0f172a" stroke-width="0.5" />
      <rect x="189.5" y="75" width="10.5" height="11" rx="0.8" fill="#f1f5f9" stroke="#64748b" stroke-width="0.7" />

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="14" y="117" width="197" height="28" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.35" />
      <circle cx="27" cy="131" r="3.8" :fill="statusColor" />
      <text x="36" y="129.5" :fill="textColor" font-size="10.8" font-weight="bold">{{ node.name }}</text>
      <text x="200" y="130" :fill="strokeColor" font-size="11" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower) }}{{ node.props?.unit || 'kW' }}
      </text>
      <text x="36" y="139.5" :fill="subTextColor" font-size="8.4">
        SOC {{ Math.round(node.props?.soc ?? 84) }}% · {{ node.props?.clusters ?? 6 }}簇开放电池方舱
      </text>
    </svg>

    <!-- ==================== 4H. 单簇液冷储能电池架 (battery_rack) ==================== -->
    <svg
      v-else-if="node.type === 'battery_rack'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 135 180"
      preserveAspectRatio="xMidYMid meet"
    >
      <!-- 地面投影 + 四角螺栓地脚支架 -->
      <ellipse cx="70" cy="144" rx="44" ry="5.5" fill="#94a3b8" opacity="0.3" />
      <!-- 左侧 2.5D 机架灰白钢板侧壁 -->
      <polygon points="22,15 44,10 44,142 22,135" fill="#cbd5e1" stroke="#475569" stroke-width="0.95" stroke-linejoin="round" />
      <line x1="33" y1="12.5" x2="33" y2="138" stroke="#94a3b8" stroke-width="0.6" />
      <!-- 地脚底耳 -->
      <path d="M20,134 L25,134 L25,137 L18,137 Z M41,141 L50,141 L50,144 L39,144 Z M105,139 L114,139 L114,142 L103,142 Z" fill="#94a3b8" stroke="#475569" stroke-width="0.6" />

      <!-- 开放式前框架（银灰内壁+深灰腔底） -->
      <polygon points="44,10 112,12 112,140 44,142" fill="#e2e8f0" stroke="#475569" stroke-width="1" />
      <rect x="46.5" y="13" width="63" height="124" fill="#334155" stroke="#475569" stroke-width="0.7" />

      <!-- 顶部高压控制盒（绿灯、液晶屏、蓝色隔离开关旋钮、右红黑端子） -->
      <rect x="48.5" y="15" width="54" height="11" rx="0.8" fill="#f1f5f9" stroke="#64748b" stroke-width="0.6" />
      <circle cx="62" cy="18.2" r="1.1" fill="#22c55e" />
      <circle cx="65.5" cy="18.2" r="1.1" fill="#22c55e" />
      <rect x="61" y="21" width="6" height="2.4" fill="#0f172a" />
      <ellipse cx="75" cy="20.5" rx="4.2" ry="2.2" fill="#2563eb" stroke="#1e3a8a" stroke-width="0.5" />
      <rect x="92" y="15.8" width="2.2" height="5.5" fill="#dc2626" />
      <rect x="95.5" y="16.5" width="2.2" height="5" fill="#0f172a" />

      <!-- 左侧垂直 Red(+) / Black(-) 高压直流总线管线 -->
      <line x1="48.5" y1="20" x2="48.5" y2="128" stroke="#dc2626" stroke-width="1.3" />
      <line x1="50.5" y1="24" x2="50.5" y2="132" stroke="#0f172a" stroke-width="1.1" />

      <!-- 8层液冷储能电池插箱 Pack（可独立点击查看电芯温度/电压/SOC，带红黑端子、橙色MSD、高压三角、黑管线） -->
      <g
        v-for="idx in 8"
        :key="`bpack${idx}`"
        :style="isDoorOpen ? 'cursor: pointer' : ''"
        @mousedown="isDoorOpen ? $event.stopPropagation() : undefined"
        @click="isDoorOpen ? ($event.stopPropagation(), triggerInspectPack(1, idx)) : undefined"
      >
        <rect
          x="52"
          :y="27.5 + (idx - 1) * 13.5"
          width="50.5"
          height="11.2"
          rx="0.7"
          fill="#f8fafc"
          :stroke="isAlarmVisual && idx === 2 ? '#ef4444' : '#475569'"
          :stroke-width="isAlarmVisual && idx === 2 ? 1.15 : 0.65"
        />
        <rect x="52.5" :y="29.5 + (idx - 1) * 13.5" width="4.2" height="2" fill="#0f172a" />
        <rect x="52.5" :y="32.2 + (idx - 1) * 13.5" width="4.2" height="2" fill="#dc2626" />
        <rect x="58" :y="30 + (idx - 1) * 13.5" width="3.8" height="3.2" rx="0.5" fill="#f97316" />
        <rect x="58.5" :y="34.2 + (idx - 1) * 13.5" width="3" height="2.6" fill="#1e293b" />
        <polygon
          :points="`74,${29.5 + (idx - 1) * 13.5} 76.2,${33.5 + (idx - 1) * 13.5} 71.8,${33.5 + (idx - 1) * 13.5}`"
          fill="#facc15"
          stroke="#0f172a"
          stroke-width="0.35"
        />
        <line x1="65" :y1="36.5 + (idx - 1) * 13.5" x2="94" :y2="36.5 + (idx - 1) * 13.5" stroke="#1e293b" stroke-width="0.9" />
      </g>

      <!-- 右侧垂直液冷供水(橙红)与回水(钴蓝)集分主管路 -->
      <line x1="104.8" y1="20" x2="104.8" y2="134" stroke="#2563eb" stroke-width="1.8" stroke-linecap="round" />
      <line x1="107.6" y1="20" x2="107.6" y2="134" stroke="#ea580c" stroke-width="2.1" stroke-linecap="round" />

      <!-- 机架柜门：开门时翻折于左侧铰链；关门时为带半透明暗色视窗与通风冲孔网的前门 -->
      <g v-if="isDoorOpen">
        <polygon points="31,14 44,10 44,142 31,146" fill="#e2e8f0" fill-opacity="0.92" stroke="#475569" stroke-width="0.9" />
        <polygon points="34,24 41,22 41,126 34,129" fill="#0f172a" fill-opacity="0.28" stroke="#64748b" stroke-width="0.6" />
      </g>
      <g v-else>
        <polygon points="44,10 112,12 112,140 44,142" fill="#f1f5f9" fill-opacity="0.92" stroke="#475569" stroke-width="1.1" />
        <rect x="52" y="20" width="52" height="92" rx="2" fill="#0f172a" fill-opacity="0.56" stroke="#64748b" stroke-width="0.9" />
        <g stroke="#475569" stroke-width="1" opacity="0.85">
          <line v-for="v in 5" :key="`rk_v${v}`" x1="56" :y1="118 + (v - 1) * 3.5" x2="100" :y2="118 + (v - 1) * 3.5" />
        </g>
        <rect x="106" y="68" width="2.8" height="14" rx="1" fill="#0f172a" />
      </g>

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="3" y="149" width="129" height="28" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.35" />
      <circle cx="15" cy="163" r="3.8" :fill="statusColor" />
      <text x="23" y="161.5" :fill="textColor" font-size="10" font-weight="bold">{{ node.name }}</text>
      <text x="124" y="162" :fill="strokeColor" font-size="10.2" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower) }}{{ node.props?.unit || 'kW' }}
      </text>
      <text x="23" y="172" :fill="subTextColor" font-size="8">
        SOC {{ Math.round(node.props?.soc ?? 91) }}% · {{ node.props?.voltage || '1331.2V' }} · 8层液冷簇
      </text>
    </svg>

    <!-- ==================== 4I. LFP 方形铝壳储能电芯 (lfp_cell) ==================== -->
    <svg
      v-else-if="node.type === 'lfp_cell'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 140 152"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_cellBody`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#4e61e2" />
          <stop offset="55%" stop-color="#3646b8" />
          <stop offset="100%" stop-color="#273493" />
        </linearGradient>
        <linearGradient :id="`${uid}_cellSide`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#586ce8" />
          <stop offset="100%" stop-color="#2e3ca8" />
        </linearGradient>
      </defs>

      <!-- 地面投影 -->
      <ellipse cx="70" cy="112" rx="44" ry="8" fill="#94a3b8" opacity="0.32" />

      <!-- 2.5D 钴蓝绝缘膜方壳单体电芯主体 -->
      <!-- 左侧厚实 2.5D 窄立面 -->
      <polygon points="34,27 52,37 52,113 34,99" :fill="`url(#${uid}_cellSide)`" stroke="#1e293b" stroke-width="1" stroke-linejoin="round" />
      <line x1="39" y1="30" x2="39" y2="103" stroke="#6376f2" stroke-width="0.9" opacity="0.7" />
      <!-- 右宽正立面 -->
      <polygon points="52,37 106,20 106,94 52,113" :fill="`url(#${uid}_cellBody)`" stroke="#1e293b" stroke-width="1" stroke-linejoin="round" />

      <!-- 深炭黑顶部盖板底座 -->
      <polygon points="34,27 88,11 106,20 52,37" fill="#1e293b" stroke="#0f172a" stroke-width="1" stroke-linejoin="round" />
      <polygon points="34,27 52,37 52,39.5 34,29.5" fill="#334155" />
      <polygon points="52,37 106,20 106,22.5 52,39.5" fill="#0f172a" />

      <!-- 顶盖三件套：左金色正极柱(+) · 居中银白色防爆阀 · 右银灰负极柱(-) -->
      <!-- 左侧黄铜/金色正极极柱 -->
      <ellipse cx="52" cy="27.5" rx="6.2" ry="3.2" fill="#d97706" stroke="#facc15" stroke-width="0.9" />
      <ellipse cx="52" cy="26.8" rx="2.6" ry="1.3" fill="#94a3b8" />
      <!-- 正极符号微标 -->
      <text x="58.5" y="45" fill="#fde047" font-size="8" font-weight="bold">+</text>
      <!-- 居中银白色长圆防爆阀 -->
      <g transform="translate(70, 22) rotate(-17)">
        <rect x="-5" y="-2.2" width="10" height="4.4" rx="2.2" fill="#e2e8f0" stroke="#64748b" stroke-width="0.6" />
        <line x1="-2.5" y1="0" x2="2.5" y2="0" stroke="#94a3b8" stroke-width="0.6" />
      </g>
      <!-- 右侧银灰负极极柱 -->
      <ellipse cx="88" cy="16.8" rx="6.2" ry="3.2" fill="#64748b" stroke="#cbd5e1" stroke-width="0.9" />
      <ellipse cx="88" cy="16.2" rx="2.6" ry="1.3" fill="#1e293b" />
      <text x="95" y="34" fill="#cbd5e1" font-size="9" font-weight="bold">−</text>

      <!-- 电芯侧面白色简洁电量指示丝印与电压标识（点击可查看单电芯详情） -->
      <g
        transform="translate(78, 66) rotate(-18)"
        style="cursor: pointer"
        @mousedown.stop
        @click.stop="triggerInspectPack(1, 1)"
      >
        <rect x="-15" y="-6" width="30" height="11" rx="2" fill="#0f172a" fill-opacity="0.35" stroke="#93c5fd" stroke-width="0.6" />
        <text x="0" y="1.5" fill="#f8fafc" font-size="6.2" font-weight="bold" text-anchor="middle">
          {{ node.props?.voltage || '3.28V' }} · {{ Math.round(node.props?.soc ?? 95) }}%
        </text>
      </g>

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="6" y="119" width="128" height="28" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.35" />
      <circle cx="18" cy="133" r="3.8" :fill="statusColor" />
      <text x="26" y="131.5" :fill="textColor" font-size="10.2" font-weight="bold">{{ node.name }}</text>
      <text x="125" y="132" :fill="strokeColor" font-size="10.2" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower) }}{{ node.props?.unit || 'kW' }}
      </text>
      <text x="26" y="141.5" :fill="subTextColor" font-size="8.2">
        {{ node.props?.voltage || '3.28V' }} · SOC {{ Math.round(node.props?.soc ?? 95) }}% · LFP方壳电芯
      </text>
    </svg>

    <!-- ==================== 5. 2.5D 立体双枪充电桩 (ev_charger) ==================== -->
    <svg
      v-else-if="node.type === 'ev_charger'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 185 152"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_pileFront`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#f8fafc" />
          <stop offset="55%" stop-color="#e8edf3" />
          <stop offset="100%" stop-color="#cbd5e1" />
        </linearGradient>
        <linearGradient :id="`${uid}_pileSide`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#cbd5e1" />
          <stop offset="100%" stop-color="#94a3b8" />
        </linearGradient>
        <linearGradient :id="`${uid}_pileTop`" x1="0%" y1="0%" x2="100%" y2="100%">
          <stop offset="0%" stop-color="#c084fc" />
          <stop offset="100%" stop-color="#7c3aed" />
        </linearGradient>
      </defs>

      <!-- 地面水泥基座与防撞护栏投影 -->
      <ellipse cx="92" cy="111" rx="48" ry="13" :fill="shadowColor" :fill-opacity="shadowOpacity" />
      <polygon points="56,104 92,116 128,104 92,92" fill="#e2e8f0" stroke="#94a3b8" stroke-width="1.2" />
      <polygon points="56,104 92,116 92,121 56,109" fill="#cbd5e1" />
      <polygon points="92,116 128,104 128,109 92,121" fill="#94a3b8" />

      <!-- 左右黄黑防撞立柱 -->
      <rect x="44" y="84" width="5" height="22" rx="2" fill="#f59e0b" stroke="#0f172a" stroke-width="0.6" />
      <rect x="44" y="90" width="5" height="4" fill="#0f172a" />
      <rect x="136" y="82" width="5" height="22" rx="2" fill="#f59e0b" stroke="#0f172a" stroke-width="0.6" />
      <rect x="136" y="88" width="5" height="4" fill="#0f172a" />

      <!-- 左侧挂枪电缆与充电枪头 -->
      <path d="M 67 60 C 42 64, 42 101, 57 96" fill="none" stroke="#334155" stroke-width="4.8" stroke-linecap="round" />
      <path d="M 67 60 C 42 64, 42 101, 57 96" fill="none" :stroke="strokeColor" stroke-width="1.8" stroke-linecap="round" />
      <rect x="61" y="54" width="7" height="14" rx="2" fill="#64748b" stroke="#94a3b8" stroke-width="0.9" />
      <path d="M 54 56 L 62 56 L 62 63 L 57 67" fill="none" stroke="#a855f7" stroke-width="3.2" stroke-linecap="round" />

      <!-- 右侧挂枪电缆与充电枪头 -->
      <path d="M 118 58 C 142 64, 142 99, 127 94" fill="none" stroke="#334155" stroke-width="4.8" stroke-linecap="round" />
      <path d="M 118 58 C 142 64, 142 99, 127 94" fill="none" :stroke="strokeColor" stroke-width="1.8" stroke-linecap="round" />
      <rect x="116" y="52" width="7" height="14" rx="2" fill="#64748b" stroke="#94a3b8" stroke-width="0.9" />
      <path d="M 130 54 L 122 54 L 122 61 L 127 65" fill="none" stroke="#a855f7" stroke-width="3.2" stroke-linecap="round" />

      <!-- 2.5D 充电桩主机立柱与侧面灯带 -->
      <polygon points="67,22 102,22 102,106 67,106" :fill="`url(#${uid}_pileFront)`" stroke="#475569" stroke-width="1.05" />
      <polygon points="102,22 117,16 117,98 102,106" :fill="`url(#${uid}_pileSide)`" stroke="#475569" stroke-width="1.05" />
      <polygon points="82,16 117,16 102,22 67,22" :fill="`url(#${uid}_pileTop)`" stroke="#7c3aed" stroke-width="1.05" />
      <rect x="100.5" y="25" width="2" height="72" rx="1" :fill="strokeColor" fill-opacity="0.72" />
      <!-- 操作面板框 -->
      <rect x="70" y="31" width="29" height="40" rx="3" fill="#1e293b" stroke="#64748b" stroke-width="0.9" />

      <!-- 顶部呼吸状态灯带 -->
      <rect x="70" y="24" width="29" height="4.5" rx="2" :fill="statusColor">
        <animate v-if="isRunning" attributeName="opacity" values="1;0.35;1" dur="1.5s" repeatCount="indefinite" />
      </rect>

      <!-- 正面触摸屏 + 动态闪电图标 + 电量条 -->
      <rect x="72.5" y="33.5" width="24" height="22" rx="2.5" fill="#071327" stroke="#38bdf8" stroke-width="1.1" />
      <path d="M 86 35.5 L 80.5 42.5 L 85 42.5 L 82.5 49 L 89.5 40.5 L 85 40.5 Z" fill="#fde047">
        <animate v-if="isRunning" attributeName="opacity" values="1;0.4;1" dur="1.2s" repeatCount="indefinite" />
      </path>
      <rect x="75" y="51" width="19" height="2.4" rx="1" fill="#1e293b" />
      <rect x="75" y="51" width="14" height="2.4" rx="1" fill="#4ade80" />

      <!-- 刷卡区 & 急停按钮 & 下部百叶散热格栅 -->
      <circle cx="80" cy="63" r="3.2" fill="#38bdf8" />
      <circle cx="91" cy="63" r="2.7" fill="#ef4444" stroke="#ffffff" stroke-width="0.6" />
      <line x1="73" y1="76" x2="96" y2="76" stroke="#64748b" stroke-width="1.5" />
      <line x1="73" y1="81" x2="96" y2="81" stroke="#64748b" stroke-width="1.5" />
      <line x1="73" y1="86" x2="96" y2="86" stroke="#64748b" stroke-width="1.5" />
      <line x1="73" y1="91" x2="96" y2="91" stroke="#64748b" stroke-width="1.5" />

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="12" y="120" width="161" height="29" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="25" cy="134.5" r="4" :fill="statusColor" />
      <text x="34" y="133" :fill="textColor" font-size="11" font-weight="bold">{{ node.name }}</text>
      <text x="163" y="134" :fill="strokeColor" font-size="11.5" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower) }}{{ node.props?.unit || 'kW' }}
      </text>
      <text x="34" y="144" :fill="subTextColor" font-size="8.8">
        在充 {{ node.props?.activeGuns ?? 6 }}/{{ node.props?.totalGuns ?? 8 }} 枪 · 直流快充桩
      </text>
    </svg>

    <!-- ==================== 6. 2.5D 空气源热泵机组 (heat_pump) ==================== -->
    <svg
      v-else-if="node.type === 'heat_pump'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 200 152"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_hpTop`" x1="0%" y1="0%" x2="100%" y2="100%">
          <stop offset="0%" stop-color="#f87171" />
          <stop offset="100%" stop-color="#dc2626" />
        </linearGradient>
        <linearGradient :id="`${uid}_hpBody`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#f8fafc" />
          <stop offset="100%" stop-color="#dbe2ea" />
        </linearGradient>
      </defs>

      <!-- 2.5D 槽钢底座 -->
      <polygon points="100,118 184,84 100,50 16,84" :fill="shadowColor" :fill-opacity="shadowOpacity" transform="translate(0, 6)" />
      <polygon points="100,116 182,83 100,50 18,83" :fill="isLight ? '#f8fafc' : '#ef4444'" :fill-opacity="isLight ? 0.95 : 0.1" :stroke="strokeColor" stroke-width="1.35" />

      <!-- 热泵 3D 工业主机箱体 -->
      <polygon points="34,46 116,80 116,109 34,75" :fill="`url(#${uid}_hpBody)`" stroke="#475569" stroke-width="1.05" />
      <polygon points="116,80 162,62 162,91 116,109" fill="#cbd5e1" stroke="#475569" stroke-width="1.05" />
      <polygon points="80,28 162,62 116,80 34,46" :fill="`url(#${uid}_hpTop)`" stroke="#b91c1c" stroke-width="1.05" />

      <!-- 顶面 2.5D 喇叭口风机筒 #1 & #2 + 4叶轴流风扇 -->
      <g transform="translate(75, 45) scale(1, 0.56)">
        <circle cx="0" cy="0" r="15.5" fill="#e2e8f0" stroke="#ffffff" stroke-width="1.8" />
        <circle cx="0" cy="0" r="12" fill="#1e293b" stroke="#64748b" stroke-width="0.9" />
        <g>
          <animateTransform v-if="isRunning" attributeName="transform" type="rotate" from="0 0 0" to="360 0 0" dur="1.3s" repeatCount="indefinite" />
          <path d="M 0,0 Q 5,-4 11,-2 Q 9,4 0,0 Z" fill="#fca5a5" />
          <path d="M 0,0 Q 4,5 2,11 Q -4,9 0,0 Z" fill="#fca5a5" />
          <path d="M 0,0 Q -5,4 -11,2 Q -9,-4 0,0 Z" fill="#fca5a5" />
          <path d="M 0,0 Q -4,-5 -2,-11 Q 4,-9 0,0 Z" fill="#fca5a5" />
          <circle cx="0" cy="0" r="3.2" fill="#f8fafc" />
        </g>
      </g>
      <g transform="translate(116, 61) scale(1, 0.56)">
        <circle cx="0" cy="0" r="15.5" fill="#e2e8f0" stroke="#ffffff" stroke-width="1.8" />
        <circle cx="0" cy="0" r="12" fill="#1e293b" stroke="#64748b" stroke-width="0.9" />
        <g>
          <animateTransform v-if="isRunning" attributeName="transform" type="rotate" from="0 0 0" to="360 0 0" dur="1.3s" repeatCount="indefinite" />
          <path d="M 0,0 Q 5,-4 11,-2 Q 9,4 0,0 Z" fill="#fca5a5" />
          <path d="M 0,0 Q 4,5 2,11 Q -4,9 0,0 Z" fill="#fca5a5" />
          <path d="M 0,0 Q -5,4 -11,2 Q -9,-4 0,0 Z" fill="#fca5a5" />
          <path d="M 0,0 Q -4,-5 -2,-11 Q 4,-9 0,0 Z" fill="#fca5a5" />
          <circle cx="0" cy="0" r="3.2" fill="#f8fafc" />
        </g>
      </g>

      <!-- 正面密集铝翅片换热器格栅（暗槽背景+金属翅片）+ 智能控温屏 + 侧翼供回水铜管接口 -->
      <polygon points="39,55 83,73 83,93 39,75" fill="#1e293b" stroke="#64748b" stroke-width="0.95" />
      <g stroke="#cbd5e1" stroke-width="1.15">
        <line x1="41" y1="59.5" x2="81" y2="75.8" />
        <line x1="41" y1="63.5" x2="81" y2="79.8" />
        <line x1="41" y1="67.5" x2="81" y2="83.8" />
        <line x1="41" y1="71.5" x2="81" y2="87.8" />
      </g>
      <polygon points="87.5,74.5 111.5,84.5 111.5,104 87.5,94" fill="#f8fafc" stroke="#64748b" stroke-width="0.9" />
      <polygon points="90.5,78 108.5,85.5 108.5,93.5 90.5,86" fill="#0f172a" stroke="#0284c7" stroke-width="0.7" />
      <text
        x="99.5"
        y="87.5"
        fill="#38bdf8"
        font-size="4.8"
        font-weight="bold"
        text-anchor="middle"
        transform="rotate(22 99.5 87.5)"
      >
        {{ formatNum(node.props?.outletTemp ?? node.props?.supplyTemp ?? 48.2, 0) }}℃
      </text>
      <circle cx="95" cy="94" r="1.9" :fill="statusColor" />
      <!-- 右侧冷媒/水循环紫铜接口短管（上红色供热 / 下蓝色回水） -->
      <path d="M 114,83 L 122,86.5 L 122,89.5 L 114,86 Z" fill="#b45309" stroke="#78350f" stroke-width="0.6" />
      <rect x="120.5" y="85.8" width="3.5" height="4.2" rx="1" fill="#ef4444" />
      <path d="M 114,91 L 122,94.5 L 122,97.5 L 114,94 Z" fill="#b45309" stroke="#78350f" stroke-width="0.6" />
      <rect x="120.5" y="93.8" width="3.5" height="4.2" rx="1" fill="#0ea5e9" />

      <!-- 右侧红色供水管 / 蓝色回水管 + 法兰接头 -->
      <line x1="150" y1="74" x2="174" y2="65" stroke="#fb7185" stroke-width="4.2" stroke-linecap="round" />
      <circle cx="155" cy="72" r="2.8" fill="#cbd5e1" />
      <line x1="150" y1="84" x2="174" y2="75" stroke="#38bdf8" stroke-width="4.2" stroke-linecap="round" />
      <circle cx="155" cy="82" r="2.8" fill="#cbd5e1" />

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="10" y="119" width="180" height="30" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="23" cy="134" r="4" :fill="statusColor" />
      <text x="32" y="132" :fill="textColor" font-size="11" font-weight="bold">{{ node.name }}</text>
      <text x="180" y="133" :fill="strokeColor" font-size="11.5" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower) }}{{ node.props?.unit || 'kW' }}
      </text>
      <text x="32" y="143" :fill="isLight ? '#dc2626' : '#fca5a5'" font-size="8.8">
        COP {{ node.props?.cop ?? 3.85 }} · 供{{ node.props?.supplyTemp ?? 49 }}℃ / 回{{ node.props?.returnTemp ?? 41 }}℃
      </text>
    </svg>

    <!-- ==================== 7B. 2.5D 油浸式电力变压器 (oil_transformer) ==================== -->
    <svg
      v-else-if="node.type === 'oil_transformer'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 175 155"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_oilTank`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#e2e8f0" />
          <stop offset="55%" stop-color="#cbd5e1" />
          <stop offset="100%" stop-color="#94a3b8" />
        </linearGradient>
        <linearGradient :id="`${uid}_oilDrum`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#f8fafc" />
          <stop offset="50%" stop-color="#cbd5e1" />
          <stop offset="100%" stop-color="#64748b" />
        </linearGradient>
      </defs>

      <!-- 底座投影与两条槽钢安装支脚 -->
      <ellipse cx="86" cy="112" rx="56" ry="12" :fill="shadowColor" :fill-opacity="shadowOpacity" />
      <polygon points="62,107 72,104 79,112 69,115" fill="#94a3b8" stroke="#64748b" stroke-width="0.8" />
      <polygon points="103,95 113,92 120,100 110,103" fill="#94a3b8" stroke="#64748b" stroke-width="0.8" />

      <!-- 右上角圆柱形储油柜（油枕）支架、油位计及瓦斯连通弯管 -->
      <polygon points="122,42 126,42 126,75 122,78" fill="#64748b" />
      <polygon points="109,34 114,34 114,55 109,55" fill="#94a3b8" />
      <!-- 油枕弯管 -->
      <path d="M 103 55 C 103 44, 114 43, 120 39" fill="none" stroke="#64748b" stroke-width="4" stroke-linecap="round" />
      <path d="M 103 55 C 103 44, 114 43, 120 39" fill="none" stroke="#cbd5e1" stroke-width="2" stroke-linecap="round" />
      <!-- 圆柱形储油柜桶身与圆形螺栓端盖 + 垂直油位计 -->
      <ellipse cx="109" cy="25" rx="11" ry="13" fill="#94a3b8" stroke="#64748b" stroke-width="0.9" />
      <polygon points="109,12 139,17 139,43 109,38" :fill="`url(#${uid}_oilDrum)`" stroke="#64748b" stroke-width="0.9" />
      <ellipse cx="139" cy="30" rx="12" ry="13.5" fill="#e2e8f0" stroke="#64748b" stroke-width="1" />
      <rect x="137.5" y="21" width="3" height="17" rx="1.2" fill="#f8fafc" stroke="#475569" stroke-width="0.7" />
      <rect x="138" y="27" width="2" height="10" rx="0.8" fill="#0284c7" />

      <!-- 变压器主油箱（左侧短面 + 正面长面 + 顶部螺栓盖板） -->
      <polygon points="36,54 55,64 55,103 36,92" fill="#cbd5e1" stroke="#64748b" stroke-width="1" />
      <polygon points="55,64 126,48 126,88 55,103" :fill="`url(#${uid}_oilTank)`" stroke="#64748b" stroke-width="1" />
      <polygon points="33,53 106,39 128,48 55,63" fill="#f1f5f9" stroke="#64748b" stroke-width="1.1" />

      <!-- 左侧端面波纹散热片组 (5片) -->
      <g fill="#cbd5e1" stroke="#64748b" stroke-width="0.7">
        <polygon v-for="lx in [33, 37, 41, 45, 49]" :key="`olf_${lx}`" :points="`${lx},${59 + (lx-33)*0.35} ${lx+3},${61 + (lx-33)*0.35} ${lx+3},${86 + (lx-33)*0.35} ${lx},${84 + (lx-33)*0.35}`" />
      </g>

      <!-- 正面高密度垂直波纹油箱散热片阵列 (12片) + 中心小铭牌 -->
      <g>
        <rect
          v-for="fi in 12"
          :key="`orf_${fi}`"
          :x="54 + fi * 5.2"
          :y="61.5 - fi * 1.1"
          width="3.2"
          height="29"
          rx="0.6"
          :fill="fi % 2 === 0 ? '#f8fafc' : '#94a3b8'"
          stroke="#475569"
          stroke-width="0.6"
        />
        <rect x="85" y="61" width="9" height="6.5" rx="0.8" fill="#e2e8f0" stroke="#475569" stroke-width="0.6" />
      </g>

      <!-- 左下角红色放油阀门 + 铭牌 + 右下高压闪电警示牌 -->
      <rect x="44" y="96" width="6" height="3.2" fill="#64748b" />
      <circle cx="44.5" cy="93.5" r="2.6" fill="#dc2626" stroke="#7f1d1d" stroke-width="0.7" />
      <rect x="58" y="98" width="9" height="5" rx="0.6" fill="#f8fafc" stroke="#f59e0b" stroke-width="0.7" />
      <polygon points="113,86 119,93 107,95" fill="#facc15" stroke="#0f172a" stroke-width="0.6" />
      <text x="113" y="93.2" fill="#0f172a" font-size="5" font-weight="bold" text-anchor="middle">⚡</text>

      <!-- 后排 3 支高大棕色波纹高压瓷套管 (HV Bushings) -->
      <g v-for="(hx, hi) in [56, 75, 94]" :key="`ohv_${hi}`">
        <rect :x="hx - 2.6" :y="26 - hi * 1.8" width="5.2" height="23" rx="1.5" fill="#451a03" />
        <ellipse v-for="ry in [31, 36, 41, 46]" :key="`ohd_${hi}_${ry}`" :cx="hx" :cy="ry - hi * 1.8" rx="4.5" ry="1.6" fill="#78350f" stroke="#290f02" stroke-width="0.5" />
        <path :d="`M ${hx - 2.2} ${26 - hi * 1.8} L ${hx} ${21 - hi * 1.8} L ${hx + 2.2} ${26 - hi * 1.8} Z`" fill="#cbd5e1" stroke="#64748b" stroke-width="0.6" />
        <rect :x="hx - 1.3" :y="16 - hi * 1.8" width="2.6" height="5" fill="#94a3b8" stroke="#475569" stroke-width="0.5" />
      </g>

      <!-- 前排 4 支低压瓷套管 + 四孔铝排端子板 (LV Bushings: A, B, C, N) -->
      <g v-for="(lx, li) in [63, 74, 85, 96]" :key="`olv_${li}`">
        <rect :x="lx - 2" :y="45 - li * 1.5" width="4" height="12" rx="1" fill="#451a03" />
        <ellipse :cx="lx" :cy="50 - li * 1.5" rx="3.5" ry="1.3" fill="#78350f" />
        <ellipse :cx="lx" :cy="54 - li * 1.5" rx="3.8" ry="1.4" fill="#78350f" />
        <rect :x="lx - 0.8" :y="39 - li * 1.5" width="1.6" height="6" fill="#94a3b8" />
        <rect :x="lx - 2.2" :y="34 - li * 1.5" width="4.4" height="5.2" rx="0.6" fill="#e2e8f0" stroke="#475569" stroke-width="0.6" />
      </g>

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="8" y="121" width="159" height="29" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="21" cy="135.5" r="4" :fill="statusColor" />
      <text x="29" y="134" :fill="textColor" font-size="11" font-weight="bold">{{ node.name }}</text>
      <text x="157" y="135" :fill="strokeColor" font-size="11" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower) }}{{ node.props?.unit || 'kVA' }}
      </text>
      <text x="29" y="145" :fill="subTextColor" font-size="8.6">
        {{ node.props?.voltage || '10/0.4kV' }} · 负载 {{ node.props?.loadRate ?? 65 }}% · 油温 {{ node.props?.oilTemp ?? 56 }}℃
      </text>
    </svg>

    <!-- ==================== 8B. 2.5D 4P 漏电保护断路器 (rccb) ==================== -->
    <svg
      v-else-if="node.type === 'rccb'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 150 162"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_rccbFace`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#ffffff" />
          <stop offset="65%" stop-color="#f1f5f9" />
          <stop offset="100%" stop-color="#e2e8f0" />
        </linearGradient>
        <linearGradient :id="`${uid}_rccbSide`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#cbd5e1" />
          <stop offset="100%" stop-color="#94a3b8" />
        </linearGradient>
        <linearGradient :id="`${uid}_rccbLever`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#475569" />
          <stop offset="100%" stop-color="#1e293b" />
        </linearGradient>
      </defs>

      <!-- 底座投影 -->
      <ellipse cx="76" cy="122" rx="48" ry="10" :fill="shadowColor" :fill-opacity="shadowOpacity" />

      <!-- 顶部黄色 DIN 导轨安装锁定卡扣 -->
      <path d="M 48,18 L 48,11 L 57,11 L 57,18 Z" fill="#facc15" stroke="#a16207" stroke-width="0.9" />
      <path d="M 88,18 L 88,11 L 97,11 L 97,18 Z" fill="#facc15" stroke="#a16207" stroke-width="0.9" />

      <!-- 左侧 2.5D 壳体厚度面 -->
      <polygon points="24,22 34,17 34,114 24,119" :fill="`url(#${uid}_rccbSide)`" stroke="#64748b" stroke-width="0.9" />
      <polygon points="22,42 32,42 32,96 22,92" fill="#cbd5e1" stroke="#64748b" stroke-width="0.9" />

      <!-- 上部 4 极接线端子台 (N, 1, 3, 5) -->
      <rect x="34" y="17" width="88" height="26" rx="2.5" :fill="`url(#${uid}_rccbFace)`" stroke="#94a3b8" stroke-width="1" />
      <g stroke="#cbd5e1" stroke-width="0.9">
        <line x1="56" y1="17" x2="56" y2="43" />
        <line x1="78" y1="17" x2="78" y2="43" />
        <line x1="100" y1="17" x2="100" y2="43" />
      </g>
      <!-- 顶部 4 颗螺丝端子孔 + N 蓝色标识 -->
      <text x="36.5" y="27" fill="#1d4ed8" font-size="7.5" font-weight="bold">N</text>
      <g v-for="(tx, i) in [45, 67, 89, 111]" :key="`rt_${i}`">
        <circle :cx="tx" cy="31" r="6" fill="#475569" stroke="#94a3b8" stroke-width="0.9" />
        <circle :cx="tx" cy="31" r="3.4" fill="#cbd5e1" />
        <line :x1="tx - 2.2" y1="31" x2="tx + 2.2" y2="31" stroke="#334155" stroke-width="1" />
        <line :x1="tx" y1="28.8" x2="tx" y2="33.2" stroke="#334155" stroke-width="1" />
      </g>

      <!-- 下部 4 极接线端子台 (N, 2, 4, 6) -->
      <rect x="34" y="95" width="88" height="24" rx="2.5" :fill="`url(#${uid}_rccbFace)`" stroke="#94a3b8" stroke-width="1" />
      <g stroke="#cbd5e1" stroke-width="0.9">
        <line x1="56" y1="95" x2="56" y2="119" />
        <line x1="78" y1="95" x2="78" y2="119" />
        <line x1="100" y1="95" x2="100" y2="119" />
      </g>
      <text x="36.5" y="116" fill="#1d4ed8" font-size="7.5" font-weight="bold">N</text>
      <g v-for="(bx, i) in [45, 67, 89, 111]" :key="`rb_${i}`">
        <circle :cx="bx" cy="107" r="6" fill="#475569" stroke="#94a3b8" stroke-width="0.9" />
        <circle :cx="bx" cy="107" r="3.4" fill="#cbd5e1" />
        <line :x1="bx - 2.2" y1="107" x2="bx + 2.2" y2="107" stroke="#334155" stroke-width="1" />
        <line :x1="bx" y1="104.8" x2="bx" y2="109.2" stroke="#334155" stroke-width="1" />
      </g>

      <!-- 前凸式机构面板 -->
      <rect x="32" y="42" width="93" height="54" rx="3" :fill="`url(#${uid}_rccbFace)`" stroke="#64748b" stroke-width="1.1" />
      <!-- 横向装饰分割槽 -->
      <line x1="33" y1="69" x2="124" y2="69" stroke="#cbd5e1" stroke-width="1.1" />
      <!-- 施耐德风格绿色品牌条与型号印刷 -->
      <rect x="65" y="48" width="53" height="4" rx="1" fill="#16a34a" />
      <text x="65" y="61" fill="#0f172a" font-size="7.5" font-weight="bold">iID 4P · RCCB</text>
      <text x="118" y="61" fill="#16a34a" font-size="7" font-weight="bold" text-anchor="end">
        IΔn {{ node.props?.tripThreshold ?? 30 }}mA
      </text>

      <!-- 白色立体 T 测试按钮 -->
      <rect x="41" y="54" width="16" height="9" rx="1.8" fill="#cbd5e1" transform="translate(0, 1.5)" />
      <rect x="41" y="53" width="16" height="9" rx="1.8" fill="#ffffff" stroke="#94a3b8" stroke-width="0.8" />
      <text x="49" y="60" fill="#334155" font-size="7.2" font-weight="bold" text-anchor="middle">T</text>

      <!-- 左下角操作手柄槽 + 状态视窗 (I.ON / O.OFF / TRIP) + 拨片手柄 -->
      <rect x="38" y="72" width="22" height="22" rx="4" fill="#cbd5e1" stroke="#64748b" stroke-width="0.9" />
      <!-- 状态指示窗 -->
      <rect
        x="40.5"
        y="74"
        width="17"
        height="7"
        rx="1.5"
        :fill="isAlarmVisual ? '#f59e0b' : isRunning ? '#dc2626' : '#16a34a'"
      />
      <text x="49" y="79.5" fill="#ffffff" font-size="5.6" font-weight="bold" text-anchor="middle">
        {{ isAlarmVisual ? 'TRIP' : isRunning ? 'I.ON' : 'O.OFF' }}
      </text>
      <!-- 拨动手柄（合闸朝上、分闸朝下、脱扣居中） -->
      <g v-if="isRunning">
        <rect x="42" y="78" width="14" height="5.5" rx="2" :fill="`url(#${uid}_rccbLever)`" stroke="#0f172a" stroke-width="0.6" />
      </g>
      <g v-else-if="isAlarmVisual">
        <rect x="42" y="83" width="14" height="5.5" rx="2" fill="#dc2626" stroke="#7f1d1d" stroke-width="0.6" />
      </g>
      <g v-else>
        <rect x="42" y="88" width="14" height="5.5" rx="2" :fill="`url(#${uid}_rccbLever)`" stroke="#0f172a" stroke-width="0.6" />
      </g>

      <!-- 右侧漏电监测指示灯与额定参数 -->
      <circle cx="114" cy="83" r="3.2" :fill="statusColor">
        <animate v-if="isAlarmVisual" attributeName="opacity" values="1;0.25;1" dur="0.7s" repeatCount="indefinite" />
      </circle>
      <text x="106" y="85.5" fill="#475569" font-size="7.2" font-weight="bold" text-anchor="end">
        In {{ node.props?.ratedCurrent ?? 63 }}A
      </text>

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="8" y="128" width="134" height="29" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="21" cy="142.5" r="4" :fill="statusColor" />
      <text x="29" y="141" :fill="textColor" font-size="10.5" font-weight="bold">{{ node.name }}</text>
      <text x="133" y="142" :fill="strokeColor" font-size="10.5" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.residualCurrent ?? 2.4) }}mA
      </text>
      <text x="29" y="152" :fill="subTextColor" font-size="8.6">
        {{ isAlarmVisual ? '漏电脱扣' : isRunning ? '合闸导通' : '分闸断开' }} · {{ formatNum(node.props?.current ?? 38.5) }}A
      </text>
    </svg>

    <!-- ==================== 8C. 2.5D 10kV 手车式高压真空断路器 (vcb_breaker) ==================== -->
    <svg
      v-else-if="node.type === 'vcb_breaker'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 186 172"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_vcbEpoxy`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#8c4a43" />
          <stop offset="45%" stop-color="#5c2824" />
          <stop offset="100%" stop-color="#321311" />
        </linearGradient>
        <linearGradient :id="`${uid}_vcbFace`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#f1f5f9" />
          <stop offset="100%" stop-color="#cbd5e1" />
        </linearGradient>
        <linearGradient :id="`${uid}_vcbChassis`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#e2e8f0" />
          <stop offset="50%" stop-color="#94a3b8" />
          <stop offset="100%" stop-color="#475569" />
        </linearGradient>
      </defs>

      <!-- 底座投影 -->
      <ellipse cx="94" cy="130" rx="70" ry="10" :fill="shadowColor" :fill-opacity="shadowOpacity" />

      <!-- 左侧：环氧树脂固封极柱 + 上下梅花触头导电臂 -->
      <!-- 上触臂 + 银色梅花触头 -->
      <rect x="20" y="34" width="22" height="11" rx="2" :fill="`url(#${uid}_vcbEpoxy)`" />
      <rect x="13" y="32.5" width="9" height="14" rx="2" fill="#e2e8f0" stroke="#475569" stroke-width="0.9" />
      <line x1="16" y1="33" x2="16" y2="46" stroke="#64748b" stroke-width="0.8" />
      <line x1="19" y1="33" x2="19" y2="46" stroke="#64748b" stroke-width="0.8" />
      <!-- 下触臂 + 银色梅花触头 -->
      <rect x="20" y="74" width="22" height="11" rx="2" :fill="`url(#${uid}_vcbEpoxy)`" />
      <rect x="13" y="72.5" width="9" height="14" rx="2" fill="#e2e8f0" stroke="#475569" stroke-width="0.9" />
      <line x1="16" y1="73" x2="16" y2="86" stroke="#64748b" stroke-width="0.8" />
      <line x1="19" y1="73" x2="19" y2="86" stroke="#64748b" stroke-width="0.8" />
      <!-- 垂直固封极柱筒身 -->
      <rect x="35" y="25" width="21" height="86" rx="4" :fill="`url(#${uid}_vcbEpoxy)`" stroke="#2d110f" stroke-width="0.9" />
      <line x1="35" y1="54" x2="56" y2="54" stroke="#2d110f" stroke-width="1" />
      <line x1="35" y1="64" x2="56" y2="64" stroke="#2d110f" stroke-width="1" />
      <rect x="18" y="96" width="26" height="13" rx="1.5" fill="#94a3b8" stroke="#475569" stroke-width="0.8" />

      <!-- 顶部后背金属护板 + 铭牌 + 波纹管二次航空插头 -->
      <rect x="54" y="16" width="111" height="26" fill="#475569" stroke="#64748b" stroke-width="1" />
      <rect x="58" y="20" width="24" height="13" rx="1" fill="#f8fafc" />
      <line x1="60" y1="24" x2="78" y2="24" stroke="#475569" stroke-width="1" />
      <line x1="60" y1="28" x2="74" y2="28" stroke="#64748b" stroke-width="1" />
      <!-- 二次线波纹软管 -->
      <path d="M 85 40 C 78 21, 101 14, 118 22" fill="none" stroke="#1e293b" stroke-width="7.5" stroke-linecap="round" />
      <path d="M 85 40 C 78 21, 101 14, 118 22" fill="none" stroke="#64748b" stroke-width="5.5" stroke-dasharray="2 2.2" />
      <!-- 重载矩形航空插头座与锁扣 -->
      <polygon points="116,13 152,18 148,34 112,29" fill="#94a3b8" stroke="#cbd5e1" stroke-width="0.9" />
      <rect x="128" y="16" width="16" height="8" rx="1.5" fill="#475569" stroke="#94a3b8" stroke-width="0.7" />

      <!-- 中央与右侧：银灰断路器框架 + 珍珠白操动机构面板 -->
      <rect x="54" y="38" width="111" height="80" rx="2.5" fill="#94a3b8" stroke="#64748b" stroke-width="1" />
      <rect x="74" y="42" width="79" height="72" rx="2" :fill="`url(#${uid}_vcbFace)`" stroke="#94a3b8" stroke-width="1" />
      <!-- 机构面板竖向分格线 -->
      <line x1="99" y1="43" x2="99" y2="113" stroke="#94a3b8" stroke-width="0.8" />
      <line x1="126" y1="43" x2="126" y2="113" stroke="#94a3b8" stroke-width="0.8" />

      <!-- 面板左栏：分合闸状态窗 + 储能指示 + 计数器 + 高压警示 -->
      <rect
        x="82"
        y="48"
        width="11"
        height="8"
        rx="1.2"
        :fill="isAlarmVisual ? '#ef4444' : isRunning ? '#dc2626' : '#16a34a'"
      />
      <text x="87.5" y="54" fill="#ffffff" font-size="6.5" font-weight="bold" text-anchor="middle">
        {{ isRunning ? '合' : '分' }}
      </text>
      <!-- 弹簧储能指示窗 -->
      <rect
        x="82"
        y="63"
        width="11"
        height="7.5"
        rx="1.2"
        :fill="node.props?.springCharged !== false ? '#facc15' : '#94a3b8'"
        stroke="#475569"
        stroke-width="0.5"
      />
      <!-- 动作计数器小窗 -->
      <rect x="81" y="78" width="13" height="7" rx="1" fill="#0f172a" />
      <text x="87.5" y="83.5" fill="#e2e8f0" font-size="5.5" font-family="monospace" text-anchor="middle">
        {{ String(node.props?.operations ?? 128).padStart(4, '0') }}
      </text>
      <!-- 高压危险三角标识 -->
      <polygon points="87.5,95 93,105 82,105" fill="#fef08a" stroke="#dc2626" stroke-width="1" />
      <text x="87.5" y="103.5" fill="#dc2626" font-size="6" font-weight="bold" text-anchor="middle">⚡</text>

      <!-- 面板中栏：绿色合闸按钮 (I) + 红色分闸按钮 (O) + 铭牌刻线 -->
      <rect x="103" y="48" width="9.5" height="9" rx="1.2" fill="#16a34a" stroke="#14532d" stroke-width="0.7" />
      <text x="107.8" y="54.8" fill="#ffffff" font-size="6.5" font-weight="bold" text-anchor="middle">I</text>
      <rect x="114.5" y="48" width="9.5" height="9" rx="1.2" fill="#dc2626" stroke="#7f1d1d" stroke-width="0.7" />
      <text x="119.3" y="54.8" fill="#ffffff" font-size="6.5" font-weight="bold" text-anchor="middle">O</text>
      <text x="113.5" y="73" fill="#334155" font-size="5.8" font-weight="bold" text-anchor="middle">VS1-12</text>
      <line x1="103" y1="80" x2="123" y2="80" stroke="#94a3b8" stroke-width="0.8" />
      <line x1="103" y1="85" x2="121" y2="85" stroke="#94a3b8" stroke-width="0.8" />
      <line x1="103" y1="90" x2="119" y2="90" stroke="#94a3b8" stroke-width="0.8" />

      <!-- 面板右栏：手动储能摇把竖槽 -->
      <rect x="135" y="61" width="7" height="44" rx="3.5" fill="#0f172a" stroke="#64748b" stroke-width="0.7" />
      <rect x="136.5" y="65" width="4" height="32" rx="2" fill="#475569" />

      <!-- 底部：拉丝不锈钢推进底盘车 + 滚轮 + 摇进丝杠插孔 + 联锁拉手 -->
      <rect x="42" y="117" width="126" height="12" rx="2" :fill="`url(#${uid}_vcbChassis)`" stroke="#475569" stroke-width="1" />
      <!-- 左右滚轮 -->
      <circle cx="48" cy="126" r="4.5" fill="#64748b" stroke="#e2e8f0" stroke-width="0.9" />
      <circle cx="64" cy="126" r="4.5" fill="#64748b" stroke="#e2e8f0" stroke-width="0.9" />
      <!-- 左右U型推拉解锁把手 -->
      <rect x="75" y="120" width="17" height="4.5" rx="2" fill="#e2e8f0" stroke="#334155" stroke-width="0.7" />
      <rect x="137" y="120" width="17" height="4.5" rx="2" fill="#e2e8f0" stroke="#334155" stroke-width="0.7" />
      <!-- 中央手车摇进摇出丝杠孔 -->
      <circle cx="114" cy="123" r="5" fill="#1e293b" stroke="#f8fafc" stroke-width="1" />
      <circle cx="114" cy="123" r="2.2" fill="#94a3b8" />

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="8" y="136" width="170" height="30" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="21" cy="151" r="4" :fill="statusColor" />
      <text x="30" y="149" :fill="textColor" font-size="11" font-weight="bold">{{ node.name }}</text>
      <text x="169" y="150" :fill="strokeColor" font-size="11" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.current ?? 420.5) }}{{ node.props?.unit || 'A' }}
      </text>
      <text x="30" y="160" :fill="subTextColor" font-size="8.6">
        {{ node.props?.voltage || '10kV' }} · {{ isAlarmVisual ? '故障跳闸' : isRunning ? '合闸' : '分闸' }} · {{ node.props?.truckPosition === 'TEST' ? '试验位' : '工作位' }}
      </text>
    </svg>

    <!-- ==================== 8D. 2.5D 10kV 中置式成套高压开关柜列 (hv_switchgear) ==================== -->
    <svg
      v-else-if="node.type === 'hv_switchgear'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 240 154"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_swgFrame`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#e2e8f0" />
          <stop offset="100%" stop-color="#cbd5e1" />
        </linearGradient>
        <linearGradient :id="`${uid}_swgDoor`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#f8fafc" />
          <stop offset="55%" stop-color="#eef2f6" />
          <stop offset="100%" stop-color="#dde4ee" />
        </linearGradient>
        <linearGradient :id="`${uid}_swgSide`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#cbd5e1" />
          <stop offset="100%" stop-color="#94a3b8" />
        </linearGradient>
        <linearGradient :id="`${uid}_swgHeader`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#1e293b" />
          <stop offset="100%" stop-color="#0f172a" />
        </linearGradient>
      </defs>

      <!-- 白底清晰接触阴影与工业槽钢底座阴影 -->
      <polygon points="5,107 34,116.5 232,107.5 206,100" fill="#94a3b8" opacity="0.28" />
      <polygon points="10,104 34,113.5 227,105.5 227,108 34,116 10,106.5" fill="#1e293b" />

      <!-- 左侧 2.5D 银灰钢板侧壁 + 顶部母线盖板边沿 -->
      <polygon points="10,17 34,11 34,113.5 10,104.5" :fill="`url(#${uid}_swgSide)`" stroke="#475569" stroke-width="1" stroke-linejoin="round" />
      <line x1="22" y1="14" x2="22" y2="109" stroke="#64748b" stroke-width="0.7" opacity="0.75" />
      <!-- 顶部银灰吊装顶沿 + 黑色眉板折边 -->
      <polygon points="27,12.5 34,11 34,17 27,18.2" fill="#0f172a" stroke="#334155" stroke-width="0.7" />
      <polygon points="16,15.5 34,11 226,15.5 208,19.5" fill="#cbd5e1" stroke="#475569" stroke-width="0.8" />

      <!-- 5面连排开关柜（G1 隔离PT / G2 进线 / G3 计量 / G4 出线 / G5 出线），温和建筑透视保证门板细节与外框在白底锐利呈现 -->
      <g
        v-for="bay in [
          { x1: 34, w: 39, yTop: 11, scaleY: 1.0, skew: 1.4, tag: 'G1 PT', hasWindow: false, hasEstop: false },
          { x1: 73, w: 38.5, yTop: 12, scaleY: 0.985, skew: 1.4, tag: 'G2 进线', hasWindow: false, hasEstop: true },
          { x1: 111.5, w: 38, yTop: 13, scaleY: 0.97, skew: 1.4, tag: 'G3 计量', hasWindow: true, hasEstop: false },
          { x1: 149.5, w: 37.5, yTop: 14, scaleY: 0.955, skew: 1.4, tag: 'G4 出线', hasWindow: false, hasEstop: true },
          { x1: 187, w: 37, yTop: 15, scaleY: 0.94, skew: 1.4, tag: 'G5 出线', hasWindow: false, hasEstop: true }
        ]"
        :key="bay.tag"
        :transform="`translate(${bay.x1}, ${bay.yTop}) skewY(${bay.skew}) scale(1, ${bay.scaleY})`"
      >
        <!-- 黑色悬挑顶部眉板 -->
        <rect x="0" y="0" :width="bay.w" height="6.2" :fill="`url(#${uid}_swgHeader)`" stroke="#0f172a" stroke-width="0.6" />
        <text :x="bay.w / 2" y="4.5" fill="#f8fafc" font-size="4.4" font-weight="bold" text-anchor="middle">
          {{ bay.tag }}
        </text>

        <!-- 深灰柜体外壳边框（白底强制构筑双色反差） -->
        <rect x="0" y="6.2" :width="bay.w" height="96.5" :fill="`url(#${uid}_swgFrame)`" stroke="#475569" stroke-width="0.95" />

        <!-- 三段式珍珠白高反差凸起门板（上仪表室 / 中断路器室 / 下电缆室） -->
        <rect x="1.8" y="7.8" :width="bay.w - 3.6" height="25.5" rx="0.6" :fill="`url(#${uid}_swgDoor)`" stroke="#64748b" stroke-width="0.7" />
        <rect x="1.8" y="34.8" :width="bay.w - 3.6" height="39.5" rx="0.6" :fill="`url(#${uid}_swgDoor)`" stroke="#64748b" stroke-width="0.7" />
        <rect x="1.8" y="75.8" :width="bay.w - 3.6" height="25.2" rx="0.6" :fill="`url(#${uid}_swgDoor)`" stroke="#64748b" stroke-width="0.7" />

        <!-- 左侧黑色门铰链 & 右侧黑色开门把手 -->
        <g fill="#0f172a">
          <rect x="0.8" y="11" width="2" height="3" rx="0.4" />
          <rect x="0.8" y="25" width="2" height="3" rx="0.4" />
          <rect x="0.8" y="40" width="2" height="3.2" rx="0.4" />
          <rect x="0.8" y="62" width="2" height="3.2" rx="0.4" />
          <rect x="0.8" y="81" width="2" height="3.2" rx="0.4" />
          <rect x="0.8" y="94" width="2" height="3.2" rx="0.4" />
          <rect :x="bay.w - 4.1" y="14" width="1.7" height="10" rx="0.6" />
          <rect :x="bay.w - 4.1" y="46" width="1.7" height="14" rx="0.6" />
          <rect :x="bay.w - 4.1" y="81" width="1.7" height="11" rx="0.6" />
        </g>

        <!-- 上室：G3 透明计量窗 vs 综保屏+红黄绿指示灯+触摸表 -->
        <template v-if="bay.hasWindow">
          <rect x="7" y="10.2" width="21.5" height="9" rx="1.2" fill="#94a3b8" stroke="#475569" stroke-width="0.7" />
          <rect x="8.5" y="11.4" width="18.5" height="6.6" rx="0.8" fill="#1e293b" opacity="0.75" />
          <rect x="10.5" y="12.5" width="8" height="3" fill="#38bdf8" opacity="0.45" />
          <circle cx="12.5" cy="22" r="1.15" fill="#facc15" />
          <circle cx="17.5" cy="22" r="1.15" fill="#ef4444" />
          <circle cx="22.5" cy="22" r="1.15" :fill="statusColor" />
        </template>
        <template v-else>
          <rect x="5.8" y="9.8" width="9.5" height="10.5" rx="1" fill="#0f172a" stroke="#475569" stroke-width="0.5" />
          <line x1="7.3" y1="12.4" x2="13.5" y2="12.4" stroke="#38bdf8" stroke-width="0.9" />
          <rect x="7.3" y="14.5" width="4.5" height="1.2" fill="#64748b" />
          <circle cx="19.5" cy="11.8" r="1.15" :fill="isAlarmVisual ? '#ef4444' : '#facc15'" />
          <circle cx="24" cy="11.8" r="1.15" fill="#ef4444" />
          <circle cx="28.5" cy="11.8" r="1.15" :fill="isRunning ? '#22c55e' : '#64748b'" />
          <circle cx="19.5" cy="16.5" r="1.15" fill="#38bdf8" />
          <circle cx="24" cy="16.5" r="1.15" fill="#facc15" />
          <circle cx="28.5" cy="16.5" r="1.15" fill="#22c55e" />
        </template>
        <rect x="11" y="25" width="13.5" height="5.8" rx="0.8" fill="#0f172a" stroke="#64748b" stroke-width="0.5" />
        <rect x="12.5" y="26.3" width="10.5" height="3.2" fill="#0ea5e9" opacity="0.7" />

        <!-- 中室：一次模拟图牌 + 急停按钮 + 4x3交错冲孔百叶矩阵 + 锁孔 + 高压警告标 -->
        <rect x="13" y="36.5" width="9.5" height="9" rx="0.8" fill="#e2e8f0" stroke="#64748b" stroke-width="0.55" />
        <line x1="17.8" y1="37.8" x2="17.8" y2="44.2" stroke="#dc2626" stroke-width="1" />
        <rect v-if="bay.hasEstop" x="15" y="47" width="5.5" height="3.2" rx="0.6" fill="#facc15" stroke="#ca8a04" stroke-width="0.3" />
        <circle v-if="bay.hasEstop" cx="17.8" cy="48.6" r="1.25" fill="#dc2626" />
        <g fill="#0f172a">
          <template v-for="r in 3" :key="`mg${r}`">
            <rect
              v-for="c in 4"
              :key="`mc${c}`"
              :x="9 + (c - 1) * 4.6 + (r % 2 === 0 ? 0.8 : 0)"
              :y="52.5 + (r - 1) * 3.1"
              width="3.6"
              height="1.6"
              rx="0.8"
            />
          </template>
        </g>
        <circle cx="17.8" cy="66.5" r="1.7" fill="#334155" stroke="#64748b" stroke-width="0.6" />
        <polygon points="27.5,64 31,69 24,69" fill="#facc15" stroke="#0f172a" stroke-width="0.45" />
        <rect x="24.5" y="70" width="5.8" height="2.6" rx="0.4" fill="#dc2626" />

        <!-- 下室（电缆室）：4x3 冲孔百叶矩阵 + 锁孔 + 红标 -->
        <g fill="#0f172a">
          <template v-for="r in 3" :key="`lg${r}`">
            <rect
              v-for="c in 4"
              :key="`lc${c}`"
              :x="9 + (c - 1) * 4.6 + (r % 2 === 0 ? 0.8 : 0)"
              :y="80.5 + (r - 1) * 3.1"
              width="3.6"
              height="1.6"
              rx="0.8"
            />
          </template>
        </g>
        <circle cx="17.8" cy="95" r="1.5" fill="#334155" stroke="#64748b" stroke-width="0.55" />
        <rect x="24.5" y="77.2" width="5.2" height="2.4" rx="0.4" fill="#ef4444" />
      </g>

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="14" y="121" width="212" height="29" rx="14.5" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="27" cy="135.5" r="4" :fill="statusColor" />
      <text x="36" y="134" :fill="textColor" font-size="11" font-weight="bold">{{ node.name }}</text>
      <text x="215" y="135" :fill="strokeColor" font-size="11" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.current ?? 840.5) }}A
      </text>
      <text x="36" y="145" :fill="subTextColor" font-size="8.6">
        {{ node.props?.voltage || '10kV' }} · {{ node.props?.cabinets || 5 }}面中置柜 · {{ formatNum(node.props?.activePower) }}{{ node.props?.unit || 'kW' }}
      </text>
    </svg>

    <!-- ==================== 9. 3D 金属母线排 - 水平 (busbar) ==================== -->
    <g v-else-if="node.type === 'busbar'">
      <defs>
        <linearGradient :id="`${uid}_bus`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#fef9c3" />
          <stop offset="28%" :stop-color="strokeColor" />
          <stop offset="75%" :stop-color="strokeColor" />
          <stop offset="100%" stop-color="#713f12" />
        </linearGradient>
      </defs>
      <!-- 立体投影 -->
      <rect x="8" y="11" :width="Math.max(20, w - 12)" :height="Math.max(10, h - 14)" rx="5" :fill="shadowColor" :fill-opacity="shadowOpacity" />
      <!-- 3D 铜排主体 -->
      <rect x="4" y="6" :width="Math.max(20, w - 8)" :height="Math.max(12, h - 12)" rx="6" :fill="`url(#${uid}_bus)`" stroke="#f59e0b" stroke-width="1.2" />
      <!-- 顶面镜面高光带 -->
      <rect x="10" y="8" :width="Math.max(12, w - 20)" height="3" rx="1.5" fill="#ffffff" fill-opacity="0.55" />
      <!-- 绝缘子支撑卡扣与固定螺栓 -->
      <rect x="28" y="3" width="12" height="28" rx="3" fill="#e2e8f0" stroke="#64748b" stroke-width="1" />
      <circle cx="34" cy="7.5" r="1.4" fill="#475569" />
      <circle cx="34" cy="26.5" r="1.4" fill="#475569" />
      <rect :x="w - 40" y="3" width="12" height="28" rx="3" fill="#e2e8f0" stroke="#64748b" stroke-width="1" />
      <circle :cx="w - 34" cy="7.5" r="1.4" fill="#475569" />
      <circle :cx="w - 34" cy="26.5" r="1.4" fill="#475569" />
      <!-- 居中玻璃铭牌 -->
      <rect
        :x="w / 2 - Math.min(135, Math.max(72, (w - 86) / 2))"
        :y="h / 2 - 11"
        :width="Math.min(270, Math.max(144, w - 86))"
        height="22"
        rx="11"
        :fill="hudBg"
        :stroke="strokeColor"
        stroke-width="1.4"
      />
      <circle :cx="w / 2 - Math.min(135, Math.max(72, (w - 86) / 2)) + 14" :cy="h / 2" r="3.5" :fill="statusColor" />
      <text :x="w / 2 + 5" :y="h / 2 + 4" :fill="textColor" font-size="11" font-weight="bold" text-anchor="middle">
        {{ node.name }} · {{ node.props?.voltage || '0.4kV' }}
      </text>
    </g>

    <!-- ==================== 9B. 3D 竖向发光主母线 (busbar_v) ==================== -->
    <g v-else-if="node.type === 'busbar_v'">
      <defs>
        <linearGradient :id="`${uid}_busV`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#dcfce7" />
          <stop offset="35%" :stop-color="strokeColor" />
          <stop offset="100%" stop-color="#14532d" />
        </linearGradient>
      </defs>
      <rect :x="w / 2 - 7" y="6" width="14" :height="Math.max(30, h - 12)" rx="7" :fill="shadowColor" :fill-opacity="shadowOpacity" transform="translate(3, 3)" />
      <rect :x="w / 2 - 6" y="6" width="12" :height="Math.max(30, h - 12)" rx="6" :fill="`url(#${uid}_busV)`" stroke="#16a34a" stroke-width="1.1" />
      <rect :x="w / 2 - 3.5" y="10" width="2.5" :height="Math.max(20, h - 20)" rx="1.2" fill="#ffffff" fill-opacity="0.45" />
      <!-- 上下绝缘子卡扣 -->
      <rect :x="w / 2 - 11" y="24" width="22" height="9" rx="3" fill="#e2e8f0" stroke="#64748b" stroke-width="1" />
      <rect :x="w / 2 - 11" :y="h - 33" width="22" height="9" rx="3" fill="#e2e8f0" stroke="#64748b" stroke-width="1" />
      <!-- 顶部母线标题铭牌 -->
      <rect :x="w / 2 - 86" y="-22" width="172" height="22" rx="11" :fill="hudBg" :stroke="strokeColor" stroke-width="1.3" />
      <circle :cx="w / 2 - 74" cy="-11" r="3.5" :fill="statusColor" />
      <text :x="w / 2 + 4" y="-7" :fill="strokeColor" font-size="10.5" font-weight="bold" text-anchor="middle">
        {{ node.name }} · {{ node.props?.voltage || '380V' }}
      </text>
    </g>

    <!-- ==================== 10. 3D 智能电表终端 (smart_meter) ==================== -->
    <svg
      v-else-if="node.type === 'smart_meter'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 175 120"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_meterCase`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#ffffff" />
          <stop offset="100%" stop-color="#e2e8f0" />
        </linearGradient>
      </defs>
      <!-- 顶部/底部 8 路铜螺钉接线端子排 -->
      <rect x="40" y="5" width="94" height="9" rx="2" fill="#cbd5e1" stroke="#64748b" stroke-width="0.9" />
      <rect x="40" y="92" width="94" height="8" rx="2" fill="#cbd5e1" stroke="#64748b" stroke-width="0.9" />
      <g fill="#d97706">
        <circle v-for="tx in [49, 60, 71, 82, 93, 104, 115, 126]" :key="`mt_${tx}`" :cx="tx" cy="9.5" r="2" />
        <circle v-for="bx in [49, 60, 71, 82, 93, 104, 115, 126]" :key="`mb_${bx}`" :cx="bx" cy="96" r="2" />
      </g>
      <!-- 3D 白色仪表外壳 -->
      <polygon points="18,16 154,16 164,26 164,86 154,94 18,94 12,86 12,26" :fill="shadowColor" :fill-opacity="shadowOpacity" transform="translate(3, 5)" />
      <rect x="14" y="13" width="146" height="80" rx="10" :fill="`url(#${uid}_meterCase)`" :stroke="strokeColor" stroke-width="2" />
      <!-- 清爽背光 LCD 液晶屏 + 负荷条 -->
      <rect x="23" y="21" width="128" height="45" rx="5" fill="#ecfeff" stroke="#0891b2" stroke-width="1.4" />
      <polygon points="25,22 65,22 45,65 25,65" fill="#ffffff" fill-opacity="0.35" />
      <rect x="122" y="45" width="22" height="14" rx="2" fill="#cffafe" stroke="#0891b2" stroke-width="0.7" />
      <rect x="125" y="52" width="3" height="5" fill="#0891b2" />
      <rect x="130" y="49" width="3" height="8" fill="#0284c7" />
      <rect x="135" y="47" width="3" height="10" fill="#0369a1" />
      <rect x="140" y="51" width="3" height="6" fill="#0891b2" />
      <!-- 脉冲报警灯与三相指示灯 -->
      <circle cx="139" cy="31" r="3.5" :fill="statusColor">
        <animate v-if="isRunning" attributeName="opacity" values="1;0.2;1" dur="1.2s" repeatCount="indefinite" />
      </circle>
      <circle cx="122" cy="31" r="2" fill="#eab308" />
      <circle cx="128" cy="31" r="2" fill="#22c55e" />
      <circle cx="134" cy="31" r="2" fill="#ef4444" />
      <text x="31" y="36" fill="#0e7490" font-size="9.2" font-family="monospace">
        {{ node.props?.code || 'METER' }} · PF {{ node.props?.powerFactor ?? 0.98 }}
      </text>
      <text x="31" y="57" fill="#0f172a" font-size="16" font-weight="bold" font-family="monospace">
        {{ formatNum(node.props?.activePower) }} {{ node.props?.unit || 'kW' }}
      </text>
      <!-- 前面板 4 颗实体导航按键 -->
      <rect x="34" y="73" width="22" height="10" rx="2.5" fill="#f1f5f9" stroke="#94a3b8" stroke-width="0.9" />
      <text x="45" y="80.5" fill="#334155" font-size="6.5" font-weight="bold" text-anchor="middle">SET</text>
      <rect x="62" y="73" width="22" height="10" rx="2.5" fill="#f1f5f9" stroke="#94a3b8" stroke-width="0.9" />
      <text x="73" y="80.5" fill="#334155" font-size="7" text-anchor="middle">▲</text>
      <rect x="90" y="73" width="22" height="10" rx="2.5" fill="#f1f5f9" stroke="#94a3b8" stroke-width="0.9" />
      <text x="101" y="80.5" fill="#334155" font-size="7" text-anchor="middle">▼</text>
      <rect x="118" y="73" width="22" height="10" rx="2.5" fill="#e0f2fe" stroke="#0284c7" stroke-width="0.9" />
      <text x="129" y="80.5" fill="#0369a1" font-size="6.5" font-weight="bold" text-anchor="middle">OK</text>

      <text x="87" y="110" :fill="textColor" font-size="11.2" font-weight="bold" text-anchor="middle">
        {{ node.name }}
      </text>
    </svg>

    <!-- ==================== 11. 2.5D 外部电网电源铁塔 (grid_source) ==================== -->
    <svg
      v-else-if="node.type === 'grid_source'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 175 148"
      preserveAspectRatio="xMidYMid meet"
    >
      <ellipse cx="87" cy="112" rx="48" ry="15" :fill="shadowColor" :fill-opacity="shadowOpacity" />
      <ellipse cx="87" cy="110" rx="42" ry="12" :fill="isLight ? '#ffffff' : '#3b82f6'" :fill-opacity="isLight ? 0.92 : 0.14" :stroke="strokeColor" stroke-width="1.3" />
      <!-- 混凝土塔脚基础 + 铜排接地端子 -->
      <rect x="61" y="103" width="12" height="7" rx="1.5" fill="#94a3b8" stroke="#64748b" stroke-width="0.8" />
      <rect x="101" y="103" width="12" height="7" rx="1.5" fill="#94a3b8" stroke="#64748b" stroke-width="0.8" />
      <line x1="67" y1="106" x2="67" y2="112" stroke="#d97706" stroke-width="1.6" />
      <line x1="107" y1="106" x2="107" y2="112" stroke="#d97706" stroke-width="1.6" />

      <!-- 3D 高压输电铁塔（后斜腹杆 + 前主桁架 + 架空悬链输电线） -->
      <g transform="translate(87, 15)" fill="none">
        <!-- 背侧斜撑增强 3D 纵深 -->
        <g stroke="#3b82f6" stroke-opacity="0.42" stroke-width="1.3">
          <line x1="-8" y1="22" x2="10" y2="42" />
          <line x1="8" y1="22" x2="-10" y2="42" />
          <line x1="-12" y1="42" x2="14" y2="66" />
          <line x1="12" y1="42" x2="-14" y2="66" />
        </g>
        <!-- 架空高压三相悬链导线（左右展宽对称引出） -->
        <g stroke-linecap="round" stroke-width="1.4" :stroke="isRunning ? '#0284c7' : '#64748b'" opacity="0.9">
          <path d="M -76,28 Q -52,40 -27,33" />
          <path d="M 27,33 Q 52,40 76,28" />
          <path d="M -78,48 Q -56,60 -34,53" />
          <path d="M 34,53 Q 56,60 78,48" />
        </g>
        <!-- 避雷线 -->
        <path d="M -68,3 Q -34,11 0,-1 Q 34,11 68,3" stroke="#94a3b8" stroke-width="0.9" stroke-dasharray="3 2" />
        <!-- 前景角钢主架 -->
        <g :stroke="isLight ? '#475569' : '#93c5fd'" stroke-width="2.1" stroke-linejoin="round">
          <path d="M 0 0 L -20 92 M 0 0 L 20 92" />
          <line x1="-29" y1="22" x2="29" y2="22" />
          <line x1="-8" y1="15" x2="-29" y2="22" stroke-width="1.4" />
          <line x1="8" y1="15" x2="29" y2="22" stroke-width="1.4" />
          <line x1="-37" y1="42" x2="37" y2="42" />
          <line x1="-12" y1="34" x2="-37" y2="42" stroke-width="1.4" />
          <line x1="12" y1="34" x2="37" y2="42" stroke-width="1.4" />
          <line x1="-14" y1="42" x2="15" y2="66" />
          <line x1="14" y1="42" x2="-15" y2="66" />
          <line x1="-16" y1="66" x2="19" y2="90" />
          <line x1="16" y1="66" x2="-19" y2="90" />
        </g>
        <!-- 多片裙边悬垂瓷瓶绝缘子串 -->
        <g stroke="#38bdf8" stroke-width="2.6">
          <line x1="-27" y1="22" x2="-27" y2="33" />
          <line x1="27" y1="22" x2="27" y2="33" />
          <line x1="-34" y1="42" x2="-34" y2="53" />
          <line x1="34" y1="42" x2="34" y2="53" />
        </g>
        <g fill="#e0f2fe">
          <circle cx="-27" cy="26" r="2.2" />
          <circle cx="-27" cy="30" r="2.2" />
          <circle cx="27" cy="26" r="2.2" />
          <circle cx="27" cy="30" r="2.2" />
          <circle cx="-34" cy="46" r="2.2" />
          <circle cx="-34" cy="50" r="2.2" />
          <circle cx="34" cy="46" r="2.2" />
          <circle cx="34" cy="50" r="2.2" />
        </g>
        <!-- 塔顶避雷线针与带电发光球 -->
        <circle cx="0" cy="-2" r="4.2" fill="#60a5fa" stroke="#dbeafe" stroke-width="1">
          <animate v-if="isRunning" attributeName="opacity" values="1;0.45;1" dur="1.6s" repeatCount="indefinite" />
        </circle>
      </g>

      <rect x="10" y="116" width="155" height="29" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="23" cy="130.5" r="4" :fill="statusColor" />
      <text x="32" y="129" :fill="textColor" font-size="11" font-weight="bold">{{ node.name }}</text>
      <text x="155" y="130" :fill="strokeColor" font-size="11.5" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower) }}{{ node.props?.unit || 'kW' }}
      </text>
      <text x="32" y="140" :fill="subTextColor" font-size="8.8">电压 {{ node.props?.voltage || '10kV' }}</text>
    </svg>

    <!-- ==================== 12. 3D 保温蓄能水箱 (water_tank) ==================== -->
    <svg
      v-else-if="node.type === 'water_tank'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 175 152"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_tankMetal`" x1="0%" y1="0%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#e2e8f0" />
          <stop offset="30%" stop-color="#ffffff" />
          <stop offset="68%" stop-color="#cbd5e1" />
          <stop offset="100%" stop-color="#94a3b8" />
        </linearGradient>
      </defs>

      <!-- 底座投影 -->
      <ellipse cx="87" cy="112" rx="46" ry="14" :fill="shadowColor" :fill-opacity="shadowOpacity" />
      <!-- 左侧检修直爬梯 -->
      <g stroke="#64748b" stroke-width="1.4">
        <line x1="39" y1="36" x2="39" y2="103" />
        <line x1="45" y1="36" x2="45" y2="103" />
        <line x1="39" y1="48" x2="45" y2="48" />
        <line x1="39" y1="60" x2="45" y2="60" />
        <line x1="39" y1="72" x2="45" y2="72" />
        <line x1="39" y1="84" x2="45" y2="84" />
        <line x1="39" y1="96" x2="45" y2="96" />
      </g>
      <!-- 右侧上下进出水管法兰短节 -->
      <rect x="125" y="47" width="12" height="7" rx="1.5" fill="#94a3b8" stroke="#64748b" stroke-width="0.9" />
      <rect x="135" y="45" width="3.5" height="11" rx="1" fill="#64748b" />
      <rect x="125" y="88" width="12" height="7" rx="1.5" fill="#94a3b8" stroke="#64748b" stroke-width="0.9" />
      <rect x="135" y="86" width="3.5" height="11" rx="1" fill="#64748b" />

      <!-- 3D 珠光白圆柱罐体 -->
      <path d="M 48 34 L 48 102 A 39 11 0 0 0 126 102 L 126 34 Z" :fill="`url(#${uid}_tankMetal)`" stroke="#94a3b8" stroke-width="1.2" />
      <!-- 不锈钢罐身加强箍环 -->
      <path d="M 48 56 A 39 9 0 0 0 126 56" fill="none" stroke="#94a3b8" stroke-opacity="0.55" stroke-width="1.6" />
      <path d="M 48 84 A 39 9 0 0 0 126 84" fill="none" stroke="#94a3b8" stroke-opacity="0.55" stroke-width="1.6" />
      <!-- 顶盖椭圆 + 人孔盖 & 呼吸阀 -->
      <ellipse cx="87" cy="34" rx="39" ry="11" fill="#f1f5f9" stroke="#94a3b8" stroke-width="1.3" />
      <ellipse cx="87" cy="31" rx="11" ry="3.8" fill="#cbd5e1" stroke="#64748b" stroke-width="0.8" />
      <rect x="104" y="23" width="5" height="7" rx="1.5" fill="#94a3b8" />

      <!-- 正面透明液位视窗与动态液柱 + 刻度线 -->
      <rect x="69" y="48" width="36" height="54" rx="6" fill="#eff6ff" stroke="#0284c7" stroke-width="1.4" />
      <rect
        x="72"
        :y="51 + (48 * (100 - Math.min(100, Math.max(0, Number(node.props?.level ?? 80))))) / 100"
        width="30"
        :height="(48 * Math.min(100, Math.max(0, Number(node.props?.level ?? 80)))) / 100"
        rx="4"
        :fill="strokeColor"
        fill-opacity="0.82"
      />
      <g stroke="#64748b" stroke-opacity="0.45" stroke-width="0.9">
        <line x1="71" y1="62" x2="76" y2="62" />
        <line x1="71" y1="74" x2="78" y2="74" />
        <line x1="71" y1="86" x2="76" y2="86" />
      </g>
      <rect x="74" y="68" width="26" height="15" rx="4" fill="#ffffff" fill-opacity="0.88" />
      <text x="87" y="79.5" fill="#0f172a" font-size="11" font-weight="bold" text-anchor="middle">
        {{ node.props?.level ?? 80 }}%
      </text>
      <!-- 视窗玻璃高光条 -->
      <rect x="97" y="50" width="4" height="50" rx="2" fill="#ffffff" fill-opacity="0.35" />

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="10" y="119" width="155" height="29" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="23" cy="133.5" r="4" :fill="statusColor" />
      <text x="32" y="132" :fill="textColor" font-size="11" font-weight="bold">{{ node.name }}</text>
      <text x="155" y="133" :fill="strokeColor" font-size="11.5" font-weight="bold" text-anchor="end">
        {{ node.props?.temperature ?? 47.6 }}℃
      </text>
      <text x="32" y="143" :fill="subTextColor" font-size="8.8">
        容积 {{ node.props?.volume ?? 120 }}m³ · 蓄能中
      </text>
    </svg>

    <!-- ==================== 13. 3D 循环水泵 (water_pump) ==================== -->
    <svg
      v-else-if="node.type === 'water_pump'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 155 138"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <radialGradient :id="`${uid}_pumpVolute`" cx="40%" cy="35%" r="65%">
          <stop offset="0%" stop-color="#ffffff" />
          <stop offset="100%" stop-color="#cbd5e1" />
        </radialGradient>
      </defs>
      <ellipse cx="77" cy="96" rx="46" ry="13" :fill="shadowColor" :fill-opacity="shadowOpacity" />
      <!-- 泵体底座与机脚 -->
      <rect x="40" y="87" width="74" height="8" rx="2.5" fill="#e2e8f0" stroke="#64748b" stroke-width="1" />
      <rect x="49" y="79" width="12" height="9" fill="#94a3b8" />
      <rect x="93" y="79" width="12" height="9" fill="#94a3b8" />

      <!-- 2.5D 后方异步电机壳与接线盒 -->
      <rect x="33" y="45" width="26" height="35" rx="5" fill="#2563eb" stroke="#60a5fa" stroke-width="1" />
      <line x1="36" y1="53" x2="52" y2="53" stroke="#dbeafe" stroke-width="1.2" />
      <line x1="36" y1="60" x2="52" y2="60" stroke="#dbeafe" stroke-width="1.2" />
      <line x1="36" y1="67" x2="52" y2="67" stroke="#dbeafe" stroke-width="1.2" />
      <rect x="40" y="38" width="12" height="8" rx="1.5" fill="#e2e8f0" stroke="#64748b" stroke-width="0.8" />

      <!-- 泵体切向出水法兰与压力表 -->
      <rect x="73" y="24" width="16" height="24" rx="2" fill="#e2e8f0" stroke="#64748b" stroke-width="1" />
      <rect x="67" y="20" width="28" height="6" rx="2" fill="#cbd5e1" stroke="#64748b" stroke-width="0.8" />
      <line x1="94" y1="34" x2="104" y2="34" stroke="#64748b" stroke-width="2" />
      <circle cx="109" cy="34" r="6" fill="#ffffff" stroke="#475569" stroke-width="1.3" />
      <line x1="109" y1="34" x2="112" y2="30" stroke="#ef4444" stroke-width="1.3" />

      <!-- 3D 蜗壳 + 螺栓环 + 弧形叶轮 -->
      <circle cx="81" cy="64" r="28" :fill="`url(#${uid}_pumpVolute)`" :stroke="strokeColor" stroke-width="2.5" />
      <circle cx="81" cy="64" r="22" fill="none" stroke="#64748b" stroke-width="1" stroke-dasharray="2 5" />
      <circle cx="81" cy="64" r="19" fill="#f1f5f9" stroke="#94a3b8" stroke-width="1.1" />
      <g transform="translate(81, 64)">
        <g>
          <animateTransform v-if="isRunning" attributeName="transform" type="rotate" from="0 0 0" to="360 0 0" dur="1.3s" repeatCount="indefinite" />
          <path d="M 0,0 Q 8,-6 15,-2 Q 11,4 0,0 Z" :fill="strokeColor" />
          <path d="M 0,0 Q 6,8 2,15 Q -4,11 0,0 Z" :fill="strokeColor" />
          <path d="M 0,0 Q -8,6 -15,2 Q -11,-4 0,0 Z" :fill="strokeColor" />
          <path d="M 0,0 Q -6,-8 -2,-15 Q 4,-11 0,0 Z" :fill="strokeColor" />
          <circle cx="0" cy="0" r="5" fill="#f8fafc" stroke="#334155" stroke-width="1.2" />
        </g>
      </g>
      <!-- 悬浮 HUD 铭牌 -->
      <rect x="8" y="104" width="139" height="29" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="20" cy="118.5" r="3.8" :fill="statusColor" />
      <text x="28" y="117" :fill="textColor" font-size="10.5" font-weight="bold">{{ node.name }}</text>
      <text x="139" y="118" :fill="strokeColor" font-size="10.5" font-weight="bold" text-anchor="end">
        {{ node.props?.flowRate ?? 68 }}m³/h
      </text>
      <text x="28" y="128" :fill="subTextColor" font-size="8.5">{{ formatNum(node.props?.activePower ?? 18.5) }}kW</text>
    </svg>

    <!-- ==================== 14. 3D 电动调节阀 (valve) ==================== -->
    <svg
      v-else-if="node.type === 'valve'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 140 120"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_modAct`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#ffffff" />
          <stop offset="100%" stop-color="#e2e8f0" />
        </linearGradient>
      </defs>
      <ellipse cx="70" cy="80" rx="42" ry="9" :fill="shadowColor" :fill-opacity="shadowOpacity" />
      <g transform="translate(70, 56)">
        <!-- 左右法兰盘 -->
        <rect x="-35" y="-17" width="6" height="34" rx="2" fill="#e2e8f0" stroke="#64748b" stroke-width="1" />
        <rect x="29" y="-17" width="6" height="34" rx="2" fill="#e2e8f0" stroke="#64748b" stroke-width="1" />
        <!-- 对称锥形阀体 -->
        <polygon points="-29,-14 0,0 -29,14" :fill="strokeColor" fill-opacity="0.88" stroke="#64748b" stroke-width="1.1" />
        <polygon points="29,-14 0,0 29,14" :fill="strokeColor" fill-opacity="0.88" stroke="#64748b" stroke-width="1.1" />
        <circle cx="0" cy="0" r="6" fill="#ffffff" stroke="#64748b" stroke-width="1.2" />
        <!-- 阀杆与盘根帽 -->
        <rect x="-3.5" y="-27" width="7" height="22" fill="#cbd5e1" />
        <rect x="-8" y="-13" width="16" height="5" rx="1.5" fill="#94a3b8" />
        <!-- 电动执行器本体 + 侧手轮 + 开度指示条 -->
        <rect x="20" y="-36" width="5" height="14" rx="1.5" fill="#dc2626" />
        <line x1="16" y1="-29" x2="21" y2="-29" stroke="#94a3b8" stroke-width="2" />
        <rect x="-21" y="-46" width="42" height="22" rx="5" :fill="`url(#${uid}_modAct)`" :stroke="strokeColor" stroke-width="1.8" />
        <circle cx="-11" cy="-35" r="3.8" :fill="statusColor" />
        <!-- 实时开度进度条 -->
        <rect x="-3" y="-38" width="20" height="6" rx="2" fill="#e2e8f0" stroke="#94a3b8" stroke-width="0.7" />
        <rect
          x="-2"
          y="-37"
          :width="(18 * Math.min(100, Math.max(0, Number(node.props?.opening ?? 85)))) / 100"
          height="4"
          rx="1.2"
          :fill="statusColor"
        />
      </g>
      <rect x="8" y="84" width="124" height="26" rx="13" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <text x="70" y="101" :fill="textColor" font-size="10.5" font-weight="bold" text-anchor="middle">
        {{ node.name }} ({{ node.props?.opening ?? 85 }}%)
      </text>
    </svg>

    <!-- ==================== 15. 2.5D 园区智慧建筑群 (building_load: 现代玻璃幕墙办公主楼 + 连廊 + 锯齿屋面研发厂房) ==================== -->
    <svg
      v-else-if="node.type === 'building_load'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 200 156"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_bldL`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#ffffff" />
          <stop offset="100%" stop-color="#e2e8f0" />
        </linearGradient>
        <linearGradient :id="`${uid}_bldR`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#e2e8f0" />
          <stop offset="100%" stop-color="#cbd5e1" />
        </linearGradient>
        <linearGradient :id="`${uid}_glassBand`" x1="0%" y1="0%" x2="100%" y2="100%">
          <stop offset="0%" stop-color="#38bdf8" />
          <stop offset="100%" stop-color="#0284c7" />
        </linearGradient>
        <linearGradient :id="`${uid}_roofTop`" x1="0%" y1="0%" x2="100%" y2="100%">
          <stop offset="0%" stop-color="#f8fafc" />
          <stop offset="100%" stop-color="#dbeafe" />
        </linearGradient>
      </defs>

      <!-- 园区广场台座阴影与台阶 -->
      <polygon points="100,118 188,82 100,46 12,82" :fill="shadowColor" :fill-opacity="shadowOpacity" transform="translate(0, 6)" />
      <polygon points="100,115 186,81 100,47 14,81" :fill="isLight ? '#f8fafc' : '#1e293b'" :stroke="strokeColor" stroke-width="1.35" />
      <polygon points="100,111 178,80 100,49 22,80" :fill="isLight ? '#eef2ff' : '#312e81'" fill-opacity="0.45" />

      <!-- 前景绿化带植被点缀 -->
      <ellipse cx="44" cy="91" rx="7" ry="3.2" fill="#22c55e" fill-opacity="0.82" stroke="#15803d" stroke-width="0.6" />
      <ellipse cx="155" cy="94" rx="6" ry="2.8" fill="#22c55e" fill-opacity="0.82" stroke="#15803d" stroke-width="0.6" />

      <!-- 2# 右侧产线研发车间（后层连廊衔接 + 真锯齿形采光天窗屋面） -->
      <polygon points="106,56 144,71 144,104 106,89" :fill="`url(#${uid}_bldL)`" stroke="#64748b" stroke-width="0.9" />
      <polygon points="144,71 168,61 168,94 144,104" :fill="`url(#${uid}_bldR)`" stroke="#64748b" stroke-width="0.9" />
      <!-- 三跨锯齿坡屋面与天窗玻璃带 -->
      <polygon points="130,45 168,61 144,71 106,56" fill="#cbd5e1" stroke="#64748b" stroke-width="0.8" />
      <g stroke="#475569" stroke-width="0.65">
        <polygon points="114,53 130,46 138,49.5 122,56.5" fill="#f1f5f9" />
        <polygon points="122,56.5 138,49.5 138,53 122,60" fill="#38bdf8" />
        <polygon points="125,58 141,51 149,54.5 133,61.5" fill="#f1f5f9" />
        <polygon points="133,61.5 149,54.5 149,58 133,65" fill="#38bdf8" />
        <polygon points="136,63 152,56 160,59.5 144,66.5" fill="#f1f5f9" />
      </g>
      <!-- 车间条形窗与物流卷帘大门 -->
      <polygon points="110,67 139,79 139,84 110,72" :fill="`url(#${uid}_glassBand)`" stroke="#334155" stroke-width="0.6" />
      <line x1="120" y1="71" x2="120" y2="76" stroke="#1e293b" stroke-width="0.9" />
      <line x1="130" y1="75" x2="130" y2="80" stroke="#1e293b" stroke-width="0.9" />
      <polygon points="149,82 162,76.5 162,96.5 149,102" fill="#334155" stroke="#64748b" stroke-width="0.8" />
      <line x1="150" y1="86" x2="161" y2="81.5" stroke="#94a3b8" stroke-width="0.7" />
      <line x1="150" y1="90" x2="161" y2="85.5" stroke="#94a3b8" stroke-width="0.7" />
      <line x1="150" y1="94" x2="161" y2="89.5" stroke="#94a3b8" stroke-width="0.7" />
      <polygon points="149,99 162,93.5 162,96.5 149,102" fill="#f59e0b" />

      <!-- 二层空中玻璃连廊（衔接办公主楼与车间） -->
      <polygon points="88,65 110,74 110,83 88,74" fill="#38bdf8" fill-opacity="0.82" stroke="#1e293b" stroke-width="0.7" />
      <polygon points="94,62.5 116,71.5 110,74 88,65" fill="#f1f5f9" stroke="#64748b" stroke-width="0.65" />

      <!-- 1# 现代化玻璃幕墙研发办公主楼（左中主视觉） -->
      <polygon points="36,30 82,49 82,104 36,85" :fill="`url(#${uid}_bldL)`" stroke="#475569" stroke-width="0.95" />
      <polygon points="82,49 114,36 114,91 82,104" :fill="`url(#${uid}_bldR)`" stroke="#475569" stroke-width="0.95" />
      <!-- 女儿墙屋顶 + 屋顶微光伏遮阳棚与新风机组 -->
      <polygon points="68,17 114,36 82,49 36,30" :fill="`url(#${uid}_roofTop)`" stroke="#6366f1" stroke-width="0.95" />
      <polygon points="64,25 84,33 76,36.5 56,28.5" fill="#e2e8f0" stroke="#475569" stroke-width="0.7" />
      <polygon points="73,20 96,29.5 87,33 64,23.5" fill="#1d4ed8" stroke="#93c5fd" stroke-width="0.6" />
      <line x1="76" y1="22" x2="76" y2="10" stroke="#475569" stroke-width="1.3" />
      <circle cx="76" cy="9" r="2" :fill="statusColor" />

      <!-- 四层通长玻璃幕墙带 + 深灰立柱竖梃 + 暖色室内办公亮灯窗格 -->
      <g>
        <!-- 正立面 4F/3F/2F 横向幕墙玻璃 -->
        <polygon points="40,37 78,52.5 78,60 40,44.5" :fill="`url(#${uid}_glassBand)`" />
        <polygon points="40,48 78,63.5 78,71 40,55.5" :fill="`url(#${uid}_glassBand)`" />
        <polygon points="40,59 78,74.5 78,82 40,66.5" :fill="`url(#${uid}_glassBand)`" />
        <!-- 暖光办公窗点缀 -->
        <polygon points="50,41 59,44.7 59,52.2 50,48.5" fill="#fef08a" fill-opacity="0.78" />
        <polygon points="62,57 71,60.7 71,68.2 62,64.5" fill="#fef08a" fill-opacity="0.72" />
        <!-- 幕墙竖向金属分割梃 -->
        <g stroke="#1e293b" stroke-width="0.85">
          <line x1="48" y1="40" x2="48" y2="70" />
          <line x1="59" y1="45" x2="59" y2="74.5" />
          <line x1="70" y1="49" x2="70" y2="79" />
        </g>
        <!-- 幕墙层间白色铝板腰线 -->
        <polygon points="37,44.5 81,62.5 81,64.8 37,46.8" fill="#f8fafc" />
        <polygon points="37,55.5 81,73.5 81,75.8 37,57.8" fill="#f8fafc" />
        <!-- 右立面玻璃幕墙窗带 -->
        <polygon points="86,52.5 110,42.5 110,49.5 86,59.5" fill="#0284c7" fill-opacity="0.78" />
        <polygon points="86,63.5 110,53.5 110,60.5 86,70.5" fill="#0284c7" fill-opacity="0.78" />
        <polygon points="86,74.5 110,64.5 110,71.5 86,81.5" fill="#0284c7" fill-opacity="0.78" />
        <line x1="98" y1="47.5" x2="98" y2="76.5" stroke="#1e293b" stroke-width="0.85" />
      </g>

      <!-- 首层挑高大堂与悬挑玻璃门厅雨棚 -->
      <polygon points="48,74 72,84 72,99 48,89" fill="#0f172a" stroke="#64748b" stroke-width="0.7" />
      <polygon points="52,78 68,84.5 68,97 52,90.5" fill="#38bdf8" fill-opacity="0.85" />
      <polygon points="44,74 75,86.5 70,90 39,77.5" fill="#f8fafc" stroke="#334155" stroke-width="0.9" />

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="10" y="120" width="180" height="31" rx="15" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="23" cy="135.5" r="4" :fill="statusColor" />
      <text x="32" y="133.5" :fill="textColor" font-size="11" font-weight="bold">{{ node.name }}</text>
      <text x="180" y="134.5" :fill="strokeColor" font-size="11.5" font-weight="bold" text-anchor="end">
        电{{ formatNum(node.props?.activePower) }}kW
      </text>
      <text x="32" y="145" :fill="isLight ? '#e11d48' : '#fb7185'" font-size="8.8">
        热{{ formatNum(node.props?.thermalPower ?? 320) }}kW · 室温{{ node.props?.indoorTemp ?? 22.5 }}℃
      </text>
    </svg>

    <!-- ==================== 16. 3D 热泵电动开关阀 (onoff_valve) ==================== -->
    <svg
      v-else-if="node.type === 'onoff_valve'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 145 125"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_valveBody`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#ffffff" />
          <stop offset="50%" stop-color="#e2e8f0" />
          <stop offset="100%" stop-color="#94a3b8" />
        </linearGradient>
      </defs>
      <!-- 底座投影 -->
      <ellipse cx="72" cy="86" rx="44" ry="11" :fill="shadowColor" :fill-opacity="shadowOpacity" />
      <!-- 管道左右法兰盘与固定螺栓 -->
      <rect x="17" y="47" width="10" height="34" rx="3" fill="#e2e8f0" stroke="#64748b" stroke-width="1.2" />
      <circle cx="22" cy="52" r="1.4" fill="#475569" />
      <circle cx="22" cy="76" r="1.4" fill="#475569" />
      <rect x="118" y="47" width="10" height="34" rx="3" fill="#e2e8f0" stroke="#64748b" stroke-width="1.2" />
      <circle cx="123" cy="52" r="1.4" fill="#475569" />
      <circle cx="123" cy="76" r="1.4" fill="#475569" />
      <!-- 阀体通道 -->
      <rect x="27" y="54" width="91" height="20" rx="4" :fill="`url(#${uid}_valveBody)`" stroke="#94a3b8" stroke-width="1" />
      <!-- 中心蝶阀阀板 -->
      <circle cx="72" cy="64" r="14.5" fill="#ffffff" :stroke="isRunning ? '#22c55e' : '#ef4444'" stroke-width="2.4" />
      <line
        v-if="isRunning"
        x1="60"
        y1="64"
        x2="84"
        y2="64"
        stroke="#22c55e"
        stroke-width="4.2"
        stroke-linecap="round"
      />
      <line
        v-else
        x1="72"
        y1="52"
        x2="72"
        y2="76"
        stroke="#ef4444"
        stroke-width="4.2"
        stroke-linecap="round"
      />
      <!-- 顶部 3D 电动执行器头 + 右侧手轮 -->
      <line x1="72" y1="34" x2="72" y2="50" stroke="#94a3b8" stroke-width="4.5" />
      <rect x="103" y="18" width="5" height="14" rx="1.5" fill="#dc2626" />
      <polygon points="48,14 96,14 104,20 104,36 48,36" fill="#ffffff" :stroke="isRunning ? '#22c55e' : '#ef4444'" stroke-width="1.6" />
      <circle cx="60" cy="25" r="4.5" :fill="isRunning ? '#22c55e' : '#ef4444'" />
      <text x="70" y="29" :fill="isRunning ? '#16a34a' : '#dc2626'" font-size="10.5" font-weight="bold">
        {{ isRunning ? '开启' : '关闭' }}
      </text>

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="8" y="94" width="129" height="27" rx="13" :fill="hudBg" :stroke="isRunning ? '#22c55e' : '#ef4444'" stroke-width="1.4" />
      <circle cx="21" cy="107.5" r="3.8" :fill="isRunning ? '#22c55e' : '#ef4444'" />
      <text x="30" y="111" :fill="textColor" font-size="10.5" font-weight="bold">
        {{ node.name }} · {{ isRunning ? '开' : '关' }}
      </text>
    </svg>

    <!-- ==================== 17. 3D 分/集水器联箱 (manifold) ==================== -->
    <g v-else-if="node.type === 'manifold'">
      <defs>
        <linearGradient :id="`${uid}_hdrMetal`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#ffffff" />
          <stop offset="30%" stop-color="#f1f5f9" />
          <stop offset="72%" stop-color="#cbd5e1" />
          <stop offset="100%" stop-color="#94a3b8" />
        </linearGradient>
      </defs>
      <!-- 底座投影与鞍形落地支座 -->
      <rect x="14" y="18" :width="Math.max(40, w - 24)" :height="Math.max(24, h - 22)" rx="12" :fill="shadowColor" :fill-opacity="shadowOpacity" />
      <rect :x="w * 0.14" :y="h - 12" width="14" height="12" rx="2" fill="#cbd5e1" stroke="#64748b" stroke-width="0.9" />
      <rect :x="w * 0.86 - 14" :y="h - 12" width="14" height="12" rx="2" fill="#cbd5e1" stroke="#64748b" stroke-width="0.9" />
      <!-- 上下多路法兰支管接头 -->
      <g fill="#e2e8f0" stroke="#64748b" stroke-width="1">
        <rect :x="w * 0.2 - 7" y="0" width="14" height="14" rx="2" />
        <rect :x="w * 0.5 - 7" y="0" width="14" height="14" rx="2" />
        <rect :x="w * 0.8 - 7" y="0" width="14" height="14" rx="2" />
        <rect :x="w * 0.2 - 7" :y="h - 14" width="14" height="14" rx="2" />
        <rect :x="w * 0.5 - 7" :y="h - 14" width="14" height="14" rx="2" />
        <rect :x="w * 0.8 - 7" :y="h - 14" width="14" height="14" rx="2" />
      </g>
      <!-- 3D 不锈钢圆柱联箱主筒 -->
      <rect
        x="8"
        y="12"
        :width="Math.max(40, w - 16)"
        :height="Math.max(28, h - 24)"
        rx="14"
        :fill="`url(#${uid}_hdrMetal)`"
        :stroke="strokeColor"
        stroke-width="2"
      />
      <!-- 供/回水色带条 -->
      <rect x="16" y="15" :width="Math.max(24, w - 32)" height="5" rx="2.5" :fill="strokeColor" fill-opacity="0.88" />
      <!-- 左右压力/温度机械表盘 -->
      <circle cx="30" :cy="h / 2 + 2" r="10.5" fill="#ffffff" stroke="#475569" stroke-width="1.5" />
      <circle cx="30" :cy="h / 2 + 2" r="7" fill="none" stroke="#94a3b8" stroke-width="0.8" stroke-dasharray="1.5 2" />
      <line x1="30" :y1="h / 2 + 2" x2="36" :y2="h / 2 - 4" stroke="#ef4444" stroke-width="1.7" stroke-linecap="round" />
      <circle :cx="w - 30" :cy="h / 2 + 2" r="10.5" fill="#ffffff" stroke="#475569" stroke-width="1.5" />
      <circle :cx="w - 30" :cy="h / 2 + 2" r="7" fill="none" stroke="#94a3b8" stroke-width="0.8" stroke-dasharray="1.5 2" />
      <line :x1="w - 30" :y1="h / 2 + 2" :x2="w - 24" :y2="h / 2 - 4" stroke="#0284c7" stroke-width="1.7" stroke-linecap="round" />

      <!-- 居中 HUD 参数胶囊 -->
      <rect
        :x="w / 2 - Math.min(94, Math.max(60, (w - 96) / 2))"
        :y="h / 2 - 12"
        :width="Math.min(188, Math.max(120, w - 96))"
        height="26"
        rx="13"
        :fill="hudBg"
        :stroke="strokeColor"
        stroke-width="1.4"
      />
      <circle :cx="w / 2 - Math.min(94, Math.max(60, (w - 96) / 2)) + 13" :cy="h / 2 + 1" r="3.5" :fill="statusColor" />
      <text :x="w / 2 + 5" :y="h / 2 + 5" :fill="textColor" font-size="10.5" font-weight="bold" text-anchor="middle">
        {{ node.name }} · {{ node.props?.temperature ?? 48.2 }}℃ / {{ node.props?.pressure ?? 0.45 }}MPa
      </text>
    </g>

    <!-- ==================== 18. 2.5D 板式换热器 (heat_exchanger) ==================== -->
    <svg
      v-else-if="node.type === 'heat_exchanger'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 185 145"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_hxSteel`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#ffffff" />
          <stop offset="50%" stop-color="#e2e8f0" />
          <stop offset="100%" stop-color="#94a3b8" />
        </linearGradient>
      </defs>
      <polygon points="92,112 170,80 92,48 14,80" :fill="shadowColor" :fill-opacity="shadowOpacity" transform="translate(0, 6)" />
      <polygon points="92,110 168,79 92,48 16,79" :fill="isLight ? '#ffffff' : '#f97316'" :fill-opacity="isLight ? 0.92 : 0.09" :stroke="strokeColor" stroke-width="1.3" />

      <!-- 上下不锈钢导杆 -->
      <line x1="36" y1="32" x2="148" y2="32" stroke="#94a3b8" stroke-width="3.5" />
      <line x1="36" y1="100" x2="148" y2="100" stroke="#64748b" stroke-width="3.5" />

      <!-- 2.5D 红色前压紧板 (含顶/侧立体厚度面) -->
      <polygon points="40,34 54,34 54,102 40,102" fill="#dc2626" stroke="#fca5a5" stroke-width="1.1" />
      <polygon points="40,34 48,28 62,28 54,34" fill="#f87171" />
      <polygon points="54,34 62,28 62,96 54,102" fill="#991b1b" />

      <!-- 中部 8 片不锈钢波纹板片叠层 -->
      <g :fill="`url(#${uid}_hxSteel)`" stroke="#334155" stroke-width="0.9">
        <rect x="59" y="34" width="6.5" height="64" rx="1" />
        <rect x="66.5" y="34" width="6.5" height="64" rx="1" />
        <rect x="74" y="34" width="6.5" height="64" rx="1" />
        <rect x="81.5" y="34" width="6.5" height="64" rx="1" />
        <rect x="89" y="34" width="6.5" height="64" rx="1" />
        <rect x="96.5" y="34" width="6.5" height="64" rx="1" />
        <rect x="104" y="34" width="6.5" height="64" rx="1" />
        <rect x="111.5" y="34" width="6.5" height="64" rx="1" />
      </g>

      <!-- 2.5D 蓝色后压紧板 -->
      <polygon points="119,34 133,34 133,102 119,102" fill="#2563eb" stroke="#93c5fd" stroke-width="1.1" />
      <polygon points="119,34 127,28 141,28 133,34" fill="#60a5fa" />
      <polygon points="133,34 141,28 141,96 133,102" fill="#1e3a8a" />

      <!-- 贯穿拉紧螺杆与六角螺母 -->
      <line x1="36" y1="43" x2="147" y2="43" stroke="#e2e8f0" stroke-width="2.4" />
      <line x1="36" y1="91" x2="147" y2="91" stroke="#e2e8f0" stroke-width="2.4" />
      <rect x="35" y="40" width="5" height="6" rx="1" fill="#94a3b8" />
      <rect x="142" y="40" width="5" height="6" rx="1" fill="#94a3b8" />
      <rect x="35" y="88" width="5" height="6" rx="1" fill="#94a3b8" />
      <rect x="142" y="88" width="5" height="6" rx="1" fill="#94a3b8" />

      <!-- 一次热进 / 二次冷热出角阀法兰接口 -->
      <circle cx="47" cy="54" r="5" fill="#fb7185" stroke="#ffffff" stroke-width="0.9" />
      <circle cx="47" cy="80" r="5" fill="#fdba74" stroke="#ffffff" stroke-width="0.9" />
      <circle cx="126" cy="54" r="5" fill="#ef4444" stroke="#ffffff" stroke-width="0.9" />
      <circle cx="126" cy="80" r="5" fill="#38bdf8" stroke="#ffffff" stroke-width="0.9" />

      <rect x="10" y="112" width="165" height="29" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="23" cy="126.5" r="4" :fill="statusColor" />
      <text x="32" y="125" :fill="textColor" font-size="11" font-weight="bold">{{ node.name }}</text>
      <text x="165" y="126" :fill="strokeColor" font-size="11" font-weight="bold" text-anchor="end">
        {{ node.props?.primaryTemp ?? 52 }}→{{ node.props?.secondaryTemp ?? 46 }}℃
      </text>
      <text x="32" y="136" :fill="subTextColor" font-size="8.8">
        换热功率 {{ formatNum(node.props?.activePower ?? 620) }}kW
      </text>
    </svg>

    <!-- ==================== 19. 2.5D 闭式冷却塔 (cooling_tower，镀铝锌方箱+盘管视窗+检修门+爬梯+外置喷淋泵+喇叭风筒护网) ==================== -->
    <svg
      v-else-if="node.type === 'cooling_tower'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 185 152"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_ctFront`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#f8fafc" />
          <stop offset="100%" stop-color="#dbe2ea" />
        </linearGradient>
        <linearGradient :id="`${uid}_ctSide`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#d5dde7" />
          <stop offset="100%" stop-color="#94a3b8" />
        </linearGradient>
      </defs>

      <!-- 底座投影与工业槽钢底架 -->
      <polygon points="94,117 174,85 94,53 16,85" fill="#94a3b8" opacity="0.28" transform="translate(0, 5)" />
      <!-- 不锈钢集水底盆（右下角带外延泵台） -->
      <polygon points="37,82 102,108 158,85 158,92.5 102,115.5 37,89.5" fill="#475569" stroke="#1e293b" stroke-width="0.9" />
      <polygon points="37,79 102,105 147,86 147,89.5 102,108.5 37,82.5" fill="#cbd5e1" stroke="#475569" stroke-width="0.7" />
      <!-- 底盆液位玻璃视镜 -->
      <rect x="92" y="96" width="3" height="9" rx="1" fill="#0f172a" stroke="#94a3b8" stroke-width="0.5" />
      <rect x="92.5" y="98.5" width="2" height="5.5" fill="#06b6d4" />

      <!-- 工艺盘管内循环侧接管（左壁热进红法/冷出蓝法） -->
      <line x1="28" y1="53" x2="39" y2="57" stroke="#64748b" stroke-width="3.4" stroke-linecap="round" />
      <circle cx="28" cy="53" r="2.4" fill="#ef4444" stroke="#7f1d1d" stroke-width="0.6" />
      <line x1="28" y1="62" x2="39" y2="66" stroke="#64748b" stroke-width="3.4" stroke-linecap="round" />
      <circle cx="28" cy="62" r="2.4" fill="#0ea5e9" stroke="#0c4a6e" stroke-width="0.6" />

      <!-- 镀铝锌板拼接方箱主机身（上盘管段 + 下百叶喷淋段） -->
      <polygon points="39,40 102,65 102,105 39,80" :fill="`url(#${uid}_ctFront)`" stroke="#475569" stroke-width="1" stroke-linejoin="round" />
      <polygon points="102,65 145,47 145,87 102,105" :fill="`url(#${uid}_ctSide)`" stroke="#475569" stroke-width="1" stroke-linejoin="round" />
      <polygon points="82,22 145,47 102,65 39,40" fill="#eef2f6" stroke="#475569" stroke-width="1.05" stroke-linejoin="round" />
      <!-- 顶部检修护栏框与青蓝围沿 -->
      <polygon points="39,40 102,65 102,69.5 39,44.5" fill="#0284c7" opacity="0.9" />
      <polygon points="102,65 145,47 145,51.5 102,69.5" fill="#0369a1" opacity="0.9" />
      <!-- 箱体竖向模组拼缝与上下段水平分界 -->
      <line x1="70" y1="52.5" x2="70" y2="92.5" stroke="#94a3b8" stroke-width="0.7" />
      <line x1="39" y1="66" x2="102" y2="91" stroke="#64748b" stroke-width="0.8" />
      <line x1="102" y1="91" x2="145" y2="73" stroke="#64748b" stroke-width="0.8" />

      <!-- 左前面上部：内部紫铜换热盘管视窗 -->
      <polygon points="46,48 66,56 66,68 46,60" fill="#0f172a" stroke="#475569" stroke-width="0.8" />
      <g stroke="#ea580c" stroke-width="1.4" stroke-linecap="round">
        <line x1="48" y1="52" x2="64" y2="58.5" />
        <line x1="48" y1="55.5" x2="64" y2="62" />
        <line x1="48" y1="59" x2="64" y2="65.5" />
      </g>

      <!-- 右前面下部：带胶封与扳手卡扣的方形检修门 -->
      <polygon points="75,61 95,69 95,84 75,76" fill="#e2e8f0" stroke="#1e293b" stroke-width="0.9" />
      <line x1="92" y1="71" x2="92" y2="77" stroke="#0f172a" stroke-width="1.3" />

      <!-- 底部四面斜角进风防溅百叶窗 -->
      <polygon points="43,72 98,94 98,102 43,80" fill="#1e293b" stroke="#475569" stroke-width="0.7" />
      <g stroke="#cbd5e1" stroke-width="1">
        <line x1="44" y1="74.5" x2="97" y2="95.8" />
        <line x1="44" y1="77.2" x2="97" y2="98.5" />
        <line x1="44" y1="79.8" x2="97" y2="101.2" />
      </g>
      <polygon points="106,94 141,79 141,87 106,102" fill="#1e293b" stroke="#475569" stroke-width="0.7" />
      <g stroke="#cbd5e1" stroke-width="1">
        <line x1="107" y1="96.5" x2="140" y2="82" />
        <line x1="107" y1="99.5" x2="140" y2="85" />
      </g>

      <!-- 外部直立爬梯（前左边缘通往顶平台） -->
      <g stroke="#334155" stroke-width="1.1">
        <line x1="40.5" y1="42" x2="40.5" y2="83" />
        <line x1="44.5" y1="44" x2="44.5" y2="85" />
        <line x1="40.5" y1="49" x2="44.5" y2="51" />
        <line x1="40.5" y1="56" x2="44.5" y2="58" />
        <line x1="40.5" y1="63" x2="44.5" y2="65" />
        <line x1="40.5" y1="70" x2="44.5" y2="72" />
        <line x1="40.5" y1="77" x2="44.5" y2="79" />
      </g>

      <!-- 右侧外置喷淋水泵与垂直不锈钢喷淋循环立管 -->
      <ellipse cx="151" cy="83" rx="5.5" ry="4" fill="#0284c7" stroke="#0f172a" stroke-width="0.8" />
      <rect x="148" y="75" width="6" height="5" rx="1" fill="#334155" />
      <path d="M 151 75 L 151 50 L 143 52" fill="none" stroke="#0891b2" stroke-width="3" stroke-linecap="round" stroke-linejoin="round" />
      <rect x="148.5" y="59" width="5" height="2.2" rx="0.6" fill="#0f172a" />

      <!-- 顶部突出的流线型镀锌喇叭风筒 + 轴流风机 + 防异物安全丝网罩 -->
      <path d="M 67,41 L 71,30 A 26 14 0 0 1 117,30 L 121,41 A 27 15 0 0 1 67,41 Z" fill="#cbd5e1" stroke="#475569" stroke-width="0.9" />
      <g transform="translate(94, 32) scale(1, 0.56)">
        <circle cx="0" cy="0" r="24" fill="#e2e8f0" stroke="#475569" stroke-width="1.8" />
        <circle cx="0" cy="0" r="20" fill="#0f172a" stroke="#0284c7" stroke-width="1.5" />
        <g>
          <animateTransform v-if="isRunning" attributeName="transform" type="rotate" from="0 0 0" to="360 0 0" dur="1.3s" repeatCount="indefinite" />
          <path d="M 0,0 Q 8,-7 18,-3 Q 14,6 0,0 Z" :fill="strokeColor" />
          <path d="M 0,0 Q 7,8 3,18 Q -6,14 0,0 Z" :fill="strokeColor" />
          <path d="M 0,0 Q -8,7 -18,3 Q -14,-6 0,0 Z" :fill="strokeColor" />
          <path d="M 0,0 Q -7,-8 -3,-18 Q 6,-14 0,0 Z" :fill="strokeColor" />
          <circle cx="0" cy="0" r="4.8" fill="#f8fafc" />
        </g>
        <!-- 防异物风筒丝网罩 -->
        <circle cx="0" cy="0" r="13" fill="none" stroke="#cbd5e1" stroke-width="0.9" opacity="0.65" />
        <line x1="-19" y1="0" x2="19" y2="0" stroke="#cbd5e1" stroke-width="0.8" opacity="0.65" />
        <line x1="0" y1="-19" x2="0" y2="19" stroke="#cbd5e1" stroke-width="0.8" opacity="0.65" />
      </g>

      <rect x="10" y="118" width="165" height="29" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="23" cy="132.5" r="4" :fill="statusColor" />
      <text x="32" y="131" :fill="textColor" font-size="11" font-weight="bold">{{ node.name }}</text>
      <text x="165" y="132" :fill="strokeColor" font-size="11" font-weight="bold" text-anchor="end">
        出水 {{ node.props?.outletTemp ?? 29.5 }}℃
      </text>
      <text x="32" y="142" :fill="subTextColor" font-size="8.8">
        风机 {{ formatNum(node.props?.activePower ?? 15) }}kW · 喷淋泵 {{ isRunning ? '运行' : '停止' }}
      </text>
    </svg>

    <!-- ==================== 20B. 组串式光伏并网逆变器 (string_inverter) ==================== -->
    <svg
      v-else-if="node.type === 'string_inverter'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 160 178"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_strShell`" x1="0%" y1="0%" x2="100%" y2="100%">
          <stop offset="0%" stop-color="#ffffff" />
          <stop offset="60%" stop-color="#f1f5f9" />
          <stop offset="100%" stop-color="#cbd5e1" />
        </linearGradient>
        <linearGradient :id="`${uid}_strHmi`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#334155" />
          <stop offset="100%" stop-color="#1e293b" />
        </linearGradient>
      </defs>

      <!-- 底座投影 -->
      <ellipse cx="80" cy="141" rx="56" ry="9" :fill="shadowColor" :fill-opacity="shadowOpacity" />

      <!-- 底部接线端子组（左侧 MC4 直流端子 + 中间直流开关/通讯口 + 右侧大号防水交流格兰头） -->
      <g fill="#1e293b" stroke="#475569" stroke-width="0.7">
        <rect x="35" y="125" width="5" height="9" rx="1" />
        <rect x="42" y="125" width="5" height="9" rx="1" />
        <rect x="52" y="125" width="6" height="12" rx="1.5" />
        <polygon points="66,125 78,125 76,133 68,133" fill="#334155" />
        <rect x="83" y="125" width="7" height="14" rx="2" />
        <rect x="95" y="125" width="9" height="17" rx="2" />
        <rect x="94" y="138" width="11" height="4" rx="1" fill="#0f172a" />
        <rect x="108" y="125" width="9" height="17" rx="2" />
        <rect x="107" y="138" width="11" height="4" rx="1" fill="#0f172a" />
      </g>

      <!-- 两侧不锈钢 U 型搬运把手与左下侧直流隔离开关旋钮 -->
      <path d="M 27 57 L 21 57 Q 19 57 19 59 L 19 75 Q 19 77 21 77 L 27 77" fill="none" stroke="#cbd5e1" stroke-width="2.6" />
      <path d="M 133 57 L 139 57 Q 141 57 141 59 L 141 75 Q 141 77 139 77 L 133 77" fill="none" stroke="#cbd5e1" stroke-width="2.6" />
      <polygon points="27,98 22,99.5 22,108 27,109.5" fill="#1e293b" stroke="#475569" stroke-width="0.8" />

      <!-- 银白圆角铝合金外壳主体 -->
      <rect x="29" y="15" width="104" height="113" rx="8" fill="#64748b" fill-opacity="0.4" />
      <rect x="27" y="13" width="106" height="113" rx="8" :fill="`url(#${uid}_strShell)`" stroke="#94a3b8" stroke-width="1.3" />

      <!-- 12 颗外圈内六角面板固定螺钉 -->
      <g fill="#334155" stroke="#cbd5e1" stroke-width="0.5">
        <circle cx="80" cy="17.5" r="1.7" />
        <circle cx="43" cy="121.5" r="1.7" />
        <circle cx="80" cy="121.5" r="1.7" />
        <circle cx="117" cy="121.5" r="1.7" />
        <circle cx="31.5" cy="24" r="1.7" />
        <circle cx="31.5" cy="54" r="1.7" />
        <circle cx="31.5" cy="84" r="1.7" />
        <circle cx="31.5" cy="113" r="1.7" />
        <circle cx="128.5" cy="24" r="1.7" />
        <circle cx="128.5" cy="54" r="1.7" />
        <circle cx="128.5" cy="84" r="1.7" />
        <circle cx="128.5" cy="113" r="1.7" />
      </g>

      <!-- 中央暗灰跑道型 HMI 显示与按键控制岛 -->
      <rect x="52" y="54" width="56" height="22" rx="11" :fill="`url(#${uid}_strHmi)`" stroke="#475569" stroke-width="1" />
      <!-- 左侧 4 颗状态指示灯 -->
      <circle cx="59" cy="60.5" r="1.4" :fill="statusColor" />
      <circle cx="59" cy="64" r="1.4" :fill="isRunning ? '#22c55e' : '#64748b'" />
      <circle cx="59" cy="67.5" r="1.4" fill="#38bdf8" />
      <circle cx="59" cy="71" r="1.2" :fill="isAlarmVisual ? '#ef4444' : '#64748b'" />
      <!-- 中央 LCD 液晶屏 -->
      <rect x="67" y="58.5" width="24" height="13" rx="1.5" fill="#09111e" stroke="#64748b" stroke-width="0.7" />
      <text x="79" y="67" fill="#38bdf8" font-size="6.8" font-weight="bold" font-family="monospace" text-anchor="middle">
        {{ formatNum(node.props?.activePower ?? 96.8) }}kW
      </text>
      <!-- 右侧菱形四向导航按键 -->
      <circle cx="99" cy="61" r="1.6" fill="#94a3b8" />
      <circle cx="99" cy="69" r="1.6" fill="#94a3b8" />
      <circle cx="95.5" cy="65" r="1.6" fill="#94a3b8" />
      <circle cx="102.5" cy="65" r="1.6" fill="#94a3b8" />

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="8" y="145" width="144" height="29" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="21" cy="159.5" r="4" :fill="statusColor" />
      <text x="30" y="158" :fill="textColor" font-size="10.8" font-weight="bold">{{ node.name }}</text>
      <text x="143" y="159" :fill="strokeColor" font-size="11" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower ?? 96.8) }}{{ node.props?.unit || 'kW' }}
      </text>
      <text x="30" y="169" :fill="subTextColor" font-size="8.6">
        DC {{ formatNum(node.props?.dcPower ?? 98.4) }}kW · 效 {{ node.props?.efficiency ?? 98.6 }}%
      </text>
    </svg>

    <!-- ==================== 20C. 平面图标准 DC/AC 逆变符号 (dc_ac_inverter) ==================== -->
    <svg
      v-else-if="node.type === 'dc_ac_inverter'"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 130 140"
      preserveAspectRatio="xMidYMid meet"
    >
      <defs>
        <linearGradient :id="`${uid}_symOrange`" x1="0%" y1="0%" x2="100%" y2="100%">
          <stop offset="0%" stop-color="#fb923c" />
          <stop offset="55%" stop-color="#f97316" />
          <stop offset="100%" stop-color="#ea580c" />
        </linearGradient>
      </defs>

      <!-- 外框投影 -->
      <rect x="24" y="12" width="86" height="86" rx="4" :fill="shadowColor" :fill-opacity="shadowOpacity" />
      <!-- 橙白对角 DC / AC 方形主图元 -->
      <polygon points="22,9 108,9 22,95" :fill="`url(#${uid}_symOrange)`" />
      <polygon points="108,9 108,95 22,95" fill="#ffffff" />
      <line x1="22" y1="95" x2="108" y2="9" stroke="#ea580c" stroke-width="2.4" />
      <rect x="22" y="9" width="86" height="86" rx="3" fill="none" stroke="#f97316" stroke-width="2.6" />
      <text x="48" y="44" fill="#ffffff" font-size="25" font-weight="800" text-anchor="middle">DC</text>
      <text x="82" y="80" fill="#ea580c" font-size="25" font-weight="800" text-anchor="middle">AC</text>
      <!-- 右上角实时状态灯 -->
      <circle cx="101" cy="16" r="3.6" :fill="statusColor" stroke="#ffffff" stroke-width="1" />

      <!-- 悬浮 HUD 铭牌 -->
      <rect x="6" y="104" width="118" height="29" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.4" />
      <circle cx="18" cy="118.5" r="3.8" :fill="statusColor" />
      <text x="26" y="117" :fill="textColor" font-size="10.2" font-weight="bold">{{ node.name }}</text>
      <text x="116" y="118" :fill="strokeColor" font-size="10.5" font-weight="bold" text-anchor="end">
        {{ formatNum(node.props?.activePower ?? 386.4) }}{{ node.props?.unit || 'kW' }}
      </text>
      <text x="26" y="128" :fill="subTextColor" font-size="8.4">
        效 {{ node.props?.efficiency ?? 98.2 }}% · {{ isRunning ? '并网运行' : '停机' }}
      </text>
    </svg>

    <!-- ==================== 21. 管道温压流量测点 (sensor_node) ==================== -->
    <g v-else-if="node.type === 'sensor_node'">
      <rect x="2" y="3" :width="w" :height="h" rx="14" :fill="shadowColor" :fill-opacity="shadowOpacity" />
      <rect x="0" y="0" :width="w" :height="h" rx="14" :fill="hudBg" :stroke="strokeColor" stroke-width="1.6" />
      <circle cx="17" :cy="h / 2" r="9" :fill="panelInnerFill" :stroke="strokeColor" stroke-width="1.2" />
      <circle cx="17" :cy="h / 2" r="4.5" :fill="statusColor" />
      <text x="31" :y="h / 2 - 3" :fill="subTextColor" font-size="10">{{ node.name }}</text>
      <text x="31" :y="h / 2 + 12" :fill="strokeColor" font-size="13.5" font-weight="bold" font-family="monospace">
        {{ formatNum(node.props?.activePower ?? 48.6) }} {{ node.props?.unit || '℃' }}
      </text>
    </g>

    <!-- ==================== 23. 工程多行遥测面板 (telemetry_panel) ==================== -->
    <g v-else-if="node.type === 'telemetry_panel'">
      <rect x="3" y="5" :width="w" :height="h" rx="8" :fill="shadowColor" :fill-opacity="shadowOpacity" />
      <rect x="0" y="0" :width="w" :height="h" rx="8" :fill="hudBg" :stroke="strokeColor" stroke-width="1.8" />
      <rect x="6" y="6" :width="w - 12" height="24" rx="4" :fill="strokeColor" fill-opacity="0.14" />
      <circle cx="17" cy="18" r="4" :fill="statusColor" />
      <text x="27" y="22" :fill="strokeColor" font-size="12" font-weight="bold">{{ node.name }}</text>

      <g v-for="(row, idx) in (node.props?.rows || [])" :key="idx">
        <line
          v-if="idx > 0"
          x1="10"
          :y1="33 + idx * 23"
          :x2="w - 10"
          :y2="33 + idx * 23"
          :stroke="subTextColor"
          stroke-opacity="0.18"
          stroke-width="0.8"
        />
        <text x="12" :y="48 + idx * 23" :fill="subTextColor" font-size="11">
          {{ row.label }}:
        </text>
        <text :x="w - 12" :y="48 + idx * 23" :fill="adaptColor(row.color) || strokeColor" font-size="12" font-weight="bold" text-anchor="end" font-family="monospace">
          {{ row.value }}
        </text>
      </g>
    </g>

    <!-- ==================== 24. 顶部/底部大屏全局监控统计栏 (header_banner) ==================== -->
    <g v-else-if="node.type === 'header_banner'">
      <rect x="2" y="4" :width="w" :height="h" rx="8" :fill="shadowColor" :fill-opacity="shadowOpacity" />
      <rect x="0" y="0" :width="w" :height="h" rx="8" :fill="hudBg" :stroke="strokeColor" stroke-width="1.6" />
      <rect x="12" y="12" width="6" :height="Math.max(18, h - 24)" rx="3" :fill="strokeColor" />
      <text v-if="node.props?.showTitle !== false" x="28" :y="h / 2 + 6" :fill="textColor" font-size="17" font-weight="bold">
        {{ node.name }}
      </text>
      <g
        v-for="(item, idx) in (node.props?.items || [])"
        :key="idx"
        :transform="`translate(${(node.props?.showTitle === false ? 28 : 420) + idx * 195}, 10)`"
      >
        <rect width="182" :height="Math.max(24, h - 20)" rx="5" :fill="panelInnerFill" :stroke="panelBorder" stroke-width="1.1" />
        <text x="10" :y="(h - 20) / 2 + 4" :fill="subTextColor" font-size="11">{{ item.label }}:</text>
        <text x="172" :y="(h - 20) / 2 + 4" :fill="adaptColor(item.color) || strokeColor" font-size="12.5" font-weight="bold" text-anchor="end" font-family="monospace">
          {{ item.value }}
        </text>
      </g>
    </g>

    <!-- ==================== 25. 玻璃拟态数据指标卡 (data_card) ==================== -->
    <g v-else-if="node.type === 'data_card'">
      <rect x="2" y="4" :width="w" :height="h" rx="10" :fill="shadowColor" :fill-opacity="shadowOpacity" />
      <rect x="0" y="0" :width="w" :height="h" rx="10" :fill="hudBg" :stroke="strokeColor" stroke-width="1.6" />
      <rect x="0" y="0" width="6" :height="h" rx="3" :fill="strokeColor" />
      <circle :cx="w - 14" cy="14" r="3.5" :fill="statusColor" />
      <text x="16" y="24" :fill="subTextColor" font-size="11">
        {{ node.name }} · {{ node.props?.subtitle || '实时指标' }}
      </text>
      <text x="16" y="54" :fill="strokeColor" font-size="22" font-weight="bold" font-family="monospace">
        {{ formatNum(node.props?.activePower) }}
        <tspan font-size="12" :fill="textColor">{{ node.props?.unit || '' }}</tspan>
      </text>
    </g>

    <!-- ==================== 17. 科技感标题文本标签 (text_label) ==================== -->
    <g v-else-if="node.type === 'text_label'">
      <text
        :x="w / 2"
        :y="h / 2 + 6"
        :fill="strokeColor"
        :font-size="node.props?.fontSize || 18"
        font-weight="bold"
        text-anchor="middle"
        letter-spacing="1.2"
      >
        {{ node.name }}
      </text>
    </g>

    <!-- ==================== 18. 外部导入的自定义 SVG 图元 (custom_svg) ==================== -->
    <g v-else-if="node.type === 'custom_svg'">
      <ellipse :cx="w / 2" :cy="h - 24" :rx="w * 0.36" ry="10" :fill="strokeColor" fill-opacity="0.16" :stroke="strokeColor" stroke-opacity="0.5" />
      <svg
        x="6"
        y="4"
        :width="Math.max(20, w - 12)"
        :height="Math.max(20, h - 34)"
        :viewBox="node.props?.viewBox || '0 0 100 100'"
        preserveAspectRatio="xMidYMid meet"
        v-html="node.props?.svgInner || ''"
      />
      <rect x="4" :y="h - 26" :width="w - 8" height="24" rx="12" :fill="hudBg" :stroke="strokeColor" stroke-width="1.3" />
      <text :x="w / 2" :y="h - 10" :fill="textColor" font-size="11" font-weight="bold" text-anchor="middle">
        {{ node.name }}
        <tspan v-if="node.props?.activePower" :fill="strokeColor">
          · {{ formatNum(node.props.activePower) }}{{ node.props?.unit || 'kW' }}
        </tspan>
      </text>
    </g>

    <!-- ==================== 4.8 圆形表盘仪 (gauge_meter) ==================== -->
    <g v-else-if="node.type === 'gauge_meter'">
      <defs>
        <linearGradient :id="`${uid}_gaugeArc`" x1="0%" y1="100%" x2="100%" y2="0%">
          <stop offset="0%" stop-color="#0ea5e9" />
          <stop offset="65%" stop-color="#22d3ee" />
          <stop offset="100%" :stop-color="gaugeInAlarm ? '#ef4444' : '#4ade80'" />
        </linearGradient>
      </defs>
      <rect x="0" y="0" :width="w" :height="h" rx="14" :fill="hudBg" :stroke="gaugeInAlarm ? '#ef4444' : strokeColor" stroke-width="1.8" />
      <text
        v-if="node.props?.showTitle !== false"
        :x="w / 2"
        y="20"
        :fill="textColor"
        font-size="11.5"
        font-weight="600"
        text-anchor="middle"
      >{{ node.name }}</text>

      <!-- 表盘背景底弧 (240deg sweep) -->
      <path :d="gaugeData.trackPath" fill="none" :stroke="isLight ? '#e2e8f0' : '#1e293b'" stroke-width="11" stroke-linecap="round" />
      <!-- 高限危险弧段 -->
      <path
        v-if="gaugeData.dangerPath"
        :d="gaugeData.dangerPath"
        fill="none"
        stroke="#ef4444"
        stroke-opacity="0.32"
        stroke-width="11"
        stroke-linecap="round"
      />
      <!-- 实时值进给弧 -->
      <path
        v-if="gaugeData.valuePath"
        :d="gaugeData.valuePath"
        fill="none"
        :stroke="gaugeInAlarm ? '#ef4444' : `url(#${uid}_gaugeArc)`"
        stroke-width="11"
        stroke-linecap="round"
      />
      <!-- 刻度线 -->
      <line
        v-for="(tk, idx) in gaugeData.ticks"
        :key="`gt_${idx}`"
        :x1="tk.x1"
        :y1="tk.y1"
        :x2="tk.x2"
        :y2="tk.y2"
        :stroke="subTextColor"
        :stroke-width="tk.major ? 1.8 : 1"
        stroke-opacity="0.7"
      />
      <!-- 表盘指针 -->
      <polygon
        :points="`${gaugeData.needleTip.x},${gaugeData.needleTip.y} ${gaugeData.needleBaseL.x},${gaugeData.needleBaseL.y} ${gaugeData.needleBaseR.x},${gaugeData.needleBaseR.y}`"
        :fill="gaugeInAlarm ? '#ef4444' : isLight ? '#1e293b' : '#f8fafc'"
      />
      <circle :cx="gaugeData.cx" :cy="gaugeData.cy" r="6" :fill="gaugeInAlarm ? '#ef4444' : '#0284c7'" :stroke="isLight ? '#ffffff' : '#0f172a'" stroke-width="2" />

      <!-- 中央实时数字读数 -->
      <text
        :x="gaugeData.cx"
        :y="gaugeData.cy + gaugeData.r * 0.62"
        :fill="gaugeInAlarm ? '#ef4444' : textColor"
        font-size="16"
        font-weight="700"
        text-anchor="middle"
      >{{ formatNum(gaugeData.val, 1) }} <tspan font-size="11" :fill="subTextColor">{{ node.props?.unit || '%' }}</tspan></text>
      <text :x="gaugeData.cx - gaugeData.r * 0.72" :y="h - 10" :fill="subTextColor" font-size="9" text-anchor="middle">{{ gaugeData.min }}</text>
      <text :x="gaugeData.cx + gaugeData.r * 0.72" :y="h - 10" :fill="subTextColor" font-size="9" text-anchor="middle">{{ gaugeData.max }}</text>
    </g>

    <!-- ==================== 4.9 实时趋势曲线卡片 (trend_chart) ==================== -->
    <g v-else-if="node.type === 'trend_chart'">
      <defs>
        <linearGradient :id="`${uid}_trendFill`" x1="0%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" :stop-color="adaptColor(node.color || '#0891b2')" stop-opacity="0.28" />
          <stop offset="100%" :stop-color="adaptColor(node.color || '#0891b2')" stop-opacity="0.02" />
        </linearGradient>
      </defs>
      <rect x="0" y="0" :width="w" :height="h" rx="10" :fill="hudBg" :stroke="isAlarmVisual ? '#ef4444' : strokeColor" stroke-width="1.6" />
      <!-- 顶部标题栏与当前读数 -->
      <rect x="0" y="0" :width="w" height="28" rx="10" :fill="adaptColor(node.color || '#0891b2')" fill-opacity="0.1" />
      <circle cx="14" cy="14" r="4" :fill="isAlarmVisual ? '#ef4444' : statusColor" />
      <text x="24" y="18" :fill="textColor" font-size="11.5" font-weight="600">{{ node.name }}</text>
      <text :x="w - 10" y="18" :fill="isAlarmVisual ? '#ef4444' : strokeColor" font-size="12" font-weight="700" text-anchor="end">
        {{ formatNum(trendData.latestVal, 1) }} {{ node.props?.unit || 'kW' }}
      </text>

      <!-- 背景水平网格线 -->
      <g v-for="(gy, gi) in trendData.gridY" :key="`tg_${gi}`">
        <line
          :x1="trendData.padL"
          :y1="gy.y"
          :x2="w - trendData.padR"
          :y2="gy.y"
          :stroke="subTextColor"
          stroke-opacity="0.22"
          stroke-dasharray="3,3"
          stroke-width="1"
        />
        <text :x="trendData.padL - 4" :y="gy.y + 3" :fill="subTextColor" font-size="8.5" text-anchor="end">{{ gy.label }}</text>
      </g>

      <!-- 高限告警虚线 -->
      <line
        v-if="trendData.alarmY !== null"
        :x1="trendData.padL"
        :y1="trendData.alarmY"
        :x2="w - trendData.padR"
        :y2="trendData.alarmY"
        stroke="#ef4444"
        stroke-dasharray="5,3"
        stroke-width="1.2"
        stroke-opacity="0.85"
      />

      <!-- 渐变面积填充与曲线 -->
      <polygon v-if="trendData.areaPoints" :points="trendData.areaPoints" :fill="`url(#${uid}_trendFill)`" />
      <polyline
        v-if="trendData.linePoints"
        :points="trendData.linePoints"
        fill="none"
        :stroke="adaptColor(node.color || '#0891b2')"
        stroke-width="2.2"
        stroke-linejoin="round"
        stroke-linecap="round"
      />
      <!-- 末端高亮数据点 -->
      <circle
        v-if="trendData.lastPt"
        :cx="trendData.lastPt.x"
        :cy="trendData.lastPt.y"
        r="5.5"
        :fill="adaptColor(node.color || '#0891b2')"
        fill-opacity="0.28"
      />
      <circle
        v-if="trendData.lastPt"
        :cx="trendData.lastPt.x"
        :cy="trendData.lastPt.y"
        r="3"
        fill="#ffffff"
        :stroke="adaptColor(node.color || '#0891b2')"
        stroke-width="1.8"
      />
    </g>

    <!-- ==================== 2D 一次设备标准电气符号 (12项：QF/QS/QL/Q/FU/F/L/G/T) ==================== -->
    <svg
      v-else-if="isPrimary2DSym"
      x="0"
      y="0"
      :width="w"
      :height="h"
      viewBox="0 0 136 104"
      preserveAspectRatio="xMidYMid meet"
    >
      <!-- 透明点击热区，保证细线条 2D 符号在白底画布上轻松点选与拖拽 -->
      <rect x="0" y="0" width="136" height="104" fill="transparent" />

      <!-- 1. 断路器 (QF) -->
      <g
        v-if="node.type === 'sym_qf'"
        :transform="symIsHoriz ? 'rotate(90 68 52)' : undefined"
        fill="none"
        :stroke="symInkColor"
        stroke-linecap="square"
        stroke-linejoin="miter"
      >
        <line x1="68" :y1="symLeadTopY" x2="68" y2="35" stroke-width="3.2" />
        <line x1="60.5" y1="27.5" x2="75.5" y2="42.5" stroke-width="3" stroke-linecap="butt" />
        <line x1="75.5" y1="27.5" x2="60.5" y2="42.5" stroke-width="3" stroke-linecap="butt" />
        <g class="scada-sym-blade" :transform="symBladeTransform">
          <line x1="68" y1="68" x2="68" y2="35" stroke-width="3.2" stroke-linecap="round" />
        </g>
        <line x1="68" y1="68" x2="68" :y2="symLeadBotY" stroke-width="3.2" />
      </g>

      <!-- 2. 隔离开关 (QS) -->
      <g
        v-else-if="node.type === 'sym_qs'"
        :transform="symIsHoriz ? 'rotate(90 68 52)' : undefined"
        fill="none"
        :stroke="symInkColor"
        stroke-linecap="square"
        stroke-linejoin="miter"
      >
        <line x1="68" :y1="symLeadTopY" x2="68" y2="36" stroke-width="3.2" />
        <line x1="59" y1="36" x2="77" y2="36" stroke-width="3.2" stroke-linecap="butt" />
        <g class="scada-sym-blade" :transform="symBladeTransform">
          <line x1="68" y1="68" x2="68" y2="36" stroke-width="3.2" stroke-linecap="round" />
        </g>
        <line x1="68" y1="68" x2="68" :y2="symLeadBotY" stroke-width="3.2" />
      </g>

      <!-- 3. 负荷开关 (QL) -->
      <g
        v-else-if="node.type === 'sym_ql'"
        :transform="symIsHoriz ? 'rotate(90 68 52)' : undefined"
        fill="none"
        :stroke="symInkColor"
        stroke-linecap="square"
        stroke-linejoin="miter"
      >
        <line x1="68" :y1="symLeadTopY" x2="68" y2="34" stroke-width="3.2" />
        <line x1="59" y1="34" x2="77" y2="34" stroke-width="3.2" stroke-linecap="butt" />
        <g class="scada-sym-blade" :transform="symBladeTransform">
          <line x1="68" y1="68" x2="68" y2="36" stroke-width="3.2" stroke-linecap="round" />
        </g>
        <circle cx="68" cy="39.5" r="4" :fill="symCanvasBg" stroke-width="2.4" />
        <line x1="68" y1="68" x2="68" :y2="symLeadBotY" stroke-width="3.2" />
      </g>

      <!-- 4. 熔断器式负荷开关 (Q) -->
      <g
        v-else-if="node.type === 'sym_fuse_ql'"
        :transform="symIsHoriz ? 'rotate(90 68 52)' : undefined"
        fill="none"
        :stroke="symInkColor"
        stroke-linecap="square"
        stroke-linejoin="miter"
      >
        <line x1="68" :y1="symLeadTopY" x2="68" y2="34" stroke-width="3.2" />
        <line x1="59" y1="34" x2="77" y2="34" stroke-width="3.2" stroke-linecap="butt" />
        <g class="scada-sym-blade" :transform="symBladeTransform">
          <line x1="68" y1="68" x2="68" y2="36" stroke-width="2.8" stroke-linecap="round" />
          <rect x="62.2" y="43.8" width="11.6" height="19.2" fill="none" stroke-width="2.1" />
        </g>
        <circle cx="68" cy="39.5" r="4" :fill="symCanvasBg" stroke-width="2.4" />
        <line x1="68" y1="68" x2="68" :y2="symLeadBotY" stroke-width="3.2" />
      </g>

      <!-- 5. 熔断器式隔离开关 (Q) -->
      <g
        v-else-if="node.type === 'sym_fuse_qs'"
        :transform="symIsHoriz ? 'rotate(90 68 52)' : undefined"
        fill="none"
        :stroke="symInkColor"
        stroke-linecap="square"
        stroke-linejoin="miter"
      >
        <line x1="68" :y1="symLeadTopY" x2="68" y2="36" stroke-width="3.2" />
        <line x1="59" y1="36" x2="77" y2="36" stroke-width="3.2" stroke-linecap="butt" />
        <g class="scada-sym-blade" :transform="symBladeTransform">
          <line x1="68" y1="68" x2="68" y2="36" stroke-width="2.8" stroke-linecap="round" />
          <rect x="62.2" y="40.5" width="11.6" height="22" fill="none" stroke-width="2.1" />
        </g>
        <line x1="68" y1="68" x2="68" :y2="symLeadBotY" stroke-width="3.2" />
      </g>

      <!-- 6. 跌落式熔断器 (FU) -->
      <g
        v-else-if="node.type === 'sym_dropout_fuse'"
        :transform="symIsHoriz ? 'rotate(90 68 52)' : undefined"
        fill="none"
        :stroke="symInkColor"
        stroke-linecap="square"
        stroke-linejoin="miter"
      >
        <line x1="68" :y1="symLeadTopY" x2="68" y2="36" stroke-width="3.2" />
        <line x1="59" y1="36" x2="77" y2="36" stroke-width="3.2" stroke-linecap="butt" />
        <g class="scada-sym-blade" :transform="symBladeTransform">
          <line x1="68" y1="68" x2="68" y2="36" stroke-width="2.8" stroke-linecap="round" />
          <rect x="62.2" y="40.5" width="11.6" height="22" fill="none" stroke-width="2.1" />
        </g>
        <!-- 跌落方向指示箭头 ↙ -->
        <line x1="48" y1="62" x2="34.5" y2="75.5" stroke-width="2.4" stroke-linecap="butt" />
        <polygon points="28,82 32.1,71.9 38.1,77.9" :fill="symInkColor" stroke="none" />
        <line x1="68" y1="68" x2="68" :y2="symLeadBotY" stroke-width="3.2" />
      </g>

      <!-- 7. 熔断器 (FU) -->
      <g
        v-else-if="node.type === 'sym_fuse'"
        :transform="symIsHoriz ? 'rotate(90 68 52)' : undefined"
        fill="none"
        :stroke="symInkColor"
        stroke-linecap="square"
        stroke-linejoin="miter"
      >
        <line x1="68" :y1="symLeadTopY" x2="68" :y2="symLeadBotY" stroke-width="3.2" />
        <rect x="56" y="21" width="24" height="62" fill="none" stroke-width="3.2" />
      </g>

      <!-- 8. 避雷器 (F) -->
      <g
        v-else-if="node.type === 'sym_arrester'"
        :transform="symIsHoriz ? 'rotate(90 68 52)' : undefined"
        fill="none"
        :stroke="symInkColor"
        stroke-linecap="square"
        stroke-linejoin="miter"
      >
        <line x1="68" :y1="symLeadTopY" x2="68" y2="47" stroke-width="3.2" />
        <rect x="56" y="21" width="24" height="62" fill="none" stroke-width="3.2" />
        <polygon points="61,44 75,44 68,62" :fill="symInkColor" stroke="none" />
        <line x1="68" y1="83" x2="68" :y2="symLeadBotY" stroke-width="3.2" />
      </g>

      <!-- 9. 电抗器 (L) -->
      <g
        v-else-if="node.type === 'sym_reactor'"
        :transform="symIsHoriz ? 'rotate(90 68 52)' : undefined"
        fill="none"
        :stroke="symInkColor"
        stroke-linecap="square"
        stroke-linejoin="miter"
      >
        <line x1="68" :y1="symLeadTopY" x2="68" y2="28" stroke-width="3.2" />
        <path d="M 68 28 A 22 22 0 1 0 90 50" stroke-width="3.2" stroke-linecap="butt" />
        <line x1="68" y1="50" x2="90" y2="50" stroke-width="3.2" stroke-linecap="butt" />
        <line x1="68" y1="50" x2="68" :y2="symLeadBotY" stroke-width="3.2" />
      </g>

      <!-- 10. 分裂电抗器 (L) -->
      <g
        v-else-if="node.type === 'sym_split_reactor'"
        :transform="symIsHoriz ? 'rotate(-90 68 52)' : undefined"
        fill="none"
        :stroke="symInkColor"
        stroke-linecap="square"
        stroke-linejoin="miter"
      >
        <line x1="68" :y1="symLeadTopY" x2="68" :y2="symIsHoriz ? 24 : 20" stroke-width="3.2" />
        <path
          :d="symIsHoriz ? 'M 40 52 A 28 28 0 0 1 96 52' : 'M 40 48 A 28 28 0 0 1 96 48'"
          stroke-width="3.2"
          stroke-linecap="butt"
        />
        <path
          :d="symIsHoriz ? 'M 40 52 A 13 13 0 0 0 53 65 L 53 52' : 'M 40 48 A 13 13 0 0 0 53 61 L 53 48'"
          stroke-width="3.2"
          stroke-linecap="butt"
        />
        <path
          :d="symIsHoriz ? 'M 53 52 L 27.2 52 L 27.2 120' : 'M 53 48 L 27.2 48 L 27.2 104'"
          stroke-width="3.2"
        />
        <path
          :d="symIsHoriz ? 'M 96 52 A 13 13 0 0 1 83 65 L 83 52' : 'M 96 48 A 13 13 0 0 1 83 61 L 83 48'"
          stroke-width="3.2"
          stroke-linecap="butt"
        />
        <path
          :d="symIsHoriz ? 'M 83 52 L 108.8 52 L 108.8 120' : 'M 83 48 L 108.8 48 L 108.8 104'"
          stroke-width="3.2"
        />
      </g>

      <!-- 11. 交流发电机 (G) -->
      <g
        v-else-if="node.type === 'sym_ac_generator'"
        fill="none"
        :stroke="symInkColor"
        stroke-linecap="square"
      >
        <template v-if="symIsHoriz">
          <line x1="0" y1="52" x2="45" y2="52" stroke-width="3.2" />
          <circle cx="68" cy="52" r="23" stroke-width="3.2" />
          <path d="M 51 52 C 55 40, 63 40, 68 52 C 73 64, 81 64, 85 52" stroke-width="3.2" stroke-linecap="round" />
        </template>
        <template v-else>
          <line x1="68" y1="0" x2="68" :y2="symShowLabel || isStencilNode ? 19 : 29" stroke-width="3.2" />
          <circle cx="68" :cy="symShowLabel || isStencilNode ? 42 : 52" r="23" stroke-width="3.2" />
          <path
            :d="
              symShowLabel || isStencilNode
                ? 'M 51 42 C 55 30, 63 30, 68 42 C 73 54, 81 54, 85 42'
                : 'M 51 52 C 55 40, 63 40, 68 52 C 73 64, 81 64, 85 52'
            "
            stroke-width="3.2"
            stroke-linecap="round"
          />
        </template>
      </g>

      <!-- 12. 双绕组变压器 (T) -->
      <g
        v-else-if="node.type === 'sym_two_winding_tx'"
        :transform="symIsHoriz ? 'rotate(90 68 52)' : undefined"
        fill="none"
        :stroke="symInkColor"
        stroke-linecap="square"
      >
        <line x1="68" :y1="symLeadTopY" x2="68" y2="19" stroke-width="3.2" />
        <circle cx="68" cy="38" r="19" stroke-width="3.2" />
        <circle cx="68" cy="64" r="19" stroke-width="3.2" />
        <line x1="68" y1="83" x2="68" :y2="symLeadBotY" stroke-width="3.2" />
      </g>

      <!-- 配套标准文字符号框 [QF]/[QS]/[QL]/[Q]/[FU]/[F]/[L]/[G]/[T] 与设备名称 -->
      <g v-if="symShowLabel || isStencilNode" style="pointer-events: none">
        <!-- A. 分裂电抗器：竖向放下方中心空档，横向放右侧分支空档 -->
        <template v-if="node.type === 'sym_split_reactor'">
          <template v-if="symIsHoriz">
            <text
              v-if="!isStencilNode"
              x="108"
              y="43"
              text-anchor="middle"
              :fill="textColor"
              font-size="8.8"
              font-weight="600"
            >
              {{ node.name }}
            </text>
            <rect
              x="93"
              :y="isStencilNode ? 43 : 48"
              width="30"
              height="17"
              rx="1.5"
              :fill="symBadgeBg"
              :stroke="symInkColor"
              stroke-width="1.35"
            />
            <text
              x="108"
              :y="isStencilNode ? 55.5 : 60.5"
              text-anchor="middle"
              :fill="symInkColor"
              font-size="11"
              font-weight="700"
            >
              {{ symBadgeText }}
            </text>
          </template>
          <template v-else>
            <text
              v-if="!isStencilNode"
              x="68"
              y="77"
              text-anchor="middle"
              :fill="textColor"
              font-size="9.2"
              font-weight="600"
            >
              {{ node.name }}
            </text>
            <rect
              x="52"
              :y="isStencilNode ? 73 : 82"
              width="32"
              height="17"
              rx="1.5"
              :fill="symBadgeBg"
              :stroke="symInkColor"
              stroke-width="1.35"
            />
            <text
              x="68"
              :y="isStencilNode ? 85.5 : 94.5"
              text-anchor="middle"
              :fill="symInkColor"
              font-size="11"
              font-weight="700"
            >
              {{ symBadgeText }}
            </text>
          </template>
        </template>

        <!-- B. 交流发电机：竖向放圆下方（与参考图一致），横向放圆右侧 -->
        <template v-else-if="node.type === 'sym_ac_generator'">
          <template v-if="symIsHoriz">
            <text
              v-if="!isStencilNode"
              x="114"
              y="40"
              text-anchor="middle"
              :fill="textColor"
              font-size="9"
              font-weight="600"
            >
              {{ node.name }}
            </text>
            <rect
              x="98"
              :y="isStencilNode ? 43 : 46"
              width="32"
              height="18"
              rx="1.5"
              :fill="symBadgeBg"
              :stroke="symInkColor"
              stroke-width="1.35"
            />
            <text
              x="114"
              :y="isStencilNode ? 56 : 59"
              text-anchor="middle"
              :fill="symInkColor"
              font-size="11.5"
              font-weight="700"
            >
              {{ symBadgeText }}
            </text>
          </template>
          <template v-else>
            <text
              v-if="!isStencilNode"
              x="68"
              y="79"
              text-anchor="middle"
              :fill="textColor"
              font-size="9.5"
              font-weight="600"
            >
              {{ node.name }}
            </text>
            <rect
              x="52"
              :y="isStencilNode ? 74 : 84"
              width="32"
              height="17"
              rx="1.5"
              :fill="symBadgeBg"
              :stroke="symInkColor"
              stroke-width="1.35"
            />
            <text
              x="68"
              :y="isStencilNode ? 86.5 : 96.5"
              text-anchor="middle"
              :fill="symInkColor"
              font-size="11.5"
              font-weight="700"
            >
              {{ symBadgeText }}
            </text>
          </template>
        </template>

        <!-- C. 其余 10 项：横向放符号正下方单行，竖向放右侧（不遮挡上下连线轴） -->
        <template v-else-if="symIsHoriz">
          <rect
            :x="isStencilNode ? 51 : 10"
            y="82"
            :width="isStencilNode ? 34 : 28"
            height="16"
            rx="1.5"
            :fill="symBadgeBg"
            :stroke="symInkColor"
            stroke-width="1.35"
          />
          <text
            :x="isStencilNode ? 68 : 24"
            y="93.8"
            text-anchor="middle"
            :fill="symInkColor"
            :font-size="isStencilNode ? 11 : 10"
            font-weight="700"
          >
            {{ symBadgeText }}
          </text>
          <text
            v-if="!isStencilNode"
            x="43"
            y="93.4"
            text-anchor="start"
            :fill="textColor"
            font-size="8.6"
            font-weight="600"
          >
            {{ node.name }}{{ isPrimary2DSwitchNode ? (isRunning ? '·合' : '·分') : '' }}
          </text>
        </template>

        <template v-else>
          <template v-if="!isStencilNode">
            <text
              v-if="symNameLines.length === 1"
              x="114"
              y="36"
              text-anchor="middle"
              :fill="textColor"
              font-size="9.5"
              font-weight="600"
            >
              {{ symNameLines[0] }}
            </text>
            <template v-else-if="symNameLines.length >= 2">
              <text x="114" y="25.5" text-anchor="middle" :fill="textColor" font-size="9" font-weight="600">
                {{ symNameLines[0] }}
              </text>
              <text x="114" y="36.5" text-anchor="middle" :fill="textColor" font-size="9" font-weight="600">
                {{ symNameLines[1] }}
              </text>
            </template>
          </template>
          <rect
            x="97"
            y="42"
            width="34"
            height="19"
            rx="1.5"
            :fill="symBadgeBg"
            :stroke="symInkColor"
            stroke-width="1.35"
          />
          <text x="114" y="55.5" text-anchor="middle" :fill="symInkColor" font-size="11.5" font-weight="700">
            {{ symBadgeText }}
          </text>
          <text
            v-if="!isStencilNode && isPrimary2DSwitchNode"
            x="114"
            y="72.5"
            text-anchor="middle"
            :fill="isRunning ? '#dc2626' : subTextColor"
            font-size="8.6"
            font-weight="700"
          >
            {{ isRunning ? '合闸' : '分闸' }}
          </text>
        </template>
      </g>
    </svg>

    <!-- 兜底通用图元 -->
    <g v-else>
      <rect x="0" y="0" :width="w" :height="h" rx="10" :fill="hudBg" :stroke="strokeColor" stroke-width="2" />
      <text :x="w / 2" :y="h / 2 + 4" :fill="textColor" font-size="12" text-anchor="middle">{{ node.name }}</text>
    </g>

    <!-- ==================== 全局告警视觉脉冲与越限角标 ==================== -->
    <g v-if="isAlarmVisual && node.type !== 'zone_platform' && node.type !== 'header_banner'" class="scada-alarm-overlay">
      <rect
        x="-3"
        y="-3"
        :width="w + 6"
        :height="h + 6"
        rx="10"
        fill="#ef4444"
        fill-opacity="0.1"
        stroke="#ef4444"
        stroke-width="2.2"
        stroke-dasharray="6,3"
        class="scada-alarm-pulse"
      />
      <g :transform="`translate(${Math.max(12, w - 10)}, 10)`">
        <circle cx="0" cy="0" r="9.5" fill="#ef4444" stroke="#ffffff" stroke-width="1.5" />
        <text x="0" y="3.5" fill="#ffffff" font-size="11" font-weight="800" text-anchor="middle">!</text>
      </g>
    </g>

    <!-- 电池柜/集装箱右上角快捷「开门 / 关门」控制胶囊 -->
    <g
      v-if="hasDoor"
      :transform="`translate(${Math.max(6, w - 58)}, 4)`"
      style="cursor: pointer"
      @mousedown.stop
      @click.stop="emit('toggle-door', node)"
    >
      <rect
        x="0"
        y="0"
        width="54"
        height="17"
        rx="8.5"
        :fill="isDoorOpen ? '#0ea5e9' : '#1e293b'"
        fill-opacity="0.9"
        stroke="#ffffff"
        stroke-width="0.9"
      />
      <text x="27" y="11.2" fill="#ffffff" font-size="8.6" font-weight="bold" text-anchor="middle">
        {{ isDoorOpen ? '关门' : '开门查看' }}
      </text>
    </g>
  </g>
</template>

<script setup>
import { computed } from 'vue'
import { hasCabinetDoor, isPrimary2DSymbol, isPrimary2DSwitch } from './scadaSymbols'

const props = defineProps({
  node: {
    type: Object,
    required: true
  },
  theme: {
    type: String,
    default: 'light'
  },
  isAlarming: {
    type: Boolean,
    default: false
  }
})

const emit = defineEmits(['toggle-door', 'inspect-pack'])

const isDoorOpen = computed(() => {
  if (props.node.props?.doorOpen !== undefined) return Boolean(props.node.props.doorOpen)
  return ['battery_rack', 'bess_rack_container'].includes(props.node.type)
})

const hasDoor = computed(() => hasCabinetDoor(props.node.type))

const triggerInspectPack = (clusterIdx = 1, packIdx = 1) => {
  emit('inspect-pack', { node: props.node, clusterIdx, packIdx })
}

const uid = computed(() => `scada_${String(props.node.id || 'n').replace(/[^a-zA-Z0-9_-]/g, '_')}`)
const w = computed(() => Number(props.node.width) || 140)
const h = computed(() => Number(props.node.height) || 110)

const isLight = computed(() => props.theme !== 'dark')
const isRunning = computed(() => (props.node.props?.status || 'RUNNING') === 'RUNNING')

const LIGHT_COLOR_MAP = {
  '#4ade80': '#16a34a',
  '#38bdf8': '#0284c7',
  '#fbbf24': '#d97706',
  '#e2e8f0': '#1e293b',
  '#f87171': '#dc2626',
  '#fca5a5': '#dc2626',
  '#22d3ee': '#0891b2'
}

const adaptColor = (hex) => {
  if (!hex || !isLight.value) return hex || '#0284c7'
  return LIGHT_COLOR_MAP[String(hex).toLowerCase()] || hex
}

const statusColor = computed(() => {
  const st = props.node.props?.status || 'RUNNING'
  if (st === 'ALARM') return '#ef4444'
  if (st === 'STOPPED') return '#94a3b8'
  return '#22c55e'
})

const strokeColor = computed(() => {
  if (props.node.props?.status === 'ALARM') return '#ef4444'
  return adaptColor(props.node.color || '#0284c7')
})

const hudBg = computed(() => (isLight.value ? 'rgba(255,255,255,0.96)' : 'rgba(9, 17, 34, 0.92)'))
const panelFill = computed(() => (isLight.value ? '#ffffff' : '#111c33'))
const panelInnerFill = computed(() => (isLight.value ? '#f8fafc' : '#091122'))
const panelBorder = computed(() => (isLight.value ? '#cbd5e1' : '#334155'))
const shadowColor = computed(() => (isLight.value ? '#64748b' : '#020617'))
const shadowOpacity = computed(() => (isLight.value ? 0.2 : 0.55))
const textColor = computed(() => (isLight.value ? '#0f172a' : '#f1f5f9'))
const subTextColor = computed(() => (isLight.value ? '#475569' : '#94a3b8'))

const formatNum = (val, digits = 1) => {
  if (val === undefined || val === null || val === '') return '0'
  const n = Number(val)
  if (Number.isNaN(n)) return val
  return Number.isInteger(n) ? String(n) : n.toFixed(digits)
}

const isAlarmVisual = computed(
  () => Boolean(props.isAlarming || props.node.props?.status === 'ALARM')
)

const PRIMARY_2D_DEFAULT_CODES = {
  sym_qf: 'QF',
  sym_qs: 'QS',
  sym_ql: 'QL',
  sym_fuse_ql: 'Q',
  sym_fuse_qs: 'Q',
  sym_dropout_fuse: 'FU',
  sym_fuse: 'FU',
  sym_arrester: 'F',
  sym_reactor: 'L',
  sym_split_reactor: 'L',
  sym_ac_generator: 'G',
  sym_two_winding_tx: 'T'
}

const isPrimary2DSym = computed(() => isPrimary2DSymbol(props.node.type))
const isPrimary2DSwitchNode = computed(() => isPrimary2DSwitch(props.node.type))
const isStencilNode = computed(() => String(props.node.id || '').startsWith('stencil_'))
const symIsHoriz = computed(() => props.node.props?.orientation === 'horizontal')
const symShowLabel = computed(() => props.node.props?.showLabel !== false)
const symLeadTopY = computed(() => (symIsHoriz.value ? -16 : 0))
const symLeadBotY = computed(() => (symIsHoriz.value ? 120 : 104))
const symBladeTransform = computed(() => (isRunning.value ? 'rotate(0 68 68)' : 'rotate(-43 68 68)'))
const symCanvasBg = computed(() => (isLight.value ? '#ffffff' : '#0b152a'))
const symBadgeBg = computed(() => (isLight.value ? '#ffffff' : '#0f172a'))
const symBadgeText = computed(
  () => props.node.props?.symbolCode || PRIMARY_2D_DEFAULT_CODES[props.node.type] || ''
)

const symInkColor = computed(() => {
  if (isAlarmVisual.value) return '#dc2626'
  if (isPrimary2DSwitchNode.value && isRunning.value) return '#dc2626'
  const rawColor = String(props.node.color || '').trim()
  const lower = rawColor.toLowerCase()
  const isDefaultInk = !lower || lower === '#334155' || lower === '#1e293b' || lower === '#0f172a'
  if (!isPrimary2DSwitchNode.value && props.node.props?.status === 'STOPPED') {
    return isLight.value ? '#64748b' : '#94a3b8'
  }
  if (isDefaultInk) return isLight.value ? '#2b3440' : '#e2e8f0'
  return adaptColor(rawColor)
})

const symNameLines = computed(() => {
  const raw = String(props.node.name || '').trim()
  if (!raw) return []
  if (raw.length <= 4) return [raw]
  if (raw === '熔断器式负荷开关') return ['熔断器式', '负荷开关']
  if (raw === '熔断器式隔离开关') return ['熔断器式', '隔离开关']
  if (raw === '跌落式熔断器') return ['跌落式', '熔断器']
  if (raw === '双绕组变压器') return ['双绕组', '变压器']
  const mid = Math.ceil(raw.length / 2)
  return [raw.slice(0, mid), raw.slice(mid)]
})

const polarPt = (cx, cy, r, deg) => {
  const rad = (deg * Math.PI) / 180
  return { x: cx + r * Math.cos(rad), y: cy + r * Math.sin(rad) }
}

const describeArc = (cx, cy, r, startDeg, endDeg) => {
  if (endDeg - startDeg <= 0.5) return ''
  const s = polarPt(cx, cy, r, startDeg)
  const e = polarPt(cx, cy, r, endDeg)
  const large = endDeg - startDeg > 180 ? 1 : 0
  return `M ${s.x.toFixed(2)} ${s.y.toFixed(2)} A ${r.toFixed(2)} ${r.toFixed(2)} 0 ${large} 1 ${e.x.toFixed(2)} ${e.y.toFixed(2)}`
}

const gaugeInAlarm = computed(() => {
  if (isAlarmVisual.value) return true
  if (props.node.type !== 'gauge_meter') return false
  const p = props.node.props || {}
  const val = Number(p.value ?? p.activePower ?? p.loadRate ?? 0)
  const hi = p.alarmHigh !== undefined && p.alarmHigh !== '' ? Number(p.alarmHigh) : null
  const lo = p.alarmLow !== undefined && p.alarmLow !== '' ? Number(p.alarmLow) : null
  return (hi !== null && !Number.isNaN(hi) && val >= hi) || (lo !== null && !Number.isNaN(lo) && val <= lo)
})

const gaugeData = computed(() => {
  const p = props.node.props || {}
  const min = Number(p.minValue ?? 0)
  const max = Math.max(min + 1, Number(p.maxValue ?? 100))
  const val = Number(p.value ?? p.activePower ?? p.loadRate ?? 72.5)
  const ratio = Math.max(0, Math.min(1, (val - min) / (max - min)))
  const startDeg = 150
  const sweepDeg = 240
  const valDeg = startDeg + ratio * sweepDeg
  const cx = w.value / 2
  const cy = Math.min(h.value * 0.56, h.value / 2 + 8)
  const r = Math.max(24, Math.min(w.value * 0.36, h.value * 0.35))

  const hi = p.alarmHigh !== undefined && p.alarmHigh !== '' ? Number(p.alarmHigh) : null
  let dangerPath = ''
  if (hi !== null && !Number.isNaN(hi) && hi > min && hi < max) {
    const hiDeg = startDeg + ((hi - min) / (max - min)) * sweepDeg
    dangerPath = describeArc(cx, cy, r, hiDeg, startDeg + sweepDeg)
  }

  const ticks = []
  for (let i = 0; i <= 10; i++) {
    const deg = startDeg + (i / 10) * sweepDeg
    const major = i % 2 === 0
    const p1 = polarPt(cx, cy, r - (major ? 10 : 6), deg)
    const p2 = polarPt(cx, cy, r - 2, deg)
    ticks.push({ x1: p1.x, y1: p1.y, x2: p2.x, y2: p2.y, major })
  }

  return {
    cx,
    cy,
    r,
    min,
    max,
    val,
    trackPath: describeArc(cx, cy, r, startDeg, startDeg + sweepDeg),
    valuePath: describeArc(cx, cy, r, startDeg, valDeg),
    dangerPath,
    ticks,
    needleTip: polarPt(cx, cy, r * 0.72, valDeg),
    needleBaseL: polarPt(cx, cy, 4.2, valDeg - 90),
    needleBaseR: polarPt(cx, cy, 4.2, valDeg + 90)
  }
})

const trendData = computed(() => {
  const p = props.node.props || {}
  const raw = Array.isArray(p.history) && p.history.length >= 2
    ? p.history.map((v) => Number(v) || 0)
    : [142, 168, 195, 224, 248, 236, 261, 289, 275, 298, 284, 268.4]
  const minVal = p.minValue !== undefined && p.minValue !== '' ? Number(p.minValue) : Math.min(...raw) * 0.85
  const maxValRaw = p.maxValue !== undefined && p.maxValue !== '' ? Number(p.maxValue) : Math.max(...raw) * 1.15
  const maxVal = Math.max(minVal + 1, maxValRaw)

  const padL = 36
  const padR = 14
  const padT = 38
  const padB = 14
  const plotW = Math.max(40, w.value - padL - padR)
  const plotH = Math.max(30, h.value - padT - padB)

  const pts = raw.map((v, idx) => {
    const x = padL + (idx / (raw.length - 1)) * plotW
    const norm = Math.max(0, Math.min(1, (v - minVal) / (maxVal - minVal)))
    const y = padT + (1 - norm) * plotH
    return { x, y, v }
  })

  const linePoints = pts.map((pt) => `${pt.x.toFixed(1)},${pt.y.toFixed(1)}`).join(' ')
  const areaPoints = pts.length
    ? `${pts[0].x.toFixed(1)},${(padT + plotH).toFixed(1)} ${linePoints} ${pts[pts.length - 1].x.toFixed(1)},${(padT + plotH).toFixed(1)}`
    : ''

  const gridY = [0, 0.5, 1].map((t) => {
    const y = padT + (1 - t) * plotH
    const label = Math.round(minVal + t * (maxVal - minVal))
    return { y, label }
  })

  let alarmY = null
  const hi = p.alarmHigh !== undefined && p.alarmHigh !== '' ? Number(p.alarmHigh) : null
  if (hi !== null && !Number.isNaN(hi) && hi >= minVal && hi <= maxVal) {
    alarmY = padT + (1 - (hi - minVal) / (maxVal - minVal)) * plotH
  }

  return {
    padL,
    padR,
    gridY,
    alarmY,
    linePoints,
    areaPoints,
    lastPt: pts[pts.length - 1] || null,
    latestVal: Number(p.value ?? raw[raw.length - 1] ?? 0)
  }
})
</script>

<style scoped>
@keyframes scadaAlarmBlink {
  0%, 100% {
    stroke-opacity: 1;
    fill-opacity: 0.16;
  }
  50% {
    stroke-opacity: 0.25;
    fill-opacity: 0.03;
  }
}

.scada-alarm-pulse {
  animation: scadaAlarmBlink 1.15s ease-in-out infinite;
}

.scada-sym-blade {
  transition: transform 0.22s ease;
}
</style>
