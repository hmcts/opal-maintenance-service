-- Disposable PostgreSQL integration tests only. Never loaded by private/local preparation.
-- The bigint HTTP test inserts these two rows; they must be removed before its next seed reset.
DELETE FROM public.creditor_accounts WHERE creditor_account_id = 9007199254742993;
DELETE FROM public.parties WHERE party_id = 9007199254742995;
