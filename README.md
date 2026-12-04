# dpi-agentic-rag

## On-demand daily log ingestion

While the application is running, request ingestion for one UTC date:

```text
curl -X POST "http://localhost:8080/api/logs/ingest?date=2026-11-20"
```

Or request an inclusive date range:

```text
curl -X POST "http://localhost:8080/api/logs/ingest?startDate=2026-11-20&endDate=2026-11-23"
```

The range fetches from `logstash-2026.11.20` through
`logstash-2026.11.23`, inclusive. The endpoint uses Elasticsearch Scroll with
`_doc` ordering, skips missing daily indices, and feeds each page into the
normal masking, chunking, and embedding pipeline instead of holding the entire
range in memory. Masked chunks are stored in PostgreSQL's `log_chunks` table;
on-demand chunks use the corresponding daily Elasticsearch index in
`source_index`. Dates must be within today through 29 days ago (UTC), and
`startDate` must not be after `endDate`. The previous `date` parameter remains
supported. This operation does not modify the scheduled-ingestion checkpoint.

The daily index prefix and timestamp field can be configured with
`KIBANA_DAILY_INDEX_PREFIX` (default `logstash-`) and
`KIBANA_DAILY_TIME_FIELD` (default `@timestamp`).

The scroll page size is configured with `KIBANA_PAGE_SIZE` (default `500`).

On-demand ingestion records a status per daily index in `ingestion_checkpoint`.
Overlapping requests skip indices already `RUNNING` or `COMPLETED`, and the
response reports `processedIndices` and `skippedIndices`. A `FAILED` index is
reported and skipped for safety; investigate the partial ingestion before
reprocessing it, since earlier pages may already have been stored. If the
application stops unexpectedly, a `RUNNING` checkpoint also requires operator
review before it is reset; the day may have been partially stored.
An on-demand request is not marked completed when an embedding call fails; it
returns an error and marks that index `FAILED`. Already-saved chunks without
vectors remain available for the scheduled embedding job to retry.
`GET /api/logs/ingest/checkpoints` reads the current-stage rows using the
configured daily index prefix and returns each source index, its database
status, and last update time.

For the scheduled `KIBANA_INDEX`, `KIBANA_TIME_FIELD` defaults to `cr_dtimes`
and can be set to another mapped date field, such as `@timestamp_gen` or
`source_ts_ms`.

## Log investigation RAG API

The engineer UI is served from the supplied `preview.html` by Spring Boot at
`http://localhost:8080/` (also available at `/preview.html`) after the
application starts. Enter a question, optionally open the filters with the
**+** button, and send it. The chat displays the structured report and
retrieved chunk evidence; no separate frontend build or development server is
required.

On-demand ingestion is available from the top-left menu. Enter a required
start date and, only for a multi-day request, an optional end date. The UI
calls `POST /api/logs/ingest` using the configured daily index prefix and time
field; dates are inclusive and limited to today or the previous 29 days (UTC).
The result reports fetched logs, processed indices, and any skipped indices.

The investigation API embeds the question with the same configured Ollama
embedding model used by ingestion, searches `log_chunks` with pgvector cosine
similarity, and sends the ranked chunks to the configured Ollama chat model.
Optional metadata filters are applied in PostgreSQL before ranking. No new
table is required; the search uses the columns mapped by the current
`LogChunk` entity.

The investigation pipeline is orchestrated with LangGraph4j. It has explicit
`retrieve`, `generate`, and `insufficient_evidence` graph nodes, with conditional
routing between retrieval and generation based on whether evidence was found.
Ordinary conversation is answered by the configured Ollama chat model without
searching logs; incident questions use the evidence-grounded retrieval workflow.
Response-time and latency questions use the same search and report only
measurements explicitly present in indexed logs; unsupported averages or
percentiles are not inferred.

```http
POST http://localhost:8080/api/v1/log-analysis/investigate
Content-Type: application/json
```

```json
{
  "question": "Why is auth-api failing to connect to the database?",
  "serviceName": "auth-api",
  "startTime": "2026-12-01T10:00:00Z",
  "endTime": "2026-12-01T11:00:00Z",
  "topK": 5
}
```

`serviceName`, `logLevel`, `errorType`, `traceId`, `sourceIndex`,
`startTime`, `endTime`, and `topK` are optional. Times must be ISO-8601
instants with a timezone (for example, `Z` for UTC). `topK` defaults to
`RAG_DEFAULT_TOP_K` (5) and is capped by `RAG_MAX_TOP_K` (20).

The response contains an investigation ID, status, structured report,
retrieved evidence, and chunk references. The report marks engineer validation
as `NOT_VALIDATED`; possible causes remain hypotheses and all generated claims
must cite retrieved chunk IDs. Empty retrieval returns
`INSUFFICIENT_EVIDENCE` without calling the chat model.

Example response shape (values are illustrative, not live log evidence):

```json
{
  "investigationId": "cdb25d65-9c95-47fa-8e02-761b95e219ac",
  "question": "Why is auth-api failing to connect to the database?",
  "status": "COMPLETED",
  "report": {
    "incidentSummary": "Retrieved evidence shows database connection attempts were refused.",
    "incidentSummaryEvidenceIds": ["e3a9d8b8-8769-48e6-9a7a-fd70b45d455c"],
    "observedFacts": [
      {
        "claim": "A database connection was refused.",
        "evidenceChunkIds": ["e3a9d8b8-8769-48e6-9a7a-fd70b45d455c"]
      }
    ],
    "affectedServices": ["auth-api"],
    "relevantLogEvents": [],
    "errorPatterns": [],
    "possibleRootCauses": [],
    "recommendedActions": [],
    "evidenceStrength": "LOW",
    "evidenceStrengthRationale": "Only one relevant chunk was retrieved.",
    "evidenceStrengthEvidenceIds": ["e3a9d8b8-8769-48e6-9a7a-fd70b45d455c"],
    "engineerValidationStatus": "NOT_VALIDATED"
  },
  "evidence": [
    {
      "chunkId": "e3a9d8b8-8769-48e6-9a7a-fd70b45d455c",
      "serviceName": "auth-api",
      "logLevel": "ERROR",
      "errorType": "ConnectionException",
      "chunkText": "Example masked chunk text",
      "timestampStart": "2026-12-01T10:15:00Z",
      "timestampEnd": "2026-12-01T10:15:00Z",
      "traceId": "example-trace",
      "sourceIndex": "logstash-2026.12.01",
      "similarityScore": 0.91
    }
  ],
  "evidenceReferences": [
    {
      "chunkId": "e3a9d8b8-8769-48e6-9a7a-fd70b45d455c",
      "sourceIndex": "logstash-2026.12.01",
      "timestampStart": "2026-12-01T10:15:00Z",
      "timestampEnd": "2026-12-01T10:15:00Z"
    }
  ]
}
```

Configure chat inference with `OLLAMA_BASE_URL` (default
`http://localhost:11434`), `OLLAMA_CHAT_MODEL` (default
`qwen3-coder:30b`), and `OLLAMA_CHAT_TEMPERATURE` (default `0.1`). The existing
`OLLAMA_EMBEDDING_MODEL` remains the embedding model for both ingestion and
question vectors.

Evidence includes the stored chunk ID, source index, and timestamp range.
Individual Elasticsearch document IDs are not currently retained by ingestion,
so the API cannot provide a direct link to each original document.

Run `mvn test`, start PostgreSQL with pgvector and Ollama, then launch the
application with `mvn spring-boot:run`. Set `DB_URL`, `DB_USERNAME`,
`DB_PASSWORD`, and `OLLAMA_BASE_URL` for the local services. This API only
searches the existing vector table; it does not fetch from Elasticsearch.