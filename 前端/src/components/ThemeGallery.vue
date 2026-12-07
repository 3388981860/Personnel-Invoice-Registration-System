<template>
  <el-dialog
    :model-value="modelValue"
    title="选择主题"
    width="880px"
    class="theme-dlg"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <div class="theme-hint">点一下立即生效，换完刷新也不会丢</div>

    <div class="theme-sec">基础配色</div>
    <div class="theme-grid">
      <div
        v-for="t in baseThemes"
        :key="t.key"
        class="theme-card"
        :class="{ on: skin === t.key }"
        @click="pick(t.key)"
      >
        <div class="thumb">
          <img :src="t.preview" :alt="t.name" loading="lazy" />
          <span v-if="skin === t.key" class="tick">✓</span>
        </div>
        <div class="t-name">{{ t.name }}</div>
        <div class="t-desc">{{ t.desc }}</div>
      </div>
    </div>

    <div class="theme-sec" style="margin-top:18px">插画主题</div>
    <div class="theme-grid">
      <div
        v-for="t in artThemes"
        :key="t.key"
        class="theme-card"
        :class="{ on: skin === t.key }"
        @click="pick(t.key)"
      >
        <div class="thumb">
          <img :src="t.bg" :alt="t.name" loading="lazy" />
          <span v-if="skin === t.key" class="tick">✓</span>
        </div>
        <div class="t-name">{{ t.name }}</div>
        <div class="t-desc">{{ t.desc }}</div>
      </div>
    </div>

    <template #footer>
      <el-button @click="$emit('update:modelValue', false)">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed } from 'vue'
import { THEMES, skin, applySkin } from '../theme'

defineProps({ modelValue: Boolean })
const emit = defineEmits(['update:modelValue'])

const baseThemes = computed(() => THEMES.filter(t => t.base))
const artThemes = computed(() => THEMES.filter(t => !t.base))

function pick(key) {
  applySkin(key)
  emit('update:modelValue', false)
}
</script>

<style scoped>
.theme-hint { font-size: 12px; color: #9AA6B6; margin: -4px 0 12px; }
.theme-sec {
  font-size: 13px; font-weight: 600; color: #1F2937;
  margin: 4px 0 10px; padding-left: 8px; border-left: 3px solid var(--brand-accent);
}
.theme-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(150px, 1fr));
  gap: 14px;
  max-height: 46vh;
  overflow-y: auto;
  padding-right: 4px;
}
.theme-card { cursor: pointer; }
.thumb {
  position: relative;
  border-radius: 8px;
  overflow: hidden;
  border: 2px solid transparent;
  box-shadow: 0 1px 4px rgba(0, 0, 0, .08);
  transition: all .18s;
  aspect-ratio: 4 / 3;
  background: #F3F4F6;
}
.thumb img { width: 100%; height: 100%; object-fit: cover; display: block; }
.theme-card:hover .thumb {
  border-color: var(--brand-accent);
  transform: translateY(-2px);
  box-shadow: 0 6px 16px rgba(0, 0, 0, .14);
}
.theme-card.on .thumb {
  border-color: var(--brand-primary);
  box-shadow: 0 0 0 2px rgba(27, 79, 140, .18);
}
.tick {
  position: absolute; right: 6px; bottom: 6px;
  width: 20px; height: 20px; border-radius: 50%;
  background: var(--brand-primary); color: #fff;
  font-size: 12px; line-height: 20px; text-align: center;
  box-shadow: 0 2px 6px rgba(0, 0, 0, .25);
}
.t-name {
  font-size: 12.5px; color: #1F2937; margin-top: 6px; text-align: center; font-weight: 500;
}
.t-desc {
  font-size: 11px; color: #9AA6B6; margin-top: 1px; text-align: center;
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
</style>
