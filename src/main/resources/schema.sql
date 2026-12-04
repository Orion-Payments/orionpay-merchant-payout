-- Roda a cada subida (spring.sql.init.mode=always no profile local), contra o banco COMPARTILHADO.
-- Por isso só cria o que é do payout: a tabela do ShedLock.
-- As tabelas de accounting.* e ops.* são do merchant-service (schema real em database/ daquele repositório);
-- recriá-las aqui com outra definição já divergiu do banco real (CHECKs de status e tipo mais restritos).
CREATE TABLE IF NOT EXISTS shedlock (
    name VARCHAR(64) PRIMARY KEY,
    lock_until TIMESTAMP WITH TIME ZONE,
    locked_at TIMESTAMP WITH TIME ZONE,
    locked_by VARCHAR(255)
);
