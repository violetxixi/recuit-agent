<template>
  <div class="page-card">
    <div class="page-header">
      <h3 class="page-title">邀约模板</h3>
      <el-button type="primary" @click="openCreate">新增模板</el-button>
    </div>
    <el-table :data="rows" v-loading="loading" border>
      <el-table-column prop="templateCode" label="模板编码" width="190" />
      <el-table-column prop="templateName" label="模板名称" min-width="160" />
      <el-table-column prop="subjectTpl" label="主题模板" min-width="240" show-overflow-tooltip />
      <el-table-column label="默认" width="80">
        <template #default="{ row }">
          <el-tag v-if="row.isDefault" type="success">默认</el-tag>
          <span v-else class="muted">-</span>
        </template>
      </el-table-column>
      <el-table-column prop="status" label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="row.status === 'ENABLED' ? 'success' : 'info'">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="150" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" :disabled="row.isDefault" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="visible" :title="form.id ? '编辑模板' : '新增模板'" width="720px">
      <el-form :model="form" label-width="100px">
        <el-form-item label="模板编码" required>
          <el-input v-model="form.templateCode" placeholder="如 TPL_INTERVIEW_DEFAULT" />
        </el-form-item>
        <el-form-item label="模板名称" required>
          <el-input v-model="form.templateName" />
        </el-form-item>
        <el-form-item label="主题模板" required>
          <el-input v-model="form.subjectTpl" placeholder="支持 ${candidateName} 等变量" />
        </el-form-item>
        <el-form-item label="正文模板" required>
          <el-input v-model="form.bodyTpl" type="textarea" :rows="8" />
        </el-form-item>
        <el-form-item label="变量示例">
          <el-input v-model="form.variablesJson" type="textarea" :rows="2" placeholder='{"candidateName":"张三"}' />
        </el-form-item>
        <el-form-item label="设为默认">
          <el-switch v-model="form.isDefault" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="form.status" style="width: 100%">
            <el-option label="启用" value="ENABLED" />
            <el-option label="停用" value="DISABLED" />
          </el-select>
        </el-form-item>
        <el-alert
          type="info"
          :closable="false"
          show-icon
          title="可用变量：candidateName、jobTitle、interviewTime、interviewMode、location、interviewer、companyName"
        />
      </el-form>
      <template #footer>
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { invitationApi } from '../api'

const rows = ref([])
const loading = ref(false)
const saving = ref(false)
const visible = ref(false)
const form = reactive({
  id: null,
  templateCode: '',
  templateName: '',
  subjectTpl: '',
  bodyTpl: '',
  variablesJson: '',
  isDefault: false,
  status: 'ENABLED'
})

async function load() {
  loading.value = true
  try {
    rows.value = await invitationApi.allTemplates()
  } finally {
    loading.value = false
  }
}

function openCreate() {
  form.id = null
  form.templateCode = ''
  form.templateName = ''
  form.subjectTpl = ''
  form.bodyTpl = ''
  form.variablesJson = ''
  form.isDefault = rows.value.length === 0
  form.status = 'ENABLED'
  visible.value = true
}

function openEdit(row) {
  form.id = row.id
  form.templateCode = row.templateCode
  form.templateName = row.templateName
  form.subjectTpl = row.subjectTpl
  form.bodyTpl = row.bodyTpl
  form.variablesJson = row.variablesJson || ''
  form.isDefault = !!row.isDefault
  form.status = row.status || 'ENABLED'
  visible.value = true
}

async function submit() {
  if (!form.templateCode.trim() || !form.templateName.trim()
    || !form.subjectTpl.trim() || !form.bodyTpl.trim()) {
    ElMessage.warning('编码、名称、主题与正文不能为空')
    return
  }
  saving.value = true
  try {
    const payload = {
      templateCode: form.templateCode.trim(),
      templateName: form.templateName.trim(),
      subjectTpl: form.subjectTpl,
      bodyTpl: form.bodyTpl,
      variablesJson: form.variablesJson || null,
      isDefault: form.isDefault,
      status: form.status
    }
    if (form.id) {
      await invitationApi.updateTemplate(form.id, payload)
    } else {
      await invitationApi.createTemplate(payload)
    }
    ElMessage.success('模板已保存')
    visible.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(`确认删除模板「${row.templateName}」？`, '删除模板', { type: 'warning' })
  } catch (e) {
    return
  }
  await invitationApi.deleteTemplate(row.id)
  ElMessage.success('已删除')
  load()
}

onMounted(load)
</script>
