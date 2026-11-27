<template>
  <div class="page-card">
    <div class="page-header">
      <h3 class="page-title">黑名单 / 退订</h3>
      <el-button type="primary" @click="openAdd">新增黑名单</el-button>
    </div>
    <div class="toolbar">
      <el-select v-model="status" placeholder="状态" clearable style="width: 160px" @change="search">
        <el-option label="生效中" value="ACTIVE" />
        <el-option label="已解除" value="RELEASED" />
      </el-select>
      <el-button @click="search">刷新</el-button>
    </div>
    <el-table :data="rows" v-loading="loading" border>
      <el-table-column prop="emailMask" label="邮箱（脱敏）" min-width="180" />
      <el-table-column prop="phoneMask" label="手机（脱敏）" width="130" />
      <el-table-column prop="source" label="来源" width="130">
        <template #default="{ row }">
          <el-tag size="small">{{ sourceLabel(row.source) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="reason" label="原因" min-width="240" show-overflow-tooltip />
      <el-table-column prop="status" label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="row.status === 'ACTIVE' ? 'danger' : 'info'">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="110" fixed="right">
        <template #default="{ row }">
          <el-button
            v-if="row.status === 'ACTIVE'"
            link
            type="warning"
            @click="release(row)"
          >解除</el-button>
          <span v-else class="muted">-</span>
        </template>
      </el-table-column>
    </el-table>
    <div class="pagination">
      <el-pagination
        v-model:current-page="query.pageNum"
        v-model:page-size="query.pageSize"
        :total="total"
        layout="total, prev, pager, next"
        @current-change="load"
      />
    </div>

    <el-dialog v-model="addVisible" title="新增黑名单" width="480px">
      <el-form :model="form" label-width="90px">
        <el-form-item label="邮箱" required>
          <el-input v-model="form.email" placeholder="输入完整邮箱，保存后脱敏展示" />
        </el-form-item>
        <el-form-item label="来源">
          <el-select v-model="form.source" style="width: 100%">
            <el-option label="人工录入" value="MANUAL" />
            <el-option label="退订" value="UNSUBSCRIBE" />
            <el-option label="退信" value="BOUNCE" />
          </el-select>
        </el-form-item>
        <el-form-item label="原因">
          <el-input v-model="form.reason" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="addVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitAdd">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { blacklistApi } from '../api'

const rows = ref([])
const total = ref(0)
const loading = ref(false)
const saving = ref(false)
const addVisible = ref(false)
const status = ref('ACTIVE')
const query = reactive({ pageNum: 1, pageSize: 10 })
const form = reactive({ email: '', source: 'MANUAL', reason: '' })

const sourceLabels = { MANUAL: '人工录入', UNSUBSCRIBE: '退订', BOUNCE: '退信' }

function sourceLabel(value) {
  return sourceLabels[value] || value || '-'
}

async function load() {
  loading.value = true
  try {
    const data = await blacklistApi.page({
      status: status.value || undefined,
      pageNum: query.pageNum,
      pageSize: query.pageSize
    })
    rows.value = data.rows
    total.value = data.total
  } finally {
    loading.value = false
  }
}

function search() {
  query.pageNum = 1
  load()
}

function openAdd() {
  form.email = ''
  form.source = 'MANUAL'
  form.reason = ''
  addVisible.value = true
}

async function submitAdd() {
  if (!form.email.trim() || !form.email.includes('@')) {
    ElMessage.warning('请填写正确的邮箱')
    return
  }
  saving.value = true
  try {
    await blacklistApi.add({ email: form.email.trim(), source: form.source, reason: form.reason })
    ElMessage.success('已加入黑名单')
    addVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function release(row) {
  let reason = ''
  try {
    const { value } = await ElMessageBox.prompt('请填写解除原因', '解除黑名单', {
      inputValidator: (val) => (val && val.trim() ? true : '原因不能为空')
    })
    reason = value.trim()
  } catch (e) {
    return
  }
  await blacklistApi.release(row.id, reason)
  ElMessage.success('已解除')
  load()
}

onMounted(load)
</script>
