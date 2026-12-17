/**
 * OPAL Program
 *
 * MODULE      : V1_67__create_amendment_fields_table.sql
 *
 * DESCRIPTION : Create the RM catalogue of field codes used to record amendments.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 03/12/2026  Chris Larkin  PO-11793      Create amendment-field catalogue.
 */

CREATE TABLE public.amendment_fields (
    field_code SMALLINT    NOT NULL,
    data_item  VARCHAR(50) NOT NULL,
    CONSTRAINT amendment_fields_pk PRIMARY KEY (field_code)
);

COMMENT ON COLUMN public.amendment_fields.field_code IS 'Numeric code assigned to the auditable field.';
COMMENT ON COLUMN public.amendment_fields.data_item  IS 'Name of the data item represented by the field code.';
