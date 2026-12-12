"""fractional chapter numbers in reading progress

Chapter numbers can be fractional (12.5). The progress table stored an integer, so the server would
have rounded or rejected what the app sent. Download records keep their integer column: they are keyed
per chapter file and nothing in this phase downloads a fractional chapter.

Revision ID: 0004
Revises: 0003
"""
import sqlalchemy as sa
from alembic import op

revision = "0004"
down_revision = "0003"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.alter_column(
        "reading_progress",
        "chapter_number",
        existing_type=sa.Integer(),
        type_=sa.Float(),
        existing_nullable=False,
        postgresql_using="chapter_number::double precision",
    )


def downgrade() -> None:
    op.alter_column(
        "reading_progress",
        "chapter_number",
        existing_type=sa.Float(),
        type_=sa.Integer(),
        existing_nullable=False,
        postgresql_using="round(chapter_number)::integer",
    )
