-- KEYS[1]: linkly:counter:{shortCode}
-- Atomically decrements the counter; returns 0 if remaining < 0, else 1
local remaining = redis.call('DECR', KEYS[1])
if remaining < 0 then
    return 0
else
    return 1
end
