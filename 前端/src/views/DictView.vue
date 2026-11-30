<template>
  <div>
    <div class="panel">
      <div class="panel-hd">
        <span>数据字典</span>
        <span class="sub">这里配的东西，会出现在新建报销单、开票申请等下拉里</span>
      </div>

      <div class="group">
        <div class="group-hd">
          <span class="group-title">报销部门</span>
          <span class="group-sub">共 {{ depts.length }} 个 · 用在「新建报销单 → 报销部门」</span>
          <div class="group-ops">
            <el-button size="small" :loading="importing" @click="importFrom('dingtalk')">
              从钉钉导入
            </el-button>
            <el-button type="primary" size="small" @click="openAdd('dept')">+ 添加</el-button>
          </div>
        </div>
        <div class="dict-grid">
          <div v-for="d in depts" :key="d.id" class="dict-card">
            <span class="dc-name">{{ d.name }}</span>
            <span class="dc-ops">
              <el-button link size="small" @click="rename(d)">改名</el-button>
              <el-button link type="danger" size="small" @click="remove(d)">删除</el-button>
            </span>
          </div>
          <div v-if="!depts.length" class="dict-empty">
            还没有部门{{ canEdit ? '，点「从钉钉导入」' : '' }}
          </div>
        </div>
      </div>

      <div class="group">
        <div class="group-hd">
          <span class="group-title">报销项目</span>
          <span class="group-sub">共 {{ projects.length }} 个 · 用在「新建报销单 → 报销项目」</span>
          <div class="group-ops">
            <el-button size="small" :loading="importing" @click="importFrom('project')">
              从合同项目导入
            </el-button>
            <el-button type="primary" size="small" @click="openAdd('project')">+ 添加</el-button>
          </div>
        </div>
        <div class="dict-grid">
          <div v-for="p in projects" :key="p.id" class="dict-card">
            <span class="dc-name">{{ p.name }}</span>
            <span class="dc-ops">
              <el-button link size="small" @click="rename(p)">改名</el-button>
              <el-button link type="danger" size="small" @click="remove(p)">删除</el-button>
            </span>
          </div>
          <div v-if="!projects.length" class="dict-empty">
            还没有项目{{ canEdit ? '，点「从合同项目导入」' : '' }}
          </div>
        </div>
      </div>

      <div class="group">
        <div class="group-hd">
          <span class="group-title">收款银行</span>
          <span class="group-sub">共 {{ banks.length }} 个 · 用在「开票申请 → 收款银行」</span>
          <div class="group-ops">
            <el-button type="primary" size="small" @click="openAdd('bank')">+ 添加</el-button>
          </div>
        </div>
        <div class="dict-grid">
          <div v-for="b in banks" :key="b.id" class="dict-card">
            <span class="dc-name">{{ b.name }}</span>
            <span class="dc-ops">
              <el-button link size="small" @click="rename(b)">改名</el-button>
              <el-button link type="danger" size="small" @click="remove(b)">删除</el-button>
            </span>
          </div>
          <div v-if="!banks.length" class="dict-empty">
            还没有银行{{ canEdit ? '，点「+ 添加」' : '' }}
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../api'
import { can, isAdmin } from '../store'

const depts = ref([])
const banks = ref([])
const projects = ref([])
const importing = ref(false)

const canEdit = computed(() => isAdmin.value || can('dict'))

async function load() {
  try {
    const r = await api.dict()
    const items = r.items || []
    depts.value = items.filter(x => x.type === 'dept')
    projects.value = items.filter(x => x.type === 'project')
    banks.value = items.filter(x => x.type === 'bank')
  } catch (e) {
    ElMessage.error(e.message || '读取失败')
  }
}

async function importFrom(source) {
  importing.value = true
  try {
    const r = await api.dictImport({ source })
    ElMessage.success(`扫描 ${r.scanned} 条，新增 ${r.added} 条`)
    await load()
  } catch (e) {
    ElMessage.error(e.message || '导入失败')
  } finally {
    importing.value = false
  }
}

async function openAdd(type) {
  try {
    const { value } = await ElMessageBox.prompt('名称', '添加', {
      inputPattern: /\S+/,
      inputErrorMessage: '不能为空'
    })
    await api.dictSave({ type, name: value.trim() })
    await load()
  } catch (e) {
    // 取消
  }
}

async function rename(item) {
  try {
    const { value } = await ElMessageBox.prompt('新名称', '改名', {
      inputValue: item.name,
      inputPattern: /\S+/,
      inputErrorMessage: '不能为空'
    })
    await api.dictSave({ id: item.id, type: item.type, name: value.trim() })
    await load()
  } catch (e) {
    // 取消
  }
}

async function remove(item) {
  try {
    await ElMessageBox.confirm(`删除「${item.name}」？不影响已提交的单据。`, '删除', { type: 'warning' })
  } catch (e) {
    return
  }
  try {
    await api.dictDelete({ id: item.id })
    await load()
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  }
}

onMounted(load)
</script>

<style scoped>
.group { padding: 12px 16px 6px; }
.group + .group { border-top: 1px dashed #E7EDF5; margin-top: 4px; }
.group-hd {
  display: flex; align-items: center; gap: 10px; margin-bottom: 12px;
}
.group-title {
  font-size: 13px; font-weight: 600; color: #1F2937;
  padding-left: 8px; border-left: 3px solid var(--brand-accent);
}
.group-sub { font-size: 12px; color: #9AA6B6; }
.group-ops { margin-left: auto; display: flex; gap: 8px; }

/* 一格一格的卡片 */
.dict-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(210px, 1fr));
  gap: 10px;
  padding-bottom: 8px;
}
.dict-card {
  display: flex; align-items: center; gap: 8px;
  border: 1px solid #E5EAF2; border-radius: 7px;
  padding: 10px 12px; background: #fff;
  min-height: 42px; transition: all .15s;
}
.dict-card:hover {
  border-color: var(--brand-accent);
  box-shadow: 0 2px 8px rgba(35, 92, 160, .10);
}
.dc-name {
  font-size: 13px; color: var(--brand-text);
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
  flex: 1;
}
.dc-ops { display: none; gap: 2px; flex: none; }
.dict-card:hover .dc-ops { display: flex; }

.dict-empty {
  grid-column: 1 / -1;
  text-align: center; color: #9AA6B6; padding: 26px 0; font-size: 12.5px;
  border: 1px dashed #E0E7F1; border-radius: 7px;
}
</style>
