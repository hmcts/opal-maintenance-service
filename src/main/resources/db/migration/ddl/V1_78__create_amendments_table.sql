/**
 * OPAL Program
 *
 * MODULE      : V1_78__create_amendments_table.sql
 *
 * DESCRIPTION : Create the RM Account Details amendment history table.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 14/12/2026  Chris Larkin      PO-11819      Create the amendment table and its owned objects.
 */

CREATE SEQUENCE public.amendment_id_seq AS BIGINT START WITH 1 INCREMENT BY 1 NO CYCLE CACHE 1;

CREATE TABLE public.amendments (
    amendment_id            BIGINT DEFAULT nextval('public.amendment_id_seq'::regclass) NOT NULL,
    business_unit_id        SMALLINT                                                    NOT NULL,
    associated_record_type  public.t_associated_record_type_enum                        NOT NULL,
    associated_record_id    VARCHAR(30)                                                 NOT NULL,
    amended_date            TIMESTAMP                                                   NOT NULL,
    amended_by              VARCHAR(20)                                                 NOT NULL,
    amended_by_name         VARCHAR(100),
    field_code              SMALLINT                                                    NOT NULL,
    old_value               TEXT,
    new_value               TEXT,
    function_code           VARCHAR(30),
    CONSTRAINT amendments_pk PRIMARY KEY (amendment_id),
    CONSTRAINT amendments_business_unit_id_fk FOREIGN KEY (business_unit_id)
        REFERENCES public.business_units (business_unit_id),
    CONSTRAINT amendments_field_code_fk FOREIGN KEY (field_code)
        REFERENCES public.amendment_fields (field_code)
);

ALTER SEQUENCE public.amendment_id_seq OWNED BY public.amendments.amendment_id;

CREATE INDEX amendments_business_unit_id_idx ON public.amendments USING btree (business_unit_id);
CREATE INDEX amendments_field_code_idx ON public.amendments USING btree (field_code);

COMMENT ON COLUMN public.amendments.amendment_id           IS 'Unique ID of this record';
COMMENT ON COLUMN public.amendments.business_unit_id       IS 'ID of the relating business unit';
COMMENT ON COLUMN public.amendments.associated_record_type IS 'Type of account receiving the amendment';
COMMENT ON COLUMN public.amendments.associated_record_id   IS 'Respondent or creditor account ID';
COMMENT ON COLUMN public.amendments.amended_date           IS 'Date the amendment was made';
COMMENT ON COLUMN public.amendments.amended_by             IS 'ID of the user that made the amendment';
COMMENT ON COLUMN public.amendments.amended_by_name        IS 'Name of the user who made the amendment.';
COMMENT ON COLUMN public.amendments.field_code             IS 'Code identifying the business amendment item';
COMMENT ON COLUMN public.amendments.old_value              IS 'Field value before amendment';
COMMENT ON COLUMN public.amendments.new_value              IS 'Field value after amendment';
COMMENT ON COLUMN public.amendments.function_code          IS 'Function from which the amendment was made. ACCOUNT_DETAILS for amendments created by these journeys.';
