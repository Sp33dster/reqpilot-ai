-- One row per ingested knowledge document and project: the version that is currently stored in
-- vector_store, with the settings it was chunked and embedded with. Re-ingestion compares these
-- values and skips unchanged documents, so repeated ingestion makes no embedding calls.
-- project_key is not a foreign key: the knowledge module does not own the projects table.
CREATE TABLE knowledge_documents
(
    id                   bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    project_key          varchar(32)  NOT NULL,
    document_id          varchar(64)  NOT NULL,
    title                varchar(200) NOT NULL,
    document_type        varchar(32)  NOT NULL,
    status               varchar(16)  NOT NULL,
    version              varchar(32)  NOT NULL,
    content_sha256       char(64)     NOT NULL,
    chunk_count          integer      NOT NULL,
    chunker_version      varchar(64)  NOT NULL,
    chunk_max_tokens     integer      NOT NULL,
    chunk_overlap_tokens integer      NOT NULL,
    embedding_model      varchar(128) NOT NULL,
    embedding_dimensions integer      NOT NULL,
    ingested_at          timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT uq_knowledge_documents_project_document UNIQUE (project_key, document_id),
    CONSTRAINT ck_knowledge_documents_project_key CHECK (project_key ~ '^[A-Z][A-Z0-9_]{1,31}$'),
    CONSTRAINT ck_knowledge_documents_document_id CHECK (document_id ~ '^[a-z0-9][a-z0-9-]{0,63}$'),
    CONSTRAINT ck_knowledge_documents_status CHECK (status IN ('CONFIRMED', 'DRAFT')),
    CONSTRAINT ck_knowledge_documents_hash CHECK (content_sha256 ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_knowledge_documents_counts CHECK (chunk_count >= 0 AND chunk_max_tokens > 0
        AND chunk_overlap_tokens >= 0 AND chunk_overlap_tokens < chunk_max_tokens AND embedding_dimensions > 0)
);
