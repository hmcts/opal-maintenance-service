-- Temporary PO-11784 read-development support. Explicitly execute after Flyway only on the isolated dev/test DB.
-- Fail atomically on existing/partial provider delivery; retain all three old columns and the unchanged writer.
ALTER TABLE public.parties
    ADD COLUMN main_telephone_number  VARCHAR(35),
    ADD COLUMN other_telephone_number VARCHAR(35);
