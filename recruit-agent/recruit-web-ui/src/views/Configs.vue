<template>
  <div class="page-card">
    <div class="page-header">
      <h3 class="page-title">系统配置</h3>
      <el-button @click="load">刷新</el-button>
    </div>
    <div class="toolbar">
      <el-select v-model="group" placeholder="配置分组" clearable style="width: 170px">
        <el-option v-for="item in groups" :key="item" :label="item" :value="item" />
      </el-select>
      <el-input v-model="keyword" placeholder="配置键 / 说明" clearable style="width: 240px" />
    </div>
    <el-table :data="filtered" v-loading="loading" border>
      <el-table-column prop="groupCode" label="分组" width="110" />
      <el-table-column prop="configKey" label="配置键" min-width="230" />
      <el-table-column prop="configValue" label="配置值" min-width="220" show-overflow-tooltip>
        <template #default="{ row }">
          <span v-if="row.secret === '1'">******</span>
          <span v-else>{{ row.configValue }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="valueType" label="类型" width="100" />
      <el-table-column prop="description" label="说明" min-width="220" show-overflow-tooltip />
      <el-table-column label="操作" width="90" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="visible" title="编辑配置" width="480px">
      <el-form label-width="90px">
        <el-form-item label="配置键">
          <el-input :model-value="form.configKey" disabled />
        </el-form-item>
        <el-form-item label="配置值" required>
          <el-input v-model="form.configValue" type="textarea" :rows="3" />
        </el-form-item>
        <el-form-item label="说明">
          <span class="muted">{{ form.description }}</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { configApi } from '../api'

const rows = ref([])
const loading = ref(false)
const saving = ref(false)
const visible = ref(false)
const group = ref('')
const keyword = ref('')
const form = reactive({ configKey: '', configValue: '', description: '' })

const groups = computed(() => [...new Set(rows.value.map((item) => item.groupCode))].sort())

const filtered = computed(() => rows.value.filter((item) => {
  const matchGroup = !group.value || item.groupCode === group.value
  const text = `${item.configKey} ${item.description || ''}`.toLowerCase()
  const matchKeyword = !keyword.value || text.includes(keyword.value.toLowerCase())
  return matchGroup && matchKeyword
}))

async function load() {
  loading.value = true
  try {
    rows.value = await configApi.list()
  } finally {
    loading.value = false
  }
}

function openEdit(row) {
  form.configKey = row.configKey
  form.configValue = row.configValue
  form.description = row.description || ''
  visible.value = true
}

async function submit() {
  if (!form.configValue.trim()) {
    ElMessage.warning('配置值不能为空')
    return
  }
  saving.value = true
  try {
    await configApi.update(form.configKey, form.configValue)
    ElMessage.success('配置已更新')
    visible.value = false
    load()
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>
