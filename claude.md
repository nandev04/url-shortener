# CLAUDE.md — Encurtador de URL (urlshortener_api)

## O que é o projeto

API de encurtamento de URL em Java/Spring Boot com **arquitetura orientada a eventos** e **analytics de cliques**.
É um **projeto de estudo**: o objetivo principal é aprender event-driven architecture, CDC (Change Data Capture) e
pipelines de dados. Parte do over-engineering é **intencional** (ex.: CDC com worker próprio sobre Change Streams). Não
sugira simplificar essas partes só por serem "demais" para o tamanho do projeto.

O autor vem de Node.js/TypeScript e está aprendendo Java/Spring. Comparações com o equivalente em Node (ex.: `pom.xml` ≈
`package.json`) ajudam.

## Como trabalhar comigo

- Responda em **português (PT-BR)**, de forma direta e concisa.
- **Explique o mecanismo antes da solução**: por que algo funciona, o que o Spring/Mongo faz por baixo, qual o
  trade-off.
- Estou aprendendo a sintaxe Java: prefira passos pequenos e explicados a gerar arquivos inteiros de uma vez. Gere
  código completo só quando eu pedir.
- Antes de mudanças estruturais (nova dependência, novo pacote, mudança de arquitetura), proponha e espere confirmação.
- Não adicione autenticação, sessão ou controle de acesso: está fora de escopo (ver "Decisões deliberadas").
- Seja preciso tecnicamente; se uma ideia minha estiver errada, diga.

## Stack

| Camada              | Tecnologia                                                                                              |
|---------------------|---------------------------------------------------------------------------------------------------------|
| Linguagem / build   | Java 21 (Amazon Corretto), Maven                                                                        |
| Framework           | Spring Boot 4.1.0 (scaffold via Spring Initializr)                                                      |
| Config              | `application.properties` (**não** usar YAML)                                                            |
| Boilerplate         | Lombok                                                                                                  |
| Validação           | `spring-boot-starter-validation` (Jakarta Bean Validation + Hibernate Validator)                        |
| Testes              | JUnit 6 (Jupiter) + Mockito + AssertJ + MockMvc, via `spring-boot-starter-webmvc-test`                  |
| Documentação da API | OpenAPI 3 + Swagger UI via springdoc-openapi 3.1.1 (linha 3.x = Boot 4)                                 |
| Banco principal     | **MongoDB em replica set** (`spring-boot-starter-data-mongodb`)                                         |
| Cache               | Redis, **somente** cache de links (limite de RAM)                                                       |
| CDC de links        | MongoDB Change Streams → **worker Java próprio** → TimescaleDB                                          |
| Eventos de clique   | SQS → Lambda → TimescaleDB                                                                              |
| Fila em dev         | **ElasticMQ** (`softwaremill/elasticmq-native`), servidor compatível com a API do SQS                   |
| Analytics           | TimescaleDB (PostgreSQL + extensão) via `spring-boot-starter-jdbc` + driver `org.postgresql:postgresql` |
| Dashboard           | Streamlit (Python/pandas) ou Grafana                                                                    |
| Deploy              | Render free tier, **512 MB de RAM**                                                                     |

> Histórico: o projeto começou com DynamoDB + DynamoDB Streams → Lambda. Foi trocado por MongoDB + Change Streams +
> worker para estudar CDC "por dentro" (oplog, resume token, reconexão, idempotência), que no DynamoDB a AWS abstrai.

## Arquitetura

```
CRIAÇÃO DE LINK (CDC)
Cliente ─POST /links─► Spring API ─save─► MongoDB (escrita vai para o oplog)
                                               │ change stream (long polling no cursor)
                                               ▼
                                         LinkCdcWorker ─upsert + resume token (mesma transação)─► TimescaleDB.links

CLIQUE (fila)
Cliente ─GET /{hash}─► Spring API ─► Redis (cache) ── miss ──► MongoDB
                         │ redireciona imediatamente
                         └─ publica evento (async, fire-and-forget) ─► SQS ─► Lambda ─► TimescaleDB.clicks

ANALYTICS
TimescaleDB (links + clicks, JOIN via SQL) ◄── Dashboard (usuário read-only + TLS)
```

Princípios:

- **A API não sabe que existe CDC.** Na criação, ela só faz `save` no Mongo; o evento nasce do oplog. Nunca publicar o
  evento de link manualmente junto do `save` (problema do dual write).
- **Clique é publicado direto na fila**: não há escrita principal no banco no redirect; o clique *é* o evento. Perder um
  clique ocasional é tolerável; atrasar o redirect não é.
- **O redirect nunca espera o analytics.** Falha ao publicar no SQS é logada e não quebra o redirect.
- Os dois caminhos são independentes: se o worker cair, redirects e cliques continuam; a réplica de `links` só atrasa e
  se atualiza a partir do token salvo.
- Mongo é a fonte da verdade dos links; TimescaleDB é réplica analítica.
- Não usar o header `Referer` como origem do clique (não captura apps nativos, e-mail, mensageiros). Origem vem de *
  *parâmetros UTM**.

## O worker de CDC (`LinkCdcWorker`)

Processo de longa duração que consome o Change Stream da coleção `Links`.

- Bean `@Component` + `ApplicationRunner`, ativado por
  `@ConditionalOnProperty(name = "cdc.enabled", havingValue = "true")`.
- Roda numa **thread virtual** própria (`Thread.ofVirtual()`), sem bloquear o startup nem o HTTP.
- `collection.watch().fullDocument(FullDocument.UPDATE_LOOKUP)`; ao iniciar, retoma com `resumeAfter(token)` se houver
  token salvo.
- Para cada evento, **numa única transação do Postgres**: aplica a mudança e salva o resume token em `cdc_offsets`.
    - `INSERT`/`UPDATE`/`REPLACE` → upsert na tabela `links` do Timescale (`ON CONFLICT (hash) DO UPDATE`).
    - `DELETE` → remove da tabela `links` (não há endpoint de delete, mas o worker trata o evento por completude).
    - Outros (`drop`, `rename`, `invalidate`) → logar.
- **Idempotência + token atômico = efeito exactly-once**: reprocessar um evento após queda produz o mesmo resultado.
- Loop externo com retry/backoff: se o cursor cair, reconecta e retoma do último token.
- Por ora roda **dentro da mesma app**. Com mais de uma instância da API, habilitar `cdc.enabled` em só uma, ou extrair
  para um processo separado (mesmo código, sem HTTP).

Limites conhecidos:

- **Snapshot inicial**: o Change Stream só vê mudanças a partir do início do watch. Se já houver links antes do worker
  subir: registrar o `operationTime`, copiar a coleção e iniciar com `startAtOperationTime`.
- **Retenção do oplog**: se o worker ficar parado além do que o oplog guarda, o token fica inválido e é preciso refazer
  o snapshot.
- `UPDATE_LOOKUP` traz o documento no momento da busca, não do evento (suficiente para upsert do estado atual).

## Estrutura de pacotes

Pacote base: `nandev.urlshortener.urlshortener_api`

```
controller/   endpoints REST (ex.: LinkController)
service/      regra de negócio (interface + Impl, ex.: LinkService/LinkServiceImpl)
repository/   acesso a dados (ex.: LinkRepository extends MongoRepository)
model/        entidades persistidas (ex.: Link)
dto/          request/response (ex.: CreateLinkRequest, CreateLinkResponse)
exceptions/   exceções de domínio + GlobalExceptionHandler
utils/        helpers sem estado (ex.: Base62Util)
config/       beans de configuração (Mongo, Postgres, SQS, Redis)
cdc/          worker de CDC (ex.: LinkCdcWorker)
```

Arquitetura MVC simples (pacote por camada técnica), escolhida conscientemente em vez de monólito modular/multi-módulo
Maven ou pacote por feature.

**Exceções**: `ResourceNotFoundException` é uma classe abstrata base; cada exceção de domínio (ex.:
`LinkNotFoundException`) a estende. O `GlobalExceptionHandler` trata só a base e devolve 404 + `ProblemDetail`, então
não precisa ganhar um `@ExceptionHandler` novo a cada caso.

## Convenções de código

- **Injeção de dependência por construtor**, com campos `final`. Nada de `@Autowired` em campo.
- Beans Spring (controllers, services, configs, worker) são singletons **stateless** (o estado do worker, o token, fica
  no banco, não em campo).
- DTOs e entidades são instanciados manualmente (`new` ou builder).
- **DTOs de request e response separados**, mesmo para uma única operação:
    - Request: validações (`@NotBlank`, `@URL`) e `@Valid` no controller.
    - Response: `record` Java, com campos gerados pelo servidor.
- `@Builder` (Lombok) para entidades com muitos campos/opcionais; `new` direto para records pequenos.
- Controllers retornam `ResponseEntity<...>`.
- SQL do Timescale via `JdbcTemplate` + `TransactionTemplate` (sem JPA para o lado analítico).

## Testes

Pirâmide: unitários na maioria, `@WebMvcTest` para a camada web, integração só onde o valor justificar subir
infraestrutura.

- **Unitário de service**: JUnit + Mockito puro, **sem contexto Spring**. `@ExtendWith(MockitoExtension.class)`,
  `@Mock LinkRepository`, `@InjectMocks LinkServiceImpl`. Roda em milissegundos porque não há container de DI nem Mongo
  envolvidos — é a injeção por construtor que torna isso possível.
- **Controller**: `@WebMvcTest(LinkController.class)` + `MockMvc`. Sobe só a fatia web (conversão JSON, Bean Validation,
  `GlobalExceptionHandler`) e troca o service por um dublê — sem servidor HTTP real e sem Mongo, porque o slice não
  inclui as auto-configurações de persistência.
- **`@WebMvcTest` mudou de pacote no Boot 4**: agora é `org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest`,
  não mais `org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest` (vem do módulo novo
  `spring-boot-webmvc-test`). O import antigo não existe mais.
- **Dublê dentro de contexto Spring**: usar **`@MockitoBean`**, nunca `@MockBean`. O `@MockBean` foi **removido** no
  Spring Boot 4 / Spring Framework 7; a maioria dos tutoriais na internet ainda mostra o antigo e não compila aqui.
- Asserções com AssertJ (`assertThat(x).isEqualTo(y)`), não `assertEquals`.
- Nenhum teste unitário pode depender de Mongo de verdade. `@SpringBootTest` fica reservado para integração; se precisar
  de banco real, Testcontainers (dependência nova — propor antes).
- Nomes: `<Classe>Test` para unitário, `<Classe>IT` para integração. O surefire roda só o primeiro padrão, então *
  *os `*IT` não rodam no `./mvnw test`** — é de propósito (não dependem de infra ligada). Para rodá-los em CI, adicionar
  o `maven-failsafe-plugin`.
- Asserções de resposta HTTP com `MockMvcResultMatchers` (`status()`, `header()`, `jsonPath()`). O `MockMvcTester` (
  AssertJ-nativo) também está disponível, mas o projeto usa a API clássica por ser a mais documentada.

**Cobertura atual — 10 testes unitários, `./mvnw test` em ~7s:**

| Classe                | Casos                                                                                                                                                               |
|-----------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `LinkServiceImplTest` | hash com 8 caracteres base62; persistência com URL e `createdAt`; 500 hashes distintos; `getLinkRedirect` devolvendo a URL; `LinkNotFoundException` quando não acha |
| `LinkControllerTest`  | 201 com corpo; 400 para URL inválida; 400 para URL vazia; 302 com header `Location`; 404 em `ProblemDetail`                                                         |

`UrlshortenerApiApplicationIT` (o `contextLoads` do scaffold) segue como integração.

Tudo já está no classpath via `spring-boot-starter-webmvc-test` (JUnit Jupiter 6.0.3, Mockito 5.23.0 +
`mockito-junit-jupiter`, AssertJ 3.27.7, `spring-boot-webmvc-test`). **Nenhuma dependência nova é necessária.**

## Documentação da API (Swagger)

OpenAPI 3 **gerado em tempo de execução** pelo springdoc-openapi (`org.springdoc:springdoc-openapi-starter-webmvc-ui`),
não escrito à mão: o springdoc varre os `@RestController` e os DTOs e monta o schema a partir das anotações que já
existem (`@PostMapping`, `@Valid`, `@NotBlank`, `@URL`). As regras de validação aparecem na documentação sem duplicação.

- Dependência: `springdoc-openapi-starter-webmvc-ui`, **versão explícita** em `<springdoc.version>` no `pom.xml` — o
  springdoc não faz parte do BOM do Spring Boot, então o parent não gerencia a versão dele.
- **Pareamento de versão é obrigatório**: springdoc **2.x = Spring Boot 3**, **3.x = Spring Boot 4**. A 3.1.1 é a última
  compilada contra o Boot 4.1.0 (a 3.2.x já foi para 4.1.2/4.2). Ao subir a versão do Boot, subir o springdoc junto.
- Endpoints: `/v3/api-docs` (JSON) e `/swagger-ui.html`, que responde 302 para `/swagger-ui/index.html`.
- **Não há conflito com o `GET /{hash}`**, mas existe o risco: o redirect captura qualquer caminho de um único segmento.
  Mapeamento exato tem precedência sobre padrão com variável no Spring, então o `/swagger-ui.html` ganha. Todo path novo
  de um segmento compete com o `{hash}` — se der conflito, prefixar a API (`/links/...`) ou mover o redirect para um
  prefixo próprio.
- **O `@URL` do Hibernate não aparece no schema.** O springdoc lê Jakarta Bean Validation (`@NotBlank` virou
  `minLength: 1` + `required`), mas ignora anotações proprietárias do Hibernate Validator. Por isso o campo `url` do
  `CreateLinkRequest` leva `@Schema(description, format = "uri", example)` — o `@Schema` complementa o que a validação
  gera, não substitui.
- **Status HTTP tem que ser anotado à mão.** O springdoc não lê o `HttpStatus` de dentro do corpo do método: sem
  anotação ele assume `200` para tudo. Os endpoints usam `@ApiResponses` e declarar a lista **substitui** o 200
  inferido (não soma). Ao declarar, passar o `content` explícito —
  `@Content(schema = @Schema(implementation = X.class))` para manter o corpo no schema, ou `@Content` vazio para
  resposta sem corpo (como o 302).
- Erros são documentados com `@Schema(implementation = ProblemDetail.class)` + `mediaType = "application/problem+json"`,
  batendo com o que o `GlobalExceptionHandler` devolve de verdade.
- `@Operation`/`@Schema` só onde o nome do método ou do campo não é autoexplicativo.
- Na Render (512 MB), avaliar desligar a UI em produção (`springdoc.swagger-ui.enabled=false`) e servir só o JSON.

## Modelo de dados

**Link (MongoDB, coleção `Links` — com L maiúsculo)**

- `_id` = `hash` (UUID → base62, 8 caracteres)
- `originalUrl`
- `createdAt`
- UTMs opcionais (ver regras de negócio) — ainda não implementadas

Sem soft delete e sem expiração: o link é permanente enquanto existir o documento. Não adicionar `active`, `deletedAt`
ou `expiresAt` sem pedido explícito.

**TimescaleDB** — o schema vive em **`db/schema.sql`**, que é a fonte da verdade (não duplicar o DDL aqui). Três
tabelas:

| Tabela        | Papel                                                                | Forma                                         |
|---------------|----------------------------------------------------------------------|-----------------------------------------------|
| `links`       | réplica do cadastro, alimentada pelo CDC via upsert                  | tabela comum — é cadastro, não série temporal |
| `cdc_offsets` | resume token do Change Stream, gravado na mesma transação da mudança | tabela comum, uma linha por stream            |
| `clicks`      | eventos de clique vindos da fila, só INSERT                          | **hypertable** particionada por `time`        |

Decisões embutidas no schema:

- **`clicks` não tem FK para `links`.** Os dois caminhos são independentes (clique pela fila, link pelo CDC), então o
  clique pode chegar antes da replicação do link. Uma FK quebraria esse insert; o JOIN do analytics tolera a ausência
  temporária.
- `create_hypertable` usa `by_range('time')`, a API atual (TimescaleDB 2.13+); a forma
  `create_hypertable('clicks', 'time')` está depreciada.
- Só `clicks` é hypertable. Particionar `links` não faria sentido: ele sofre upsert por chave, não append por tempo.

Futuro: continuous aggregates (ex.: cliques por hora) e compressão de chunks antigos. Índice em
`clicks (hash, time DESC)` quando as consultas por link aparecerem — ainda não adicionado, para não otimizar antes de
ter query real.

## Regras de negócio

- Criação de link: valida URL, gera hash, persiste no Mongo e retorna `CreateLinkResponse`.
- Redirect: `GET /{hash}` busca o link e responde 302 com header `Location`; hash inexistente →
  `LinkNotFoundException` → 404.
- **UTMs**: campos opcionais ("opções avançadas" na UI).
    - Campo vazio → não gera parâmetro.
    - UTM já presente na URL original é **sobrescrita silenciosamente** pelo valor do formulário.
- Sem autenticação: qualquer pessoa cria links e vê métricas.

## Decisões deliberadas (não "corrigir")

- **Sem autenticação** nesta fase: foco no pipeline de dados e no limite de 512 MB.
- **Redis restrito a cache de links**; não usar para sessão ou outros fins.
- **CDC com worker próprio é intencional** (é o objeto de estudo); não trocar por publicação manual de eventos na API.
- **Cliques via fila, não via CDC**: decisão consciente (evento é o próprio fato; tolerância a perda).
- **ElasticMQ em dev, não LocalStack**: o ElasticMQ implementa só a API do SQS, e a imagem nativa tem
  ~32 MB contra ~500 MB+ do LocalStack, que emula a AWS inteira. Como o projeto usa exclusivamente SQS
  da AWS em dev, emular o resto é peso morto — e peso importa com 512 MB de deploy. O código não muda
  entre dev e produção: só o `endpointOverride` do cliente SQS aponta para outro endereço.
- **Redirect usa 302 (`HttpStatus.FOUND`), não 301**: o 301 é cacheado pelo navegador e os cliques seguintes nunca
  chegam à API — isso mataria o analytics, que é o objetivo do projeto. O custo é um hop a mais por clique.
- Endpoints públicos de bancos gerenciados são aceitáveis; a proteção é credencial + TLS.

## Ambiente de dev

`docker-compose.yaml` — serviços nomeados com sufixo `-local` para deixar claro que são só de desenvolvimento:

```yaml
services:
  mongodb-local:
    image: mongo:8.0
    container_name: mongo-local
    command: [ "--replSet", "rs0", "--bind_ip_all" ]
    ports:
      - "27017:27017"
    volumes:
      - mongo-data:/data/db

  timescaledb-local:
    image: timescale/timescaledb:latest-pg17
    container_name: timescale-local
    ports:
      - "5432:5432"
    environment:
      POSTGRES_USER: postgres
      POSTGRES_PASSWORD: postgres
      POSTGRES_DB: analytics
    volumes:
      - timescale-data:/var/lib/postgresql/data
      - ./db/schema.sql:/docker-entrypoint-initdb.d/01-schema.sql:ro

volumes:
  mongo-data:
  timescale-data:
```

- O Mongo **precisa** ser replica set (Change Streams dependem do oplog). Inicializar uma vez:
  `docker exec -it mongo-local mongosh --eval 'rs.initiate({_id:"rs0",members:[{_id:0,host:"localhost:27017"}]})'`
- `db/schema.sql` é montado em `/docker-entrypoint-initdb.d/` e roda só na **primeira** inicialização do volume (quando
  o diretório de dados está vazio), em ordem alfabética do nome do arquivo. Mudou o schema? `docker compose down -v` (
  apaga os dados) ou aplicar à mão via `psql`.
- **ElasticMQ** ainda não está no arquivo real. Serviço a adicionar:
  ```yaml
  elasticmq-local:
    image: softwaremill/elasticmq-native:1.7.1
    container_name: elasticmq-local
    ports:
      - "9324:9324"
    volumes:
      - ./db/elasticmq.conf:/opt/elasticmq.conf:ro
  ```
  - Porta **9324** é a API REST compatível com SQS (a UI do ElasticMQ é um container separado na 3000,
    opcional). A imagem `-native` é binário GraalVM: ~32 MB, contra ~129 MB da variante JVM.
  - Filas podem ser declaradas no `elasticmq.conf` (bloco `queues { ... }`) ou criadas em runtime via
    `CreateQueue`. Declarar no arquivo evita ordem de inicialização entre app e fila.
  - `node-address.host = "*"` (default) faz a URL da fila usar o host da requisição — importante quando
    a app roda fora do Docker e acessa via `localhost`.
- Redis ainda a adicionar.

`application.properties` (dev):

```properties
spring.data.mongodb.uri=${MONGODB_URI:mongodb://localhost:27017/urlshortener?replicaSet=rs0}
spring.datasource.url=${TIMESCALE_URL:jdbc:postgresql://localhost:5432/analytics}
spring.datasource.username=${TIMESCALE_USER:postgres}
spring.datasource.password=${TIMESCALE_PASSWORD:postgres}
cdc.enabled=true
```

Cada propriedade usa a sintaxe `${VAR:default}`: o valor de dev é o default e produção sobrescreve por variável de
ambiente, sem precisar de um segundo arquivo de perfil.

## Restrições de ambiente

- 512 MB de RAM no Render: atenção a dependências pesadas, heap da JVM, pools de conexão e ao worker dividindo memória
  com a API.
- Segredos apenas por variáveis de ambiente; nunca commitar credenciais.
- Python (dashboard): `python-dotenv` local, `st.secrets` em produção, com fallback try/except.

## Comandos

```bash
docker compose up -d                 # Mongo + Timescale
./mvnw spring-boot:run               # API (+ worker se cdc.enabled=true)
./mvnw test                          # todos os testes
./mvnw test -Dtest=LinkServiceImplTest   # uma classe só
./mvnw clean package                 # build do jar
# Swagger UI: http://localhost:8080/swagger-ui.html   |   JSON: http://localhost:8080/v3/api-docs
docker exec -it timescale-local psql -U postgres -d analytics -c "\dx"           # confere extensão
docker exec -it timescale-local psql -U postgres -d analytics -c "\dt"           # tabelas criadas
docker exec -it timescale-local psql -U postgres -d analytics -c "SELECT * FROM timescaledb_information.hypertables;"
docker exec -it timescale-local psql -U postgres -d analytics -c "SELECT * FROM links;"
```

## Estado atual

- [x] Scaffold Spring Boot + pacotes
- [x] `POST` de criação de link (`LinkController` → `LinkService`), DTOs com validação
- [x] Entidade `Link` com `@Builder`
- [x] Migrar persistência de DynamoDB para MongoDB (SDK do DynamoDB removido do `pom.xml`)
- [x] `GET /{hash}` com redirect 302 + 404 via `GlobalExceptionHandler`
- [x] Docker Compose com Mongo em replica set
- [x] Swagger/OpenAPI: springdoc 3.1.1 no `pom.xml`, `/v3/api-docs` e `/swagger-ui.html` respondendo
- [x] Status HTTP anotados (`@ApiResponses`) nos dois endpoints, com `ProblemDetail` nos erros
- [x] `@Schema` no campo `url` do `CreateLinkRequest` (`format: uri` + example)
- [x] Testes unitários: `LinkServiceImplTest` (Mockito) + `LinkControllerTest` (`@WebMvcTest`), 10 casos
- [ ] `maven-failsafe-plugin` para rodar os `*IT` (hoje o `./mvnw test` só roda os unitários)
- [x] Docker Compose com TimescaleDB (`timescaledb-local`, pg17)
- [x] `db/schema.sql` do Timescale (`links`, `cdc_offsets`, `clicks` como hypertable)
- [ ] Subir o stack e validar o schema (`\dx`, `\dt`, `timescaledb_information.hypertables`)
- [ ] Dependências do lado analítico (`spring-boot-starter-jdbc` + `org.postgresql:postgresql`)
- [ ] `LinkCdcWorker` (Change Stream → upsert + resume token)
- [ ] Snapshot inicial do CDC
- [ ] Cache Redis no redirect
- [ ] ElasticMQ no compose + `elasticmq.conf` com a fila de cliques declarada
- [ ] Dependência do cliente SQS (`software.amazon.awssdk:sqs`) e bean com `endpointOverride`
- [ ] Publicação de eventos de clique no SQS
- [ ] Lambda SQS → TimescaleDB
- [ ] Suporte a UTMs
- [ ] Dashboard (Streamlit ou Grafana)

## Fase 2 (fora de escopo agora)

Autenticação, links por usuário, worker como processo separado e deploy de produção endurecido.

## Pontos em aberto

- Tratamento de colisão de hash.
- Lambda de cliques: linguagem e forma de deploy (SAM, Serverless, console), ou trocar por um consumidor SQS no próprio
  Spring.
- Mongo em produção (Atlas ou outro) e onde hospedar o worker.
