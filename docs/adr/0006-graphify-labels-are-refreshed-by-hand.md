# graphify labels are refreshed by hand

`graphify update` rebuilds the code graph locally for free, and runs every Monday on master (`graphify-refresh.yml`). `graphify label` asks an LLM to name the graph's clusters, costs money on every run, and stays manual (#318). The graph is a navigation aid nothing builds on: an unnamed cluster answers `graphify query` the same as a named one, and only `GRAPH_REPORT.md`'s headings get harder to skim. When they get bad enough to matter, run `graphify label . --missing-only` by hand, which names only the unnamed clusters.

## Considered Options

- **A schedule, a "Run workflow" button, or an API-key secret for labelling**: turned down in #318. A recurring bill and a stored secret would buy only easier headings.
