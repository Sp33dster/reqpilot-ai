-- Exact nearest-neighbour search for the initial, small knowledge base: without an approximate
-- (HNSW) index, PostgreSQL computes the cosine distance to every candidate row, so the top-k result
-- is exact and deterministic. Spring AI's schema validation does not check indexes.
-- When the corpus grows, add a new migration that recreates an HNSW index (vector_cosine_ops).
DROP INDEX IF EXISTS spring_ai_vector_index;
