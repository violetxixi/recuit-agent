<template>
  <div class="page-card">
    <div class="page-header">
      <h3 class="page-title">面试邀约</h3>
      <div>
        <el-button @click="openBatchDraft">批量创建</el-button>
        <el-button type="primary" @click="openDraft">新建邀约</el-button>
      </div>
    </div>
    <div class="toolbar">
      <el-select v-model="query.status" placeholder="状态" clearable style="width: 180px" @change="search">
        <el-option v-for="item in statusOptions" :key="item" :label="item" :value="item" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
      <el-button type="success" :disabled="!selection.length" :loading="batchSending" @click="sendSelected">
        批量发送（{{ selection.length }}）
      </el-button>
    </div>
    <el-table :data="rows" v-loading="loading" border @selection-change="onSelectionChange">
      <el-table-column type="selection" width="46" />
      <el-table-column prop="candidateName" label="候选人" min-width="100" />
      <el-table-column prop="jobTitle" label="岗位" min-width="150" />
      <el-table-column prop="toEmail" label="收件邮箱" min-width="180" />
      <el-table-column prop="interviewTime" label="面试时间" width="165" />
      <el-table-column prop="interviewMode" label="方式" width="90" />
      <el-table-column prop="status" label="状态" width="140">
        <template #default="{ row }">
          <el-tag :type="statusTag(row.status)">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="approvalComment" label="审批意见" min-width="140" show-overflow-tooltip />
      <el-table-column label="候选人反馈" width="130">
        <template #default="{ row }">
          <el-tag v-if="row.responseStatus" size="small" :type="row.responseStatus === 'ACCEPTED' ? 'success' : 'warning'">
            {{ responseText(row.responseStatus) }}
          </el-tag>
          <span v-else class="muted">-</span>
        </template>
      </el-table-column>
      <el-table-column label="日历" width="110">
        <template #default="{ row }">
          <el-tag v-if="row.calendarStatus" size="small"
                  :type="row.calendarStatus === 'CANCELLED' || row.calendarStatus === 'DELETED' ? 'danger' : 'success'">
            {{ row.calendarStatus }}
          </el-tag>
          <span v-else class="muted">-</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="300" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="preview(row)">预览</el-button>
          <el-button v-if="row.confirmToken" link @click="copyConfirm(row)">确认链接</el-button>
          <el-button v-if="row.status === 'DRAFT'" link type="primary" @click="submit(row)">提交审批</el-button>
          <el-button v-if="row.status === 'PENDING_APPROVAL'" link type="warning" @click="openApprove(row)">
            审批
          </el-button>
          <el-button v-if="row.status === 'APPROVED'" link type="success" @click="send(row)">发送</el-button>
          <el-button
            v-if="!['SENT', 'REPLIED', 'CANCELED'].includes(row.status)"
            link
            type="danger"
            @click="cancel(row)"
          >
            取消
          </el-button>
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

    <el-dialog v-model="draftVisible" title="新建邀约" width="520px">
      <el-form :model="draftForm" label-width="100px">
        <el-form-item label="匹配记录 ID" required>
          <el-input-number v-model="draftForm.matchId" :min="1" controls-position="right" />
        </el-form-item>
        <el-form-item label="面试时间" required>
          <el-date-picker
            v-model="draftForm.interviewTime"
            type="datetime"
            value-format="YYYY-MM-DD HH:mm"
            placeholder="选择时间"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="面试方式">
          <el-select v-model="draftForm.interviewMode" style="width: 100%">
            <el-option label="视频面试" value="VIDEO" />
            <el-option label="现场面试" value="ONSITE" />
            <el-option label="电话面试" value="PHONE" />
          </el-select>
        </el-form-item>
        <el-form-item label="地点/链接">
          <el-input v-model="draftForm.location" />
        </el-form-item>
        <el-form-item label="面试官">
          <el-input v-model="draftForm.interviewer" />
        </el-form-item>
        <el-form-item label="模板">
          <el-select v-model="draftForm.templateId" clearable placeholder="默认模板" style="width: 100%">
            <el-option v-for="tpl in templates" :key="tpl.id" :label="tpl.templateName" :value="tpl.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="draftVisible = false">取消</el-button>
        <el-button type="primary" @click="saveDraft">创建草稿</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="batchDraftVisible" title="批量创建邀约" width="560px">
      <el-form :model="batchDraftForm" label-width="100px">
        <el-form-item label="匹配记录 ID" required>
          <el-input
            v-model="batchDraftForm.matchIdsText"
            type="textarea"
            :rows="3"
            placeholder="多个 ID 用逗号或换行分隔，例如：1,2,3"
          />
        </el-form-item>
        <el-form-item label="面试时间" required>
          <el-date-picker
            v-model="batchDraftForm.interviewTime"
            type="datetime"
            value-format="YYYY-MM-DD HH:mm"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="面试方式">
          <el-select v-model="batchDraftForm.interviewMode" style="width: 100%">
            <el-option label="视频面试" value="VIDEO" />
            <el-option label="现场面试" value="ONSITE" />
            <el-option label="电话面试" value="PHONE" />
          </el-select>
        </el-form-item>
        <el-form-item label="地点/链接">
          <el-input v-model="batchDraftForm.location" />
        </el-form-item>
        <el-form-item label="面试官">
          <el-input v-model="batchDraftForm.interviewer" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="batchDraftVisible = false">取消</el-button>
        <el-button type="primary" @click="submitBatchDraft">创建</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="approveVisible" title="审批邀约" width="420px">
      <el-radio-group v-model="approveForm.action">
        <el-radio-button label="APPROVE">通过</el-radio-button>
        <el-radio-button label="REJECT">驳回</el-radio-button>
      </el-radio-group>
      <el-input
        v-model="approveForm.comment"
        type="textarea"
        :rows="3"
        placeholder="审批意见"
        style="margin-top: 12px"
      />
      <template #footer>
        <el-button @click="approveVisible = false">取消</el-button>
        <el-button type="primary" @click="submitApprove">提交</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="previewVisible" title="邀约预览" width="600px">
      <template v-if="previewData">
        <h4>{{ previewData.subject }}</h4>
        <pre class="preview-body">{{ previewData.body }}</pre>
        <p class="muted">{{ previewData.ics ? '已生成日历邀请（ICS）' : '未生成日历邀请' }}</p>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { invitationApi } from '../api'

const statusOptions = ['DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'SENDING', 'SENT', 'REPLIED', 'FAILED', 'CANCELED']
const rows = ref([])
const total = ref(0)
const loading = ref(false)
const templates = ref([])
const draftVisible = ref(false)
const approveVisible = ref(false)
const previewVisible = ref(false)
const previewData = ref(null)
const draftForm = reactive({})
const approveForm = reactive({ id: null, action: 'APPROVE', comment: '' })
const query = reactive({ status: '', pageNum: 1, pageSize: 10 })
const selection = ref([])
const batchSending = ref(false)
const batchDraftVisible = ref(false)
const batchDraftForm = reactive({
  matchIdsText: '', interviewTime: '', interviewMode: 'VIDEO', location: '', interviewer: ''
})

function responseText(status) {
  return {
    PENDING: '待确认',
    ACCEPTED: '已参加',
    DECLINED: '已婉拒',
    RESCHEDULE_REQUESTED: '申请改期'
  }[status] || status
}

function onSelectionChange(items) {
  selection.value = items
}

function openBatchDraft() {
  Object.assign(batchDraftForm, {
    matchIdsText: '', interviewTime: '', interviewMode: 'VIDEO', location: '', interviewer: ''
  })
  batchDraftVisible.value = true
}

async function submitBatchDraft() {
  const matchIds = batchDraftForm.matchIdsText
    .split(/[\s,，]+/)
    .map((item) => Number(item))
    .filter((item) => Number.isFinite(item) && item > 0)
  if (!matchIds.length || !batchDraftForm.interviewTime) {
    ElMessage.warning('请填写匹配记录 ID 和面试时间')
    return
  }
  const result = await invitationApi.batchDraft({
    matchIds,
    interviewTime: batchDraftForm.interviewTime,
    interviewMode: batchDraftForm.interviewMode,
    location: batchDraftForm.location,
    interviewer: batchDraftForm.interviewer
  })
  if (result.failed) {
    ElMessage.warning(`成功 ${result.success} 条，失败 ${result.failed} 条`)
  } else {
    ElMessage.success(`已创建 ${result.success} 条草稿`)
  }
  batchDraftVisible.value = false
  load()
}

async function sendSelected() {
  const ids = selection.value.map((item) => item.id)
  try {
    await ElMessageBox.confirm(`确认发送选中的 ${ids.length} 封邀约？`, '批量发送', { type: 'warning' })
  } catch (e) {
    return
  }
  batchSending.value = true
  try {
    const result = await invitationApi.batchSend({ invitationIds: ids, confirm: true })
    ElMessage.success(`发送完成：成功 ${result.sent}，失败 ${result.failed}`)
    load()
  } finally {
    batchSending.value = false
  }
}

async function copyConfirm(row) {
  const link = `${window.location.origin}/confirm/${row.confirmToken}`
  try {
    await navigator.clipboard.writeText(link)
    ElMessage.success('确认链接已复制')
  } catch (e) {
    ElMessage.info(link)
  }
}

async function load() {
  loading.value = true
  try {
    const data = await invitationApi.page(query)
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

function openDraft() {
  Object.assign(draftForm, {
    matchId: null,
    interviewTime: '',
    interviewMode: 'VIDEO',
    location: '',
    interviewer: '',
    templateId: null
  })
  draftVisible.value = true
}

async function saveDraft() {
  if (!draftForm.matchId || !draftForm.interviewTime) {
    ElMessage.warning('匹配记录 ID 与面试时间为必填项')
    return
  }
  await invitationApi.draft({ ...draftForm })
  ElMessage.success('草稿已创建')
  draftVisible.value = false
  load()
}

async function submit(row) {
  await invitationApi.submit(row.id)
  ElMessage.success('已提交审批')
  load()
}

function openApprove(row) {
  approveForm.id = row.id
  approveForm.action = 'APPROVE'
  approveForm.comment = ''
  approveVisible.value = true
}

async function submitApprove() {
  await invitationApi.approve(approveForm.id, {
    action: approveForm.action,
    comment: approveForm.comment
  })
  ElMessage.success('审批完成')
  approveVisible.value = false
  load()
}

async function send(row) {
  const result = await invitationApi.send(row.id)
  ElMessage(result.status === 'SENT' ? '发送成功' : result.message)
  load()
}

async function cancel(row) {
  await ElMessageBox.confirm('确认取消该邀约？', '提示', { type: 'warning' })
  await invitationApi.cancel(row.id)
  ElMessage.success('已取消')
  load()
}

async function preview(row) {
  previewData.value = await invitationApi.preview(row.id)
  previewVisible.value = true
}

function statusTag(status) {
  if (status === 'SENT' || status === 'REPLIED') return 'success'
  if (status === 'APPROVED' || status === 'PENDING_APPROVAL') return 'warning'
  if (status === 'FAILED' || status === 'CANCELED') return 'danger'
  return 'info'
}

onMounted(async () => {
  load()
  templates.value = await invitationApi.templates()
})
</script>

<style scoped>
.preview-body {
  white-space: pre-wrap;
  word-break: break-word;
  background: #f7f8fa;
  padding: 12px;
  border-radius: 6px;
  font-size: 13px;
  max-height: 360px;
  overflow: auto;
}
</style>
