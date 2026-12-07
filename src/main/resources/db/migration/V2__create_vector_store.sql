-- Embedding storage used by Spring AI PgVectorStore (spring.ai.vectorstore.pgvector.*).
-- Structure mirrors the PgVectorStore defaults so schema-validation passes:
--   table vector_store, columns id/content/metadata/embedding, HNSW index with cosine distance.
-- The vector size must equal spring.ai.vectorstore.pgvector.dimensions (1536).
-- Changing the embedding model dimension requires a new migration, never an edit of this file.
CREATE TABLE vector_store
(
    id        uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    content   text,
    metadata  json,
    embedding vector(1536)
);

CREATE INDEX spring_ai_vector_index ON vector_store USING hnsw (embedding vector_cosine_ops);
