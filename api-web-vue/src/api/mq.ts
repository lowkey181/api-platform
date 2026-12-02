import request from '@/utils/request'
import type { Result } from '@/utils/request'

export const mqApi = {
  status: () => request.get<Result<{ queued: number }>>('/mq/replay/status'),
  replay: (batchSize: number, dryRun = false) => request.post<Result<Record<string, number | string>>>('/mq/replay/log', null, { params: { batchSize, dryRun } }),
}
