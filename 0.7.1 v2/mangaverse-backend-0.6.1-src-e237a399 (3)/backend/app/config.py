from functools import lru_cache

from pydantic_settings import BaseSettings, SettingsConfigDict

DEV_SECRET = "dev-only-change-me-dev-only-change-me"


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="MANGAVERSE_", env_file=".env", extra="ignore")

    env: str = "development"  # development | production
    database_url: str = "postgresql+psycopg://mangaverse:mangaverse@localhost:5432/mangaverse"
    redis_url: str = "redis://localhost:6379/0"
    secret_key: str = DEV_SECRET
    access_token_minutes: int = 15
    refresh_token_days: int = 30
    admin_api_key: str = ""  # empty disables the admin endpoints
    login_rate_limit: int = 10
    login_rate_window_seconds: int = 900
    max_future_skew_ms: int = 5 * 60 * 1000
    sync_page_size: int = 500
    # No provider activation setting exists on purpose: see app/compliance/__init__.py.
    catalog_cache_ttl_seconds: int = 900
    catalog_provider_timeout_seconds: float = 6.0
    catalog_page_size: int = 20

    def validate_for_runtime(self) -> None:
        if self.env == "production" and (self.secret_key == DEV_SECRET or len(self.secret_key) < 32):
            raise RuntimeError("MANGAVERSE_SECRET_KEY must be set to a random value of 32+ characters in production")


@lru_cache
def get_settings() -> Settings:
    return Settings()
