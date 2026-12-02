<template>
  <div class="param-editor">
    <el-tabs v-model="activeType" type="card">
      <el-tab-pane v-for="section in sections" :key="section.type" :name="section.type">
        <template #label>
          {{ section.label }}
          <span class="count">{{ section.rows.length }}</span>
        </template>

        <p class="hint">{{ section.hint }}</p>

        <el-table :data="section.rows" border size="small" empty-text="还没有参数定义，点下方「添加一行」开始">
          <el-table-column type="index" label="#" width="50" />
          <el-table-column label="参数名" min-width="150">
            <template #default="scope">
              <el-input v-model="scope.row.paramName" size="small" placeholder="如 city" />
            </template>
          </el-table-column>
          <el-table-column label="类型" width="130">
            <template #default="scope">
              <el-select v-model="scope.row.dataType" size="small" placeholder="类型">
                <el-option v-for="type in paramDataTypes" :key="type" :label="type" :value="type" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="必填" width="70" align="center">
            <template #default="scope">
              <el-checkbox v-model="scope.row.required" :true-value="1" :false-value="0" />
            </template>
          </el-table-column>
          <el-table-column label="说明" min-width="160">
            <template #default="scope">
              <el-input v-model="scope.row.description" size="small" placeholder="给用户看的说明" />
            </template>
          </el-table-column>
          <el-table-column label="示例值" min-width="130">
            <template #default="scope">
              <el-input v-model="scope.row.example" size="small" placeholder="北京" />
            </template>
          </el-table-column>
          <el-table-column label="默认值" min-width="120">
            <template #default="scope">
              <el-input v-model="scope.row.defaultVal" size="small" placeholder="可留空" />
            </template>
          </el-table-column>
          <el-table-column label="操作" width="80" fixed="right">
            <template #default="scope">
              <el-button link size="small" type="danger" @click="removeRow(section.type, scope.$index)">
                删除
              </el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="editor-actions">
          <el-button size="small" :icon="Plus" @click="addRow(section.type)">添加一行</el-button>
          <el-button
            v-if="section.rows.length"
            size="small"
            link
            type="danger"
            @click="clearRow(section.type)"
          >
            清空该类型
          </el-button>
        </div>
      </el-tab-pane>
    </el-tabs>

    <p class="tip">
      保存是「整类替换」：服务端先删掉该类型下原有参数再整批写入，所以这里清空后保存就是真的清空。
      <template v-if="!persisted">新增接口时会先落库拿到 ID，再自动保存这些参数。</template>
    </p>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { Plus } from '@element-plus/icons-vue'
import {
  PARAM_DATA_TYPES,
  emptyParamRow,
  reindex,
  type EditableParamRow,
  type ParamType,
} from '@/utils/param'

const props = withDefaults(defineProps<{ persisted?: boolean }>(), { persisted: true })

const requestModel = defineModel<EditableParamRow[]>('request', { required: true })
const responseModel = defineModel<EditableParamRow[]>('response', { required: true })

const activeType = ref<ParamType>('request')
const paramDataTypes = PARAM_DATA_TYPES

const sections = computed(() => [
  {
    type: 'request' as ParamType,
    label: '请求参数',
    hint: '调用方要填什么。决定在线测试生成什么样的表单，也决定 Agent 工具的入参 schema。',
    rows: requestModel.value,
  },
  {
    type: 'response' as ParamType,
    label: '响应参数',
    hint: '接口会返回什么。填全了在线测试才能展示结构化的响应示例。',
    rows: responseModel.value,
  },
])

const rowsOf = (type: ParamType) => (type === 'request' ? requestModel.value : responseModel.value)

const addRow = (type: ParamType) => {
  const rows = rowsOf(type)
  rows.push(emptyParamRow(rows.length))
  reindex(rows)
}

const removeRow = (type: ParamType, index: number) => {
  const rows = rowsOf(type)
  rows.splice(index, 1)
  reindex(rows)
}

const clearRow = (type: ParamType) => {
  rowsOf(type).splice(0)
}

// props.persisted 供父页面在「新增」场景下提示参数将随接口一并保存
void props
</script>

<style scoped>
.param-editor {
  width: 100%;
}

.count {
  margin-left: 4px;
  font-size: 12px;
  color: var(--faint);
}

.hint {
  margin: 0 0 8px;
  font-size: 12px;
  color: var(--muted);
}

.editor-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 10px;
}

.tip {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: var(--muted);
}
</style>
