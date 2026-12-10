/**
 * OPAL Program
 *
 * MODULE      : V1_68__create_creditor_transactions_table.sql
 *
 * DESCRIPTION : Create the Creditor Transactions base table, its enums,
 *               identifier sequence and available account relationships.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 03/12/2026  Chris Larkin  PO-11794      Create the Creditor Transactions base table.
 */

CREATE TYPE public.t_creditor_transaction_type_enum AS ENUM ('CANCHQ', 'RICHEQ', 'BACS', 'CHEQUE');
CREATE TYPE public.t_creditor_transaction_status_enum AS ENUM ('R', 'P', 'D', 'X', 'C');

CREATE SEQUENCE public.creditor_transaction_id_seq AS BIGINT START WITH 1 INCREMENT BY 1 NO CYCLE CACHE 1;

-- PO-11956 owns the future foreign key and lookup index for respondent_transaction_id.
CREATE TABLE public.creditor_transactions (
    creditor_transaction_id   BIGINT DEFAULT nextval('public.creditor_transaction_id_seq'::regclass) NOT NULL,
    creditor_account_id       BIGINT                                                                 NOT NULL,
    respondent_account_id     BIGINT,
    respondent_transaction_id BIGINT,
    posted_date               TIMESTAMP                                                              NOT NULL,
    posted_by                 VARCHAR(20),
    posted_by_name            VARCHAR(100),
    transaction_type          public.t_creditor_transaction_type_enum                                NOT NULL,
    transaction_amount        NUMERIC(18,2)                                                          NOT NULL,
    payment_processed         BOOLEAN,
    payment_reference         VARCHAR(10),
    status                    public.t_creditor_transaction_status_enum,
    status_date               TIMESTAMP,
    associated_record_type    public.t_associated_record_type_enum,
    associated_record_id      VARCHAR(30),
    CONSTRAINT creditor_transactions_pk PRIMARY KEY (creditor_transaction_id),
    CONSTRAINT creditor_transactions_creditor_account_id_fk
        FOREIGN KEY (creditor_account_id) REFERENCES public.creditor_accounts (creditor_account_id),
    CONSTRAINT creditor_transactions_respondent_account_id_fk
        FOREIGN KEY (respondent_account_id) REFERENCES public.respondent_accounts (respondent_account_id)
);

ALTER SEQUENCE public.creditor_transaction_id_seq OWNED BY public.creditor_transactions.creditor_transaction_id;

CREATE INDEX creditor_transactions_creditor_account_id_idx
    ON public.creditor_transactions USING btree (creditor_account_id, transaction_type, payment_processed);
CREATE INDEX creditor_transactions_respondent_account_id_idx
    ON public.creditor_transactions USING btree (respondent_account_id);

COMMENT ON COLUMN public.creditor_transactions.creditor_transaction_id   IS 'Unique ID of this record';
COMMENT ON COLUMN public.creditor_transactions.creditor_account_id       IS 'ID of the creditor account this record belongs to';
COMMENT ON COLUMN public.creditor_transactions.respondent_account_id     IS 'Target transaction linkage; posting contract and referenced lifecycle TBC.';
COMMENT ON COLUMN public.creditor_transactions.respondent_transaction_id IS 'Target transaction linkage; posting contract and referenced lifecycle TBC.';
COMMENT ON COLUMN public.creditor_transactions.posted_date               IS 'The date the record was posted to the account';
COMMENT ON COLUMN public.creditor_transactions.posted_by                 IS 'The ID of the user that posted this transaction';
COMMENT ON COLUMN public.creditor_transactions.posted_by_name            IS 'The name of the user that posted the transaction.';
COMMENT ON COLUMN public.creditor_transactions.transaction_type          IS 'The code that determines the type of transaction';
COMMENT ON COLUMN public.creditor_transactions.transaction_amount        IS 'Transaction amount';
COMMENT ON COLUMN public.creditor_transactions.payment_processed         IS 'Indicates if a transaction has been paid by payout or marked as processed by some internal process so payout will ignore it.';
COMMENT ON COLUMN public.creditor_transactions.payment_reference         IS 'The reference number of a cheque or bacs payment';
COMMENT ON COLUMN public.creditor_transactions.status                    IS 'Indicates if a transaction has been Reversed (R), partially-reversed (P), dishonoured (D), cancelled (X) or cleared/presented (C).';
COMMENT ON COLUMN public.creditor_transactions.status_date               IS 'Indicates the date the status was set, if known.';
COMMENT ON COLUMN public.creditor_transactions.associated_record_type    IS 'Table where relating record that caused this amount is stored';
COMMENT ON COLUMN public.creditor_transactions.associated_record_id      IS 'ID of an associated record';
