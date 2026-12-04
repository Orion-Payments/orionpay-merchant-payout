-- Espelho do schema REAL de orion_payments (pg_dump -s em 04/12/2026), só as tabelas que o payout toca.
-- Não invente colunas aqui: se o banco mudar, atualize a partir de um novo pg_dump.
CREATE SCHEMA IF NOT EXISTS core;
CREATE SCHEMA IF NOT EXISTS accounting;

-- core.merchant: só o necessário para a FK de ledger_account (a tabela real tem mais colunas).
CREATE TABLE core.merchant (
    id uuid PRIMARY KEY,
    document character varying(255) NOT NULL
);

CREATE TABLE accounting.journal (
    id uuid NOT NULL PRIMARY KEY,
    created_at timestamp(6) without time zone NOT NULL,
    description character varying(255) NOT NULL,
    reference_id uuid NOT NULL,
    reference_type character varying(255) NOT NULL
);

CREATE TABLE accounting.ledger_account (
    id uuid NOT NULL PRIMARY KEY,
    account_code character varying(255) NOT NULL UNIQUE,
    active boolean DEFAULT true NOT NULL,
    balance numeric(19,2) NOT NULL,
    last_update timestamp(6) without time zone,
    account_id uuid NOT NULL UNIQUE,
    merchant_id uuid NOT NULL UNIQUE REFERENCES core.merchant(id),
    version bigint DEFAULT 0 NOT NULL,
    created_at timestamp(6) without time zone
);

CREATE TABLE accounting.ledger_entry (
    id uuid NOT NULL PRIMARY KEY,
    amount numeric(38,2),
    correlation_id uuid,
    created_at timestamp(6) without time zone,
    description character varying(255),
    type character varying(255),
    version bigint,
    journal_id uuid NOT NULL REFERENCES accounting.journal(id),
    account_id uuid REFERENCES accounting.ledger_account(id),
    available_at timestamp without time zone NOT NULL,
    reference_key character varying(150)
);
CREATE UNIQUE INDEX ux_ledger_entry_reference_key ON accounting.ledger_entry USING btree (reference_key) WHERE (reference_key IS NOT NULL);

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
