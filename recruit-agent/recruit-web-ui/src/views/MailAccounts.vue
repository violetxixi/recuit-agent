<template>
  <div class="page-card">
    <div class="page-header">
      <h3 class="page-title">邮箱账户</h3>
      <div>
        <el-button @click="oauth">OAuth2 授权</el-button>
        <el-button type="primary" @click="openCreate">授权邮箱</el-button>
      </div>
    </div>
    <el-table :data="rows" v-loading="loading" border>
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="accountEmail" label="邮箱" min-width="180" />
      <el-table-column prop="displayName" label="显示名称" min-width="140" />
      <el-table-column prop="imapHost" label="IMAP 主机" min-width="160" />
      <el-table-column prop="imapPort" label="端口" width="80" />
      <el-table-column prop="status" label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="row.status === 'ENABLED' ? 'success' : 'info'">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="lastSyncStatus" label="最近同步" width="110" />
      <el-table-column prop="lastSyncTime" label="同步时间" min-width="160" />
      <el-table-column prop="lastError" label="最近错误" min-width="220" show-overflow-tooltip />
      <el-table-column label="操作" width="200" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="sync(row)">同步</el-button>
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="form.id ? '编辑邮箱' : '授权邮箱'" width="520px">
      <el-form :model="form" label-width="110px">
        <el-form-item label="邮箱地址" required>
          <el-input v-model="form.accountEmail" :disabled="!!form.id" placeholder="hr@company.com" />
        </el-form-item>
        <el-form-item label="显示名称">
          <el-input v-model="form.displayName" placeholder="招聘专用邮箱" />
        </el-form-item>
        <template v-if="!form.id">
          <el-form-item label="IMAP 主机" required>
            <el-input v-model="form.imapHost" placeholder="imap.exmail.qq.com" />
          </el-form-item>
          <el-form-item label="IMAP 端口" required>
            <el-input-number v-model="form.imapPort" :min="1" :max="65535" />
          </el-form-item>
          <el-form-item label="SSL">
            <el-switch v-model="form.imapSsl" />
          </el-form-item>
          <el-form-item label="文件夹">
            <el-input v-model="form.folder" placeholder="INBOX" />
          </el-form-item>
        </template>
        <el-form-item label="授权码">
          <el-input v-model="form.password" type="password" show-password placeholder="邮箱授权码/密码" />
        </el-form-item>
        <el-form-item v-if="form.id" label="状态">
          <el-select v-model="form.status" style="width: 100%">
            <el-option label="启用" value="ENABLED" />
            <el-option label="停用" value="DISABLED" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { accountApi } from '../api'

const rows = ref([])
const loading = ref(false)
const dialogVisible = ref(false)
const form = reactive({})

function emptyForm() {
  return {
    id: null,
    accountEmail: '',
    displayName: '',
    imapHost: '',
    imapPort: 993,
    imapSsl: true,
    folder: 'INBOX',
    password: '',
    status: 'ENABLED'
  }
}

async function oauth() {
  const data = await accountApi.oauthUrl()
  window.open(data.url, '_blank')
}

async function load() {
  loading.value = true
  try {
    rows.value = await accountApi.list()
  } finally {
    loading.value = false
  }
}

function openCreate() {
  Object.assign(form, emptyForm())
  dialogVisible.value = true
}

function openEdit(row) {
  Object.assign(form, emptyForm(), {
    id: row.id,
    accountEmail: row.accountEmail,
    displayName: row.displayName,
    status: row.status,
    password: ''
  })
  dialogVisible.value = true
}

async function save() {
  if (!form.id && (!form.accountEmail || !form.imapHost || !form.password)) {
    ElMessage.warning('邮箱地址、IMAP 主机与授权码为必填项')
    return
  }
  if (form.id) {
    await accountApi.update(form.id, {
      displayName: form.displayName,
      folder: form.folder,
      password: form.password || null,
      status: form.status
    })
  } else {
    await accountApi.create({
      accountEmail: form.accountEmail,
      displayName: form.displayName,
      imapHost: form.imapHost,
      imapPort: form.imapPort,
      imapSsl: form.imapSsl,
      folder: form.folder,
      password: form.password,
      consentVersion: 'v1.0'
    })
  }
  ElMessage.success('保存成功')
  dialogVisible.value = false
  load()
}

async function sync(row) {
  const before = row.lastSyncTime
  await accountApi.sync(row.id)
  ElMessage.success('已提交同步任务')
  // 轮询同步状态，成功/失败都给出明确提示（原实现只提示“已提交”，失败无感知）
  for (let i = 0; i < 20; i++) {
    await new Promise((resolve) => setTimeout(resolve, 1500))
    const status = await accountApi.status(row.id)
    if (!status.lastSyncTime || status.lastSyncTime === before) {
      continue
    }
    if (status.lastSyncStatus === 'SUCCESS') {
      ElMessage.success('同步完成，可在“邮件管理”中查看新邮件')
    } else {
      ElMessage.error(`同步失败：${status.lastError || '未知错误'}`)
    }
    break
  }
  load()
}

async function remove(row) {
  await ElMessageBox.confirm(`确认删除邮箱 ${row.accountEmail}？`, '提示', { type: 'warning' })
  await accountApi.remove(row.id)
  ElMessage.success('已删除')
  load()
}

onMounted(load)
</script>
