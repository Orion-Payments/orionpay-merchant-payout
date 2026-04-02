# Especificação Técnica: Orionpay Merchant Payout Engine

O **Orionpay Merchant Payout Engine** é um componente de missão crítica responsável pela orquestração, consolidação e liquidação financeira dos saldos de lojistas (Merchants). O sistema processa lançamentos de liquidação agendados e os converte em instruções de pagamento bancário (PIX/TED).

## 1. Arquitetura do Sistema

O motor foi construído seguindo o padrão de **Arquitetura Hexagonal (Ports & Adapters)**, garantindo que a lógica de negócio (Core) seja independente de tecnologias externas como bancos de dados ou gateways bancários.

### Fluxo de Processamento (Spring Batch)
A orquestração é realizada através do **Spring Batch**, utilizando um modelo de processamento orientado a *Chunks*:
1.  **Reader (Agregador)**: Localiza lojistas com registros `SCHEDULED` vencidos e agrupa todas as parcelas (`SettlementEntry`) em memória para processamento atômico por lojista.
2.  **Processor (Domínio)**: Atua como ponte para o Use Case de negócio, realizando validações contábeis e disparando a comunicação com o Gateway Bancário.
3.  **Writer (Persistência)**: Realiza o fechamento contábil e a atualização de status das parcelas originais de forma transacional.

---

## 2. Estratégias de Segurança e Integridade Financeira

Para garantir a "Soma Zero" e evitar falhas críticas como pagamentos duplicados ou perda de rastro financeiro, o motor implementa quatro camadas de segurança:

### A. Idempotência Estrita (Anti-Double Payment)
O sistema utiliza a tabela `ops.payout_instruction` como uma trava de estado.
*   **Constraint de Unicidade**: Uma chave única composta por `merchant_id + payout_date` impede fisicamente que o banco de dados aceite duas instruções de pagamento para o mesmo lojista no mesmo ciclo diário.
*   **External Reference**: Cada tentativa gera um ID de correlação único enviado ao banco, permitindo que o gateway bancário também rejeite requisições duplicadas (Idempotência de API).

### B. Validação de Saldo Contábil (Ledger Check)
Antes de autorizar qualquer saída de dinheiro (Cash-out), o motor consulta o **Ledger (Livro Razão)**:
*   O pagamento só é disparado se o saldo disponível no Ledger for igual ou superior ao montante consolidado das parcelas.
*   Isso evita o "pagamento a descoberto" em cenários onde parcelas podem ter sido bloqueadas ou antecipadas por outros processos.

### C. Orquestração de Estados e Resiliência (Timeout Handling)
O motor trata falhas de comunicação com o banco de forma conservadora:
*   **Status PROCESSING**: Se o gateway bancário retornar *Timeout*, a instrução é marcada como `PROCESSING`. O sistema nunca assume erro ou sucesso sem uma confirmação explícita.
*   **Rollback Lógico**: Se o banco rejeitar o pagamento (ex: erro 422 - Dados Inválidos), as parcelas retornam para o status `PAYMENT_ERROR` permitindo correção dos dados sem perda do lançamento original.

### D. Rastreabilidade Total (Audit Trail)
*   **Vínculo de Referência**: Cada `settlement_entry` (parcela) recebe o `payout_instruction_id` após a liquidação.
*   **Log Contábil**: O débito no Ledger é registrado vinculando o ID da instrução bancária, permitindo a reconciliação reversa (do extrato bancário até a transação de venda original).

---

## 3. Controle de Concorrência e Execução

*   **ShedLock**: Utilizado para garantir exclusividade de execução. Em um ambiente clusterizado (múltiplas instâncias do microserviço), apenas uma instância consegue obter o lock no banco de dados para rodar o Job de Payout.
*   **Isolamento Transacional**: Cada lojista é processado dentro de sua própria transação de banco de dados, garantindo que falhas em um lojista não afetem a liquidação dos demais.

---

## 4. Stack Tecnológica
*   **Linguagem**: Java 21 (LTS)
*   **Framework**: Spring Boot 3.2+ com Spring Batch
*   **Banco de Dados**: PostgreSQL (Schemas: ops, accounting)
*   **Testes**: JUnit 5, Mockito e Testcontainers (PostgreSQL real para validação de constraints)

---
*Documentação gerada para engenharia de SRE e Auditoria Financeira.*
