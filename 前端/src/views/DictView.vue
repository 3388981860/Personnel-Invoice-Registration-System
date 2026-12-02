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
            <el-button size="small" :type="editMode.dept ? 'success' : ''"
                       @click="toggleEdit('dept')">
              {{ editMode.dept ? '完成' : '编辑' }}
            </el-button>
            <el-button size="small" :loading="importing" @click="importFrom('dingtalk')">
              从钉钉导入
            </el-button>
            <el-button type="primary" size="small" @click="openAdd('dept')">+ 添加</el-button>
          </div>
        </div>
        <div class="dict-grid">
          <div v-for="d in depts" :key="d.id" class="dict-card"
               :class="{ editing: editMode.dept }">
            <el-tooltip :content="d.name" placement="top" :show-after="350"
                        effect="dark">
              <span class="dc-name">{{ d.name }}</span>
            </el-tooltip>
            <span v-if="editMode.dept" class="dc-ops">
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
            <el-button size="small" :type="editMode.project ? 'success' : ''"
                       @click="toggleEdit('project')">
              {{ editMode.project ? '完成' : '编辑' }}
            </el-button>
            <el-button size="small" :loading="importing" @click="importFrom('project')">
              从合同项目导入
            </el-button>
            <el-button type="primary" size="small" @click="openAdd('project')">+ 添加</el-button>
          </div>
        </div>
        <div class="dict-grid">
          <div v-for="p in projects" :key="p.id" class="dict-card"
               :class="{ editing: editMode.project }">
            <el-tooltip :content="p.name" placement="top" :show-after="350"
                        effect="dark">
              <span class="dc-name">{{ p.name }}</span>
            </el-tooltip>
            <span v-if="editMode.project" class="dc-ops">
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
            <el-button size="small" :type="editMode.bank ? 'success' : ''"
                       @click="toggleEdit('bank')">
              {{ editMode.bank ? '完成' : '编辑' }}
            </el-button>
            <el-button type="primary" size="small" @click="openAdd('bank')">+ 添加</el-button>
          </div>
        </div>
        <div class="dict-grid">
          <div v-for="b in banks" :key="b.id" class="dict-card"
               :class="{ editing: editMode.bank }">
            <el-tooltip :content="b.name" placement="top" :show-after="350"
                        effect="dark">
              <span class="dc-name">{{ b.name }}</span>
            </el-tooltip>
            <span v-if="editMode.bank" class="dc-ops">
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
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../api'
import { can, isAdmin } from '../store'

const depts = ref([])
const banks = ref([])
const projects = ref([])
const importing = ref(false)
/** 每个分组是否处于编辑状态，默认关闭 */
const editMode = reactive({ dept: false, project: false, bank: false })

function toggleEdit(type) {
  editMode[type] = !editMode[type]
}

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
/* 卡片宽度跟着名字走，一行放不下自动换行 */
.dict-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  padding-bottom: 8px;
}
.dict-card {
  display: flex; align-items: center; gap: 8px;
  border: 1px solid #E5EAF2; border-radius: 7px;
  padding: 10px 12px; background: #fff;
  min-height: 42px; transition: all .15s;
  flex: 0 0 auto;          /* 宽度由内容决定 */
  max-width: 100%;
  box-sizing: border-box;
}
.dict-card:hover {
  border-color: var(--brand-accent);
  box-shadow: 0 2px 8px rgba(35, 92, 160, .10);
}
.dc-name {
  font-size: 13px; color: var(--brand-text);
  white-space: normal;      /* 不再截断，整段显示 */
  word-break: break-word;
  line-height: 1.5;
}
.dc-ops { display: flex; gap: 2px; flex: none; }
.dict-card.editing {
  border-color: #A8D5A8;
  background: #F8FDF8;
}


.dict-empty {
  width: 100%;
  text-align: center; color: #9AA6B6; padding: 26px 0; font-size: 12.5px;
  border: 1px dashed #E0E7F1; border-radius: 7px;
}
</style>
