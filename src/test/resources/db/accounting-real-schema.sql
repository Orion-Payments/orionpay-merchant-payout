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
    reference_type character varying(255) NOT NULL,
    legacy boolean NOT NULL DEFAULT false            -- V7 (DB-04)
);

CREATE TABLE accounting.ledger_account (
    id uuid NOT NULL PRIMARY KEY,
    account_code character varying(255) NOT NULL UNIQUE,
    active boolean DEFAULT true NOT NULL,
    balance numeric(19,2) NOT NULL,
    last_update timestamp(6) without time zone,
    account_id uuid NOT NULL UNIQUE,
    merchant_id uuid UNIQUE REFERENCES core.merchant(id),   -- V7: nulo nas contas da casa
    version bigint DEFAULT 0 NOT NULL,
    created_at timestamp(6) without time zone,
    kind character varying(20) NOT NULL DEFAULT 'MERCHANT' -- V7 (DB-04)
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
    reference_key character varying(150),
    side character varying(1)                         -- V7 (DB-04): D ou C
);
CREATE UNIQUE INDEX ux_ledger_entry_reference_key ON accounting.ledger_entry USING btree (reference_key) WHERE (reference_key IS NOT NULL);

-- V7 (DB-04, ADR 0003 do merchant-service): conta da casa e trigger de journal balanceado (no COMMIT).
INSERT INTO accounting.ledger_account (id, account_code, balance, account_id, merchant_id, kind)
VALUES (gen_random_uuid(), 'HOUSE_PAYOUT', 0, gen_random_uuid(), NULL, 'HOUSE');
-- A função e a trigger ficam em accounting-v7-trigger.sql: o ScriptUtils divide em ';' e quebraria o corpo $$...$$.
