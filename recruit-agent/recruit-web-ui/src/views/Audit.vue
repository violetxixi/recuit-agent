<template>
  <div class="page-card">
    <div class="page-header">
      <h3 class="page-title">审计日志</h3>
    </div>
    <el-tabs v-model="tab">
      <el-tab-pane label="操作日志" name="logs">
        <div class="toolbar">
          <el-input v-model="logQuery.eventType" placeholder="事件类型" clearable style="width: 160px" @keyup.enter="searchLogs" />
          <el-input-number v-model="logQuery.operatorId" :min="1" controls-position="right" placeholder="操作人 ID" />
          <el-date-picker
            v-model="logRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            style="width: 240px"
            @change="searchLogs"
          />
          <el-button type="primary" @click="searchLogs">查询</el-button>
          <el-button @click="resetLogs">重置</el-button>
          <el-button type="success" @click="openExport">申请导出</el-button>
        </div>
        <el-table :data="logs" v-loading="logLoading" border>
          <el-table-column prop="eventTime" label="事件时间" width="170" />
          <el-table-column prop="eventType" label="事件类型" width="160" />
          <el-table-column prop="action" label="动作" width="120" />
          <el-table-column prop="result" label="结果" width="100">
            <template #default="{ row }">
              <el-tag :type="row.result === 'SUCCESS' ? 'success' : 'danger'">{{ row.result }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="operatorName" label="操作人" width="120" />
          <el-table-column prop="objectType" label="对象" width="130" />
          <el-table-column prop="objectId" label="对象 ID" width="110" />
          <el-table-column prop="ip" label="IP" width="130" />
          <el-table-column prop="failReason" label="失败原因" min-width="200" show-overflow-tooltip />
        </el-table>
        <div class="pagination">
          <el-pagination
            v-model:current-page="logQuery.pageNum"
            v-model:page-size="logQuery.pageSize"
            :total="logTotal"
            layout="total, prev, pager, next"
            @current-change="loadLogs"
          />
        </div>
      </el-tab-pane>

      <el-tab-pane label="导出记录" name="exports">
        <div class="toolbar">
          <el-button @click="loadExports">刷新</el-button>
          <span class="muted">导出文件默认保留 7 天</span>
        </div>
        <el-table :data="exports" v-loading="exportLoading" border>
          <el-table-column prop="id" label="ID" width="70" />
          <el-table-column prop="requesterName" label="申请人" width="120" />
          <el-table-column prop="reason" label="导出原因" min-width="220" show-overflow-tooltip />
          <el-table-column prop="status" label="状态" width="150">
            <template #default="{ row }">
              <el-tag :type="exportTag(row.status)">{{ row.status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="fileName" label="文件名" min-width="200" show-overflow-tooltip />
          <el-table-column prop="expireTime" label="过期时间" width="170" />
          <el-table-column prop="createTime" label="申请时间" width="170" />
          <el-table-column label="操作" width="180" fixed="right">
            <template #default="{ row }">
              <template v-if="row.status === 'PENDING_APPROVAL'">
                <el-button link type="primary" @click="approve(row, 'APPROVE')">通过</el-button>
                <el-button link type="danger" @click="approve(row, 'REJECT')">驳回</el-button>
              </template>
              <el-button v-else-if="row.status === 'READY'" link type="primary" @click="download(row)">下载</el-button>
              <span v-else class="muted">-</span>
            </template>
          </el-table-column>
        </el-table>
        <div class="pagination">
          <el-pagination
            v-model:current-page="exportQuery.pageNum"
            v-model:page-size="exportQuery.pageSize"
            :total="exportTotal"
            layout="total, prev, pager, next"
            @current-change="loadExports"
          />
        </div>
      </el-tab-pane>

      <el-tab-pane label="审计告警" name="alerts">
        <div class="toolbar">
          <el-select v-model="alertQuery.status" placeholder="告警状态" clearable style="width: 140px" @change="searchAlerts">
            <el-option label="未处理" value="OPEN" />
            <el-option label="已处理" value="HANDLED" />
          </el-select>
          <el-select v-model="alertQuery.level" placeholder="级别" clearable style="width: 130px" @change="searchAlerts">
            <el-option label="提示" value="INFO" />
            <el-option label="警告" value="WARN" />
            <el-option label="严重" value="CRITICAL" />
          </el-select>
          <el-button @click="loadAlerts">刷新</el-button>
        </div>
        <el-table :data="alerts" v-loading="alertLoading" border>
          <el-table-column prop="createTime" label="时间" width="170" />
          <el-table-column prop="alertType" label="类型" width="140" />
          <el-table-column prop="level" label="级别" width="100">
            <template #default="{ row }">
              <el-tag :type="levelTag(row.level)">{{ row.level }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="eventType" label="事件类型" width="150" />
          <el-table-column prop="message" label="说明" min-width="260" show-overflow-tooltip />
          <el-table-column prop="status" label="状态" width="100" />
          <el-table-column label="操作" width="100" fixed="right">
            <template #default="{ row }">
              <el-button v-if="row.status === 'OPEN'" link type="primary" @click="handleAlert(row)">处理</el-button>
              <span v-else class="muted">-</span>
            </template>
          </el-table-column>
        </el-table>
        <div class="pagination">
          <el-pagination
            v-model:current-page="alertQuery.pageNum"
            v-model:page-size="alertQuery.pageSize"
            :total="alertTotal"
            layout="total, prev, pager, next"
            @current-change="loadAlerts"
          />
        </div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="exportVisible" title="申请导出审计日志" width="520px">
      <el-form :model="exportForm" label-width="90px">
        <el-form-item label="导出原因" required>
          <el-input v-model="exportForm.reason" type="textarea" :rows="3" placeholder="请说明导出用途，将写入审计" />
        </el-form-item>
        <el-form-item label="文件格式">
          <el-radio-group v-model="exportForm.format">
            <el-radio label="CSV">CSV</el-radio>
            <el-radio label="XLSX">XLSX</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="事件类型">
          <el-input v-model="exportForm.eventType" placeholder="可选，默认全部" />
        </el-form-item>
        <el-alert
          type="warning"
          :closable="false"
          show-icon
          title="无审批权限时导出申请需由管理员审批；文件保留 7 天后自动过期。"
        />
      </el-form>
      <template #footer>
        <el-button @click="exportVisible = false">取消</el-button>
        <el-button type="primary" :loading="exporting" @click="submitExport">提交申请</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { auditApi } from '../api'

const tab = ref('logs')

const logs = ref([])
const logTotal = ref(0)
const logLoading = ref(false)
const logRange = ref([])
const logQuery = reactive({ eventType: '', operatorId: null, pageNum: 1, pageSize: 10 })

const exports = ref([])
const exportTotal = ref(0)
const exportLoading = ref(false)
const exportQuery = reactive({ pageNum: 1, pageSize: 10 })

const alerts = ref([])
const alertTotal = ref(0)
const alertLoading = ref(false)
const alertQuery = reactive({ status: 'OPEN', level: '', pageNum: 1, pageSize: 10 })

const exportVisible = ref(false)
const exporting = ref(false)
const exportForm = reactive({ reason: '', format: 'CSV', eventType: '' })

async function loadLogs() {
  logLoading.value = true
  try {
    const params = {
      eventType: logQuery.eventType || undefined,
      operatorId: logQuery.operatorId || undefined,
      pageNum: logQuery.pageNum,
      pageSize: logQuery.pageSize
    }
    if (logRange.value && logRange.value.length === 2) {
      params.startTime = `${logRange.value[0]} 00:00:00`
      params.endTime = `${logRange.value[1]} 23:59:59`
    }
    const data = await auditApi.page(params)
    logs.value = data.rows
    logTotal.value = data.total
  } finally {
    logLoading.value = false
  }
}

function searchLogs() {
  logQuery.pageNum = 1
  loadLogs()
}

function resetLogs() {
  logQuery.eventType = ''
  logQuery.operatorId = null
  logRange.value = []
  searchLogs()
}

async function loadExports() {
  exportLoading.value = true
  try {
    const data = await auditApi.exports({ pageNum: exportQuery.pageNum, pageSize: exportQuery.pageSize })
    exports.value = data.rows
    exportTotal.value = data.total
  } finally {
    exportLoading.value = false
  }
}

async function loadAlerts() {
  alertLoading.value = true
  try {
    const data = await auditApi.alerts({
      status: alertQuery.status || undefined,
      level: alertQuery.level || undefined,
      pageNum: alertQuery.pageNum,
      pageSize: alertQuery.pageSize
    })
    alerts.value = data.rows
    alertTotal.value = data.total
  } finally {
    alertLoading.value = false
  }
}

function searchAlerts() {
  alertQuery.pageNum = 1
  loadAlerts()
}

function openExport() {
  exportForm.reason = ''
  exportForm.format = 'CSV'
  exportForm.eventType = logQuery.eventType || ''
  exportVisible.value = true
}

async function submitExport() {
  if (!exportForm.reason.trim()) {
    ElMessage.warning('请填写导出原因')
    return
  }
  exporting.value = true
  try {
    const params = {
      reason: exportForm.reason.trim(),
      format: exportForm.format,
      eventType: exportForm.eventType || undefined,
      operatorId: logQuery.operatorId || undefined
    }
    if (logRange.value && logRange.value.length === 2) {
      params.startTime = `${logRange.value[0]} 00:00:00`
      params.endTime = `${logRange.value[1]} 23:59:59`
    }
    const result = await auditApi.createExport(params)
    ElMessage.success(result.status === 'READY' ? '导出文件已生成' : '已提交，等待审批')
    exportVisible.value = false
    loadExports()
    tab.value = 'exports'
  } finally {
    exporting.value = false
  }
}

async function approve(row, action) {
  let comment = ''
  if (action === 'REJECT') {
    try {
      const { value } = await ElMessageBox.prompt('请填写驳回原因', '驳回导出申请', {
        inputValidator: (val) => (val && val.trim() ? true : '原因不能为空')
      })
      comment = value.trim()
    } catch (e) {
      return
    }
  }
  await auditApi.approveExport(row.id, { action, comment })
  ElMessage.success(action === 'APPROVE' ? '已通过' : '已驳回')
  loadExports()
}

async function download(row) {
  const token = localStorage.getItem('recruit_token')
  const response = await fetch(`/recruit/audits/exports/${row.id}/download`, {
    headers: { Authorization: `Bearer ${token}` }
  })
  if (!response.ok) {
    ElMessage.error('下载失败，文件可能已过期')
    loadExports()
    return
  }
  const blob = await response.blob()
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = row.fileName || 'audit-export.csv'
  link.click()
  URL.revokeObjectURL(url)
}

async function handleAlert(row) {
  await auditApi.handleAlert(row.id)
  ElMessage.success('已标记处理')
  loadAlerts()
}

function exportTag(status) {
  if (status === 'READY') return 'success'
  if (status === 'PENDING_APPROVAL') return 'warning'
  if (status === 'REJECTED' || status === 'EXPIRED') return 'danger'
  return 'info'
}

function levelTag(level) {
  if (level === 'CRITICAL') return 'danger'
  if (level === 'WARN') return 'warning'
  return 'info'
}

watch(tab, (value) => {
  if (value === 'logs' && !logs.value.length) loadLogs()
  if (value === 'exports' && !exports.value.length) loadExports()
  if (value === 'alerts' && !alerts.value.length) loadAlerts()
})

onMounted(() => {
  loadLogs()
  loadExports()
  loadAlerts()
})
</script>
