local banKey = "linkly:banned:ip:" .. ARGV[1]
if redis.call('EXISTS', banKey) == 1 then
    return -1
end

local key = KEYS[1]
local now = tonumber(ARGV[2])
local windowStart = tonumber(ARGV[3])
local limit = tonumber(ARGV[4])
local windowSeconds = tonumber(ARGV[5])
local nonce = ARGV[6]

redis.call('ZREMRANGEBYSCORE', key, 0, windowStart)
local currentCount = redis.call('ZCARD', key)
if currentCount >= limit then
    return 0
end

redis.call('ZADD', key, now, ARGV[2] .. "_" .. nonce)
redis.call('EXPIRE', key, windowSeconds + 1)
return 1
