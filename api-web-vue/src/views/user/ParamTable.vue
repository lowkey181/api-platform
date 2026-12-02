<template>
  <div>
    <el-empty v-if="!data || data.length === 0" description="暂无参数" :image-size="80" />
    <el-table v-else :data="data" border stripe size="small">
      <el-table-column type="index" label="#" width="50" />
      <el-table-column prop="paramName" label="参数名" min-width="120" />
      <el-table-column prop="dataType" label="类型" width="100">
        <template #default="scope">
          <el-tag size="small" effect="plain">{{ scope.row.dataType }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="必填" width="70">
        <template #default="scope">
          <el-tag :type="scope.row.required === 1 ? 'danger' : 'info'" size="small">
            {{ scope.row.required === 1 ? '必填' : '可选' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="description" label="说明" min-width="140" show-overflow-tooltip />
      <el-table-column prop="example" label="示例" min-width="120" show-overflow-tooltip />
      <el-table-column prop="defaultVal" label="默认值" min-width="100" show-overflow-tooltip />
    </el-table>
  </div>
</template>

<script setup lang="ts">
defineProps<{ data?: any[] }>()
</script>
