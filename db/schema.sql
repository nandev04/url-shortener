-- Schema do TimescaleDB (replica analitica).
-- Roda uma unica vez, na PRIMEIRA inicializacao do volume do container.
-- Mudou algo aqui? `docker compose down -v` (apaga os dados) ou aplicar na mao via psql.

CREATE EXTENSION IF NOT EXISTS timescaledb;

-- Replica do cadastro de links, alimentada pelo LinkCdcWorker via Change Stream.
-- Tabela comum, nao hypertable: nao e serie temporal, e um cadastro que sofre upsert.
-- Nome em minusculo por convencao SQL; no Mongo a colecao e `Links`.
CREATE TABLE IF NOT EXISTS links (
    hash         TEXT PRIMARY KEY,
    original_url TEXT NOT NULL,
    created_at   TIMESTAMPTZ
);

-- Posicao do CDC. O resume token e gravado na MESMA transacao que aplica a mudanca,
-- o que torna o reprocessamento idempotente (efeito exactly-once).
CREATE TABLE IF NOT EXISTS cdc_offsets (
    stream_name  TEXT PRIMARY KEY,
    resume_token TEXT NOT NULL,
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Eventos de clique, vindos da fila (SQS -> Lambda). Serie temporal pura: so INSERT.
-- Sem FK para `links` de proposito: o clique chega pela fila e a replica do link chega
-- pelo CDC, caminhos independentes. Uma FK quebraria o insert do clique sempre que o
-- evento chegasse antes da replicacao do link, e o JOIN no analytics tolera isso.
CREATE TABLE IF NOT EXISTS clicks (
    time         TIMESTAMPTZ NOT NULL,
    hash         TEXT        NOT NULL,
    utm_source   TEXT,
    utm_medium   TEXT,
    utm_campaign TEXT,
    user_agent   TEXT
);

-- Particiona `clicks` por tempo. by_range e a API atual (TimescaleDB 2.13+);
-- o antigo create_hypertable('clicks', 'time') esta depreciado.
SELECT create_hypertable('clicks', by_range('time'), if_not_exists => TRUE);
