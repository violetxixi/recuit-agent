<template>
  <div class="page">
    <el-card shadow="never">
      <div class="toolbar">
        <el-radio-group v-model="query.status" @change="load">
          <el-radio-button label="">全部</el-radio-button>
          <el-radio-button label="PENDING">待审批</el-radio-button>
          <el-radio-button label="APPROVED">已通过</el-radio-button>
          <el-radio-button label="REJECTED">已驳回</el-radio-button>
          <el-radio-button label="EXPIRED">已超时</el-radio-button>
        </el-radio-group>
        <el-select v-model="query.bizType" clearable placeholder="业务类型" style="width: 140px" @change="load">
          <el-option label="邀约" value="INVITATION" />
          <el-option label="工具调用" value="TOOL" />
        </el-select>
        <el-checkbox v-model="query.mine" @change="load">只看我发起的</el-checkbox>
        <el-tag type="warning" effect="plain">待我处理：{{ pending.mine }}</el-tag>
        <el-button @click="load">刷新</el-button>
      </div>

      <el-table v-loading="loading" :data="rows" stripe>
        <el-table-column prop="approvalNo" label="审批单号" width="190" />
        <el-table-column prop="title" label="标题" min-width="220" show-overflow-tooltip />
        <el-table-column prop="bizType" label="类型" width="100">
          <template #default="{ row }">
            <el-tag :type="row.bizType === 'INVITATION' ? 'success' : 'warning'" effect="plain">
              {{ row.bizType === 'INVITATION' ? '邀约' : '工具' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="riskLevel" label="风险" width="80" />
        <el-table-column label="复核" width="90">
          <template #default="{ row }">{{ row.approvalMode === 'DUAL' ? '双人' : '单人' }}</template>
        </el-table-column>
        <el-table-column label="进度" width="90">
          <template #default="{ row }">{{ row.approvedCount }}/{{ row.requiredCount }}</template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="170" />
        <el-table-column label="操作" width="170" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status === 'PENDING' && !isSelf(row)" link type="primary" @click="open(row)">
              处理
            </el-button>
            <el-button link @click="viewDetail(row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        class="pager"
        layout="total, prev, pager, next"
        :total="total"
        :page-size="query.pageSize"
        :current-page="query.pageNum"
        @current-change="onPage"
      />
    </el-card>

    <el-dialog v-model="dialogVisible" title="处理审批" width="480px">
      <div class="dialog-body">
        <p><b>{{ current?.title }}</b></p>
        <p class="muted">单号：{{ current?.approvalNo }} · 风险：{{ current?.riskLevel }}</p>
        <el-input v-model="comment" type="textarea" :rows="3" placeholder="审批意见（驳回时必填）" />
      </div>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="danger" :loading="handling" @click="handle('REJECT')">驳回</el-button>
        <el-button type="primary" :loading="handling" @click="handle('APPROVE')">通过</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { approvalApi } from '../api'
import { useAuthStore } from '../store/auth'

const auth = useAuthStore()
const loading = ref(false)
const handling = ref(false)
const rows = ref([])
const total = ref(0)
const pending = reactive({ pending: 0, mine: 0 })
const query = reactive({ status: 'PENDING', bizType: '', mine: false, pageNum: 1, pageSize: 10 })
const dialogVisible = ref(false)
const current = ref(null)
const comment = ref('')

function isSelf(row) {
  return row.applicantId === auth.user?.id || row.applicantId === auth.user?.userId
}

function statusText(status) {
  return { PENDING: '待审批', APPROVED: '已通过', REJECTED: '已驳回', EXPIRED: '已超时', CANCELED: '已取消' }[status] || status
}

function statusType(status) {
  return { PENDING: 'warning', APPROVED: 'success', REJECTED: 'danger', EXPIRED: 'info', CANCELED: 'info' }[status] || 'info'
}

async function load() {
  loading.value = true
  try {
    const data = await approvalApi.page({ ...query, mine: query.mine || undefined })
    rows.value = data.rows || []
    total.value = data.total || 0
    Object.assign(pending, await approvalApi.pendingCount())
  } finally {
    loading.value = false
  }
}

function onPage(page) {
  query.pageNum = page
  load()
}

function open(row) {
  current.value = row
  comment.value = ''
  dialogVisible.value = true
}

async function viewDetail(row) {
  const detail = await approvalApi.detail(row.id)
  ElMessageBox.alert(
    `单号：${detail.approvalNo}\n业务：${detail.bizType} #${detail.bizId}\n状态：${statusText(detail.status)}\n审批人：${detail.approverIds || '-'}\n意见：${detail.lastComment || '-'}`,
    '审批详情',
    { confirmButtonText: '关闭', customStyle: { whiteSpace: 'pre-line' } }
  )
}

async function handle(action) {
  if (action === 'REJECT' && !comment.value.trim()) {
    ElMessage.warning('驳回请填写审批意见')
    return
  }
  handling.value = true
  try {
    await approvalApi.handle(current.value.id, { action, comment: comment.value })
    ElMessage.success(action === 'APPROVE' ? '已通过' : '已驳回')
    dialogVisible.value = false
    await load()
  } finally {
    handling.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}
.pager {
  margin-top: 12px;
  justify-content: flex-end;
}
.muted {
  color: #909399;
  margin: 4px 0;
}
</style>
