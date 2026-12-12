"""audit trail for removal enforcement decisions

Revision ID: 0003
Revises: 0002
"""
import sqlalchemy as sa
from alembic import op

revision = "0003"
down_revision = "0002"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "removal_enforcement_events",
        sa.Column("id", sa.String(length=36), primary_key=True),
        sa.Column("removal_id", sa.String(length=36),
                  sa.ForeignKey("chapter_removals.id", ondelete="SET NULL"), nullable=True),
        sa.Column("provider", sa.String(length=32), nullable=False),
        sa.Column("chapter_id", sa.String(length=64), nullable=True),
        sa.Column("action", sa.String(length=32), nullable=False),
        sa.Column("outcome", sa.String(length=16), nullable=False),
        sa.Column("detail", sa.Text(), nullable=False, server_default=""),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index("ix_removal_enforcement_events_removal_id", "removal_enforcement_events", ["removal_id"])
    op.create_index("ix_removal_enforcement_events_provider", "removal_enforcement_events", ["provider"])
    op.create_index("ix_removal_enforcement_events_chapter_id", "removal_enforcement_events", ["chapter_id"])
    op.create_index("ix_removal_enforcement_events_action", "removal_enforcement_events", ["action"])
    op.create_index("ix_removal_enforcement_events_created_at", "removal_enforcement_events", ["created_at"])


def downgrade() -> None:
    op.drop_table("removal_enforcement_events")
