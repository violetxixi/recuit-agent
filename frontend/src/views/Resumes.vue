<script setup lang="ts">
/**
 * 简历管理页。
 * - 批量上传 PDF/Word/图片，后端自动抽取文本并规则解析；
 * - 列表展示解析状态与关键字段，支持人工修正、重新解析、删除；
 * - 图片简历依赖当前用户激活的多模态模型，识别失败可人工补齐。
 */
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  deleteResume, getResume, listResumes, reparseResume, updateResume, uploadResumes,
} from '@/api/resumes'
import type { ResumeItem, ResumeUpdateReq } from '@/api/resumes'

const loading = ref(false)
const list = ref<ResumeItem[]>([])
const keyword = ref('')
const parseStatus = ref('')
const page = ref(1)
const size = ref(10)
const total = ref(0)

const fileInput = ref<HTMLInputElement | null>(null)
const uploading = ref(false)

const edit = reactive({
  visible: false,
  saving: false,
  id: 0,
  form: emptyForm(),
})

const detailVisible = ref(false)
const detailLoading = ref(false)
const detailData = ref<ResumeItem | null>(null)

function emptyForm(): ResumeUpdateReq {
  return {
    name: '', phone: '', email: '', workYears: undefined,
    education: '', school: '', major: '', workExperience: '', skills: '',
  }
}

function statusTag(status: string) {
  if (status === 'SUCCESS') return { type: 'success', text: '解析成功' }
  if (status === 'FAILED') return { type: 'danger', text: '解析失败' }
  if (status === 'PARSING') return { type: 'warning', text: '解析中' }
  return { type: 'info', text: '待解析' }
}

async function load() {
  loading.value = true
  try {
    const res = await listResumes({
      keyword: keyword.value.trim() || undefined,
      parseStatus: parseStatus.value || undefined,
      page: page.value,
      size: size.value,
    })
    list.value = res.data?.records || []
    total.value = res.data?.total || 0
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  load()
}

function onPageChange(p: number) {
  page.value = p
  load()
}

function onSizeChange(s: number) {
  size.value = s
  page.value = 1
  load()
}

function triggerUpload() {
  fileInput.value?.click()
}

async function onFilesSelected(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files || [])
  input.value = ''
  if (!files.length) return
  uploading.value = true
  try {
    const res = await uploadResumes(files)
    const data = res.data
    if (data?.items?.length) {
      ElMessage.success(`成功上传并解析 ${data.items.length} 份简历`)
    }
    if (data?.errors?.length) {
      ElMessage.warning(`部分文件失败：${data.errors.join('；')}`)
    }
    page.value = 1
    await load()
  } finally {
    uploading.value = false
  }
}

async function openDetail(row: ResumeItem) {
  detailVisible.value = true
  detailLoading.value = true
  detailData.value = null
  try {
    const res = await getResume(row.id)
    detailData.value = res.data
  } finally {
    detailLoading.value = false
  }
}

function openEdit(row: ResumeItem) {
  edit.id = row.id
  edit.form = {
    name: row.name || '',
    phone: row.phone || '',
    email: row.email || '',
    workYears: row.workYears == null ? undefined : Number(row.workYears),
    education: row.education || '',
    school: row.school || '',
    major: row.major || '',
    workExperience: row.workExperience || '',
    skills: row.skills || '',
  }
  edit.visible = true
}

async function saveEdit() {
  edit.saving = true
  try {
    await updateResume(edit.id, edit.form)
    ElMessage.success('已保存')
    edit.visible = false
    await load()
  } finally {
    edit.saving = false
  }
}

async function reparse(row: ResumeItem) {
  try {
    await ElMessageBox.confirm('将重新读取原始文件并解析，已人工修改的字段会被覆盖，确认继续？', '提示', { type: 'warning' })
  } catch {
    return
  }
  const res = await reparseResume(row.id)
  if (res.data?.parseStatus === 'FAILED') {
    ElMessage.warning(`重新解析失败：${res.data?.parseError || '未知原因'}`)
  } else {
    ElMessage.success('重新解析完成')
  }
  await load()
}

async function remove(row: ResumeItem) {
  try {
    await ElMessageBox.confirm(`确认删除简历「${row.name || row.fileName}」？`, '提示', { type: 'warning' })
  } catch {
    return
  }
  await deleteResume(row.id)
  ElMessage.success('已删除')
  await load()
}

onMounted(load)
</script>

<template>
  <div class="page">
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="搜索姓名 / 手机 / 邮箱 / 技能 / 文件名"
        clearable
        style="width: 300px"
        @keyup.enter="search"
        @clear="search"
      />
      <el-select v-model="parseStatus" placeholder="解析状态" clearable style="width: 140px" @change="search">
        <el-option label="解析成功" value="SUCCESS" />
        <el-option label="解析失败" value="FAILED" />
        <el-option label="解析中" value="PARSING" />
        <el-option label="待解析" value="PENDING" />
      </el-select>
      <el-button type="primary" @click="search">搜索</el-button>
      <el-button type="success" :loading="uploading" @click="triggerUpload">
        批量上传简历（PDF/Word/图片）
      </el-button>
      <input
        ref="fileInput"
        type="file"
        multiple
        accept=".pdf,.doc,.docx,.jpg,.jpeg,.png"
        style="display: none"
        @change="onFilesSelected"
      />
    </div>

    <el-table v-loading="loading" :data="list" border stripe>
      <el-table-column prop="name" label="姓名" width="100">
        <template #default="{ row }">{{ row.name || '—' }}</template>
      </el-table-column>
      <el-table-column prop="phone" label="手机号" width="130">
        <template #default="{ row }">{{ row.phone || '—' }}</template>
      </el-table-column>
      <el-table-column prop="email" label="邮箱" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">{{ row.email || '—' }}</template>
      </el-table-column>
      <el-table-column prop="education" label="学历" width="80">
        <template #default="{ row }">{{ row.education || '—' }}</template>
      </el-table-column>
      <el-table-column prop="school" label="毕业院校" min-width="140" show-overflow-tooltip>
        <template #default="{ row }">{{ row.school || '—' }}</template>
      </el-table-column>
      <el-table-column prop="workYears" label="工作年限" width="90">
        <template #default="{ row }">{{ row.workYears == null ? '—' : row.workYears + ' 年' }}</template>
      </el-table-column>
      <el-table-column prop="skills" label="技能标签" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">{{ row.skills || '—' }}</template>
      </el-table-column>
      <el-table-column label="解析状态" width="110">
        <template #default="{ row }">
          <el-tooltip :content="row.parseError || ''" :disabled="!row.parseError">
            <el-tag :type="statusTag(row.parseStatus).type">{{ statusTag(row.parseStatus).text }}</el-tag>
          </el-tooltip>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="240" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          <el-button link type="primary" @click="openEdit(row)">修正</el-button>
          <el-button link type="warning" @click="reparse(row)">重解析</el-button>
          <el-button link type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      class="pager"
      layout="total, prev, pager, next, sizes"
      :total="total"
      :current-page="page"
      :page-size="size"
      :page-sizes="[10, 20, 50]"
      @current-change="onPageChange"
      @size-change="onSizeChange"
    />

    <!-- 详情抽屉：展示解析字段与原始全文 -->
    <el-drawer v-model="detailVisible" title="简历详情" size="720px">
      <div v-loading="detailLoading">
        <template v-if="detailData">
          <el-descriptions :column="2" border>
            <el-descriptions-item label="姓名">{{ detailData.name || '—' }}</el-descriptions-item>
            <el-descriptions-item label="手机号">{{ detailData.phone || '—' }}</el-descriptions-item>
            <el-descriptions-item label="邮箱">{{ detailData.email || '—' }}</el-descriptions-item>
            <el-descriptions-item label="工作年限">{{ detailData.workYears == null ? '—' : detailData.workYears + ' 年' }}</el-descriptions-item>
            <el-descriptions-item label="学历">{{ detailData.education || '—' }}</el-descriptions-item>
            <el-descriptions-item label="毕业院校">{{ detailData.school || '—' }}</el-descriptions-item>
            <el-descriptions-item label="专业">{{ detailData.major || '—' }}</el-descriptions-item>
            <el-descriptions-item label="解析状态">{{ statusTag(detailData.parseStatus).text }}</el-descriptions-item>
            <el-descriptions-item label="技能标签" :span="2">{{ detailData.skills || '—' }}</el-descriptions-item>
            <el-descriptions-item label="工作经历" :span="2">
              <pre class="pre">{{ detailData.workExperience || '—' }}</pre>
            </el-descriptions-item>
          </el-descriptions>
          <h4>简历原文</h4>
          <pre class="pre raw">{{ detailData.rawText || '（无文本）' }}</pre>
        </template>
      </div>
    </el-drawer>

    <!-- 人工修正 -->
    <el-dialog v-model="edit.visible" title="修正简历信息" width="720px">
      <el-form :model="edit.form" label-width="90px">
        <el-row :gutter="12">
          <el-col :span="12"><el-form-item label="姓名"><el-input v-model="edit.form.name" /></el-form-item></el-col>
          <el-col :span="12"><el-form-item label="手机号"><el-input v-model="edit.form.phone" /></el-form-item></el-col>
          <el-col :span="12"><el-form-item label="邮箱"><el-input v-model="edit.form.email" /></el-form-item></el-col>
          <el-col :span="12">
            <el-form-item label="工作年限">
              <el-input-number v-model="edit.form.workYears" :min="0" :max="60" :step="0.5" />
            </el-form-item>
          </el-col>
          <el-col :span="12"><el-form-item label="学历"><el-input v-model="edit.form.education" /></el-form-item></el-col>
          <el-col :span="12"><el-form-item label="毕业院校"><el-input v-model="edit.form.school" /></el-form-item></el-col>
          <el-col :span="12"><el-form-item label="专业"><el-input v-model="edit.form.major" /></el-form-item></el-col>
        </el-row>
        <el-form-item label="技能标签">
          <el-input v-model="edit.form.skills" placeholder="逗号分隔" />
        </el-form-item>
        <el-form-item label="工作经历">
          <el-input v-model="edit.form.workExperience" type="textarea" :rows="6" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="edit.visible = false">取消</el-button>
        <el-button type="primary" :loading="edit.saving" @click="saveEdit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.toolbar { display: flex; gap: 10px; margin-bottom: 16px; flex-wrap: wrap; }
.pager { margin-top: 16px; justify-content: flex-end; }
.pre { white-space: pre-wrap; word-break: break-word; margin: 0; font-family: inherit; }
.raw { max-height: 420px; overflow: auto; background: #f7f8fa; padding: 12px; border-radius: 6px; }
</style>
