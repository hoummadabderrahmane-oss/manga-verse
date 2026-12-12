"""The hand-written migration must describe the same schema as the SQLAlchemy models."""
from alembic.autogenerate import compare_metadata
from alembic.migration import MigrationContext
from sqlalchemy import create_engine


def test_migration_matches_models(pg):
    from app.db import Base
    from app import models  # noqa: F401

    url = pg.get_uri().replace("postgresql://", "postgresql+psycopg://", 1)
    eng = create_engine(url)
    with eng.connect() as conn:
        ctx = MigrationContext.configure(conn, opts={"compare_type": True, "compare_server_default": False})
        diff = compare_metadata(ctx, Base.metadata)
    eng.dispose()
    assert diff == [], f"models and migration disagree: {diff}"
