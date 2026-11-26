<template>
  <div class="page-card">
    <div class="page-header">
      <h3 class="page-title">邮件监理</h3>
      <span class="muted">共 {{ total }} 封</span>
    </div>
    <div class="toolbar">
      <el-input v-model="query.keyword" placeholder="主题/正文关键词" clearable style="width: 220px" @keyup.enter="search" />
      <el-select v-model="query.classifyStatus" placeholder="分类状态" clearable style="width: 150px" @change="search">
        <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
      <el-input v-model="query.fromAddr" placeholder="发件人" clearable style="width: 160px" @keyup.enter="search" />
      <el-date-picker
        v-model="dateRange"
        type="daterange"
        value-format="YYYY-MM-DD"
        start-placeholder="开始日期"
        end-placeholder="结束日期"
        style="width: 240px"
        @change="search"
      />
      <el-input v-model="query.tag" placeholder="标签" clearable style="width: 120px" @keyup.enter="search" />
      <el-select v-model="query.hasAttachment" placeholder="附件" clearable style="width: 110px" @change="search">
        <el-option label="有附件" value="1" />
        <el-option label="无附件" value="0" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="reset">重置</el-button>
    </div>
    <el-table :data="rows" v-loading="loading" border>
      <el-table-column prop="subject" label="主题" min-width="240" show-overflow-tooltip />
      <el-table-column prop="fromAddr" label="发件人" min-width="180" show-overflow-tooltip />
      <el-table-column prop="receivedTime" label="收件时间" width="165" />
      <el-table-column prop="classifyStatus" label="分类" width="130">
        <template #default="{ row }">
          <el-tag :type="statusTag(row.classifyStatus)">{{ row.classifyStatus }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="classifyConfidence" label="置信度" width="90" />
      <el-table-column prop="jobTitle" label="投递岗位" min-width="130" />
      <el-table-column label="标签" width="150">
        <template #default="{ row }">
          <el-tag v-for="tag in row.tags || []" :key="tag" size="small" class="tag-item">{{ tag }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="190" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          <el-button link type="primary" @click="openClassify(row)">改判</el-button>
          <el-button v-if="row.canParse" link type="success" @click="parse(row)">解析</el-button>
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

    <el-drawer v-model="drawerVisible" title="邮件详情" size="560px">
      <template v-if="detail">
        <div class="detail-block">
          <h4>{{ detail.mail.subject }}</h4>
          <div class="muted">{{ detail.mail.fromName }} &lt;{{ detail.mail.fromAddr }}&gt;</div>
          <div class="muted">{{ detail.mail.receivedTime }}</div>
        </div>
        <el-descriptions :column="2" border size="small" class="detail-block">
          <el-descriptions-item label="分类">{{ detail.mail.classifyStatus }}</el-descriptions-item>
          <el-descriptions-item label="置信度">{{ detail.mail.classifyConfidence }}</el-descriptions-item>
          <el-descriptions-item label="投递岗位">{{ detail.mail.jobTitle || '-' }}</el-descriptions-item>
          <el-descriptions-item label="分类原因">{{ detail.mail.classifyReason || '-' }}</el-descriptions-item>
        </el-descriptions>
        <div class="detail-block">
          <h4>附件</h4>
          <div v-if="!detail.attachments.length" class="muted">无附件</div>
          <div v-for="att in detail.attachments" :key="att.id" class="attachment-row">
            <span>{{ att.fileName }}（{{ att.fileSize }} B）</span>
            <el-button link type="primary" @click="download(att)">下载</el-button>
          </div>
        </div>
        <div class="detail-block">
          <h4>人工标签</h4>
          <div class="tag-editor">
            <el-input v-model="tagInput" placeholder="多个标签用逗号分隔，如：高优,待跟进" />
            <el-button type="primary" @click="saveTags">保存标签</el-button>
          </div>
        </div>
        <div class="detail-block">
          <h4>正文</h4>
          <pre class="mail-body">{{ detail.bodyText || '（无正文）' }}</pre>
        </div>
        <div class="detail-block">
          <h4>时间线</h4>
          <el-timeline>
            <el-timeline-item v-for="(item, idx) in detail.timeline" :key="idx" :timestamp="item.time">
              {{ item.stage }} · {{ item.status }} {{ item.message || '' }}
            </el-timeline-item>
          </el-timeline>
        </div>
      </template>
    </el-drawer>

    <el-dialog v-model="classifyVisible" title="人工改判" width="420px">
      <el-form label-width="90px">
        <el-form-item label="分类">
          <el-select v-model="classifyForm.classifyStatus" style="width: 100%">
            <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="岗位 ID">
          <el-input-number v-model="classifyForm.jobId" :min="1" controls-position="right" />
        </el-form-item>
        <el-form-item label="原因">
          <el-input v-model="classifyForm.reason" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="classifyVisible = false">取消</el-button>
        <el-button type="primary" @click="submitClassify">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { mailApi } from '../api'

const statusOptions = [
  { label: '待分类', value: 'NEW' },
  { label: '简历邮件', value: 'RESUME' },
  { label: '非简历', value: 'NON_RESUME' },
  { label: '待人工复核', value: 'NEED_REVIEW' },
  { label: '解析中', value: 'PARSING' },
  { label: '已解析', value: 'PARSED' },
  { label: '解析失败', value: 'PARSE_FAILED' },
  { label: '已归档', value: 'ARCHIVED' }
]

const rows = ref([])
const total = ref(0)
const loading = ref(false)
const drawerVisible = ref(false)
const detail = ref(null)
const classifyVisible = ref(false)
const classifyForm = reactive({ id: null, classifyStatus: 'RESUME', jobId: null, reason: '' })
const query = reactive({ keyword: '', classifyStatus: '', fromAddr: '', tag: '', hasAttachment: '', pageNum: 1, pageSize: 10 })
const dateRange = ref([])
const tagInput = ref('')

async function load() {
  loading.value = true
  try {
    const params = { ...query }
    if (dateRange.value && dateRange.value.length === 2) {
      params.startTime = `${dateRange.value[0]} 00:00:00`
      params.endTime = `${dateRange.value[1]} 23:59:59`
    }
    const data = await mailApi.page(params)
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

function reset() {
  query.keyword = ''
  query.classifyStatus = ''
  query.fromAddr = ''
  query.tag = ''
  query.hasAttachment = ''
  dateRange.value = []
  query.pageNum = 1
  load()
}

async function openDetail(row) {
  detail.value = await mailApi.detail(row.id)
  tagInput.value = (detail.value.mail.tags || []).join(',')
  drawerVisible.value = true
}

async function saveTags() {
  const tags = tagInput.value.split(/[,，]/).map((item) => item.trim()).filter(Boolean)
  await mailApi.updateTags(detail.value.mail.id, tags)
  ElMessage.success('标签已保存')
  detail.value.mail.tags = tags
  load()
}

function openClassify(row) {
  classifyForm.id = row.id
  classifyForm.classifyStatus = row.classifyStatus
  classifyForm.jobId = row.jobId
  classifyForm.reason = ''
  classifyVisible.value = true
}

async function submitClassify() {
  await mailApi.reclassify(classifyForm.id, {
    classifyStatus: classifyForm.classifyStatus,
    jobId: classifyForm.jobId,
    reason: classifyForm.reason
  })
  ElMessage.success('已改判')
  classifyVisible.value = false
  load()
}

async function parse(row) {
  await mailApi.parse(row.id)
  ElMessage.success('解析完成')
  load()
}

async function download(att) {
  const token = localStorage.getItem('recruit_token')
  const response = await fetch(`/recruit/mails/attachments/${att.id}/download`, {
    headers: { Authorization: `Bearer ${token}` }
  })
  if (!response.ok) {
    ElMessage.error('下载失败')
    return
  }
  const blob = await response.blob()
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = att.fileName
  link.click()
  URL.revokeObjectURL(url)
}

function statusTag(status) {
  if (status === 'RESUME' || status === 'PARSED') return 'success'
  if (status === 'NEED_REVIEW' || status === 'PARSE_FAILED') return 'warning'
  if (status === 'NON_RESUME') return 'info'
  return ''
}

onMounted(load)
</script>

<style scoped>
.tag-item {
  margin-right: 4px;
}
.tag-editor {
  display: flex;
  gap: 8px;
}
.attachment-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 4px 0;
}
.mail-body {
  white-space: pre-wrap;
  word-break: break-all;
  background: #f7f8fa;
  padding: 12px;
  border-radius: 6px;
  font-size: 13px;
  max-height: 260px;
  overflow: auto;
}
</style>
