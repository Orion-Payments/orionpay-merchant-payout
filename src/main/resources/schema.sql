-- Criação dos schemas necessários
CREATE SCHEMA IF NOT EXISTS ops;
CREATE SCHEMA IF NOT EXISTS accounting;

-- Tabela para o ShedLock
CREATE TABLE IF NOT EXISTS shedlock (
    name VARCHAR(64) PRIMARY KEY,
    lock_until TIMESTAMP WITH TIME ZONE,
    locked_at TIMESTAMP WITH TIME ZONE,
    locked_by VARCHAR(255)
);

-- Tabela para Instruções de Payout (Garantia de Idempotência)
CREATE TABLE IF NOT EXISTS ops.payout_instruction (
    id UUID PRIMARY KEY,
    merchant_id UUID NOT NULL,
    total_amount NUMERIC(19, 4) NOT NULL,
    payout_date DATE NOT NULL DEFAULT CURRENT_DATE,
    external_reference VARCHAR(255) NOT NULL,
    status VARCHAR(50) NOT NULL, -- PENDING, WAITING_BANK_CONFIRMATION, COMPLETED, FAILED
    bank_payout_id VARCHAR(255),
    error_message TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_DATE,
    updated_at TIMESTAMP DEFAULT CURRENT_DATE,
    settlement_entry_ids UUID[], -- IDs das parcelas vinculadas para facilitar reprocessamento
    -- Constraint de Idempotência: Apenas um payout por lojista por dia
    CONSTRAINT uk_merchant_payout_day UNIQUE (merchant_id, payout_date)
);

-- Criação da tabela ops.settlement_entry se não existir (necessária para o SettlementRepositoryAdapter e testes)
CREATE TABLE IF NOT EXISTS ops.settlement_entry (
	id uuid DEFAULT gen_random_uuid() NOT NULL,
	transaction_id uuid NOT NULL,
	merchant_id uuid NOT NULL,
	terminal_id varchar(255) NULL,
	mdr_amount numeric(19, 4) NOT NULL,
	net_amount numeric(19, 4) NOT NULL,
	expected_settlement_date timestamp(6) NOT NULL,
	paid_at timestamp NULL,
	status varchar(255) DEFAULT 'SCHEDULED'::character varying NOT NULL,
	created_at timestamp DEFAULT now() NOT NULL,
	updated_at timestamp DEFAULT now() NOT NULL,
	amount numeric(19, 4) NOT NULL,
	mdr_rate numeric(5, 4) NULL,
	processed_at timestamp(6) NULL,
	mdr_percentage numeric(5, 4) NULL,
	original_amount numeric(19, 4) NULL,
	is_anticipated bool NULL,
	is_blocked bool NULL,
	installment_number int4 NULL,
	total_installments int4 NULL,
	payout_instruction_id UUID,
	CONSTRAINT settlement_entry_pkey PRIMARY KEY (id),
	CONSTRAINT uk_settlement_transaction_installment UNIQUE (transaction_id, installment_number)
);

-- Criação da tabela accounting.ledger_account se não existir (necessária para o LedgerAdapter)
CREATE TABLE IF NOT EXISTS accounting.ledger_account (
	id uuid NOT NULL,
	account_code varchar(255) NOT NULL,
	active bool DEFAULT true NOT NULL,
	balance numeric(19, 2) NOT NULL,
	last_update timestamp(6) NULL,
	account_id uuid NOT NULL,
	merchant_id uuid NOT NULL,
	"version" int8 DEFAULT 0 NOT NULL,
	created_at timestamp(6) NULL,
	CONSTRAINT ledger_account_pkey PRIMARY KEY (id),
	CONSTRAINT uk4iesi8r5qjtidfox3ufe90eol UNIQUE (account_id),
	CONSTRAINT uk8rtucpo4987nextswp2uf57x2 UNIQUE (merchant_id),
	CONSTRAINT ukh06d528xa0tv9xt30lv6k3eyd UNIQUE (account_code)
);

-- Criação da tabela accounting.journal se não existir (necessária para o LedgerAdapter)
CREATE TABLE IF NOT EXISTS accounting.journal (
	id uuid NOT NULL,
	created_at timestamp(6) NOT NULL,
	description varchar(255) NOT NULL,
	reference_id uuid NOT NULL,
	reference_type varchar(255) NOT NULL,
	CONSTRAINT journal_pkey PRIMARY KEY (id)
);

-- Criação da tabela accounting.ledger_entry se não existir (necessária para o LedgerAdapter)
CREATE TABLE IF NOT EXISTS accounting.ledger_entry (
	id uuid NOT NULL,
	amount numeric(38, 2) NULL,
	correlation_id uuid NULL,
	created_at timestamp(6) NULL,
	description varchar(255) NULL,
	"type" varchar(255) NULL,
	"version" int8 NULL,
	journal_id uuid NOT NULL,
	account_id uuid NULL,
	available_at timestamp NOT NULL,
	CONSTRAINT ledger_entry_pkey PRIMARY KEY (id),
	CONSTRAINT ledger_entry_type_check CHECK (((type)::text = ANY ((ARRAY['CREDIT'::character varying, 'DEBIT'::character varying])::text[])))
);

-- Criação da tabela accounting.payout se não existir (necessária para o BankingAdapter)
CREATE TABLE IF NOT EXISTS accounting.payout (
	id uuid NOT NULL,
	amount numeric(38, 2) NOT NULL,
	completed_at timestamp(6) NULL,
	created_at timestamp(6) NOT NULL,
	merchant_id uuid NOT NULL,
	pix_key varchar(255) NOT NULL,
	status varchar(255) NOT NULL,
	CONSTRAINT payout_pkey PRIMARY KEY (id),
	CONSTRAINT payout_status_check CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'COMPLETED'::character varying, 'FAILED'::character varying])::text[])))
);

-- Criação da tabela ops.merchant_bank_account se não existir (necessária para o BankingAdapter)
CREATE TABLE IF NOT EXISTS ops.merchant_bank_account (
	id uuid NOT NULL,
	account varchar(20) NOT NULL,
	account_digit varchar(2) NULL,
	account_type varchar(255) NOT NULL,
	bank_code varchar(3) NOT NULL,
	branch varchar(10) NOT NULL,
	verified bool NOT NULL,
	merchant_id uuid NOT NULL,
	account_number varchar(30) NULL,
	branch_number varchar(20) NULL,
	created_at timestamp(6) NULL,
	is_primary bool NULL,
	CONSTRAINT merchant_bank_account_account_type_check CHECK (((account_type)::text = ANY ((ARRAY['CHECKING'::character varying, 'SAVINGS'::character varying, 'PAYMENT'::character varying])::text[]))),
	CONSTRAINT merchant_bank_account_pkey PRIMARY KEY (id),
	CONSTRAINT ukc6j9s96vq2a4jcu2b3adqhuh UNIQUE (merchant_id)
);
