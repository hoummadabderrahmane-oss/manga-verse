import logging

import redis

from .config import get_settings

log = logging.getLogger("mangaverse.redis")
_client = None


def get_redis():
    global _client
    if _client is None:
        _client = redis.Redis.from_url(get_settings().redis_url, decode_responses=True, socket_timeout=1.5)
    return _client


def set_redis_for_tests(client) -> None:
    global _client
    _client = client


def hit_rate_limit(key: str, limit: int, window_seconds: int) -> bool:
    """True when [key] has used up its allowance. Fails open (and logs) if Redis is unreachable."""
    try:
        r = get_redis()
        count = r.incr(key)
        if count == 1:
            r.expire(key, window_seconds)
        return count > limit
    except redis.RedisError:
        log.warning("redis unavailable, rate limit skipped", extra={"event": "rate_limit_skipped"})
        return False


def clear_rate_limit(key: str) -> None:
    try:
        get_redis().delete(key)
    except redis.RedisError:
        pass
