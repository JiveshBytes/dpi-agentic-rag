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

For the scheduled `KIBANA_INDEX`, `KIBANA_TIME_FIELD` defaults to `cr_dtimes`
and can be set to another mapped date field, such as `@timestamp_gen` or
`source_ts_ms`.