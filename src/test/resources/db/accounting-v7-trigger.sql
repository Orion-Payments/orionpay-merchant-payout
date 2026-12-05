-- V7 (DB-04, ADR 0003 do merchant-service): journal balanceado, conferido no COMMIT.
-- Executado inteiro de uma vez (jdbc.execute), não pelo ScriptUtils.
CREATE OR REPLACE FUNCTION accounting.check_journal_balanced() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE j_legacy BOOLEAN; n_entries INTEGER; n_no_side INTEGER; total_d NUMERIC; total_c NUMERIC;
BEGIN
    SELECT legacy INTO j_legacy FROM accounting.journal WHERE id = NEW.journal_id;
    IF j_legacy IS DISTINCT FROM false THEN RETURN NULL; END IF;
    SELECT count(*), count(*) FILTER (WHERE side IS NULL),
           COALESCE(sum(amount) FILTER (WHERE side = 'D'), 0), COALESCE(sum(amount) FILTER (WHERE side = 'C'), 0)
      INTO n_entries, n_no_side, total_d, total_c FROM accounting.ledger_entry WHERE journal_id = NEW.journal_id;
    IF n_entries < 2 OR n_no_side > 0 OR total_d <> total_c THEN
        RAISE EXCEPTION 'DB-04: journal % desbalanceado', NEW.journal_id USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END; $$;
CREATE CONSTRAINT TRIGGER trg_journal_balanced AFTER INSERT OR UPDATE ON accounting.ledger_entry
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION accounting.check_journal_balanced();

CREATE TABLE accounting.payout (
    id uuid NOT NULL PRIMARY KEY,
    amount numeric(38,2) NOT NULL,
    completed_at timestamp(6) without time zone,
    created_at timestamp(6) without time zone NOT NULL,
    merchant_id uuid NOT NULL,
    pix_key character varying(255) NOT NULL,
    status character varying(255) NOT NULL,
    updated_at timestamp(6) without time zone,
    external_reference character varying(255),
    CONSTRAINT payout_status_check CHECK (((status)::text = ANY (ARRAY['PENDING','PROCESSING','SUCCESS','FAILED','WAITING_BANK_CONFIRMATION','COMPLETED'])))
);
