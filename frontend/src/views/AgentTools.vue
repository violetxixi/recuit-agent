<script setup lang="ts">
/**
 * Agent 工具分类页 —— 只调 api/tool.ts 方法。
 * 左侧分类树（MAIL → MAIL_QUERY / MAIL_ACTION），右侧展示所选分类（含子分类）下的工具。
 * 所有登录用户只读；分类与工具的维护走 ROOT 接口（本页不提供写操作，避免越权入口）。
 */
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getToolTree, listTools } from '@/api/tool'
import type { AgentTool, ToolCategoryNode } from '@/api/tool'

const tree = ref<ToolCategoryNode[]>([])
const treeRef = ref<any>()
const selected = ref<ToolCategoryNode | null>(null)
const tools = ref<AgentTool[]>([])
const keyword = ref('')
const loading = ref(false)

/** 本地关键词过滤：工具编码 / 名称 / 描述 / 分类名 */
const filteredTools = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return tools.value
  return tools.value.filter((tool) => {
    const fields = [tool.toolCode, tool.toolName, tool.description || '', tool.categoryName || '']
    return fields.some((field) => field.toLowerCase().includes(kw))
  })
})

async function loadTree() {
  try {
    const res = await getToolTree()
    tree.value = res.data || []
  } catch {
    tree.value = []
  }
}

async function loadTools(categoryId: number | null) {
  loading.value = true
  try {
    const res = await listTools(categoryId)
    tools.value = res.data || []
  } catch {
    tools.value = []
  } finally {
    loading.value = false
  }
}

function handleNodeClick(node: ToolCategoryNode) {
  selected.value = node
  loadTools(node.id)
}

function selectAll() {
  selected.value = null
  treeRef.value?.setCurrentKey(null)
  loadTools(null)
}

onMounted(async () => {
  await loadTree()
  await loadTools(null)
  if (tree.value.length === 0) {
    ElMessage.warning('暂无工具分类数据')
  }
})
</script>

<template>
  <div class="page-header">
    <div>
      <h3>工具分类</h3>
      <span class="sub">按功能维度组织 Agent 工具，点击左侧分类快速检索定位</span>
    </div>
    <el-input v-model="keyword" placeholder="搜索工具编码 / 名称 / 描述" clearable style="width: 280px" />
  </div>

  <div class="layout">
    <el-card class="tree-card" shadow="never">
      <div class="tree-head">
        <span>分类树</span>
        <el-button link type="primary" size="small" @click="selectAll">全部工具</el-button>
      </div>
      <el-tree ref="treeRef" :data="tree" node-key="id" :props="{ label: 'name' }"
               default-expand-all highlight-current @node-click="handleNodeClick">
        <template #default="{ data }">
          <span class="tree-node">
            <span class="node-name">{{ data.name }}</span>
            <el-tag size="small" effect="plain">{{ data.code }}</el-tag>
            <el-tag v-if="data.tools && data.tools.length" size="small" type="info">
              {{ data.tools.length }}
            </el-tag>
          </span>
        </template>
      </el-tree>
    </el-card>

    <el-card class="table-card" shadow="never">
      <div class="table-head">
        <div>
          <h4>{{ selected ? selected.name : '全部工具' }}</h4>
          <span class="sub">{{ selected ? selected.code : '展示所有 Agent 工具' }}</span>
        </div>
        <span class="count">共 {{ filteredTools.length }} 个工具</span>
      </div>

      <el-table :data="filteredTools" v-loading="loading" stripe border empty-text="暂无工具">
        <el-table-column prop="toolCode" label="工具编码" width="170">
          <template #default="{ row }">
            <code>{{ row.toolCode }}</code>
          </template>
        </el-table-column>
        <el-table-column prop="toolName" label="名称" width="150" />
        <el-table-column prop="categoryName" label="所属分类" width="130" />
        <el-table-column prop="description" label="用途说明" min-width="260" show-overflow-tooltip />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.enabled === 1 ? 'success' : 'info'" size="small">
              {{ row.enabled === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<style scoped>
.page-header {
  display: flex; justify-content: space-between; align-items: flex-start;
  margin-bottom: 16px;
}
.page-header h3 { margin: 0 0 4px; color: #303133; }
.sub { font-size: 12px; color: #909399; }
.layout { display: flex; gap: 16px; align-items: flex-start; }
.tree-card { width: 300px; flex-shrink: 0; }
.table-card { flex: 1; min-width: 0; }
.tree-head, .table-head {
  display: flex; justify-content: space-between; align-items: center;
  margin-bottom: 12px; color: #303133;
}
.table-head h4 { margin: 0 0 4px; }
.count { color: #909399; font-size: 13px; }
.tree-node { display: flex; align-items: center; gap: 6px; }
.node-name { font-size: 14px; }
code {
  background: #f4f4f5; padding: 1px 6px; border-radius: 4px;
  font-size: 12px; color: #c7254e;
}
</style>
