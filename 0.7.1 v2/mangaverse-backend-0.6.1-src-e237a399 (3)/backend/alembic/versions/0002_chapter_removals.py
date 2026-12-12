"""chapter removal requests: the table that enforces scanlation groups' takedown requests

Revision ID: 0002
Revises: 0001
"""
import sqlalchemy as sa
from alembic import op

revision = "0002"
down_revision = "0001"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "chapter_removals",
        sa.Column("id", sa.String(length=36), primary_key=True),
        sa.Column("provider", sa.String(length=32), nullable=False),
        sa.Column("chapter_id", sa.String(length=64), nullable=True),
        sa.Column("scanlation_group_id", sa.String(length=64), nullable=True),
        sa.Column("scanlation_group", sa.String(length=200), nullable=True),
        sa.Column("title_id", sa.String(length=64), nullable=True),
        sa.Column("reason", sa.Text(), nullable=False),
        sa.Column("requested_by", sa.String(length=200), nullable=False),
        sa.Column("source_reference", sa.String(length=500), nullable=False, server_default=""),
        sa.Column("status", sa.String(length=16), nullable=False, server_default="active"),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("revoked_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("revoked_reason", sa.Text(), nullable=True),
    )
    op.create_index("ix_chapter_removals_provider", "chapter_removals", ["provider"])
    op.create_index("ix_chapter_removals_chapter_id", "chapter_removals", ["chapter_id"])
    op.create_index("ix_chapter_removals_scanlation_group_id", "chapter_removals", ["scanlation_group_id"])
    op.create_index("ix_chapter_removals_scanlation_group", "chapter_removals", ["scanlation_group"])
    op.create_index("ix_chapter_removals_title_id", "chapter_removals", ["title_id"])


def downgrade() -> None:
    op.drop_table("chapter_removals")
