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
    # Prevent new publications between the check and restoring the unique index.
    # This lock is held until the migration transaction commits or rolls back.
    op.execute('LOCK TABLE voice_profile IN ACCESS EXCLUSIVE MODE')
    op.execute("""
        DO $$
        BEGIN
            IF EXISTS (
                SELECT 1 FROM voice_profile
                WHERE status = 'ACTIVE'
                GROUP BY family_id, owner_user_id
                HAVING COUNT(*) > 1
            ) THEN
                RAISE EXCEPTION 'Cannot downgrade voice capacity: a family member has multiple active voices.'
                    USING HINT = 'Keep the current schema and deploy a compatible recovery build.';
            END IF;
        END;
        $$
    """)
    op.create_index('uq_voice_active', 'voice_profile', ['family_id', 'owner_user_id'], unique=True,
                    postgresql_where=sa.text("status = 'ACTIVE'"))
    op.drop_index('ix_voice_active_family', table_name='voice_profile')
