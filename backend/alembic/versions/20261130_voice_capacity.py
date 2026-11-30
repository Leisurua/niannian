"""Allow several published voice profiles per family member."""

import sqlalchemy as sa
from alembic import op

revision = '20261130_voice_capacity'
down_revision = '20261121_password_accounts'
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.drop_index('uq_voice_active', table_name='voice_profile')
    op.create_index('ix_voice_active_family', 'voice_profile', ['family_id'],
                    postgresql_where=sa.text("status = 'ACTIVE'"))


def downgrade() -> None:
    op.create_index('uq_voice_active', 'voice_profile', ['family_id', 'owner_user_id'], unique=True,
                    postgresql_where=sa.text("status = 'ACTIVE'"))
    op.drop_index('ix_voice_active_family', table_name='voice_profile')
