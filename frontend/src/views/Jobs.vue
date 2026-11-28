<script setup lang="ts">
/**
 * 招聘岗位（JD）管理页。
 * - 支持手动录入 / 编辑 / 删除 / 关键词搜索；
 * - 支持上传 PDF/Word 文件，后端抽取文本后回填到表单再保存。
 */
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createJob, deleteJob, listJobs, updateJob, uploadJobFile,
} from '@/api/jobs'
import type { JobItem, JobSaveReq } from '@/api/jobs'

const loading = ref(false)
const list = ref<JobItem[]>([])
const keyword = ref('')
const page = ref(1)
const size = ref(10)
const total = ref(0)

const dialog = reactive({
  visible: false,
  saving: false,
  id: null as number | null,
  form: emptyForm(),
})

const fileInput = ref<HTMLInputElement | null>(null)
const uploading = ref(false)

function emptyForm(): JobSaveReq {
  return {
    title: '', department: '', salaryRange: '',
    responsibilities: '', requirements: '', keywords: '', rawContent: '',
    sourceType: 'TEXT',
  }
}

async function load() {
  loading.value = true
  try {
    const res = await listJobs({
      keyword: keyword.value.trim() || undefined,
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

function openCreate() {
  dialog.id = null
  dialog.form = emptyForm()
  dialog.visible = true
}

function openEdit(row: JobItem) {
  dialog.id = row.id
  dialog.form = {
    title: row.title,
    department: row.department || '',
    salaryRange: row.salaryRange || '',
    responsibilities: row.responsibilities || '',
    requirements: row.requirements || '',
    keywords: row.keywords || '',
    rawContent: row.rawContent || '',
    sourceType: (row.sourceType as 'TEXT' | 'FILE') || 'TEXT',
  }
  dialog.visible = true
}

async function save() {
  if (!dialog.form.title.trim()) {
    ElMessage.warning('请填写岗位名称')
    return
  }
  dialog.saving = true
  try {
    if (dialog.id == null) {
      await createJob(dialog.form)
      ElMessage.success('新增成功')
    } else {
      await updateJob(dialog.id, dialog.form)
      ElMessage.success('修改成功')
    }
    dialog.visible = false
    await load()
  } finally {
    dialog.saving = false
  }
}

async function remove(row: JobItem) {
  try {
    await ElMessageBox.confirm(`确认删除岗位「${row.title}」？关联的匹配结果也会一并删除。`, '提示', { type: 'warning' })
  } catch {
    return
  }
  await deleteJob(row.id)
  ElMessage.success('已删除')
  await load()
}

function triggerUpload() {
  fileInput.value?.click()
}

async function onFileSelected(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  uploading.value = true
  try {
    const res = await uploadJobFile(file)
    const text = res.data || ''
    dialog.id = null
    dialog.form = emptyForm()
    dialog.form.sourceType = 'FILE'
    dialog.form.rawContent = text
    dialog.form.responsibilities = text
    // 用第一行非空文本作为岗位名称草稿
    const firstLine = text.split('\n').map((s) => s.trim()).find((s) => s.length > 0)
    if (firstLine && firstLine.length <= 40) {
      dialog.form.title = firstLine
    }
    dialog.visible = true
    ElMessage.success('文件解析完成，请确认后保存')
  } finally {
    uploading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="搜索岗位名称 / 关键词 / 职责 / 要求"
        clearable
        style="width: 320px"
        @keyup.enter="search"
        @clear="search"
      />
      <el-button type="primary" @click="search">搜索</el-button>
      <el-button type="success" @click="openCreate">新增岗位</el-button>
      <el-button :loading="uploading" @click="triggerUpload">导入文件（PDF/Word）</el-button>
      <input ref="fileInput" type="file" accept=".pdf,.doc,.docx,.txt" style="display: none" @change="onFileSelected" />
    </div>

    <el-table v-loading="loading" :data="list" border stripe>
      <el-table-column prop="title" label="岗位名称" min-width="160" show-overflow-tooltip />
      <el-table-column prop="department" label="部门" width="120" />
      <el-table-column prop="salaryRange" label="薪资范围" width="120" />
      <el-table-column prop="keywords" label="关键词" min-width="180" show-overflow-tooltip />
      <el-table-column prop="updateTime" label="更新时间" width="170" />
      <el-table-column label="操作" width="180" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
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

    <el-dialog v-model="dialog.visible" :title="dialog.id == null ? '新增岗位' : '编辑岗位'" width="760px">
      <el-form :model="dialog.form" label-width="90px">
        <el-form-item label="岗位名称" required>
          <el-input v-model="dialog.form.title" maxlength="128" />
        </el-form-item>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="所属部门">
              <el-input v-model="dialog.form.department" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="薪资范围">
              <el-input v-model="dialog.form.salaryRange" placeholder="如 20-30K" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="关键词">
          <el-input v-model="dialog.form.keywords" placeholder="逗号分隔，如 Java,Spring,MySQL" />
        </el-form-item>
        <el-form-item label="岗位职责">
          <el-input v-model="dialog.form.responsibilities" type="textarea" :rows="5" />
        </el-form-item>
        <el-form-item label="任职要求">
          <el-input v-model="dialog.form.requirements" type="textarea" :rows="5" />
        </el-form-item>
        <el-form-item label="原始全文">
          <el-input v-model="dialog.form.rawContent" type="textarea" :rows="4" placeholder="文件导入时的原始文本（可选）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="dialog.saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.toolbar { display: flex; gap: 10px; margin-bottom: 16px; flex-wrap: wrap; }
.pager { margin-top: 16px; justify-content: flex-end; }
</style>
