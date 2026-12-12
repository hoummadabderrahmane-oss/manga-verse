"""initial schema: users, refresh tokens, catalogue, per-user sync tables

Revision ID: 0001
Revises:
"""
from alembic import op
import sqlalchemy as sa

revision = "0001"
down_revision = None
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.execute("CREATE SEQUENCE IF NOT EXISTS sync_seq AS BIGINT")

    op.create_table(
        "users",
        sa.Column("id", sa.String(36), primary_key=True),
        sa.Column("email", sa.String(320), nullable=False),
        sa.Column("password_hash", sa.String(255), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index("ix_users_email", "users", ["email"], unique=True)

    op.create_table(
        "refresh_tokens",
        sa.Column("id", sa.String(36), primary_key=True),
        sa.Column("user_id", sa.String(36), sa.ForeignKey("users.id", ondelete="CASCADE"), nullable=False),
        sa.Column("family_id", sa.String(36), nullable=False),
        sa.Column("token_hash", sa.String(64), nullable=False),
        sa.Column("expires_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("used", sa.Boolean(), nullable=False),
        sa.Column("revoked", sa.Boolean(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.UniqueConstraint("token_hash", name="uq_refresh_tokens_token_hash"),
    )
    op.create_index("ix_refresh_tokens_user_id", "refresh_tokens", ["user_id"])
    op.create_index("ix_refresh_tokens_family_id", "refresh_tokens", ["family_id"])

    op.create_table(
        "manga",
        sa.Column("id", sa.String(64), primary_key=True),
        sa.Column("title", sa.String(300), nullable=False),
        sa.Column("author", sa.String(200), nullable=False),
        sa.Column("kind", sa.String(20), nullable=False),
        sa.Column("status", sa.String(20), nullable=False),
        sa.Column("synopsis", sa.Text(), nullable=False),
        sa.Column("genres", sa.Text(), nullable=False),
        sa.Column("chapter_count", sa.Integer(), nullable=False),
        sa.Column("rating", sa.Float(), nullable=False),
        sa.Column("source", sa.String(100), nullable=False),
        sa.Column("is_sample", sa.Boolean(), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index("ix_manga_title", "manga", ["title"])

    op.create_table(
        "chapters",
        sa.Column("manga_id", sa.String(64), sa.ForeignKey("manga.id", ondelete="CASCADE"), primary_key=True),
        sa.Column("number", sa.Integer(), primary_key=True),
        sa.Column("title", sa.String(300), nullable=True),
        sa.Column("page_count", sa.Integer(), nullable=False),
    )

    op.create_table(
        "library_entries",
        sa.Column("user_id", sa.String(36), sa.ForeignKey("users.id", ondelete="CASCADE"), primary_key=True),
        sa.Column("manga_id", sa.String(64), primary_key=True),
        sa.Column("shelf", sa.String(20), nullable=False),
        sa.Column("added_at", sa.BigInteger(), nullable=False),
        sa.Column("updated_at", sa.BigInteger(), nullable=False),
        sa.Column("deleted", sa.Boolean(), nullable=False),
        sa.Column("device_id", sa.String(64), nullable=False),
        sa.Column("server_seq", sa.BigInteger(), nullable=False),
    )
    op.create_index("ix_library_entries_server_seq", "library_entries", ["server_seq"])
    op.create_index("ix_library_user_seq", "library_entries", ["user_id", "server_seq"])

    op.create_table(
        "reading_progress",
        sa.Column("user_id", sa.String(36), sa.ForeignKey("users.id", ondelete="CASCADE"), primary_key=True),
        sa.Column("manga_id", sa.String(64), primary_key=True),
        sa.Column("chapter_number", sa.Integer(), nullable=False),
        sa.Column("page", sa.Integer(), nullable=False),
        sa.Column("total_pages", sa.Integer(), nullable=False),
        sa.Column("updated_at", sa.BigInteger(), nullable=False),
        sa.Column("device_id", sa.String(64), nullable=False),
        sa.Column("server_seq", sa.BigInteger(), nullable=False),
    )
    op.create_index("ix_reading_progress_server_seq", "reading_progress", ["server_seq"])
    op.create_index("ix_progress_user_seq", "reading_progress", ["user_id", "server_seq"])

    op.create_table(
        "download_records",
        sa.Column("user_id", sa.String(36), sa.ForeignKey("users.id", ondelete="CASCADE"), primary_key=True),
        sa.Column("id", sa.String(64), primary_key=True),
        sa.Column("manga_id", sa.String(64), nullable=False),
        sa.Column("chapter_number", sa.Integer(), nullable=False),
        sa.Column("state", sa.String(20), nullable=False),
        sa.Column("progress", sa.Float(), nullable=False),
        sa.Column("size_mb", sa.Float(), nullable=False),
        sa.Column("updated_at", sa.BigInteger(), nullable=False),
        sa.Column("deleted", sa.Boolean(), nullable=False),
        sa.Column("device_id", sa.String(64), nullable=False),
        sa.Column("server_seq", sa.BigInteger(), nullable=False),
    )
    op.create_index("ix_download_records_server_seq", "download_records", ["server_seq"])
    op.create_index("ix_downloads_user_seq", "download_records", ["user_id", "server_seq"])


def downgrade() -> None:
    for t in ("download_records", "reading_progress", "library_entries", "chapters", "manga", "refresh_tokens", "users"):
        op.drop_table(t)
    op.execute("DROP SEQUENCE IF EXISTS sync_seq")
