/**
 * OPAL Program
 *
 * MODULE      : V1_73__insert_amendment_fields_data.sql
 *
 * DESCRIPTION : Load the RM amendment catalogue, preserving established field meanings.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 11/12/2026  Chris Larkin  PO-11782      Seed the approved RM business items.
 */

-- Stage the reviewed pairs for the conflict check and insert in the same Flyway transaction.
CREATE TEMP TABLE po11782_seed (
    field_code   SMALLINT    PRIMARY KEY,
    data_item    VARCHAR(50) NOT NULL
) ON COMMIT DROP;

INSERT INTO pg_temp.po11782_seed (
    field_code,
    data_item
)
VALUES
    (
        1,
        'Name'
    ),
    (
        2,
        'Date of birth'
    ),
    (
        3,
        'National Insurance number'
    ),
    (
        4,
        'Restrict personal information'
    ),
    (
        5,
        'Address line 1'
    ),
    (
        6,
        'Address line 2'
    ),
    (
        7,
        'Address line 3'
    ),
    (
        8,
        'Address line 4'
    ),
    (
        9,
        'Address line 5'
    ),
    (
        10,
        'Postcode'
    ),
    (
        11,
        'Country'
    ),
    (
        12,
        'Main email address'
    ),
    (
        13,
        'Other email address'
    ),
    (
        14,
        'Main telephone number'
    ),
    (
        15,
        'Other telephone number'
    ),
    (
        16,
        'Alias Name 1'
    ),
    (
        17,
        'Alias Name 2'
    ),
    (
        18,
        'Alias Name 3'
    ),
    (
        19,
        'Alias Name 4'
    ),
    (
        20,
        'Alias Name 5'
    ),
    (
        21,
        'Employer name'
    ),
    (
        22,
        'Employee or employer reference'
    ),
    (
        23,
        'Employer email address'
    ),
    (
        24,
        'Employer telephone number'
    ),
    (
        25,
        'Employer address line 1'
    ),
    (
        26,
        'Employer address line 2'
    ),
    (
        27,
        'Employer address line 3'
    ),
    (
        28,
        'Employer address line 4'
    ),
    (
        29,
        'Employer address line 5'
    ),
    (
        30,
        'Employer postcode'
    ),
    (
        31,
        'Employer country'
    ),
    (
        32,
        'Third-party name or organisation name'
    ),
    (
        33,
        'Relationship to respondent or applicant'
    ),
    (
        34,
        'Third-party reference'
    ),
    (
        35,
        'Third-party address line 1'
    ),
    (
        36,
        'Third-party address line 2'
    ),
    (
        37,
        'Third-party address line 3'
    ),
    (
        38,
        'Third-party address line 4'
    ),
    (
        39,
        'Third-party address line 5'
    ),
    (
        40,
        'Third-party postcode'
    ),
    (
        41,
        'Third-party country'
    ),
    (
        42,
        'Bank account type'
    ),
    (
        43,
        'UK name on account'
    ),
    (
        44,
        'UK sort code'
    ),
    (
        45,
        'UK account number'
    ),
    (
        46,
        'UK payment reference'
    ),
    (
        47,
        'Non-UK name on account'
    ),
    (
        48,
        'Non-UK BIC or SWIFT code'
    ),
    (
        49,
        'Non-UK IBAN'
    ),
    (
        50,
        'Non-UK payment reference'
    ),
    (
        51,
        'Non-UK bank name'
    ),
    (
        52,
        'Non-UK branch or sort code'
    ),
    (
        53,
        'Non-UK account number'
    ),
    (
        54,
        'Case type'
    ),
    (
        55,
        'Account comment'
    ),
    (
        56,
        'REMO reference'
    ),
    (
        57,
        'Central authority reference'
    ),
    (
        58,
        'Central authority selection'
    ),
    (
        59,
        'Foreign authority reference'
    );

DO $check_mapping$
DECLARE
    conflicting_code SMALLINT;

BEGIN
    SELECT existing.field_code
      INTO conflicting_code
      FROM public.amendment_fields AS existing
      JOIN pg_temp.po11782_seed AS approved USING (field_code)
     WHERE existing.data_item COLLATE "C" IS DISTINCT FROM approved.data_item COLLATE "C"
     ORDER BY existing.field_code
     LIMIT 1;

    IF FOUND THEN
        RAISE EXCEPTION 'Conflicting RM amendment field code %', conflicting_code;
    END IF;
END;
$check_mapping$;

-- Only the missing approved keys receive new rows.
INSERT INTO public.amendment_fields (
    field_code,
    data_item
)
SELECT approved.field_code,
       approved.data_item
  FROM pg_temp.po11782_seed AS approved
 WHERE NOT EXISTS (
       SELECT 1 FROM public.amendment_fields AS existing
        WHERE existing.field_code = approved.field_code
 )
 ORDER BY approved.field_code;

DROP TABLE pg_temp.po11782_seed;
