# Especificação Técnica: Orionpay Merchant Payout Engine

O **Orionpay Merchant Payout Engine** é um componente de missão crítica responsável pela orquestração, consolidação e liquidação financeira dos saldos de lojistas (Merchants). O sistema processa lançamentos de liquidação agendados e os converte em instruções de pagamento bancário (PIX/TED).

## 1. Arquitetura do Sistema

O motor foi construído seguindo o padrão de **Arquitetura Hexagonal (Ports & Adapters)**, garantindo que a lógica de negócio (Core) seja independente de tecnologias externas como bancos de dados ou gateways bancários.

### Fluxo de Processamento (Spring Batch)
A orquestração é realizada através do **Spring Batch**, utilizando um modelo de processamento orientado a *Chunks*:
1.  **Reader (Agregador)**: Localiza lojistas que possuam parcelas de liquidação (`SettlementEntry`) com status `SCHEDULED` e data de liquidação (`expected_settlement_date`) menor ou igual à data atual. Todas as parcelas elegíveis de um mesmo lojista são agrupadas em memória para processamento atômico.
2.  **Processor (Domínio)**: Atua como ponte para o Use Case de negócio. Para cada lojista, o sistema:
    *   **Valida o Saldo Contábil**: Compara o montante a ser pago com o saldo disponível no **Ledger (Livro Razão)**. Isso previne pagamentos a descoberto caso o saldo tenha sido afetado por outras operações (ex: bloqueios judiciais, chargebacks ou antecipações de recebíveis).
    *   **Gera a Instrução de Pagamento**: Se a validação for bem-sucedida, o sistema cria uma `payout_instruction` e a envia ao Gateway Bancário.
3.  **Writer (Persistência)**: Realiza o fechamento contábil de forma transacional:
    *   **Débito no Ledger**: Cria uma entrada de débito na tabela `accounting.ledger_entry` para refletir a saída do recurso financeiro.
    *   **Atualização de Status**: Altera o status das `settlement_entry` originais para `PAID` e as vincula à instrução de pagamento (`payout_instruction_id`).

---

## 2. Modelo de Dados e Fluxo de Estados

Para entender o fluxo de pagamento, é essencial conhecer as três tabelas principais e como elas interagem:

*   **`ops.settlement_entry`**: Contém as parcelas individuais a serem pagas, originadas das vendas.
    *   **Campos chave**: `merchant_id`, `amount`, `expected_settlement_date`, `status` (começa como `SCHEDULED`).
*   **`ops.payout_instruction`**: Representa uma única tentativa de pagamento consolidado para um lojista em um dia.
    *   **Campos chave**: `merchant_id`, `payout_date`, `total_amount`, `status` (`PROCESSING`, `PAID`, `FAILED`).
*   **`accounting.ledger_entry`**: O registro contábil imutável que reflete todas as movimentações financeiras.
    *   **Campos chave**: `account_id`, `amount`, `type` (`DEBIT`/`CREDIT`), `payout_instruction_id`.

### Fluxo de Pagamento Passo a Passo:

1.  **Seleção (Reader)**:
    *   **Tabela**: `ops.settlement_entry`
    *   **Ação**: O Job busca registros com `status = 'SCHEDULED'` e `expected_settlement_date <= HOJE`.

2.  **Criação da Instrução (Processor)**:
    *   **Tabela**: `ops.payout_instruction`
    *   **Ação**: Um novo registro é inserido com `status = 'PROCESSING'`. A constraint de unicidade (`merchant_id`, `payout_date`) previne pagamentos duplicados no mesmo dia.

3.  **Comunicação com o Gateway (Processor)**:
    *   **Ação**: A instrução de pagamento é enviada ao gateway bancário com os dados da `payout_instruction`.

4.  **Sucesso no Pagamento (Writer)**:
    *   **Tabela `ops.payout_instruction`**: O `status` é atualizado para `PAID`.
    *   **Tabela `ops.settlement_entry`**: O `status` das parcelas relacionadas é atualizado para `PAID`.
    *   **Tabela `accounting.ledger_entry`**: Uma nova linha é inserida com `type = 'DEBIT'`, registrando a saída do dinheiro e vinculando-a à `payout_instruction_id`.

5.  **Falha no Pagamento (Writer)**:
    *   **Tabela `ops.payout_instruction`**: O `status` é atualizado para `FAILED` ou similar.
    *   **Tabela `ops.settlement_entry`**: O `status` das parcelas é revertido para `PAYMENT_ERROR`, permitindo análise e reprocessamento manual ou automático.
    *   **Tabela `accounting.ledger_entry`**: Nenhuma entrada de débito é criada, pois o dinheiro não saiu da conta.

---

## 3. Estratégias de Segurança e Integridade Financeira

Para garantir a "Soma Zero" e evitar falhas críticas, o motor implementa quatro camadas de segurança:

### A. Idempotência Estrita (Anti-Double Payment)
*   **Constraint de Unicidade**: A chave única `merchant_id + payout_date` na tabela `ops.payout_instruction` impede fisicamente que o banco de dados aceite duas instruções de pagamento para o mesmo lojista no mesmo ciclo.

### B. Validação de Saldo Contábil (Ledger Check)
*   O pagamento só é disparado se o saldo no Ledger for suficiente, evitando "pagamentos a descoberto".

### C. Orquestração de Estados e Resiliência (Timeout Handling)
*   **Status Intermediário**: O status `PROCESSING` garante que, em caso de falha de comunicação, o sistema não presuma sucesso ou erro, permitindo uma conciliação posterior.
*   **Rollback Lógico**: O status `PAYMENT_ERROR` permite a correção de dados (ex: chave PIX) sem perda do registro original.

### D. Rastreabilidade Total (Audit Trail)
*   **Vínculo de Referência**: O `payout_instruction_id` conecta o débito no `ledger_entry` às `settlement_entry` originais, permitindo rastrear qualquer pagamento desde o extrato bancário até a venda que o originou.

---

## 4. Controle de Concorrência e Execução

*   **ShedLock**: Garante que apenas uma instância do serviço execute o Job de Payout em um ambiente clusterizado.
*   **Isolamento Transacional**: Falhas no processamento de um lojista não afetam os demais.

---

## 5. Stack Tecnológica
*   **Linguagem**: Java 21 (LTS)
*   **Framework**: Spring Boot 3.2+ com Spring Batch
*   **Banco de Dados**: PostgreSQL (Schemas: ops, accounting)
*   **Testes**: JUnit 5, Mockito e Testcontainers

---
*Documentação gerada para engenharia de SRE e Auditoria Financeira.*