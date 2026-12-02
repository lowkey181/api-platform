-- Redis 令牌桶限流。
-- KEYS[1]：桶键；ARGV[1]：每秒补充令牌数；ARGV[2]：桶容量。
-- 消耗成功返回 1，否则返回 0。

local key = KEYS[1]
local rate = tonumber(ARGV[1])
local capacity = tonumber(ARGV[2])

if not rate or rate <= 0 or not capacity or capacity <= 0 then
    return 0
end

local now = redis.call('TIME')
local now_ms = tonumber(now[1]) * 1000 + math.floor(tonumber(now[2]) / 1000)
local tokens = tonumber(redis.call('HGET', key, 'tokens'))
local last_ms = tonumber(redis.call('HGET', key, 'lastMs'))

if not tokens then tokens = capacity end
if not last_ms then last_ms = now_ms end

local elapsed = math.max(0, now_ms - last_ms)
tokens = math.min(capacity, tokens + (elapsed / 1000.0) * rate)

if tokens < 1 then
    redis.call('HSET', key, 'tokens', tokens, 'lastMs', now_ms)
    redis.call('EXPIRE', key, math.max(2, math.ceil(capacity / rate) + 1))
    return 0
end

tokens = tokens - 1
redis.call('HSET', key, 'tokens', tokens, 'lastMs', now_ms)
redis.call('EXPIRE', key, math.max(2, math.ceil(capacity / rate) + 1))
return 1
