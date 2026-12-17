<template>
  <!-- 人数科技标识：淡底 + 同色字；tone="inherit" 时跟随父级 color（用于深/浅侧栏） -->
  <svg
    :width="size"
    :height="size"
    viewBox="0 0 64 64"
    :style="{ flex: 'none', display: 'block' }"
    aria-label="人数科技"
  >
    <rect
      width="64" height="64" :rx="size >= 40 ? 15 : 12"
      :fill="tone === 'inherit' ? 'currentColor' : 'var(--brand-primary, #1B4F8C)'"
      fill-opacity="0.14"
    />
    <rect
      x="0.5" y="0.5" width="63" height="63" :rx="size >= 40 ? 14.5 : 11.5"
      fill="none"
      :stroke="tone === 'inherit' ? 'currentColor' : 'var(--brand-primary, #1B4F8C)'"
      stroke-opacity="0.35" stroke-width="1"
    />
    <text
      x="32" y="28" text-anchor="middle"
      font-family="'Microsoft YaHei','PingFang SC','Hiragino Sans GB',sans-serif"
      font-size="21" font-weight="700" letter-spacing="0.5"
      :fill="tone === 'inherit' ? 'currentColor' : 'var(--brand-primary, #1B4F8C)'"
    >人数</text>
    <text
      x="32" y="51" text-anchor="middle"
      font-family="'Microsoft YaHei','PingFang SC','Hiragino Sans GB',sans-serif"
      font-size="21" font-weight="700" letter-spacing="0.5"
      :fill="tone === 'inherit' ? 'currentColor' : 'var(--brand-primary, #1B4F8C)'"
    >科技</text>
  </svg>
</template>

<script setup>
defineProps({
  size: { type: Number, default: 56 },
  /** brand = 用主题主色；inherit = 跟随父级 color（侧栏里用） */
  tone: { type: String, default: 'brand' }
})
</script>
