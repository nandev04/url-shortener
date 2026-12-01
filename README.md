# URL Shortener API

Encurtador de URL em Java/Spring Boot com **arquitetura orientada a eventos** e **analytics temporal de
cliques**.

> **Projeto de estudo.** O encurtador em si é a parte simples — e deliberadamente não é o ponto. O
> objetivo é construir, por dentro, um pipeline de dados real: Change Data Capture sobre o oplog do
> MongoDB, propagação de eventos por fila e armazenamento de série temporal. Parte da complexidade é
> intencional: coisas que a AWS abstrai (como o DynamoDB Streams fazia na primeira versão) foram
> trocadas por implementação própria, justamente para entender o que acontece embaixo.

---

## No que consiste

A aplicação tem dois caminhos de escrita, propositalmente independentes:

**Criação de link.** O cliente manda uma URL, a API valida, gera um hash de 8 caracteres em base62 e
persiste no MongoDB. A API **não sabe que existe analytics** — ela só salva.

**Redirect e clique.** O cliente acessa a URL curta, a API responde `302` com o destino no header
`Location` e publica o clique numa fila, de forma assíncrona. O redirect nunca espera o analytics: se a
publicação falhar, o erro é logado e o usuário é redirecionado de todo jeito.

Os dados dos dois caminhos se encontram no TimescaleDB, onde o dashboard cruza cliques com links via
SQL.

```mermaid
flowchart LR
    T[("TimescaleDB<br/>réplica analítica")]
    D[Dashboard]

    subgraph escrita["Criação de link"]
        C1[Cliente] -->|"POST /links"| API1[Spring API]
        API1 -->|"save"| M[("MongoDB<br/>fonte da verdade")]
        M -.->|"Change Stream<br/>via oplog"| W["LinkCdcWorker"]
    end

    subgraph clique["Redirect e clique"]
        C2[Cliente] -->|"GET /hash"| API2[Spring API]
        API2 -->|"302 + Location"| C2
        API2 -.->|"evento<br/>fire-and-forget"| Q[["Fila<br/>SQS / ElasticMQ"]]
        Q --> L["Consumidor"]
    end

    W -->|"upsert + resume token<br/>mesma transação"| T
    L -->|"INSERT"| T
    T --> D
```

### Por que o Mongo é a fonte da verdade e o Timescale é réplica

O MongoDB guarda o cadastro de links — é contra ele que o redirect consulta. O TimescaleDB guarda os
cliques e uma **réplica** do cadastro, mantida pelo CDC. Essa duplicação é o que permite responder
"qual URL recebeu mais cliques nos últimos 7 dias" com um `JOIN`, em vez de buscar cada link no Mongo
em loop:

```sql
SELECT l.original_url, count(*) AS cliques
FROM clicks c
JOIN links l ON l.hash = c.hash
WHERE c.time > now() - interval '7 days'
GROUP BY l.original_url
ORDER BY cliques DESC;
```

---

## Decisões de arquitetura

### TimescaleDB: clique é série temporal, não contador

A modelagem óbvia seria uma coluna `click_count` em `links`, incrementada a cada acesso. Ela responde
"quantos cliques" — e destrói todo o resto. No momento do `+1`, o evento individual deixa de existir, e
com ele a possibilidade de responder:

- quantos cliques por hora na última semana (evolução, picos, viralização);
- qual campanha de UTM trouxe o tráfego;
- se 5000 cliques se espalharam por 3 meses ou aconteceram numa hora.

A relação é de mão única: **do evento sempre se deriva o agregado; do agregado nunca se recupera o
evento.** Por isso `clicks` é append-only — um INSERT por clique, nada de UPDATE.

Um contador também tem custo técnico. Todo clique num link popular faz `UPDATE` na mesma linha: o
Postgres pega lock de linha e serializa acessos concorrentes, e o MVCC cria uma versão morta da linha a
cada incremento, gerando bloat. Append-only não tem nenhum dos dois problemas.

O TimescaleDB entra porque série temporal tem necessidades próprias, que ele resolve como extensão do
PostgreSQL — sem abrir mão de SQL nem do `JOIN` com o cadastro:

| Recurso | Para quê |
|---|---|
| **Hypertable** particionada por tempo | consultas por intervalo varrem só os chunks relevantes |
| **`time_bucket()`** | agregação por hora/dia sem gymnastics de `date_trunc` |
| **Continuous aggregates** | o contador volta a existir, como view mantida incrementalmente a partir dos eventos — performance de agregado sem perder o detalhe |
| **Compressão de chunks** | dados antigos ocupam menos, sem precisar apagar |

### CDC: consistência entre Mongo e Timescale sem dual write

A réplica de `links` no Timescale precisa refletir o Mongo. O jeito direto seria a API, depois do
`save`, publicar um evento ou escrever nos dois bancos. É o **problema do dual write**: duas escritas
sem transação compartilhada. Se a segunda falhar — rede, timeout, processo morto entre as duas — os
registros divergem **permanentemente**, e nada no sistema sabe disso.

A solução adotada é Change Data Capture: a API faz apenas o `save`. Essa escrita vai para o **oplog** do
MongoDB, e é de lá que o evento nasce — não de uma segunda chamada feita à mão. Um worker
(`LinkCdcWorker`) consome o Change Stream da coleção e aplica a mudança no Timescale.

Duas propriedades fazem isso funcionar:

1. **O resume token é gravado na mesma transação que aplica a mudança.** Tanto o upsert em `links`
   quanto a posição do stream em `cdc_offsets` vivem no mesmo Postgres, então ou os dois acontecem ou
   nenhum. Se o worker morrer no meio, o commit nunca ocorreu: ele volta do token anterior e reprocessa.
2. **O upsert é idempotente** (`ON CONFLICT (hash) DO UPDATE`). Reprocessar um evento produz exatamente
   o mesmo resultado.

Juntas, elas dão **efeito exactly-once** sem transação distribuída. O resultado é que a réplica pode
*atrasar* — se o worker cair, ela para no tempo — mas não pode *divergir*. Quando o worker volta, ele
retoma do token salvo e converge. Redirects e criação de links continuam funcionando enquanto isso,
porque a API não depende do worker para nada.

> **Nota histórica:** o projeto começou com DynamoDB + DynamoDB Streams → Lambda. A troca para MongoDB
> Change Streams + worker próprio foi deliberada: no DynamoDB a AWS abstrai justamente as partes
> interessantes (oplog, resume token, reconexão, idempotência), que aqui são o objeto de estudo.

### Outras decisões

- **302, não 301.** O `301` é cacheado pelo navegador e os cliques seguintes nunca chegam à API — o que
  mataria o analytics. O custo é um hop por clique.
- **Cliques por fila, não por CDC.** O clique não tem escrita principal em banco: ele *é* o evento.
  Perder um clique ocasional é tolerável; atrasar o redirect não é.
- **UTM, não `Referer`.** O header `Referer` não é enviado por apps nativos, e-mail e mensageiros. A
  origem do clique vem de parâmetros UTM.
- **ElasticMQ em dev, não LocalStack.** O ElasticMQ implementa só a API do SQS e a imagem nativa tem
  ~32 MB, contra 500 MB+ do LocalStack, que emula a AWS inteira. O código não muda entre ambientes:
  só o `endpointOverride` do cliente.
- **Sem autenticação** nesta fase. Está fora de escopo por decisão, não por esquecimento.

---

## Tecnologias

| Camada | Tecnologia |
|---|---|
| Linguagem / build | Java 21 (Amazon Corretto), Maven |
| Framework | Spring Boot 4.1.0 |
| Boilerplate | Lombok |
| Validação | Jakarta Bean Validation + Hibernate Validator |
| Banco principal | MongoDB 8 em replica set |
| CDC | MongoDB Change Streams → worker Java próprio |
| Analytics | TimescaleDB (PostgreSQL 17 + extensão), via `JdbcTemplate` |
| Fila | SQS em produção, ElasticMQ em dev |
| Cache | Redis (somente cache de links) |
| Documentação | OpenAPI 3 + Swagger UI (springdoc 3.1.1) |
| Testes | JUnit + Mockito + AssertJ + MockMvc |
| Dashboard | Streamlit ou Grafana |
| Deploy | Render free tier (512 MB de RAM) |

A tabela descreve a arquitetura escolhida, não só o que já está escrito: fila, cache e dashboard são
decisões tomadas e ainda não implementadas. O que já funciona está em [Estado atual](#estado-atual).

O limite de 512 MB de RAM é uma restrição de projeto, não um detalhe: ele pesa em cada escolha de
dependência, no heap da JVM, nos pools de conexão e no fato de o worker dividir memória com a API.

---

## Como rodar

**Pré-requisitos:** JDK 21, Docker.

```bash
# 1. Sobe MongoDB (replica set) e TimescaleDB
docker compose up -d

# 2. Inicializa o replica set — só na primeira vez.
#    Change Streams dependem do oplog, que só existe em replica set.
docker exec -it mongo-local mongosh --eval \
  'rs.initiate({_id:"rs0",members:[{_id:0,host:"localhost:27017"}]})'

# 3. Sobe a API
./mvnw spring-boot:run

# 4. Testes
./mvnw test
```

O schema do Timescale (`db/schema.sql`) é aplicado automaticamente na **primeira** inicialização do
volume. Mudou o schema? `docker compose down -v` (apaga os dados) ou aplique à mão via `psql`.

### Endpoints

| Método | Rota | Resposta |
|---|---|---|
| `POST` | `/links` | `201` com o link criado, ou `400` em `ProblemDetail` se a URL for inválida |
| `GET` | `/{hash}` | `302` com `Location`, ou `404` em `ProblemDetail` |

Documentação interativa em `http://localhost:8080/swagger-ui.html` · JSON em `/v3/api-docs`.

---

## Estado atual

O caminho de criação e redirect está funcionando. O pipeline de dados está em construção.

**Pronto**
- [x] `POST /links` com validação, geração de hash base62 e persistência no MongoDB
- [x] `GET /{hash}` com redirect 302 e 404 tratado por `@RestControllerAdvice`
- [x] OpenAPI/Swagger com status HTTP e schemas anotados
- [x] Testes unitários (service com Mockito, controller com `@WebMvcTest`)
- [x] Docker Compose com MongoDB em replica set e TimescaleDB
- [x] `db/schema.sql` com `links`, `cdc_offsets` e `clicks` como hypertable

**Em construção**
- [ ] `LinkCdcWorker` — Change Stream → upsert + resume token
- [ ] Publicação do evento de clique na fila e consumidor → `clicks`
- [ ] Suporte a UTMs
- [ ] Cache Redis no redirect
- [ ] Continuous aggregates e compressão de chunks
- [ ] Dashboard
- [ ] Deploy

**Fase 2:** autenticação, links por usuário, worker como processo separado e deploy endurecido.
