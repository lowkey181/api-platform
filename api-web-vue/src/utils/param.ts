import type { InterfaceParamItem } from '@/api/interface'

/** 可编辑参数行；ID、接口和类别等字段由服务端维护。 */
export interface EditableParamRow {
  id?: number
  paramName: string
  dataType?: string
  required?: number
  description?: string
  example?: string
  defaultVal?: string
  sortOrder?: number
}

export type ParamType = 'request' | 'response'

/** 与后端支持的参数类型保持一致。 */
export const PARAM_DATA_TYPES = [
  'string',
  'integer',
  'number',
  'boolean',
  'object',
  'array',
  'file',
  'date',
] as const

export const PARAM_TYPE_LABEL: Record<ParamType, string> = {
  request: '请求参数',
  response: '响应参数',
}

export const emptyParamRow = (sortOrder = 0): EditableParamRow => ({
  paramName: '',
  dataType: 'string',
  required: 0,
  description: '',
  example: '',
  defaultVal: '',
  sortOrder,
})

/** 将查询结果转换为可写字段，避免回传只读属性。 */
export const toEditable = (list?: InterfaceParamItem[] | null): EditableParamRow[] =>
  (list || []).map((item) => ({
    id: item.id,
    paramName: item.paramName || '',
    dataType: item.dataType || 'string',
    required: item.required ?? 0,
    description: item.description || '',
    example: item.example || '',
    defaultVal: item.defaultVal || '',
    sortOrder: item.sortOrder ?? 0,
  }))

/** 按当前顺序重新生成参数序号。 */
export const reindex = (rows: EditableParamRow[]) => {
  rows.forEach((row, index) => {
    row.sortOrder = index
  })
}

/**
 * 保存前校验参数。服务端也会执行相同校验。
 *
 * @returns 第一条错误信息（行号从 1 开始），全部合法时返回 null
 */
export const validateParamRows = (rows: EditableParamRow[], label: string): string | null => {
  for (let i = 0; i < rows.length; i++) {
    const row = rows[i]
    if (!row) return `${label}第 ${i + 1} 行：参数为空，请删除后重新添加`
    const name = (row.paramName || '').trim()
    if (!name) return `${label}第 ${i + 1} 行：参数名必填`
    if (name.length > 64) return `${label}第 ${i + 1} 行：参数名不能超过 64 个字符`
    const dataType = (row.dataType || '').trim().toLowerCase()
    if (!PARAM_DATA_TYPES.includes(dataType as (typeof PARAM_DATA_TYPES)[number])) {
      return `${label}第 ${i + 1} 行：数据类型必须是 ${PARAM_DATA_TYPES.join('/')} 之一`
    }
  }
  return null
}
