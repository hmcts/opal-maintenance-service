# Temporary Flyway duplicate-number trial

This draft PR exercises the Maintenance Flyway workflow for PO-12530. Close it without merging.

Apply `disable_migration_update` before introducing the duplicate. Capture the failed comparison and the publisher's check-only decision on the same revision. After confirming preview safety, remove the label and verify the bot's commit, comment and checks on the corrected revision.
